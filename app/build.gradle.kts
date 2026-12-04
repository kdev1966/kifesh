import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.kdev66.kifesh"
    compileSdk = 36
    // Épinglé : même NDK qu'AuraNote (plusieurs sont installés sur le Mac).
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "com.kdev66.kifesh"
        minSdk = 26          // exigence du kdev Store (Android 8+)
        targetSdk = 36
        versionCode = 12
        versionName = "0.1.6"   // partage WhatsApp, « Signaler une erreur », accord des pièces

        ndk { abiFilters += "arm64-v8a" }

        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DGGML_NATIVE=OFF",          // cross-compilation NDK
                    "-DLLAMA_BUILD_COMMON=ON",    // common (tokenize/sampler)
                    "-DLLAMA_CURL=OFF",
                    "-DLLAMA_BUILD_TESTS=OFF",
                    "-DLLAMA_BUILD_EXAMPLES=OFF",
                    "-DLLAMA_BUILD_TOOLS=OFF",
                    "-DLLAMA_BUILD_SERVER=OFF",
                    "-DGGML_OPENMP=OFF",
                    // Pages de 16 Ko (Android 15+) : le NDK 27 ne les active pas par défaut.
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                )
                cppFlags += "-O3"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // Clé de Kifesh : hors du dépôt, dans ~/.kdev-cles/, mot de passe dans le trousseau macOS (service
    // « kdev-cle-kifesh »), comme les autres apps du kdev Store. Toutes les mises à jour doivent être signées par elle.
    val cleRelease = File(System.getProperty("user.home"), ".kdev-cles/kifesh-release.p12")
    signingConfigs {
        if (cleRelease.isFile) create("release") {
            val motDePasse = ProcessBuilder("security", "find-generic-password", "-s", "kdev-cle-kifesh", "-w")
                .start().inputStream.bufferedReader().readText().trim()
            storeFile = cleRelease
            storeType = "PKCS12"
            storePassword = motDePasse
            keyAlias = "kifesh"
            keyPassword = motDePasse
        }
    }

    buildTypes {
        // Pas de minification : R8 renommerait les méthodes natives et casserait le JNI.
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
        // Paquet distinct : la version de mise au point cohabite avec celle installée depuis le store.
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        compose = true
        buildConfig = true   // BuildConfig.DEBUG : journal de mise au point de la recherche (PRD § 10)
    }

    testOptions {
        // Les tests de recherche lisent la vraie base produite par le seeder.
        unitTests.all {
            it.systemProperty("kifesh.db", rootProject.file("seeder/out/kifesh.db").absolutePath)
            // L'évaluation (EvaluationTest) écrit son score à côté des rapports de collecte.
            it.systemProperty("kifesh.rapports", rootProject.file("seeder/rapports").absolutePath)
        }
    }

    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // Téléchargement du modèle de sens (étape 4) : tâche de fond reprise après coupure, HTTP avec Range.
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Lecture du JSON des sections, sans plugin de compilation (parseToJsonElement).
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    testImplementation("junit:junit:4.13.2")
    // SQLite (avec FTS4) sur la JVM, pour rejouer la recherche sur la vraie kifesh.db.
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.3")
}

/**
 * Copie `seeder/out/kifesh.db` dans les assets, avec son empreinte SHA-256 (l'app recopie la base quand elle change).
 * La base n'est pas versionnée : lancer d'abord le seeder (`kifesh-seeder`, voir seeder/).
 */
abstract class CopierBaseKifesh : DefaultTask() {
    @get:InputFile
    abstract val base: RegularFileProperty

    @get:OutputDirectory
    abstract val sortie: DirectoryProperty

    @TaskAction
    fun copier() {
        val source = base.get().asFile
        val dossier = sortie.get().asFile
        dossier.deleteRecursively()
        dossier.mkdirs()
        source.copyTo(File(dossier, "kifesh.db"))
        val empreinte = MessageDigest.getInstance("SHA-256").digest(source.readBytes())
            .joinToString("") { "%02x".format(it) }
        File(dossier, "kifesh.db.sha256").writeText(empreinte + "\n")
    }
}

val copierBaseKifesh = tasks.register<CopierBaseKifesh>("copierBaseKifesh") {
    base.set(rootProject.layout.projectDirectory.file("seeder/out/kifesh.db"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copierBaseKifesh, CopierBaseKifesh::sortie)
    }
}
