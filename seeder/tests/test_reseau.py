import ssl

from kifesh_seeder.reseau import Client, contexte_tls


def test_contexte_tls_verifie_toujours():
    contexte = contexte_tls()
    assert contexte.verify_mode == ssl.CERT_REQUIRED and contexte.check_hostname
    sujets = [dict(x[0] for x in c["subject"]).get("commonName") for c in contexte.get_ca_certs()]
    assert "Sectigo Public Server Authentication CA DV R36" in sujets


def test_le_cache_evite_le_reseau(tmp_path):
    client = Client(tmp_path)
    url = "https://exemple.invalid/page"
    client._chemin(f"{url}?a=1").parent.mkdir(parents=True, exist_ok=True)
    client._chemin(f"{url}?a=1").write_bytes(b"copie")
    assert client.lire(url, {"a": "1"}) == b"copie"
    assert client.appels_reseau == 0
