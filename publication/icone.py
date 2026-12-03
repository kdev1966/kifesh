"""Dessine l'icône PNG (512 px) de Kifesh pour le catalogue du kdev Store, d'après l'icône vectorielle de l'app
(`app/src/main/res/drawable/ic_lanceur_*.xml`, grille de 108).

    python3 publication/icone.py publication/     (il faut Pillow)

Dessin à 2048 px puis réduction, pour des bords lisses. Le carré montré va de 12 à 96 sur la grille : la fiche et la
loupe remplissent mieux l'icône du catalogue que dans la zone sûre d'une icône adaptative.
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw

FOND, BLANC, PLI, LIGNES, VERRE, ACCENT = "#1E4D8F", "#FFFFFF", "#C9D8EE", "#A9C0E0", "#E3ECF8", "#EE8A63"
GRAND, FINAL = 2048, 512
DEBUT, FIN = 12, 96
k = GRAND / (FIN - DEBUT)


def p(x, y):
    return ((x - DEBUT) * k, (y - DEBUT) * k)


def dessiner() -> Image.Image:
    img = Image.new("RGB", (GRAND, GRAND), FOND)
    d = ImageDraw.Draw(img)
    # Fiche aux coins arrondis (rayon 3), coin haut droit replié.
    d.rounded_rectangle([p(34, 30), p(66, 76)], radius=3 * k, fill=BLANC)
    d.polygon([p(57, 29), p(67, 29), p(67, 39)], fill=FOND)  # coupe le coin, débord compris
    d.polygon([p(58, 30), p(66, 38), p(58, 38)], fill=PLI)
    for x0, y0, largeur in ((39, 43, 16), (39, 50, 20), (39, 57, 12)):
        d.rectangle([p(x0, y0), p(x0 + largeur, y0 + 3)], fill=LIGNES)
    # Loupe : verre cerclé (trait 4) et manche (trait 5, bouts ronds).
    d.ellipse([p(56 - 2, 56 - 2), p(76 + 2, 76 + 2)], fill=ACCENT)
    d.ellipse([p(56 + 2, 56 + 2), p(76 - 2, 76 - 2)], fill=VERRE)
    d.line([p(73.5, 73.5), p(81, 81)], fill=ACCENT, width=int(5 * k))
    for x, y in ((73.5, 73.5), (81, 81)):
        cx, cy = p(x, y)
        r = 2.5 * k
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=ACCENT)
    return img.resize((FINAL, FINAL), Image.LANCZOS)


if __name__ == "__main__":
    dossier = Path(sys.argv[1] if len(sys.argv) > 1 else ".")
    dessiner().save(dossier / "kifesh.png", optimize=True)
    print(dossier / "kifesh.png")
