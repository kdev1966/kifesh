"""Accès réseau poli : une requête par seconde, User-Agent explicite, copie locale de chaque réponse.

La copie locale (`out/cache/`) sert à relancer le seeder sans rappeler les sites, et garde le guide de l'Intérieur
même si son site devient injoignable (certificat qui expire le 18/12/2026).
"""

from __future__ import annotations

import hashlib
import ssl
import time
import urllib.parse
import urllib.request
from importlib import resources
from pathlib import Path

import certifi

from kifesh_seeder import __version__

USER_AGENT = f"kifesh-seeder/{__version__} (+https://github.com/kdev1966/kifesh)"
INTERVALLE_S = 1.0


def contexte_tls() -> ssl.SSLContext:
    """Racines de certifi + l'intermédiaire Sectigo DV R36 que *.interieur.gov.tn n'envoie pas.

    La vérification reste complète : l'intermédiaire ajouté ne sert qu'à construire la chaîne jusqu'à une racine.
    """
    contexte = ssl.create_default_context(cafile=certifi.where())
    intermediaire = resources.files("kifesh_seeder") / "certs" / "sectigo-dv-r36.pem"
    contexte.load_verify_locations(cadata=intermediaire.read_text(encoding="ascii"))
    return contexte


class ErreurSource(RuntimeError):
    """Une source répond mal : le seeder s'arrête (PRD § 4, point 8)."""


class Client:
    def __init__(self, cache: Path, rafraichir: bool = False, intervalle: float = INTERVALLE_S):
        self.cache = cache
        self.rafraichir = rafraichir
        self.intervalle = intervalle
        self._contexte = contexte_tls()
        self._dernier_appel = 0.0
        self.appels_reseau = 0

    def _chemin(self, url: str) -> Path:
        return self.cache / hashlib.sha256(url.encode("utf-8")).hexdigest()[:32]

    def lire(self, url: str, params: dict[str, str] | None = None) -> bytes:
        if params:
            url = f"{url}?{urllib.parse.urlencode(params)}"
        chemin = self._chemin(url)
        if chemin.exists() and not self.rafraichir:
            return chemin.read_bytes()

        attente = self.intervalle - (time.monotonic() - self._dernier_appel)
        if attente > 0:
            time.sleep(attente)
        requete = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
        try:
            with urllib.request.urlopen(requete, context=self._contexte, timeout=120) as reponse:
                corps = reponse.read()
        except OSError as erreur:  # URLError, HTTPError, ssl.SSLError, délais
            raise ErreurSource(f"{url} : {erreur}") from erreur
        finally:
            self._dernier_appel = time.monotonic()
        self.appels_reseau += 1

        chemin.parent.mkdir(parents=True, exist_ok=True)
        chemin.write_bytes(corps)
        return corps
