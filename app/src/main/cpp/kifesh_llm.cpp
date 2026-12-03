// Kifesh — pont JNI minimal vers llama.cpp, copié d’AuraNote le 02/12/2026 (validé sur le Redmi Note 8).
// API calquée sur l'exemple officiel llama.android, en plus léger :
// template de chat lu dans le GGUF, un seul tour (pas d'historique), pas de context shift.
// Les textes transitent en octets UTF-8 standard plutôt qu'en jstring.
// L'état natif est global et protégé par g_mutex : les appels arrivent de threads différents
// (génération en arrière-plan, libération depuis onCleared).
//
// Le début du prompt identique au précédent (la consigne) reste dans le cache KV ;
// seule la suite (la question) est relue. Sur le téléphone, relire ~300 tokens coûtait ≈ 9 s.
#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <mutex>
#include <string>
#include <vector>
#include <unistd.h>

#include "llama.h"
#include "common.h"
#include "sampling.h"

#define TAG "KifeshLLM"
#define LOGi(...) __android_log_print(ANDROID_LOG_INFO,  TAG, __VA_ARGS__)
#define LOGe(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

static const llama_token NO_TOKEN = -1;

// Aides sur llama_batch, à l'identique de celles que llama.cpp v0.7.0 a retirées de common (remplacées par
// common_batch / llama_batch_ext) : llama_batch et llama_decode restent dans l'API.
static void lot_vider(llama_batch & lot) { lot.n_tokens = 0; }

static void lot_ajouter(llama_batch & lot, llama_token id, llama_pos pos, llama_seq_id seq, bool sortie) {
    lot.token   [lot.n_tokens]    = id;
    lot.pos     [lot.n_tokens]    = pos;
    lot.n_seq_id[lot.n_tokens]    = 1;
    lot.seq_id  [lot.n_tokens][0] = seq;
    lot.logits  [lot.n_tokens]    = sortie;
    lot.n_tokens++;
}

static std::mutex       g_mutex;
static bool             g_backend_ready = false;
static llama_model    * g_model   = nullptr;
static llama_context  * g_context = nullptr;
static llama_batch      g_batch;
static bool             g_batch_ready = false;
static common_sampler * g_sampler = nullptr;

static int         g_n_ctx     = 1024;
static const int   g_batch_sz  = 512;
static llama_pos   g_pos       = 0;         // position courante dans le KV cache
static int         g_n_predict = 0;         // budget de tokens de la génération en cours
static int         g_n_gen     = 0;         // tokens déjà renvoyés
static llama_token g_pending   = NO_TOKEN;  // renvoyé à Kotlin mais pas encore décodé

static std::vector<llama_token> g_prompt_cache;   // tokens du dernier prompt décodé (positions 0..n-1 du cache)
static int                      g_reused = 0;     // tokens repris du cache par le dernier prompt

static void free_sampler() {
    if (g_sampler) { common_sampler_free(g_sampler); g_sampler = nullptr; }
}

static void free_context() {
    free_sampler();
    if (g_batch_ready) { llama_batch_free(g_batch); g_batch_ready = false; }
    if (g_context) { llama_free(g_context); g_context = nullptr; }
    g_pending = NO_TOKEN;
    g_prompt_cache.clear();
    g_reused = 0;
}

static void free_all() {
    free_context();
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
}

// byte[] Java (UTF-8 standard, pas le « Modified UTF-8 » de GetStringUTFChars) → std::string.
static std::string jbytes_to_string(JNIEnv *env, jbyteArray bytes) {
    const jsize n = env->GetArrayLength(bytes);
    std::string s((size_t) n, '\0');
    if (n > 0) env->GetByteArrayRegion(bytes, 0, n, (jbyte *) &s[0]);
    return s;
}

static jbyteArray string_to_jbytes(JNIEnv *env, const std::string &s) {
    jbyteArray out = env->NewByteArray((jsize) s.size());
    if (out && !s.empty()) env->SetByteArrayRegion(out, 0, (jsize) s.size(), (const jbyte *) s.data());
    return out;
}

extern "C" JNIEXPORT void JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeInit(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_backend_ready) return;
    llama_backend_init();
    g_backend_ready = true;
    LOGi("backend init");
}

// Charge le modèle. Libère d'abord celui déjà chargé (sinon fuite à chaque rechargement).
extern "C" JNIEXPORT jint JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeLoad(JNIEnv *env, jobject, jstring jpath) {
    const char *p = env->GetStringUTFChars(jpath, nullptr);
    std::string path(p);
    env->ReleaseStringUTFChars(jpath, p);

    std::lock_guard<std::mutex> lock(g_mutex);
    free_all();
    llama_model_params mp = llama_model_default_params();
    g_model = llama_model_load_from_file(path.c_str(), mp);
    LOGi("load %s -> %p", path.c_str(), (void *) g_model);
    return g_model ? 0 : 1;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativePrepare(JNIEnv *, jobject, jint n_ctx, jint n_threads) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model) return 1;
    free_context();
    g_n_ctx = n_ctx;

    int threads = n_threads > 0
        ? n_threads
        : std::max(2, std::min(4, (int) sysconf(_SC_NPROCESSORS_ONLN) - 2));
    LOGi("prepare: n_ctx=%d threads=%d", n_ctx, threads);

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx           = n_ctx;
    cp.n_batch         = g_batch_sz;
    cp.n_ubatch        = g_batch_sz;
    cp.n_threads       = threads;
    cp.n_threads_batch = threads;
    // Gemma 3 (attention à fenêtre glissante) : sans cache complet, la consigne en cache ne peut pas être reprise et
    // chaque question la relit (11 s au lieu de 2,8 s sur le Redmi Note 8, 18/10/2026). Sans effet pour un autre modèle.
    cp.swa_full        = true;

    g_context = llama_init_from_model(g_model, cp);
    if (!g_context) { LOGe("context init failed"); return 2; }

    g_batch = llama_batch_init(g_batch_sz, 0, 1);
    g_batch_ready = true;
    g_pos = 0;
    return 0;
}

// (Re)crée le sampler. Appelé avant chaque génération : une graine fixe donne alors
// exactement la même sortie d'un essai à l'autre. seed = -1 → LLAMA_DEFAULT_SEED (aléatoire).
extern "C" JNIEXPORT jint JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeSetSampler(JNIEnv *env, jobject,
        jfloat temp, jint top_k, jfloat top_p, jfloat min_p,
        jfloat penalty_repeat, jint penalty_last_n, jint seed, jbyteArray jgrammar) {
    // Grammaire GBNF optionnelle : la sortie ne peut contenir que ce qu'elle autorise (ex. JSON strict).
    const std::string grammar = jgrammar ? jbytes_to_string(env, jgrammar) : std::string();

    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model) return 1;
    free_sampler();

    common_params_sampling sp;
    sp.temp           = temp;
    sp.top_k          = top_k;
    sp.top_p          = top_p;
    sp.min_p          = min_p;
    sp.penalty_repeat = penalty_repeat;
    sp.penalty_last_n = penalty_last_n;
    sp.seed           = (uint32_t) seed;
    if (!grammar.empty()) sp.grammar = common_grammar(COMMON_GRAMMAR_TYPE_USER, grammar);

    try {
        g_sampler = common_sampler_init(g_model, sp);
    } catch (const std::exception &e) {   // grammaire invalide : erreur, pas de crash
        LOGe("sampler init failed: %s", e.what());
        return 3;
    }
    if (!g_sampler) { LOGe("sampler init failed"); return 2; }
    LOGi("sampler: temp=%.2f top_k=%d top_p=%.2f min_p=%.2f repeat=%.2f/%d seed=%u grammaire=%s",
         temp, top_k, top_p, min_p, penalty_repeat, penalty_last_n, sp.seed, grammar.empty() ? "non" : "oui");
    return 0;
}

// Formate (system, user) avec le template de chat embarqué dans le GGUF (celui de Gemma 3).
// Renvoie null si le template n'est pas reconnu.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeFormatChat(JNIEnv *env, jobject, jbyteArray jsystem, jbyteArray juser) {
    const std::string system = jbytes_to_string(env, jsystem);
    const std::string user   = jbytes_to_string(env, juser);

    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model) return nullptr;

    const char *tmpl = llama_model_chat_template(g_model, nullptr);   // null → ChatML
    std::vector<llama_chat_message> msgs;
    if (!system.empty()) msgs.push_back({"system", system.c_str()});
    msgs.push_back({"user", user.c_str()});

    std::vector<char> buf(2 * (system.size() + user.size()) + 256);
    int32_t n = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
    if (n > (int32_t) buf.size()) {
        buf.resize((size_t) n);
        n = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
    }
    if (n < 0) { LOGe("template de chat non supporté"); return nullptr; }
    return string_to_jbytes(env, std::string(buf.data(), (size_t) n));
}

// Tokenise le prompt (déjà formaté par nativeFormatChat) et décode ce qui n'est pas déjà en cache.
// Retourne le nombre de tokens du prompt, ou négatif : -1 pas de contexte, -2 échec du décodage,
// -3 prompt trop long pour n_ctx, -4 pas de sampler.
extern "C" JNIEXPORT jint JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeProcessPrompt(JNIEnv *env, jobject, jbyteArray jprompt, jint n_predict) {
    const std::string prompt = jbytes_to_string(env, jprompt);

    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_context) return -1;
    if (!g_sampler) return -4;

    common_sampler_reset(g_sampler);
    g_n_gen     = 0;
    g_n_predict = n_predict;
    g_pending   = NO_TOKEN;

    std::vector<llama_token> tokens = common_tokenize(g_context, prompt, true, true);
    const int n = (int) tokens.size();
    // Tronquer couperait la fin du ChatML (<|im_start|>assistant) : on refuse plutôt.
    if (n > g_n_ctx - 4) { LOGe("prompt trop long : %d tokens (n_ctx=%d)", n, g_n_ctx); return -3; }

    // Préfixe commun avec le prompt précédent. Au moins le dernier token est redécodé
    // (il faut ses logits). Tout ce qui suit le préfixe — dont la réponse précédente — est retiré.
    const llama_memory_t mem = llama_get_memory(g_context);
    int common = 0;
    const int max_common = std::min((int) g_prompt_cache.size(), n - 1);
    while (common < max_common && g_prompt_cache[common] == tokens[common]) common++;
    if (common > 0 && !llama_memory_seq_rm(mem, 0, common, -1)) {
        LOGe("retrait partiel du cache refusé : cache vidé");
        common = 0;
    }
    if (common == 0) llama_memory_clear(mem, true);
    g_prompt_cache.clear();   // invalide tant que le décodage n'a pas réussi
    g_reused = common;

    for (int i = common; i < n; i += g_batch_sz) {
        const int cur = std::min(g_batch_sz, n - i);
        lot_vider(g_batch);
        for (int j = 0; j < cur; j++) {
            const bool last = (i + j == n - 1);       // logits seulement sur le dernier
            lot_ajouter(g_batch, tokens[i + j], i + j, 0, last);
        }
        if (llama_decode(g_context, g_batch) != 0) {
            LOGe("decode prompt failed");
            llama_memory_clear(mem, true);
            g_reused = 0;
            return -2;
        }
    }

    g_prompt_cache = std::move(tokens);
    g_pos = n;
    LOGi("prompt: %d tokens, %d repris du cache", n, common);
    return n;
}

// Nombre de tokens du dernier prompt repris du cache (non relus).
extern "C" JNIEXPORT jint JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeReusedTokens(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_reused;
}

// Renvoie les octets du token suivant (éventuellement un fragment d'UTF-8, recomposé côté Kotlin),
// ou null à la fin (EOG / budget atteint / contexte plein).
// Le décodage d'un token est reporté à l'appel suivant : le 1er token est rendu dès qu'il est
// échantillonné (TTFT exact) et le dernier n'est jamais décodé pour rien.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeNextToken(JNIEnv *env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_context || !g_sampler) return nullptr;

    if (g_pending != NO_TOKEN) {
        if (g_n_gen >= g_n_predict) return nullptr;
        if (g_pos >= g_n_ctx) return nullptr;   // pas de context shift
        lot_vider(g_batch);
        lot_ajouter(g_batch, g_pending, g_pos, 0, true);
        if (llama_decode(g_context, g_batch) != 0) { LOGe("decode gen failed"); return nullptr; }
        g_pos++;
        g_pending = NO_TOKEN;
    }
    if (g_n_gen >= g_n_predict) return nullptr;

    const llama_token id = common_sampler_sample(g_sampler, g_context, -1);
    common_sampler_accept(g_sampler, id, true);
    if (llama_vocab_is_eog(llama_model_get_vocab(g_model), id)) return nullptr;

    g_pending = id;
    g_n_gen++;

    return string_to_jbytes(env, common_token_to_piece(g_context, id));
}

// Garde dans un fichier le cache de la consigne déjà lue : après un rechargement du modèle (libéré pour le modèle de sens
// sur un téléphone de 4 Go), elle n'est pas relue (≈ 9 s de Gemma 3 1B sur le Redmi Note 8, 18/10/2026).
// [jprefix] : la consigne formatée avec un message vide ; seul le début commun avec le dernier prompt est gardé, la question
// analysée n'entre jamais dans le fichier. 0 si gardé, 1 rien à garder, 2 échec de l'écriture.
extern "C" JNIEXPORT jint JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeSaveCache(JNIEnv *env, jobject, jstring jpath, jbyteArray jprefix) {
    const std::string prefix = jbytes_to_string(env, jprefix);
    const char *cpath = env->GetStringUTFChars(jpath, nullptr);
    const std::string path(cpath);
    env->ReleaseStringUTFChars(jpath, cpath);

    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_context || g_prompt_cache.empty()) return 1;
    const std::vector<llama_token> debut = common_tokenize(g_context, prefix, true, true);
    size_t k = 0;
    while (k < debut.size() && k < g_prompt_cache.size() && debut[k] == g_prompt_cache[k]) k++;
    if (k == 0) return 1;
    const llama_memory_t mem = llama_get_memory(g_context);
    if (!llama_memory_seq_rm(mem, 0, (llama_pos) k, -1)) return 2;
    g_prompt_cache.resize(k);
    const size_t n = llama_state_seq_save_file(g_context, path.c_str(), 0, g_prompt_cache.data(), g_prompt_cache.size());
    LOGi("cache gardé : %zu tokens, %zu octets", k, n);
    return n > 0 ? 0 : 2;
}

// Reprend le cache gardé par nativeSaveCache. Renvoie le nombre de tokens repris, 0 si rien d'utilisable (cache vidé).
extern "C" JNIEXPORT jint JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeLoadCache(JNIEnv *env, jobject, jstring jpath) {
    const char *cpath = env->GetStringUTFChars(jpath, nullptr);
    const std::string path(cpath);
    env->ReleaseStringUTFChars(jpath, cpath);

    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_context) return 0;
    std::vector<llama_token> tokens((size_t) g_n_ctx);
    size_t n = 0;
    const size_t lu = llama_state_seq_load_file(g_context, path.c_str(), 0, tokens.data(), tokens.size(), &n);
    const llama_memory_t mem = llama_get_memory(g_context);
    if (lu == 0 || n == 0) {
        llama_memory_clear(mem, true);
        g_prompt_cache.clear();
        LOGi("cache illisible : consigne relue");
        return 0;
    }
    tokens.resize(n);
    g_prompt_cache = std::move(tokens);
    g_pos = (int) n;
    LOGi("cache repris : %zu tokens", n);
    return (jint) n;
}

extern "C" JNIEXPORT void JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeUnload(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    free_all();
}

// ---------------------------------------------------------------------------------------------
// Second modèle : embeddings (EmbeddingGemma 2 ; vecteur de llama_model_n_embd_out valeurs, 768).
// État séparé, avec son propre verrou : un calcul de vecteur ne bloque pas la génération de Gemma.
// ---------------------------------------------------------------------------------------------
static std::mutex      g_embd_mutex;
static llama_model   * g_embd_model = nullptr;
static llama_context * g_embd_ctx   = nullptr;
static llama_batch     g_embd_batch;
static bool            g_embd_batch_ready = false;
static int             g_embd_n_ctx  = 512;
static int             g_embd_tokens = 0;   // tokens du dernier texte vectorisé

static void embd_free_all() {
    if (g_embd_batch_ready) { llama_batch_free(g_embd_batch); g_embd_batch_ready = false; }
    if (g_embd_ctx) { llama_free(g_embd_ctx); g_embd_ctx = nullptr; }
    if (g_embd_model) { llama_model_free(g_embd_model); g_embd_model = nullptr; }
}

// Charge le modèle d'embeddings et son contexte. Renvoie la dimension des vecteurs, ≤ 0 en cas d'échec :
// -1 modèle illisible, -2 contexte, -3 modèle sans regroupement (pooling) des tokens.
extern "C" JNIEXPORT jint JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeEmbedLoad(JNIEnv *env, jobject, jstring jpath, jint n_ctx, jint n_threads) {
    const char *p = env->GetStringUTFChars(jpath, nullptr);
    std::string path(p);
    env->ReleaseStringUTFChars(jpath, p);

    std::lock_guard<std::mutex> lock(g_embd_mutex);
    embd_free_all();
    llama_model_params mp = llama_model_default_params();
    g_embd_model = llama_model_load_from_file(path.c_str(), mp);
    if (!g_embd_model) { LOGe("embeddings : chargement impossible %s", path.c_str()); return -1; }

    int threads = n_threads > 0
        ? n_threads
        : std::max(2, std::min(4, (int) sysconf(_SC_NPROCESSORS_ONLN) - 2));
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx           = n_ctx;
    cp.n_batch         = n_ctx;   // tout le texte en un seul passage (modèle encodeur)
    cp.n_ubatch        = n_ctx;
    cp.n_seq_max       = 1;
    cp.n_threads       = threads;
    cp.n_threads_batch = threads;
    cp.embeddings      = true;
    cp.pooling_type    = LLAMA_POOLING_TYPE_UNSPECIFIED;   // celui du GGUF

    g_embd_ctx = llama_init_from_model(g_embd_model, cp);
    if (!g_embd_ctx) { LOGe("embeddings : contexte impossible"); embd_free_all(); return -2; }
    if (llama_pooling_type(g_embd_ctx) == LLAMA_POOLING_TYPE_NONE) {
        LOGe("embeddings : modèle sans pooling");
        embd_free_all();
        return -3;
    }
    g_embd_batch = llama_batch_init(n_ctx, 0, 1);
    g_embd_batch_ready = true;
    g_embd_n_ctx = n_ctx;
    const int n_embd = llama_model_n_embd_out(g_embd_model);
    LOGi("embeddings : n_ctx=%d threads=%d dimension=%d pooling=%d", n_ctx, threads, n_embd, (int) llama_pooling_type(g_embd_ctx));
    return n_embd;
}

// Vecteur normalisé (L2) du texte, tronqué à n_ctx tokens. null en cas d'échec.
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeEmbed(JNIEnv *env, jobject, jbyteArray jtext) {
    const std::string text = jbytes_to_string(env, jtext);

    std::lock_guard<std::mutex> lock(g_embd_mutex);
    if (!g_embd_ctx) return nullptr;

    std::vector<llama_token> tokens = common_tokenize(g_embd_ctx, text, true, false);
    if (tokens.empty()) return nullptr;
    if ((int) tokens.size() > g_embd_n_ctx) {
        const llama_token fin = tokens.back();   // jeton spécial de fin ajouté par le tokenizer
        tokens.resize((size_t) g_embd_n_ctx);
        tokens.back() = fin;
    }
    const int n = (int) tokens.size();

    lot_vider(g_embd_batch);
    for (int i = 0; i < n; i++) lot_ajouter(g_embd_batch, tokens[i], i, 0, true);
    const llama_memory_t mem = llama_get_memory(g_embd_ctx);
    if (mem) llama_memory_clear(mem, true);
    if (llama_decode(g_embd_ctx, g_embd_batch) < 0) { LOGe("embeddings : décodage impossible"); return nullptr; }

    const float *embd = llama_get_embeddings_seq(g_embd_ctx, 0);
    if (!embd) { LOGe("embeddings : vecteur absent"); return nullptr; }
    const int n_embd = llama_model_n_embd_out(g_embd_model);
    std::vector<float> out((size_t) n_embd);
    common_embd_normalize(embd, out.data(), n_embd, 2);
    g_embd_tokens = n;

    jfloatArray arr = env->NewFloatArray(n_embd);
    if (arr) env->SetFloatArrayRegion(arr, 0, n_embd, out.data());
    return arr;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeEmbedTokens(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_embd_mutex);
    return g_embd_tokens;
}

extern "C" JNIEXPORT void JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeEmbedUnload(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_embd_mutex);
    embd_free_all();
}

extern "C" JNIEXPORT void JNICALL
Java_com_kdev66_kifesh_llm_LlamaBridge_nativeShutdown(JNIEnv *, jobject) {
    {
        std::lock_guard<std::mutex> lock(g_embd_mutex);
        embd_free_all();
    }
    std::lock_guard<std::mutex> lock(g_mutex);
    free_all();
    if (g_backend_ready) { llama_backend_free(); g_backend_ready = false; }
}
