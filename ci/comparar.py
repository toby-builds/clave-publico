#!/usr/bin/env python3
"""Arma una imagen con dos capturas lado a lado, para ver el antes y el despues
de un golpe.

Uso:
  python3 ci/comparar.py antes.png despues.png salida.png "01-lista"

No toca las capturas originales: solo las pega.
"""
import sys
from PIL import Image, ImageDraw, ImageFont

def cargar(ruta, alto=1400):
    im = Image.open(ruta).convert("RGB")
    if im.height > alto:
        ancho = int(im.width * alto / im.height)
        im = im.resize((ancho, alto), Image.LANCZOS)
    return im

def fuente(tam=28):
    for ruta in (
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
        "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
    ):
        try:
            return ImageFont.truetype(ruta, tam)
        except Exception:
            continue
    return ImageFont.load_default()

def main():
    if len(sys.argv) != 5:
        print(__doc__)
        return 2
    izq, der, salida, titulo = sys.argv[1:5]
    a, b = cargar(izq), cargar(der)
    margen, franja = 24, 64
    ancho = a.width + b.width + margen * 3
    alto = max(a.height, b.height) + franja + margen * 2
    lienzo = Image.new("RGB", (ancho, alto), (24, 24, 32))
    lienzo.paste(a, (margen, franja + margen))
    lienzo.paste(b, (margen * 2 + a.width, franja + margen))
    d = ImageDraw.Draw(lienzo)
    f = fuente()
    d.text((margen, 18), "ANTES", font=f, fill=(255, 255, 255))
    d.text((margen * 2 + a.width, 18), "DESPUES", font=f, fill=(167, 121, 255))
    d.text((ancho - 420, 18), titulo[:38], font=f, fill=(160, 160, 170))
    lienzo.save(salida)
    print(salida, lienzo.size)
    return 0

if __name__ == "__main__":
    sys.exit(main())
