"""Fabrica la foto de una libreta sobre una mesa, para probar los fondos fotográficos sin una cámara.

La hoja se dibuja con el propio motor, se inclina en perspectiva y se ilumina de lado. Devuelve también
las esquinas verdaderas del área y los renglones que tiene, para comparar con lo que mide la app.
"""
from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "app/src/main/python"))
import fondos as F      # noqa: E402

ANCHO, ALTO = 1500, 2000
ESQUINAS = [(190, 230), (1290, 170), (1400, 1800), (120, 1850)]      # hoja completa en la foto


def fabricar(ruta, diseno="rayas", semilla=4):
    hoja = Image.fromarray(F.hoja_digital(diseno, semilla))
    W, H = hoja.size
    r = np.random.default_rng(semilla)
    m = F.homografia(ESQUINAS, [(0, 0), (W, 0), (W, H), (0, H)]).ravel()
    puesta = hoja.transform((ANCHO, ALTO), Image.Transform.PERSPECTIVE, tuple(m[:8]), resample=Image.Resampling.BICUBIC, fillcolor=(0, 0, 0))
    dentro = Image.new("L", (W, H), 255).transform((ANCHO, ALTO), Image.Transform.PERSPECTIVE, tuple(m[:8]), resample=Image.Resampling.BICUBIC)
    y, x = np.mgrid[0:ALTO, 0:ANCHO].astype(np.float32)
    veta = np.sin(y / 9 + 3 * np.sin(x / 210)) * 5 + np.sin(y / 2.3) * 2
    mesa = np.stack([112 + veta, 78 + 0.8 * veta, 52 + 0.6 * veta], -1)
    a = np.asarray(dentro.filter(ImageFilter.GaussianBlur(1)), np.float32)[..., None] / 255
    sombra = np.asarray(dentro.filter(ImageFilter.GaussianBlur(22)), np.float32)[..., None] / 255
    img = mesa * (1 - 0.45 * np.roll(sombra, 14, axis=0)) * (1 - a) + np.asarray(puesta, np.float32) * a
    luz = 0.62 + 0.42 * (1 - x / ANCHO) * (1 - 0.35 * y / ALTO)       # lámpara a la izquierda
    img = img * luz[..., None] * np.array([1.02, 1.0, 0.95], np.float32) + r.normal(0, 2.2, (ALTO, ANCHO, 1))
    im = Image.fromarray(np.clip(img, 0, 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(0.7))
    im.save(ruta, "JPEG", quality=92)
    # área de escritura: de la línea del margen al borde derecho, entre dos alturas de la hoja
    al = F.homografia([(0, 0), (W, 0), (W, H), (0, H)], ESQUINAS)
    zona = [(150, 140), (W - 60, 140), (W - 60, H - 120), (150, H - 120)]
    q = np.column_stack([np.array(zona, float), np.ones(4)]) @ al.T
    area = (q[:, :2] / q[:, 2:3]) / [ANCHO, ALTO]
    sep = F.completar(diseno)["separacion"]
    return [[round(float(v), 5) for v in p] for p in area], (H - 260) / sep


if __name__ == "__main__":
    print(fabricar(sys.argv[1] if len(sys.argv) > 1 else "foto.jpg"))
