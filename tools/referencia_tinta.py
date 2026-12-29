"""Referencia en numpy del núcleo de tinta (cpp/tinta.c).

No se usa en la app: es la descripción legible del material, y las pruebas comparan contra ella lo que
pinta el código nativo.
"""
from __future__ import annotations

import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "app/src/main/python"))
from tinta import _vetas, datos, normalizar_id, radio_px, zona_papel          # noqa: E402
from trazos import longitudes, remuestrear                                   # noqa: E402


def _desenfocar(m: np.ndarray, sigma: float) -> np.ndarray:
    im = Image.fromarray(np.clip(m * 200, 0, 255).astype(np.uint8))
    return np.asarray(im.filter(ImageFilter.GaussianBlur(float(sigma))), np.float32) / 200.0


def _correr(a: np.ndarray, dx: int, dy: int) -> np.ndarray:
    """Desplaza una imagen sin que un borde aparezca en el contrario."""
    b = np.pad(a, ((max(dy, 0), max(-dy, 0)), (max(dx, 0), max(-dx, 0))), mode="edge")
    return b[max(-dy, 0):max(-dy, 0) + a.shape[0], max(-dx, 0):max(-dx, 0) + a.shape[1]]


def _optica(d: np.ndarray) -> np.ndarray:
    """Un lente nunca separa del todo dos píxeles vecinos: mezcla leve de cada punto con los de al lado."""
    a, b = 0.82, 0.09
    v = a * d
    v[1:] += b * d[:-1]
    v[:-1] += b * d[1:]
    h = a * v
    h[:, 1:] += b * v[:, :-1]
    h[:, :-1] += b * v[:, 1:]
    return h


# ------------------------------------------------------------------ materiales
def deposito_grafito(P: np.ndarray, perfil: dict, origen, semilla: int, escala: float = 1.0):
    """(cobertura 0..1, color por píxel en 0..255) del grafito que deja el mapa de presión P."""
    forma = P.shape
    diente = zona_papel("diente", forma, origen, semilla)
    fino = zona_papel("fino", forma, origen, semilla + 1)
    medio = zona_papel("medio", forma, origen, semilla + 2)
    amplio = zona_papel("amplio", forma, origen, semilla + 3)

    p = P * (1.0 + 0.055 * amplio + 0.050 * medio)
    # cuánto del relieve alcanza a tocar la mina: poca presión = solo crestas
    alcance = perfil["cierre"] * np.power(np.clip(p, 0, 1.4), 0.92)
    toca = np.clip((diente - (1.0 - alcance)) / perfil["suave"], 0.0, 1.0)
    d = toca * (0.34 + 0.76 * np.clip(p, 0, 1.25)) * np.clip(1.0 + perfil["grumo"] * fino, 0.35, 1.7)
    d *= P > 0.004
    d = _optica(d)

    if perfil["polvo"] > 0:
        # grafito corrido por la mano: un velo casi invisible, algo más hacia la derecha y abajo
        halo = _desenfocar(P, 2.6 * escala)
        halo2 = _desenfocar(P, 7.0 * escala)
        halo2 = _correr(halo2, int(round(2 * escala)), int(round(escala)))
        velo = perfil["polvo"] * (0.85 * halo + 1.1 * halo2) * (0.45 + 0.85 * diente) * np.clip(1 + 0.45 * medio, 0.2, 2)
        d = np.maximum(d, velo) + 0.35 * np.minimum(d, velo)

    cobertura = 1.0 - np.exp(-perfil["carga"] * d)
    # el depósito pulido refleja un poco; la luz entra por arriba a la izquierda
    pulido = np.clip((d - 0.66) / 0.42, 0.0, 1.0)
    relieve = diente - zona_papel("diente", forma, (origen[0] - 1, origen[1] - 1), semilla)
    claro = perfil["brillo"] * pulido * (8.0 + 9.0 * np.clip(medio * 0.6 + 0.4 * amplio, -0.8, 1.6) + 6.0 * np.clip(fino, 0, 2.5))
    luz = claro + 11.0 * relieve * cobertura + 5.5 * fino - 4.0 * medio
    tono = np.asarray(perfil["tono"], np.float32)
    color = tono[None, None, :] + luz[..., None] * np.array([1.0, 1.0, 1.03], np.float32)
    return cobertura, color


def deposito_tinta(P: np.ndarray, perfil: dict, origen, semilla: int, escala: float = 1.0):
    """(cobertura, color) de una tinta de bolígrafo: canto firme, carga que varía poco."""
    forma = P.shape
    diente = zona_papel("diente", forma, origen, semilla)
    medio = zona_papel("medio", forma, origen, semilla + 2)
    amplio = zona_papel("amplio", forma, origen, semilla + 3)
    nucleo = np.clip((P - 0.10 - 0.05 * (diente - 0.5)) / 0.22, 0.0, 1.0)
    nucleo = nucleo * nucleo * (3 - 2 * nucleo)
    carga = 1.0 - perfil["carga"] * np.clip(0.75 - P, 0, 0.6) - 0.030 * medio - 0.025 * amplio
    cobertura = np.clip(nucleo * perfil["cubre"] * carga, 0.0, 1.0)
    acumulada = np.clip((P - 0.86) / 0.3, 0, 1)          # donde la punta se apoya, un poco más oscura
    color = np.asarray(perfil["color"], np.float32)[None, None, :] * (1.0 - 0.16 * acumulada[..., None])
    return cobertura, color + 2.0 * medio[..., None]


def rasterizar(trazos, forma, origen, radio, borde=2.4, veta=0.0, bisel=0.0, semillas=None, lados=None,
               paso=2.2, bloque=24000) -> np.ndarray:
    """Mapa de presión (float32) de una región de la hoja.

    trazos:   lista de (n, 4) ya con presión, en píxeles de la hoja.
    forma:    (alto, ancho) de la región.   origen: (x0, y0) de su esquina en la hoja.
    radio:    medio grosor de la punta en píxeles.
    borde:    qué tan plana es la punta (alto = borde marcado; bajo = borde que se desvanece).
    veta:     fuerza de las rayitas a lo largo del trazo.   bisel: punta inclinada, un lado marca más.
    lados:    0/1 por trazo; donde se cruzan dos de lados distintos se acumula material.
    """
    H, W = forma
    x0, y0 = origen
    capas = [np.zeros(H * W, np.float32), np.zeros(H * W, np.float32)]
    partes = ([], [])
    for k, t in enumerate(trazos):
        if len(t) == 0:
            continue
        q = remuestrear(t, paso)
        s = longitudes(q)
        sem = int(semillas[k]) if semillas is not None else k * 7919 + 13
        a, b = q[:-1], q[1:]
        filas = np.empty((len(a), 10), np.float32)
        filas[:, 0:2] = a[:, :2]
        filas[:, 2:4] = b[:, :2]
        filas[:, 4] = a[:, 2]
        filas[:, 5] = b[:, 2]
        filas[:, 6] = a[:, 3] * radio
        filas[:, 7] = b[:, 3] * radio
        filas[:, 8] = s[:-1] + (sem % 997)
        filas[:, 9] = (sem * 31) % 251
        partes[(k if lados is None else int(lados[k])) % 2].append(filas)
    tex = _vetas()
    for lado in (0, 1):
        if not partes[lado]:
            continue
        S = np.concatenate(partes[lado])
        S[:, [0, 2]] -= x0
        S[:, [1, 3]] -= y0
        L = np.hypot(S[:, 2] - S[:, 0], S[:, 3] - S[:, 1])
        medio = np.ceil(np.maximum(S[:, 6], S[:, 7]) + L / 2 + 0.75).astype(int)
        # fuera de la región: se descarta
        mx, my = (S[:, 0] + S[:, 2]) / 2, (S[:, 1] + S[:, 3]) / 2
        dentro = (mx > -medio - 1) & (mx < W + medio + 1) & (my > -medio - 1) & (my < H + medio + 1)
        S, L, medio, mx, my = S[dentro], L[dentro], medio[dentro], mx[dentro], my[dentro]
        plano = capas[lado]
        for h in np.unique(medio):
            sel = np.flatnonzero(medio == h)
            eje = np.arange(-h, h + 1)
            ox, oy = np.meshgrid(eje, eje)
            ox, oy = ox.ravel(), oy.ravel()
            tam = max(64, int(bloque * 81 / len(ox)))
            for i in range(0, len(sel), tam):
                j = sel[i:i + tam]
                g = S[j]
                ix = np.floor(mx[j]).astype(np.int32)[:, None] + ox[None].astype(np.int32)
                iy = np.floor(my[j]).astype(np.int32)[:, None] + oy[None].astype(np.int32)
                px = ix.astype(np.float32) + 0.5 - g[:, 0:1]
                py = iy.astype(np.float32) + 0.5 - g[:, 1:2]
                ll = np.maximum(L[j], 1e-3)[:, None].astype(np.float32)
                ux = (g[:, 2:3] - g[:, 0:1]) / ll
                uy = (g[:, 3:4] - g[:, 1:2]) / ll
                av = np.clip(px * ux + py * uy, 0.0, ll)
                ex, ey = px - av * ux, py - av * uy
                f = av / ll
                r = g[:, 6:7] + f * (g[:, 7:8] - g[:, 6:7])
                u2 = (ex * ex + ey * ey) / (r * r)
                ok = (u2 < 1.0) & (ix >= 0) & (ix < W) & (iy >= 0) & (iy < H)
                if not ok.any():
                    continue
                fila = np.nonzero(ok)[0]
                u2 = u2[ok]
                pres = (g[:, 4:5] + f * (g[:, 5:6] - g[:, 4:5]))[ok]
                val = pres * (1.0 - u2 ** (borde / 2.0))
                if bisel:
                    val *= 1.0 + bisel * ((ex * 0.55 + ey * 0.83) / r)[ok]
                if veta:
                    lat = (py * ux - px * uy)[ok]
                    rec = (g[:, 8:9] + av)[ok]
                    a1 = (lat * 2.1 + g[fila, 9]).astype(np.int32) & 255
                    a2 = (rec * 0.45).astype(np.int32) & 255
                    val *= 1.0 + veta * tex[a1, a2]
                np.maximum.at(plano, (iy * W + ix)[ok], val.astype(np.float32))
    a, b = capas
    if not partes[1]:
        return a.reshape(H, W)
    # donde un trazo cruza a otro queda más material
    return (np.maximum(a, b) + 0.38 * np.minimum(a, b)).reshape(H, W)


def aplicar(base, grupos, origen=(0, 0), semilla=1, escala=1.0):
    H, W = base.shape[:2]
    for ident, trs, sems, *resto in grupos:
        ident = normalizar_id(ident)
        f = datos(ident)
        P = rasterizar(trs, (H, W), origen, radio_px(ident, escala), borde=f["borde"], veta=f.get("veta", 0.0), bisel=f.get("bisel", 0.0),
                       semillas=sems, lados=resto[0] if resto else None)
        cob, color = (deposito_grafito if ident.startswith("grafito:") else deposito_tinta)(P, f, origen, semilla, escala)
        base += (color - base) * cob[..., None]
    return base
