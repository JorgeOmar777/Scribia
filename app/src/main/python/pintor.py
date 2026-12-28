"""Pinta una hoja de la Escena: fondo (digital o foto) + escritura con su material.

Todo sale de semillas guardadas en la escena, así que pintar dos veces la misma hoja da exactamente
la misma imagen, y pintar solo una zona da lo mismo que recortar la hoja completa. De eso depende que
corregir una palabra no cambie el resto de la página.
"""
from __future__ import annotations

import numpy as np
from PIL import Image

import escena as E
import fondos as F
import tinta as I

MARGEN = 30        # px alrededor de una zona: hasta ahí llega el polvo de grafito


def grupos(pagina: E.Pagina, tinta_hoja: str, proy: F.Proyeccion, zona=None, ocultas=None):
    """Junta los trazos de la página por tinta. zona = (x0, y0, x1, y1) en la imagen final."""
    if proy.identidad:
        base = float(proy.escala)
    else:                                   # en una foto, la escala típica del centro de la hoja
        W, H = proy.tamano
        centro = proy.a_hoja([[W * fx, H * fy] for fx in (.35, .65) for fy in (.35, .65)])
        base = float(np.median(proy.escala_en(centro)))
    por_tinta: dict = {}
    for r in pagina.renglones:
        for p in r.palabras:
            for l in p.letras:
                if not l.trazos or (ocultas and id(l) in ocultas):
                    continue
                if zona is not None:
                    c = E.caja_letra(l, 3.0)
                    if c is None:
                        continue
                    q = proy.a_imagen([(c[0], c[1]), (c[2], c[1]), (c[2], c[3]), (c[0], c[3])])
                    if q[:, 0].max() < zona[0] or q[:, 0].min() > zona[2] or q[:, 1].max() < zona[1] or q[:, 1].min() > zona[3]:
                        continue
                g = por_tinta.setdefault(I.normalizar_id(l.tinta or tinta_hoja), ([], [], []))
                for k, t in enumerate(l.trazos):
                    if len(t):
                        g[0].append(proy.trazo(t, base))
                        g[1].append(l.sem + 101 * k)
                        g[2].append(k % 2)
    # primero las tintas y al final el grafito, siempre en el mismo orden
    return [(i, *por_tinta[i]) for i in sorted(por_tinta, key=lambda v: (v.startswith("grafito"), v))], base


def pintar(escena: E.Escena, p: int, escala: float = 1.0, zona=None, ocultas=None) -> np.ndarray:
    """uint8 (alto, ancho, 3) de la página `p`, o solo de `zona` (x0, y0, x1, y1 en píxeles de la imagen)."""
    pag = escena.paginas[p]
    proy = F.proyeccion(escena.fondo, escala)
    fondo, luz = F.imagen_base(escena.fondo, pag.semilla, escala)
    H, W = fondo.shape[:2]
    if zona is None:
        x0, y0, x1, y1 = 0, 0, W, H
    else:
        x0, y0 = max(0, int(zona[0])), max(0, int(zona[1]))
        x1, y1 = min(W, int(np.ceil(zona[2]))), min(H, int(np.ceil(zona[3])))
        if x1 <= x0 or y1 <= y0:
            return np.zeros((0, 0, 3), np.uint8)
    m = 0 if zona is None else int(MARGEN * max(1.0, escala))
    a0, b0, a1, b1 = max(0, x0 - m), max(0, y0 - m), min(W, x1 + m), min(H, y1 + m)
    lista, base = grupos(pag, escena.tinta, proy, None if zona is None else (a0, b0, a1, b1), ocultas)
    trozo = fondo[b0:b1, a0:a1].astype(np.float32)
    if lista:
        I.aplicar(trozo, lista, (a0, b0), pag.semilla, base, None if luz is None else luz[b0:b1, a0:a1])
    out = np.clip(trozo + 0.5, 0, 255).astype(np.uint8)
    return out[y0 - b0:y1 - b0, x0 - a0:x1 - a0]


def imagen(escena: E.Escena, p: int, escala: float = 1.0) -> Image.Image:
    return Image.fromarray(pintar(escena, p, escala))


def rgba(a: np.ndarray) -> bytes:
    """Bytes RGBA listos para Bitmap.copyPixelsFromBuffer en Android."""
    h, w = a.shape[:2]
    out = np.empty((h, w, 4), np.uint8)
    out[..., :3] = a
    out[..., 3] = 255
    return out.tobytes()
