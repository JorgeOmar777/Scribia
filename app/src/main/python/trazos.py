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
    s = np.zeros(len(t), np.float32)
    if len(t) > 1:
        d = t[1:, :2] - t[:-1, :2]
        s[1:] = np.cumsum(np.hypot(d[:, 0], d[:, 1]), dtype=np.float64 if t.dtype == np.float64 else None)
    return s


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
    ok = np.ones(len(s), bool)
    ok[1:] = s[1:] - s[:-1] > 1e-5
    if not ok.all():
        t, s = t[ok], s[ok]
    if len(t) == 1:
        return np.repeat(t, 2, axis=0) + np.array([[0, 0, 0, 0], [0.01, 0, 0, 0]], np.float32)
    n = max(minimo, int(math.ceil(s[-1] / paso)) + 1)
    fin = float(s[-1])
    u = np.arange(n) * (fin / (n - 1))
    u[-1] = fin
    r = np.empty((n, 4), np.float32)
    for k in range(4):
        r[:, k] = np.interp(u, s, t[:, k])
    return r


_NUCLEOS: dict = {}                    # pesos del promedio, que casi siempre son los mismos


def suavizar(t: np.ndarray, sigma_puntos: float) -> np.ndarray:
    """Promedio gaussiano de la posición; los extremos se quedan en su lugar."""
    n = len(t)
    if n < 5 or sigma_puntos <= 0.05:
        return t
    r = max(1, int(math.ceil(3 * sigma_puntos)))
    k = _NUCLEOS.get(sigma_puntos)
    if k is None:
        k = np.exp(-0.5 * (np.arange(-r, r + 1) / sigma_puntos) ** 2)
        k /= k.sum()
        if len(_NUCLEOS) < 64:
            _NUCLEOS[sigma_puntos] = k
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
    xy = np.rint(a[:, :2].astype(np.float64) * 64).astype(np.int32)
    p = a[:, 2]
    if np.isnan(p).any():
        p = np.nan_to_num(p, nan=0.7)
    pg = np.empty((len(a), 2), np.uint8)
    pg[:, 0] = np.minimum(np.maximum(np.rint(p * 200), 0), 255)
    pg[:, 1] = np.minimum(np.maximum(np.rint(a[:, 3] * 100), 0), 255)
    return xy, pg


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
    x = np.arange(n) * ((m - 1.001) / (n - 1)) if n > 1 else np.zeros(1)
    i = x.astype(int)
    f = x - i
    f = f * f * (3 - 2 * f)
    return v[i] * (1 - f) + v[np.minimum(i + 1, m - 1)] * f


def _pendiente(a):
    """Cuánto cambia de un punto a otro (como np.gradient, sin su costo en arreglos chicos)."""
    g = np.empty(len(a), np.float64 if a.dtype != np.float32 else np.float32)
    g[0], g[-1] = a[1] - a[0], a[-1] - a[-2]
    g[1:-1] = (a[2:] - a[:-2]) / 2
    return g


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
    if medida.any() and medida.mean() > 0.6 and float(np.nanstd(dada)) > 0.015:
        ref = float(np.nanmedian(dada)) or 0.5
        p = base * np.power(np.clip(np.where(medida, dada, ref) / ref, 0.05, 3.0), 0.8)
        p = p + 0.5 * lento + 0.6 * medio
    else:
        p = np.full(n, base * (1.0 + rng.normal(0.0, 0.055) * vida), np.float64)
        if n > 2:
            dx, dy = _pendiente(t[:, 0]), _pendiente(t[:, 1])
            m = np.hypot(dx, dy) + 1e-6
            seno = dy / m
            p += np.where(seno > 0, 0.085, 0.11) * seno          # baja: aprieta; sube: afloja
            d = np.arctan2(dy, dx)
            d = d[1:] - d[:-1]                                     # cuánto gira entre punto y punto, por el lado corto
            lejos = np.abs(d) >= math.pi
            if lejos.any():
                w = np.mod(d[lejos] + math.pi, 2 * math.pi) - math.pi
                d[lejos] = np.where((w == -math.pi) & (d[lejos] > 0), math.pi, w)
            giro = np.empty(n, d.dtype)
            giro[0], giro[-1] = d[0], d[-1]
            giro[1:-1] = (d[1:] + d[:-1]) / 2
            p += np.minimum(np.abs(giro) / max(paso, 0.2) * 0.35, 0.09)      # se frena en las vueltas
        p += lento + medio
    if total > 0:
        # apoyo inicial y levantada; en un trazo corto casi no da tiempo de aflojar
        largo_rel = min(1.0, total / 42.0)
        if not continua_antes:
            p *= 0.84 + 0.16 * np.minimum(s / 3.0, 1)
            p += 0.07 * np.exp(-((s - 1.6) / 1.8) ** 2)
        if not continua_despues:
            cola = min(9.0, 0.28 * total)
            if cola > 0.5:
                baja = 0.12 + 0.28 * largo_rel
                p *= (1 - baja) + baja * np.minimum(np.maximum((total - s) / cola, 0), 1) ** 0.7
    out[:, 2] = np.minimum(np.maximum(p, 0.12), 1.25)
    return out
