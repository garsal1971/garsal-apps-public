#!/usr/bin/env python3
"""
Prepara le carte-opera di Solstizio: ritaglia ogni opera nel formato della carta
(2:3), le mette la cornice d'oro e la salva in
android-app/solstizio/app/src/main/res/drawable-nodpi/opera_<id>.jpg.

L'app ci scrive sopra soltanto il giorno e le temperature, nella fascia in basso.

Uso: python3 scripts/carte_solstizio.py <cartella con le opere scaricate>

⚠️ Le opere sono di pubblico dominio (Alfons Mucha, morto nel 1939), scaricate
da Wikimedia Commons e dall'Art Institute of Chicago (CC0). Un'immagine già
pubblicata NON si toglie e non si rinomina: le carte scoperte la citano per id.
"""
import os
import sys

from PIL import Image, ImageDraw, ImageFilter

W, H = 720, 1080          # la carta, in pixel
M = 26                    # spessore della cornice
ORO1, ORO2, ORO3 = (140, 106, 18), (212, 166, 42), (255, 224, 138)
SCURO = (26, 18, 6)

# id -> (file sorgente, ritaglio): fy = dove cade il ritaglio in verticale (0 in alto,
# 1 in basso), fx in orizzontale; zoom > 1 stringe sul centro del ritaglio.
OPERE = {
    # Wikimedia Commons: «Le ore del giorno» (1899) e «I fiori» (1898)
    "mucha_meriggio": ("giorno_meriggio.jpg", dict(fy=0.30)),
    "mucha_sera": ("giorno_sera.jpg", dict(fy=0.30)),
    "mucha_notte": ("giorno_notte.jpg", dict(fy=0.36)),
    "mucha_iris": ("fiori_iris.jpg", dict(fy=0.25)),
    # Art Institute of Chicago (CC0): «Le stagioni» (1896), quattro pannelli
    # affiancati — inverno, primavera, estate, autunno — e «Zodiaco» (1896)
    "mucha_inverno": ("winter97.jpg", dict(fy=0.2)),  # Wikimedia, alta risoluzione
    "mucha_primavera": ("stagioni.jpg", dict(pannello=(0.263, 0.493), fy=0.15)),
    "mucha_estate": ("stagioni.jpg", dict(pannello=(0.515, 0.743), fy=0.15)),
    "mucha_autunno": ("autumn97.jpg", dict(fy=0.15)),  # Wikimedia, risoluzione migliore
    "mucha_zodiaco": ("zodiaco.jpg", dict(fy=0.2)),
    # Wikimedia Commons: autunno e inverno
    "mucha_autunno1897": ("automne96.jpg", dict(fy=0.2)),
    "mucha_inverno1897": ("hiver96.jpg", dict(fy=0.25)),
    "mucha_luna": ("luna.jpg", dict(fy=0.2)),
    "mucha_stella_polare": ("stella_polare.jpg", dict(fy=0.25)),
    "mucha_stella_mattino": ("stella_mattino.jpg", dict(fy=0.25)),
    "mucha_erica": ("erica.jpg", dict(fy=0.15)),
    "mucha_rubino": ("rubino.jpg", dict(fy=0.2)),
    "mucha_topazio": ("topazio.jpg", dict(fy=0.2)),
    "mucha_ametista": ("ametista.jpg", dict(fy=0.2)),
    # Library of Congress (pubblico dominio): manifesti
    "mucha_job": ("job.jpg", dict(fy=0.35)),
    "mucha_cerny": ("cerny.jpg", dict(fy=0.0, fx=0.65, zoom=1.45)),
    "mucha_camelie": ("camelie.jpg", dict(bordo=(0.195, 0.117, 0.237, 0.033), fy=0.5)),
    # Cleveland Museum of Art (CC0): «Documents décoratifs» (1902)
    "mucha_papaveri": ("papaveri.jpg", dict(fy=0.7)),
    "mucha_piselli": ("piselli.jpg", dict(fy=0.7)),
    "mucha_tavola38": ("tavola38.jpg", dict(fy=0.7)),
}


def ritaglia(img, rapporto, fx=0.5, fy=0.3, zoom=1.0, pannello=None, bordo=None):
    if bordo is not None:  # (sinistra, alto, destra, basso) da togliere, in frazioni
        l, t, r, b = bordo
        img = img.crop((round(img.width * l), round(img.height * t), round(img.width * (1 - r)), round(img.height * (1 - b))))
    if pannello is not None:  # (sinistra, destra) in frazioni della larghezza
        a, b = pannello
        img = img.crop((round(img.width * a), round(img.height * 0.03), round(img.width * b), round(img.height * 0.96)))
    w, h = img.size
    if w / h > rapporto:
        cw, ch = h * rapporto, h
    else:
        cw, ch = w, w / rapporto
    cw, ch = cw / zoom, ch / zoom
    x = (w - cw) * fx
    y = (h - ch) * fy
    return img.crop((round(x), round(y), round(x + cw), round(y + ch)))


def fiore(d, cx, cy, r, s):
    """Un piccolo fregio d'angolo: un bottone con quattro petali."""
    for dx, dy in ((0, -1), (1, 0), (0, 1), (-1, 0)):
        px, py = cx + dx * r * 0.9, cy + dy * r * 0.9
        d.ellipse((px - r * 0.55, py - r * 0.55, px + r * 0.55, py + r * 0.55), fill=ORO2, outline=ORO1, width=s)
    d.ellipse((cx - r * 0.5, cy - r * 0.5, cx + r * 0.5, cy + r * 0.5), fill=ORO3, outline=ORO1, width=s)


def carta(sorgente, **taglio):
    s = 2  # si disegna al doppio e si riduce: bordi morbidi
    cw, ch = (W - 2 * M) * s, (H - 2 * M) * s
    quadro = ritaglia(Image.open(sorgente).convert("RGB"), cw / ch, **taglio).resize((cw, ch), Image.LANCZOS)
    tela = Image.new("RGB", (W * s, H * s), SCURO)
    tela.paste(quadro, (M * s, M * s))
    d = ImageDraw.Draw(tela)
    # cornice: oro scuro, filo chiaro, filo interno sul quadro
    d.rectangle((0, 0, W * s - 1, H * s - 1), outline=ORO1, width=6 * s)
    d.rectangle((7 * s, 7 * s, W * s - 7 * s, H * s - 7 * s), outline=ORO3, width=2 * s)
    d.rectangle((11 * s, 11 * s, W * s - 11 * s, H * s - 11 * s), outline=ORO2, width=1 * s)
    d.rectangle((M * s - 2 * s, M * s - 2 * s, W * s - M * s + 2 * s, H * s - M * s + 2 * s), outline=ORO2, width=3 * s)
    for cx, cy in ((M, M), (W - M, M), (M, H - M), (W - M, H - M)):
        fiore(d, cx * s, cy * s, 11 * s, s)
    return tela.resize((W, H), Image.LANCZOS)


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    src = sys.argv[1]
    dest = os.path.join(os.path.dirname(__file__), "..", "android-app", "solstizio", "app", "src", "main", "res", "drawable-nodpi")
    os.makedirs(dest, exist_ok=True)
    for id_, (file, taglio) in OPERE.items():
        p = os.path.join(src, file)
        if not os.path.exists(p):
            print("MANCA", id_, file)
            continue
        out = os.path.join(dest, f"opera_{id_}.jpg")
        carta(p, **taglio).save(out, "JPEG", quality=84, optimize=True, progressive=True)
        print("ok", id_, os.path.getsize(out) // 1024, "KB")


if __name__ == "__main__":
    main()
