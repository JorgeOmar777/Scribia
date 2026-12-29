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
FRANJA = 460       # px de alto de cada pasada al pintar una hoja completa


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
    m = int(MARGEN * max(1.0, escala))
    if zona is None:
        return _por_franjas(fondo, luz, *grupos(pag, escena.tinta, proy, None, ocultas), pag.semilla, m)
    x0, y0 = max(0, int(zona[0])), max(0, int(zona[1]))
    x1, y1 = min(W, int(np.ceil(zona[2]))), min(H, int(np.ceil(zona[3])))
    if x1 <= x0 or y1 <= y0:
        return np.zeros((0, 0, 3), np.uint8)
    a0, b0, a1, b1 = max(0, x0 - m), max(0, y0 - m), min(W, x1 + m), min(H, y1 + m)
    lista, base = grupos(pag, escena.tinta, proy, (a0, b0, a1, b1), ocultas)
    return _trozo(fondo, luz, lista, base, pag.semilla, (a0, b0, a1, b1))[y0 - b0:y1 - b0, x0 - a0:x1 - a0]


def _trozo(fondo, luz, lista, base, semilla, caja) -> np.ndarray:
    a0, b0, a1, b1 = caja
    if not lista:
        return fondo[b0:b1, a0:a1].copy()
    trozo = fondo[b0:b1, a0:a1].astype(np.float32)
    I.aplicar(trozo, lista, (a0, b0), semilla, base, None if luz is None else luz[b0:b1, a0:a1])
    return np.clip(trozo + 0.5, 0, 255).astype(np.uint8)


def _por_franjas(fondo, luz, lista, base, semilla, m) -> np.ndarray:
    """La hoja completa en pasadas horizontales: sale idéntica y ocupa la quinta parte de la memoria."""
    H, W = fondo.shape[:2]
    out = np.empty((H, W, 3), np.uint8)
    # hasta dónde llega cada trazo hacia arriba y hacia abajo, contando su grosor
    altos = [np.array([(t[:, 1].min() - r, t[:, 1].max() + r) for t in g[1] for r in (t[:, 3].max() * I.radio_px(g[0], base) + 2,)],
                      np.float32).reshape(-1, 2) for g in lista]
    for y0 in range(0, H, FRANJA):
        y1 = min(H, y0 + FRANJA)
        b0, b1 = max(0, y0 - m), min(H, y1 + m)
        parte = []
        for (ident, *cols), a in zip(lista, altos):
            k = np.flatnonzero((a[:, 1] > b0) & (a[:, 0] < b1))
            if len(k):
                parte.append((ident, *([c[i] for i in k] for c in cols)))
        out[y0:y1] = _trozo(fondo, luz, parte, base, semilla, (0, b0, W, b1))[y0 - b0:y1 - b0]
    return out


def de_cerca(escena: E.Escena, p: int, zona, ancho: int) -> np.ndarray:
    """Un pedazo de la hoja (x0, y0, x1, y1 en fracciones de su tamaño) pintado a `ancho` puntos: la escritura se vuelve a trazar
    a esa medida, así que de cerca sigue nítida. El papel sale del que ya está hecho; no se vuelve a fabricar la hoja completa."""
    pag = escena.paginas[p]
    fondo, luz = F.imagen_base(escena.fondo, pag.semilla, 1.0)
    H, W = fondo.shape[:2]
    x0, y0, x1, y1 = (float(np.clip(v, 0, 1)) for v in zona)
    k = float(np.clip(ancho / max((x1 - x0) * W, 1.0), 0.25, 5.0))
    m = int(np.ceil(MARGEN * max(1.0, k)))
    a0, b0 = int(np.floor(x0 * W)), int(np.floor(y0 * H))                     # en puntos de la hoja
    a1, b1 = max(a0 + 1, int(np.ceil(x1 * W))), max(b0 + 1, int(np.ceil(y1 * H)))
    X0, Y0, w, h = int(round(a0 * k)), int(round(b0 * k)), max(1, int(round((a1 - a0) * k))), max(1, int(round((b1 - b0) * k)))
    # con un borde de más, para que las orillas del pedazo no se noten
    r = 3
    c0, d0, c1, d1 = max(0, a0 - r), max(0, b0 - r), min(W, a1 + r), min(H, b1 + r)
    caja = (a0 - c0, b0 - d0, a1 - c0, b1 - d0)
    papel = np.asarray(Image.fromarray(fondo[d0:d1, c0:c1]).resize((w, h), Image.Resampling.BICUBIC, box=caja), np.float32).copy()
    sombra = None if luz is None else np.asarray(Image.fromarray(luz[d0:d1, c0:c1]).resize((w, h), Image.Resampling.BILINEAR, box=caja), np.float32)
    proy = F.proyeccion(escena.fondo, k)
    lista, base = grupos(pag, escena.tinta, proy, (X0 - m, Y0 - m, X0 + w + m, Y0 + h + m))
    if lista:
        I.aplicar(papel, lista, (X0, Y0), pag.semilla, base, sombra)
    return np.clip(papel + 0.5, 0, 255).astype(np.uint8)


def imagen(escena: E.Escena, p: int, escala: float = 1.0) -> Image.Image:
    return Image.fromarray(pintar(escena, p, escala))


def sin_papel(escena: E.Escena, p: int, escala: float = 1.0) -> np.ndarray:
    """uint8 (alto, ancho, 4): solo lo escrito, sobre transparente y con el color ya multiplicado por su opacidad."""
    pag = escena.paginas[p]
    proy = F.proyeccion(escena.fondo, escala)
    W, H = proy.tamano
    lista, base = grupos(pag, escena.tinta, proy, None, None)
    out = np.zeros((H, W, 4), np.uint8)
    m = int(MARGEN * max(1.0, escala))
    for y0 in range(0, H, FRANJA):
        y1 = min(H, y0 + FRANJA)
        b0, b1 = max(0, y0 - m), min(H, y1 + m)
        color, alfa = np.zeros((b1 - b0, W, 3), np.float32), np.zeros((b1 - b0, W), np.float32)
        for ident, trs, sems, *resto in lista:
            cerca = [i for i, t in enumerate(trs) if t[:, 1].max() > b0 - m and t[:, 1].min() < b1 + m]
            if not cerca:
                continue
            cob, c = I.material([trs[i] for i in cerca], [sems[i] for i in cerca], [resto[0][i] for i in cerca] if resto else None, ident, (b1 - b0, W), (0, b0), pag.semilla, base)
            color = c * cob[..., None] + color * (1 - cob[..., None])
            alfa = cob + alfa * (1 - cob)
        out[y0:y1, :, :3] = np.clip(color + 0.5, 0, 255)[y0 - b0:y1 - b0]
        out[y0:y1, :, 3] = np.clip(alfa * 255 + 0.5, 0, 255)[y0 - b0:y1 - b0]
    return out


def rgba(a: np.ndarray) -> bytes:
    """Bytes RGBA listos para Bitmap.copyPixelsFromBuffer en Android."""
    h, w = a.shape[:2]
    out = np.empty((h, w, 4), np.uint8)
    out[..., :3] = a
    out[..., 3] = 255
    return out.tobytes()
