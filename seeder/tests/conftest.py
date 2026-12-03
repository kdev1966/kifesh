from __future__ import annotations

import json

import pytest


class FauxClient:
    """Remplace reseau.Client : répond depuis un dictionnaire, compte les appels."""

    def __init__(self, reponses: dict[str, object]):
        self.reponses = reponses
        self.appels: list[tuple[str, dict | None]] = []
        self.appels_reseau = 0

    def lire(self, url: str, params: dict[str, str] | None = None) -> bytes:
        self.appels.append((url, params))
        cle = params.get("param2", url) if params else url
        reponse = self.reponses[cle]
        return reponse if isinstance(reponse, bytes) else json.dumps(reponse, ensure_ascii=False).encode()


@pytest.fixture
def faux_client():
    return FauxClient
