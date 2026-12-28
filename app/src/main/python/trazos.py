"""Geometría de la escritura: trazos vectoriales con presión y su paso a píxeles.

Un trazo es una matriz float32 de forma (n, 4): x, y, presión y grosor relativo.
  - x, y: píxeles de la hoja (o de la muestra), con y hacia abajo.
  - presión: 0..1. NaN significa «sin dato» (dedo, muestra escaneada) y se simula al escribir.
  - grosor: 1.0 = la punta normal; un punto grande o un trazo repasado puede valer más.

El rasterizado no pinta «líneas»: calcula, para cada píxel, con cuánta presión lo tocó la punta.
De ese mapa salen después el grafito y las tintas. Solo usa numpy.
"""
from __future__ import annotations

import math

import numpy as np

NAN = float("nan")


# ------------------------------------------------------------------ utilidades de un trazo
def trazo(puntos, presion=NAN, grosor=1.0) -> np.ndarray:
    """Crea un trazo (n, 4) a partir de puntos (n, 2), (n, 3) o (n, 4)."""
    a = np.asarray(puntos, dtype=np.float32)
    if a.ndim != 2 or a.shape[0] == 0:
        return np.zeros((0, 4), np.float32)
    out = np.empty((a.shape[0], 4), np.float32)
    out[:, :2] = a[:, :2]
    out[:, 2] = a[:, 2] if a.shape[1] > 2 else presion
    out[:, 3] = a[:, 3] if a.shape[1] > 3 else grosor
    return out


def longitudes(t: np.ndarray) -> np.ndarray:
    """Distancia recorrida hasta cada punto (la primera es 0)."""
    if len(t) < 2:
        return np.zeros(len(t), np.float32)
    d = np.hypot(np.diff(t[:, 0]), np.diff(t[:, 1]))
    return np.concatenate([[0.0], np.cumsum(d)]).astype(np.float32)


def largo(t: np.ndarray) -> float:
    s = longitudes(t)
    return float(s[-1]) if len(s) else 0.0


def remuestrear(t: np.ndarray, paso: float, minimo: int = 2) -> np.ndarray:
    """Puntos a distancia regular a lo largo del trazo (conserva los dos extremos)."""
    if len(t) == 0:
        return t
    if len(t) == 1:
        return np.repeat(t, 2, axis=0) + np.array([[0, 0, 0, 0], [0.01, 0, 0, 0]], np.float32)
    s = longitudes(t)
    ok = np.concatenate([[True], np.diff(s) > 1e-5])
    t, s = t[ok], s[ok]
    if len(t) == 1:
        return np.repeat(t, 2, axis=0) + np.array([[0, 0, 0, 0], [0.01, 0, 0, 0]], np.float32)
    n = max(minimo, int(math.ceil(s[-1] / paso)) + 1)
    u = np.linspace(0.0, s[-1], n)
    return np.stack([np.interp(u, s, t[:, k]) for k in range(4)], axis=1).astype(np.float32)


def suavizar(t: np.ndarray, sigma_puntos: float) -> np.ndarray:
    """Promedio gaussiano de la posición; los extremos se quedan en su lugar."""
    n = len(t)
    if n < 5 or sigma_puntos <= 0.05:
        return t
    r = max(1, int(math.ceil(3 * sigma_puntos)))
    k = np.exp(-0.5 * (np.arange(-r, r + 1) / sigma_puntos) ** 2)
    k /= k.sum()
    out = t.copy()
    for c in (0, 1):
        v = t[:, c].astype(np.float64)
        # extremos reflejados «en punto»: la curva no se encoge hacia adentro
        izq = 2 * v[0] - v[1:r + 1][::-1] if n > r else np.full(r, v[0])
        der = 2 * v[-1] - v[-r - 1:-1][::-1] if n > r else np.full(r, v[-1])
        out[:, c] = np.convolve(np.concatenate([izq, v, der]), k, mode="valid")
    return out


def caja(trazos, margen: float = 0.0):
    """(x0, y0, x1, y1) que contiene a todos los trazos, o None si no hay ninguno."""
    con = [t for t in trazos if len(t)]
    if not con:
        return None
    a = np.concatenate([t[:, :2] for t in con])
    g = max(float(t[:, 3].max()) for t in con)
    m = margen * max(g, 1.0)
    return (float(a[:, 0].min()) - m, float(a[:, 1].min()) - m,
            float(a[:, 0].max()) + m, float(a[:, 1].max()) + m)


def transformar(trazos, escala=1.0, angulo=0.0, dx=0.0, dy=0.0, centro=(0.0, 0.0), escala_y=None, inclinacion=0.0):
    """Escala, inclina, gira (grados) y mueve. El grosor relativo no cambia: la punta es la misma."""
    ey = escala if escala_y is None else escala_y
    c, s = math.cos(math.radians(angulo)), math.sin(math.radians(angulo))
    cx, cy = centro
    res = []
    for t in trazos:
        q = t.copy()
        x = (t[:, 0] - cx) * escala
        y = (t[:, 1] - cy) * ey
        x = x - inclinacion * y
        q[:, 0] = c * x - s * y + dx + cx
        q[:, 1] = s * x + c * y + dy + cy
        res.append(q)
    return res


def mover(trazos, dx, dy):
    d = np.array([dx, dy, 0, 0], np.float32)
    return [t + d for t in trazos]


def bezier(p0, p1, p2, p3, n: int) -> np.ndarray:
    """n puntos (x, y) de una curva de Bézier cúbica, extremos incluidos."""
    u = np.linspace(0.0, 1.0, n, dtype=np.float64)[:, None]
    p0, p1, p2, p3 = (np.asarray(p, np.float64)[None, :2] for p in (p0, p1, p2, p3))
    return ((1 - u) ** 3 * p0 + 3 * (1 - u) ** 2 * u * p1 + 3 * (1 - u) * u ** 2 * p2 + u ** 3 * p3)


def curva_por(puntos, paso: float, cerrado: bool = False) -> np.ndarray:
    """Curva suave (Catmull-Rom centrípeta) que pasa por los puntos dados; (n, 2)."""
    p = np.asarray(puntos, np.float64)[:, :2]
    if len(p) < 3:
        return remuestrear(trazo(p), paso)[:, :2].astype(np.float64)
    if cerrado:
        p = np.vstack([p[-2] if np.allclose(p[0], p[-1]) else p[-1], p, p[1] if np.allclose(p[0], p[-1]) else p[0]])
    else:
        p = np.vstack([2 * p[0] - p[1], p, 2 * p[-1] - p[-2]])
    salida = []
    for i in range(1, len(p) - 2):
        a, b, c, d = p[i - 1], p[i], p[i + 1], p[i + 2]
        t0 = 0.0
        t1 = t0 + max(np.hypot(*(b - a)) ** 0.5, 1e-4)
        t2 = t1 + max(np.hypot(*(c - b)) ** 0.5, 1e-4)
        t3 = t2 + max(np.hypot(*(d - c)) ** 0.5, 1e-4)
        n = max(2, int(math.ceil(np.hypot(*(c - b)) / paso)) + 1)
        t = np.linspace(t1, t2, n)[:, None]
        a1 = (t1 - t) / (t1 - t0) * a + (t - t0) / (t1 - t0) * b
        a2 = (t2 - t) / (t2 - t1) * b + (t - t1) / (t2 - t1) * c
        a3 = (t3 - t) / (t3 - t2) * c + (t - t2) / (t3 - t2) * d
        b1 = (t2 - t) / (t2 - t0) * a1 + (t - t0) / (t2 - t0) * a2
        b2 = (t3 - t) / (t3 - t1) * a2 + (t - t1) / (t3 - t1) * a3
        q = (t2 - t) / (t2 - t1) * b1 + (t - t1) / (t2 - t1) * b2
        salida.append(q if i == len(p) - 3 else q[:-1])
    return np.vstack(salida)


# ------------------------------------------------------------------ forma compacta para guardar
def empacar(a: np.ndarray):
    """(n, 4) -> posiciones en 1/64 px (int32) y presión/grosor en un byte cada uno."""
    xy = np.round(a[:, :2].astype(np.float64) * 64).astype(np.int32)
    p = np.clip(np.round(np.nan_to_num(a[:, 2], nan=0.7) * 200), 0, 255)
    g = np.clip(np.round(a[:, 3] * 100), 0, 255)
    return xy, np.column_stack([p, g]).astype(np.uint8)


def desempacar(xy: np.ndarray, pg: np.ndarray) -> np.ndarray:
    a = np.empty((len(xy), 4), np.float32)
    a[:, :2] = xy.astype(np.float64) / 64
    a[:, 2] = pg[:, 0].astype(np.float32) / 200
    a[:, 3] = pg[:, 1].astype(np.float32) / 100
    return a


def fijar(t: np.ndarray) -> np.ndarray:
    """Redondea un trazo a lo que se guarda en disco: así la hoja recién hecha y la reabierta son iguales."""
    return desempacar(*empacar(t))


# ------------------------------------------------------------------ presión de la mano
def _ruido_suave(n: int, celda: float, rng) -> np.ndarray:
    """Ruido de media 0 y desviación ~1 que cambia despacio (un valor nuevo cada `celda` puntos)."""
    m = max(2, int(math.ceil(n / max(celda, 1.0))) + 2)
    v = rng.normal(0.0, 1.0, m)
    x = np.linspace(0.0, m - 1.001, n) if n > 1 else np.zeros(1)
    i = x.astype(int)
    f = x - i
    f = f * f * (3 - 2 * f)
    return v[i] * (1 - f) + v[np.minimum(i + 1, m - 1)] * f


def presion_natural(t: np.ndarray, rng, paso: float, base: float = 0.72, vida: float = 1.0,
                    continua_antes: bool = False, continua_despues: bool = False) -> np.ndarray:
    """Devuelve el trazo con su presión lista para dibujar.

    Con lápiz táctil se respeta la presión medida (más un temblor mínimo). Sin ella se simula lo que
    hace la mano: más fuerza al bajar y en las vueltas cerradas, menos al subir, apoyo al empezar y
    salida que se aligera. `paso` es la distancia entre puntos en píxeles de la hoja.
    """
    n = len(t)
    if n == 0:
        return t
    out = t.copy()
    dada = t[:, 2]
    s = longitudes(t)
    total = float(s[-1]) if n else 0.0
    lento = _ruido_suave(n, 34.0 / paso, rng) * 0.075 * vida
    medio = _ruido_suave(n, 9.0 / paso, rng) * 0.035 * vida
    medida = np.isfinite(dada)
    if medida.mean() > 0.6 and float(np.nanstd(dada)) > 0.015:
        ref = float(np.nanmedian(dada)) or 0.5
        p = base * np.power(np.clip(np.where(medida, dada, ref) / ref, 0.05, 3.0), 0.8)
        p = p + 0.5 * lento + 0.6 * medio
    else:
        p = np.full(n, base * (1.0 + rng.normal(0.0, 0.055) * vida), np.float64)
        if n > 2:
            dx, dy = np.gradient(t[:, 0]), np.gradient(t[:, 1])
            m = np.hypot(dx, dy) + 1e-6
            seno = dy / m
            p += np.where(seno > 0, 0.085, 0.11) * seno          # baja: aprieta; sube: afloja
            giro = np.abs(np.gradient(np.unwrap(np.arctan2(dy, dx)))) / max(paso, 0.2)
            p += np.clip(giro * 0.35, 0.0, 0.09)                   # se frena en las vueltas
        p += lento + medio
    if total > 0:
        # apoyo inicial y levantada; en un trazo corto casi no da tiempo de aflojar
        largo_rel = min(1.0, total / 42.0)
        if not continua_antes:
            p *= 0.84 + 0.16 * np.clip(s / 3.0, 0, 1)
            p += 0.07 * np.exp(-((s - 1.6) / 1.8) ** 2)
        if not continua_despues:
            cola = min(9.0, 0.28 * total)
            if cola > 0.5:
                baja = 0.12 + 0.28 * largo_rel
                p *= (1 - baja) + baja * np.clip((total - s) / cola, 0, 1) ** 0.7
    out[:, 2] = np.clip(p, 0.12, 1.25)
    return out


# ------------------------------------------------------------------ rasterizado por contacto
_VETAS = None


def _vetas():
    """Ruido alargado: rayitas que dejan las asperezas de la punta a lo largo del recorrido."""
    global _VETAS
    if _VETAS is None:
        rng = np.random.default_rng(90210)
        v = rng.normal(0, 1, (256, 64))
        v = np.repeat(v, 1, axis=0)
        # se interpola a lo largo del recorrido (eje 1) para que cada rayita dure varios píxeles
        x = np.arange(256) / 4.0
        i = x.astype(int)
        f = (x - i)
        f = f * f * (3 - 2 * f)
        w = v[:, i % 64] * (1 - f) + v[:, (i + 1) % 64] * f
        _VETAS = np.clip(w, -2.2, 2.2).astype(np.float32)
    return _VETAS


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
