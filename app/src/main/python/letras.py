"""Letras escritas en papel: de una fotografía a muestras de cada signo.

Todo ocurre en el teléfono y sin conexión. El recorrido es:

  1. tinta     la foto se empareja (sombras, papel) y se le quitan las rayas del cuaderno
  2. piezas    manchas de tinta separadas, agrupadas por renglones
  3. lectura   una red pequeña dice a qué se parece cada pieza o grupo de piezas, y un recorrido busca la mejor manera de
               partir el renglón en signos, contando con el tamaño, la altura y lo que suele seguir a cada letra
  4. trazos    cada signo aceptado se convierte en la línea central y el grosor de la pluma que lo escribió

La lectura siempre se le enseña a la persona, con lo dudoso señalado, y nada entra a su tipografía sin su permiso.
"""
from __future__ import annotations

import base64
import ctypes as ct
import os
import unicodedata
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image

import nativo as N

BASURA = "\0"
CLASES = list("abcdefghijklmnñopqrstuvwxyzABCDEFGHIJKLMNÑOPQRSTUVWXYZ0123456789áéíóúüÁÉÍÓÚÜ.,;:?!¿¡'\"()-/%@$€<>+=*&#_[]{}°×÷|´~¨") + [BASURA]
LADO, UTIL = 32, 26              # cuadro que mira la red y cuánto de él ocupa el signo
LADO_FOTO = 3200                 # más grande no ayuda a leer y tarda más
HILOS = max(1, min(4, (os.cpu_count() or 2) - 1))


def _p8(a):
    return a.ctypes.data_as(ct.POINTER(ct.c_uint8))


def _i32(a):
    return a.ctypes.data_as(ct.POINTER(ct.c_int32))


def _f32(a):
    return a.ctypes.data_as(ct.POINTER(ct.c_float))


# ------------------------------------------------------------------ núcleo nativo
def distancia(m) -> np.ndarray:
    m = np.ascontiguousarray(m, np.uint8)
    d = np.empty(m.shape, np.float32)
    N.funcion("tf_distancia")(_p8(m), m.shape[1], m.shape[0], _f32(d))
    return d


def esqueleto(m) -> np.ndarray:
    """Línea central de una mancha. La mancha no debe tocar la orilla."""
    m = np.array(m, np.uint8, order="C")
    N.funcion("tf_esqueleto")(_p8(m), m.shape[1], m.shape[0])
    return m


def piezas(m):
    """(etiquetas, cajas): cajas[i] = x0, y0, x1, y1, área de la etiqueta i + 1."""
    m = np.ascontiguousarray(m, np.uint8)
    et, tope = np.empty(m.shape, np.int32), 8192
    while True:
        c = np.zeros((tope, 5), np.int32)
        n = N.funcion("tf_piezas")(_p8(m), m.shape[1], m.shape[0], _i32(et), _i32(c), tope)
        if n < 0:
            raise MemoryError("No alcanzó la memoria para revisar la foto.")
        if n <= tope:
            return et, c[:n]
        tope = n


def recortes(oscuro, et, cajas, grupos, lleno) -> np.ndarray:
    """Cada candidato (caja y las piezas que lo forman) en su cuadro de LADO x LADO."""
    n = len(grupos)
    sale = np.zeros((n, LADO, LADO), np.uint8)
    if n:
        c = np.ascontiguousarray(cajas, np.int32).reshape(n, 4)
        cuantas = np.fromiter((len(g) for g in grupos), np.int32, n)
        ids = np.fromiter((i for g in grupos for i in g), np.int32, int(cuantas.sum()))
        o, e = np.ascontiguousarray(oscuro, np.uint8), np.ascontiguousarray(et, np.int32)
        if N.funcion("tf_recortes")(_p8(o), _i32(e), o.shape[1], o.shape[0], n, _i32(c), _i32(cuantas), _i32(ids), int(lleno), LADO, UTIL, _p8(sale)) != 0:
            raise ValueError("No se pudo recortar una letra de la foto.")
    return sale


# ------------------------------------------------------------------ la foto
class Tinta:
    """Lo escrito en una foto, separado del papel, de las sombras y de las rayas del cuaderno."""

    def __init__(self, gris):
        g = np.ascontiguousarray(gris, np.uint8)
        self.gris = g
        h, w = g.shape
        o = np.empty_like(g)
        N.funcion("tf_oscuro")(_p8(g), w, h, int(np.clip(min(w, h) / 36, 16, 72)), _p8(o))
        # primera pasada: sin las rayas que cruzan casi toda la foto se puede saber de qué tamaño es la letra
        a = o.copy()
        N.funcion("tf_sin_rayas")(_p8(a), w, h, int(0.5 * w), int(0.5 * h))
        c = piezas(self._marcar(a)[0])[1]
        self.alto = self._alto(c, h)
        if ((c[:, 3] - c[:, 1] >= 7) & (c[:, 4] >= 14)).sum() < 6:
            self.alto = min(self.alto, 0.05 * h)        # casi nada escrito: lo que hay son sobre todo rayas, y no deben tomarse por letras
        largo, caida = max(int(0.16 * w), int(4.5 * self.alto)), max(int(0.16 * h), int(3.6 * self.alto))
        N.funcion("tf_sin_rayas")(_p8(o), w, h, largo if largo < 0.85 * w else 0, caida if caida < 0.85 * h else 0)
        self.mancha, self.base, self.lleno = self._marcar(o)
        k = 255.0 / max(self.lleno - self.base, 1)
        self.oscuro = np.clip((o.astype(np.float32) - self.base) * k, 0, 255).astype(np.uint8)
        self.et, c = piezas(self.mancha)
        self.pluma = self._pluma()                      # grosor habitual del trazo, en puntos
        an, al = c[:, 2] - c[:, 0], c[:, 3] - c[:, 1]
        orilla = (c[:, 0] <= 1) | (c[:, 1] <= 1) | (c[:, 2] >= w - 1) | (c[:, 3] >= h - 1)
        sirve = c[:, 4] >= 0.42 * self.pluma ** 2
        sirve &= ~(orilla & ((an > 0.4 * w) | (al > 0.4 * h) | (c[:, 4] < 2 * self.pluma ** 2)))      # el borde de la hoja, un dedo, la mesa
        sirve &= ~((an > 7 * self.alto) & (al < 0.5 * self.alto))                                     # restos de raya
        self.cajas = c
        self.sirve = np.flatnonzero(sirve)
        self.alto = self._alto(c[self.sirve], h)

    @staticmethod
    def _alto(c, h):
        """Altura de una letra alta: casi todas las piezas grandes miden eso."""
        a = (c[:, 3] - c[:, 1])[c[:, 4] >= 14]
        a = a[(a >= 7) & (a < 0.7 * h)]
        if not len(a):
            return max(12.0, 0.2 * h)
        a = np.sort(a[a >= 0.25 * np.percentile(a, 90)])
        return float(np.percentile(a, 75))

    def _marcar(self, o):
        """Tinta de verdad: muy por encima del papel. Devuelve (mancha, nivel del papel, nivel de la tinta)."""
        v = o[::2, ::2].ravel()
        base = float(np.median(v))
        ruido = 1.48 * float(np.median(np.abs(v - base))) + 1.0
        piso = base + 4 * ruido + 7
        his = np.bincount(v, minlength=256).astype(float)
        his[:int(min(piso, 250))] = 0
        lleno = piso + 60
        if his.sum() >= 12:
            # dos clases: lo tenue (manchas, sombras, lo que se ve del otro lado) y la tinta
            n, s = np.cumsum(his), np.cumsum(his * np.arange(256))
            m1, m2 = s / np.maximum(n, 1), (s[-1] - s) / np.maximum(n[-1] - n, 1)
            corte = int(np.argmax(n * (n[-1] - n) * (m1 - m2) ** 2))
            arriba = his.copy()
            arriba[:corte] = 0
            lleno = float(np.interp(0.5, np.cumsum(arriba) / max(arriba.sum(), 1), np.arange(256)))
        fuerte, suave = max(piso, base + 0.5 * (lleno - base)), max(base + 2.5 * ruido + 5, base + 0.30 * (lleno - base))
        m = np.empty_like(o)
        N.funcion("tf_marcar")(_p8(o), o.shape[1], o.shape[0], int(fuerte), int(min(suave, fuerte)), _p8(m))
        return m, base, lleno

    def _pluma(self):
        m = np.pad(self.mancha, 1)
        d = distancia(m)[esqueleto(m) > 0]
        d = d[d > 0.9]
        return float(np.clip(2 * np.median(d), 1.5, 80)) if len(d) else 3.0


# ------------------------------------------------------------------ renglones
def renglones(cajas, alto):
    """Reparte cajas (x0, y0, x1, y1) en renglones, de arriba hacia abajo. Devuelve listas de índices, de izquierda a derecha."""
    c = np.asarray(cajas, float).reshape(-1, 4)
    if not len(c):
        return []
    an, al, cx = c[:, 2] - c[:, 0], c[:, 3] - c[:, 1], (c[:, 0] + c[:, 2]) / 2
    # la inclinación con la que las letras caen en menos alturas distintas
    cy0 = (c[:, 1] + c[:, 3]) / 2
    grandes = al > 0.3 * alto
    pend = 0.0
    if grandes.sum() >= 8:
        x, y = cx[grandes] - cx.mean(), cy0[grandes]
        if len(x) > 400:
            i = np.linspace(0, len(x) - 1, 400).astype(int)
            x, y = x[i], y[i]

        def junto(m):
            d = np.abs(np.subtract.outer(y - m * x, y - m * x)) / (0.6 * alto)
            return float(np.maximum(0, 1 - d).sum()) * (1 - 0.3 * abs(m))
        pend = max((k * 0.0125 for k in range(-14, 15)), key=junto)
    d = pend * (cx - cx.mean())
    y0, y1 = c[:, 1] - d, c[:, 3] - d
    cy = (y0 + y1) / 2
    grupos, chicas = [], []
    for i in np.argsort(c[:, 0], kind="stable"):
        if al[i] < 0.3 * alto and an[i] < 0.6 * alto:        # puntos, comas y acentos no dicen por sí solos en qué renglón van
            chicas.append(i)
            continue
        mejor, cual = 0.55 * alto, None
        for g in grupos:
            cerca = g[-7:]
            m = float(np.median(cy[cerca]))
            e = max(0.0, y0[i] - m, m - y1[i]) + 0.25 * abs(cy[i] - m)
            if e < mejor:
                mejor, cual = e, g
        if cual is None:
            grupos.append([i])
        else:
            cual.append(i)
    if not grupos:
        grupos, chicas = [chicas], []

    def centro(g, x):
        q = np.array(g)
        q = q[np.argsort(np.maximum(0, np.maximum(c[q, 0] - x, x - c[q, 2])), kind="stable")[:6]]
        return float(np.median(cy[q]))
    # un renglón partido en dos, o unos cuantos trazos que se quedaron aparte
    cambia = True
    while cambia and len(grupos) > 1:
        cambia = False
        grupos.sort(key=lambda g: float(np.median(cy[g])))
        for k in range(len(grupos) - 1):
            a, b = grupos[k], grupos[k + 1]
            sep = float(np.median([abs(cy[i] - centro(b if len(a) <= len(b) else a, cx[i])) for i in (a if len(a) <= len(b) else b)]))
            if sep < 0.55 * alto or (min(len(a), len(b)) <= 2 and sep < 0.8 * alto and max(len(a), len(b)) > 4):
                grupos[k] = a + b
                del grupos[k + 1]
                cambia = True
                break
    # Acentos grandes y tildes que formaron un renglón fantasma: tienen poca tinta y están mucho más cerca de otro renglón que
    # lo que hay de uno a otro. Cada uno se va con las letras que tiene al lado.
    tinta = lambda g: float((an[g] + al[g]).sum())
    separados = lambda a, b: float(np.median([abs(cy[i] - centro(b, cx[i])) for i in a]))
    if len(grupos) > 1:
        mayor = max(tinta(g) for g in grupos)
        llenos = [g for g in grupos if tinta(g) > 0.3 * mayor]
        entre = min([separados(a, b) for a, b in zip(llenos, llenos[1:])] + [2.4 * alto])
        entre = entre if entre > 1.1 * alto else 2.4 * alto
        for a in sorted(grupos, key=tinta):
            otros = [g for g in grupos if g is not a]
            if not otros:
                break
            b = min(otros, key=lambda g: separados(a, g))
            if tinta(a) > 0.4 * tinta(b) or separados(a, b) > 0.62 * entre:
                continue
            for i in a:
                min(otros, key=lambda g: (0.8 if cy[i] < centro(g, cx[i]) else 1.0) * abs(cy[i] - centro(g, cx[i]))).append(i)
            grupos = otros
    # dos mitades de un renglón de signos, los que van arriba y los que van abajo: mucho más juntas que los demás renglones
    grupos.sort(key=lambda g: float(np.median(cy[g])))
    if len(grupos) > 3:
        sep = [float(np.median(cy[b]) - np.median(cy[a_])) for a_, b in zip(grupos, grupos[1:])]
        for k in range(len(sep) - 1, -1, -1):
            if sep[k] < 0.6 * float(np.median(sep)) and sep[k] < 0.95 * alto:
                grupos[k] += grupos.pop(k + 1)
    suelta = {i: k for k, g in enumerate(grupos) for i in g}
    todas = np.array(sorted(suelta))

    def debajo(i):
        """El renglón de la letra que un acento o una virgulilla tiene justo debajo, si está pegada a ella."""
        q = todas[(np.minimum(c[todas, 2], c[i, 2]) > np.maximum(c[todas, 0], c[i, 0])) & (todas != i)]
        t, arriba = q[y0[q] > cy[i]], q[y1[q] < cy[i]]
        if not len(t):
            return None
        j = t[np.argmin(y0[t])]
        libre = y0[i] - y1[arriba].max() if len(arriba) else alto
        return suelta[j] if y0[j] - y1[i] < min(0.42 * alto, 1.6 * max(libre, 0) + 0.1 * alto) else None

    for i in [i for i in todas if al[i] < 0.5 * alto]:
        k = debajo(i)
        if k is not None and k != suelta[i] and len(grupos[suelta[i]]) > 1:
            grupos[suelta[i]].remove(i)
            grupos[k].append(i)
            suelta[i] = k
    for i in chicas:
        k = debajo(i)
        if k is not None:
            grupos[k].append(i)
            continue

        def costo(g):
            m = centro(g, cx[i])
            q = np.array(g)
            dx = max(0.0, c[q, 0].min() - cx[i], cx[i] - c[q, 2].max())
            return ((m - cy[i]) * 0.85 if cy[i] < m else (cy[i] - m) * 1.15) + 0.2 * dx
        min(grupos, key=costo).append(i)
    grupos.sort(key=lambda g: float(np.median(cy[[i for i in g if al[i] > 0.3 * alto] or g])))
    return [sorted(g, key=lambda i: cx[i]) for g in grupos]


# ------------------------------------------------------------------ la red
class Red:
    """La red que dice a qué signo se parece cada recorte. Sus pesos los deja tools/letras/entrenar.py."""

    def __init__(self, ruta):
        b = open(ruta, "rb").read()
        if b[:4] != b"TFLT":
            raise ValueError("El archivo de la red no es válido.")
        i = 12
        n = int(np.frombuffer(b, "<u4", 1, 8)[0])
        self.forma = np.frombuffer(b, "<i4", n, i).astype(np.int32)
        i += 4 * n
        t = int(np.frombuffer(b, "<u4", 1, i)[0])
        self.clases = list(b[i + 4:i + 4 + t].decode("utf-8"))
        i += 4 + t
        lado, capas = int(self.forma[0]), int(self.forma[1])
        c, l, partes = 1, lado, []
        medidas = []
        for k in range(capas):
            s, junta = int(self.forma[2 + 2 * k]), int(self.forma[3 + 2 * k])
            medidas += [(s, c * 9), (s, 0)]
            c, l = s, l // 2 if junta else l
        oculta, clases = int(self.forma[-2]), int(self.forma[-1])
        medidas += [(oculta, c * l * l), (oculta, 0), (clases, oculta), (clases, 0)]
        for s, e in medidas:
            esc = np.frombuffer(b, "<f4", s, i)
            i += 4 * s
            if e:
                partes.append((np.frombuffer(b, "i1", s * e, i).reshape(s, e).astype(np.float32) * esc[:, None]).ravel())
                i += s * e
            else:
                partes.append(esc.astype(np.float32))
        self.pesos = np.ascontiguousarray(np.concatenate(partes), np.float32)

    def __call__(self, img) -> np.ndarray:
        """Logaritmo de la probabilidad de cada signo para cada recorte."""
        img = np.ascontiguousarray(img, np.uint8)
        s = np.empty((len(img), int(self.forma[-1])), np.float32)
        if len(img):
            # de a pocos en varios hilos: la función nativa suelta el candado de Python
            lotes = [slice(k, k + 48) for k in range(0, len(img), 48)]

            def hacer(q):
                if N.funcion("tf_red")(_f32(self.pesos), _i32(self.forma), _p8(img[q]), len(img[q]), _f32(s[q])) != 0:
                    raise MemoryError("No alcanzó la memoria para leer la foto.")
            with ThreadPoolExecutor(HILOS) as p:
                list(p.map(hacer, lotes))
        s -= s.max(axis=1, keepdims=True)
        return s - np.log(np.exp(s).sum(axis=1, keepdims=True))


# ------------------------------------------------------------------ qué tan grande es cada signo y dónde va
# Arriba, abajo y ancho habituales, con la «a» midiendo 1 desde la línea base (medidos en 60 personas, UJI Pen Characters 2).
_ALTAS, _BAJAN = 1.75, -0.62


def _geometria():
    g = {}

    def poner(signos, arriba, abajo, ancho, sa=0.2, sb=0.16, sw=0.4):
        for ch in signos:
            g[ch] = (arriba, abajo, ancho, sa, sb, sw)
    poner("acemnorsuvwxz", 1.0, 0.0, 1.0, 0.16, 0.13)
    poner("ñ", 1.55, 0.0, 1.05, 0.25)
    poner("áéóúü", 1.6, 0.0, 0.95, 0.28)
    poner("í", 1.6, 0.0, 0.5, 0.3)
    poner("bdhkl", _ALTAS, 0.0, 0.85, 0.28)
    poner("f", _ALTAS, -0.1, 0.85, 0.28, 0.35)
    poner("t", 1.55, 0.0, 0.85, 0.28)
    poner("i", 1.5, 0.0, 0.3, 0.28)
    poner("j", 1.5, _BAJAN, 0.65, 0.3, 0.28)
    poner("gpqy", 1.0, _BAJAN, 0.95, 0.2, 0.24)
    poner("ABCDEFGHIJKLMNOPQRSTUVWXYZ", _ALTAS, 0.0, 1.35, 0.27, 0.16, 0.5)
    poner("Ñ", 2.3, 0.0, 1.5, 0.35, 0.16, 0.5)
    poner("ÁÉÍÓÚÜ", 2.35, 0.0, 1.35, 0.35, 0.16, 0.5)
    poner("0123456789", 1.7, 0.0, 0.95, 0.28, 0.17)
    poner("1", 1.7, 0.0, 0.45, 0.28, 0.17)
    poner(".", 0.2, 0.0, 0.2, 0.14, 0.12, 0.14)
    poner(",", 0.22, -0.32, 0.25, 0.16, 0.17, 0.16)
    poner(":", 0.95, 0.0, 0.2, 0.25, 0.14, 0.16)
    poner(";", 0.95, -0.32, 0.27, 0.25, 0.18, 0.18)
    poner("!", 1.75, 0.0, 0.22, 0.3, 0.17, 0.2)
    poner("?", 1.75, 0.0, 0.85, 0.3, 0.17, 0.3)
    poner("¡", 1.35, -0.3, 0.22, 0.4, 0.35, 0.2)
    poner("¿", 1.35, -0.3, 0.85, 0.4, 0.35, 0.3)
    poner("'", 1.85, 1.3, 0.2, 0.25, 0.22, 0.15)
    poner("\"", 1.85, 1.3, 0.5, 0.25, 0.22, 0.2)
    poner("´", 1.75, 1.25, 0.35, 0.3, 0.25, 0.2)
    poner("~¨", 1.6, 1.25, 0.8, 0.3, 0.25, 0.3)
    poner("°", 1.85, 1.25, 0.5, 0.25, 0.25, 0.2)
    poner("()", 1.85, -0.2, 0.45, 0.3, 0.28, 0.25)
    poner("[]{}", 1.85, -0.2, 0.5, 0.3, 0.28, 0.25)
    poner("|", 1.95, -0.25, 0.1, 0.35, 0.35, 0.12)
    poner("/", 1.8, -0.1, 0.9, 0.3, 0.28, 0.35)
    poner("-", 0.7, 0.5, 0.8, 0.22, 0.22, 0.35)
    poner("_", 0.0, -0.15, 1.3, 0.16, 0.17, 0.5)
    poner("+", 1.2, 0.2, 1.0, 0.25, 0.2, 0.3)
    poner("×", 1.05, 0.15, 0.9, 0.22, 0.2, 0.3)
    poner("÷=", 1.1, 0.35, 1.0, 0.25, 0.22, 0.3)
    poner("<>", 1.3, 0.1, 1.0, 0.28, 0.2, 0.3)
    poner("*", 1.7, 0.8, 0.85, 0.3, 0.35, 0.3)
    poner("%&€", 1.75, 0.0, 1.5, 0.27, 0.17, 0.4)
    poner("@", 1.6, -0.1, 1.7, 0.35, 0.3, 0.5)
    poner("$", 1.95, -0.15, 1.1, 0.3, 0.22, 0.35)
    poner("#", 1.7, 0.0, 1.5, 0.3, 0.2, 0.4)
    return np.array([g.get(ch, (1.2, 0.1, 1.0, 0.9, 0.6, 0.9)) for ch in CLASES], np.float32)


GEO = _geometria()
K_BASURA = len(CLASES) - 1
# signos cuya altura crece y baja con la de las mayúsculas de cada persona
_ES_ALTA = np.array([ch in "bdfhklABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789!?%&€$#/()[]{}|" for ch in CLASES])
# los que dicen sin duda, con solo ver su forma, de qué tamaño es la letra
_SEGUROS = np.array([ch in "aemnrgqyABDEGHLMNQRTbdht2345679" for ch in CLASES])


# mayúsculas que son la minúscula más grande: la red mira cada signo a la misma medida, así que quien las distingue es el tamaño
_GEMELAS = [(CLASES.index(c), CLASES.index(c.upper())) for c in "cosvwxzuóú"]
_MIN, _MAY = np.array([a for a, _ in _GEMELAS]), np.array([b for _, b in _GEMELAS])
_RAROS = [CLASES.index(c) for c in "×¡|"]
_OTRA = [CLASES.index(c.swapcase()) if len(c) == 1 and c.swapcase() in CLASES else i for i, c in enumerate(CLASES)]
P_FORMA_GEMELA, P_TAMANO_GEMELA = 0.35, 1.8


def encaje(arriba, abajo, ancho, altas=_ALTAS):
    """Qué tan natural es que cada signo mida eso y esté ahí: logaritmos, (n, signos)."""
    a, b, w = (np.asarray(v, np.float32).reshape(-1, 1) for v in (arriba, abajo, ancho))
    A = np.where(_ES_ALTA, GEO[:, 0] * altas / _ALTAS, GEO[:, 0])
    z = lambda v, m, s: -1.6 * np.log1p(((v - m) / s) ** 2 / 3.2)
    return z(a, A, GEO[:, 3]) + z(b, GEO[:, 1], GEO[:, 4]) + 0.45 * z(w, GEO[:, 2], GEO[:, 5])


# ------------------------------------------------------------------ qué suele seguir a cada signo
_LETRAS = "abcdefghijklmnñopqrstuvwxyzáéíóúü"
# -20 ln p de cada pareja de letras en español; la última fila y columna son el borde de una palabra (tools/letras/pares.py)
PARES = (
    r"""o=G$`kW*`+gkb(LLN#usM3^KkR9I#9u61SK^N-T~{~RKoW``Q0pS>zw)hUvG);^E2D|L4~sLi{pw}p6xs$%~^Cb&kSJiNJB8rPsltYq*VmdrJeH#EZM)"""
    r"""y2_j<!xr~|9dC3nw}74wbUrnhlg;K>>`uMQ;V5QzU0xu&dr>TjqCqKO+r0RXkbr-m|_1kMkaH0U3V)bMvqsqN}Gn__UF~H{~kP=fP*%ko4Fjh(JYR7(j"""
    r"""|+oHG6+1q{+9Zvu4LDrqTaZE1iRfB%+?YDZJD~R#(+Sj<FeZf+MHRx~jLf%7m$K|4<i9XKE*ff}kg$xM_7^xg~OyUSdKxi?E)Knwn{zjky0eI!7`*I8a"""
    r"""F5o~HImKrHtxNPa&yG@MQD+{{GSblfoZ|4AEyXIvYGf}vobxN3D_xfyenUsz`@i?N=Mo0_hljky0%MQ&7B5;|{<O^u~jVos(*UxG|fQ(SnSi+hNNn~Qp"""
    r"""-^cfwtc4i}nhSe(6>`qUW?JK8&lX*;0W#!Vt&s}$4bb|jKB07+T9Iva%Bgx@?fQsTQDZYq-k4&`M$GF5gcZ7W5|6nVXIy)~_U)?&T^_Y`%^);NAn>`;>"""
    r"""UhUh<bJwNY%5VQ38E#WoLUM17OpK*gVNRtHUxG_dQ(JePi+hKLnu~g*^gN1OL_(8sO^a=Ahetdk_i|W=DJVyCY+H+LgV^lc%l7{nB&|brBC)Q_Jj-P)p"""
    r"""nT*ZVZkSDSvt1dlyt^edCHQ9|6F2=adcmgjH+s?!gGIX!)kn=X>4!;mAa^yq@=j0m%{&AAediJBWqXRE~jT!MPc|gUT;T2M^jqx-KN@KsAQS<{~$@AJ8"""
    r"""~?Qpl~wV^M!Am^g~F2ijyun#_ZY3*462ImGl1&AGw~C8H&1VDcA6mteNm7cFin<b3DT6)>hJAVb*=`|7s^zNk$}mch59j=Rrgv=xbHPF*ZP+y5P-Umup"""
    r"""vNyyyQ=8I^l}9GRB18??-Qh;_{>hN*IPdRL#svZAhh!cC#e|4vJESzSnYb(2z(t6XPPs~Tm9JwsVxeWQ_qjf|j?fU5crL4!+dQHO-08KSytcVoL^9+zN"""
    r"""b7jTWTplF<&u%M5*|4BZQcY8OMlCf~G$a-gS$yYC?Z*yILo58Q2tE#@QolyS=3x-Z`T8f9IRi(XedS<>Vcba5pYetZ^qm!VYv!h?V|0G_AF>qT_C8lMi"""
    r"""zCBShzGW+$IWZ)3khWQrZJ@KHlfC~dO?D$+N;h|vRFth=X(6suXNou}I%9vOlY?E4qLYHG{2~j3IBZN?grZ@gx@$8rx<Yi9QA22OjIyARX`HX1kGcOzY"""
    r"""Lj?NXKQw{ak0u}N&?Dpai?%;cz~S3u%N80zp$Ul|5Y_cNLWL2Z;nlkr9m|&rcGdjOcpj=c%F=Wh=-eudZqL@FIYZ7EL>T4H+PRfOgNA?No+MaJw;-Nb!"""
    r"""BmJg>__)-X}I+Eh;QWNM1vJmp4R2|4%bYLOMJ^Q+4b_jhFkjw1xkk"""
)


def _costumbre():
    """Dos tablas de logaritmos (signo anterior, signo): para lo que va junto y para lo que va después de un hueco. La última fila es
    el principio de un renglón. Además del español cuentan las hojas de abecedario: «a b c», «aaaaa» y «Aa Bb»."""
    n, m = len(CLASES), len(_LETRAS)
    p = np.exp(-np.frombuffer(base64.b85decode("".join(PARES) if isinstance(PARES, tuple) else PARES), np.uint8).reshape(m + 1, m + 1) / 20.0)
    ind = {c: i for i, c in enumerate(CLASES)}
    bajas, altas = [ind[c] for c in _LETRAS], [ind[c.upper()] for c in _LETRAS]
    cifras, cierran, abren = [ind[c] for c in "0123456789"], [ind[c] for c in ".,;:?!)\"'"], [ind[c] for c in "¿¡(\""]
    otros = [i for i in range(n - 1) if i not in set(bajas + altas + cifras + cierran + abren)]

    def fila(baja, alta, cifra, cierra, abre, otro, pares=None):
        f = np.zeros(n)
        q = p[m, :m] if pares is None else pares[:m]
        q = q / q.sum()
        f[bajas] += baja * q
        f[altas] += alta * q
        f[cifras] += cifra / 10
        f[cierran] += cierra / len(cierran)
        f[abren] += abre / len(abren)
        f[otros] += otro / len(otros)
        return f
    junto, hueco = np.zeros((n + 1, n)), np.zeros((n + 1, n))
    inicio = fila(0.62, 0.2, 0.08, 0.02, 0.05, 0.03)
    for i, c in enumerate(CLASES):
        hueco[i] = inicio
        if i in cifras:
            junto[i] = fila(0.05, 0.03, 0.7, 0.1, 0.01, 0.11)
        elif c.lower() in _LETRAS:
            q = p[_LETRAS.index(c.lower())]
            junto[i] = fila(0.9, 0.015, 0.01, 0.065, 0.002, 0.008, q) if c.islower() else fila(0.6, 0.3, 0.02, 0.06, 0.005, 0.015, q)
        elif i in abren:
            junto[i] = fila(0.4, 0.5, 0.06, 0.0, 0.03, 0.01)
        else:
            junto[i] = fila(0.35, 0.15, 0.15, 0.2, 0.05, 0.1)
    junto[n] = hueco[n] = fila(0.35, 0.4, 0.1, 0.02, 0.1, 0.03)
    orden = "abcdefghijklmnñopqrstuvwxyz"
    sigue = np.zeros((n + 1, n))
    for i, c in enumerate(CLASES[:-1]):
        if c.lower() in orden:
            k = orden.index(c.lower())
            for d in ([orden[k + 1]] if k < 26 else []) + (["o"] if c.lower() == "n" else []):
                sigue[i, ind[d if c.islower() else d.upper()]] += 1.0
                sigue[i, ind[d.upper() if c.islower() else d]] += 0.35       # «Aa Bb»
        elif c in "0123456789":
            sigue[i, ind[str((int(c) + 1) % 10)]] += 1.0
    igual, par = np.vstack([np.eye(n), np.zeros(n)]), np.zeros((n + 1, n))
    for i, c in enumerate(CLASES[:-1]):
        if c.swapcase() != c and c.swapcase() in ind:
            par[i, ind[c.swapcase()]] = 1.0
    nada = np.ones((n + 1, n)) / n
    a = 0.60 * junto + 0.09 * igual + 0.12 * sigue + 0.07 * par + 0.12 * nada
    b = 0.36 * hueco + 0.17 * igual + 0.24 * sigue + 0.08 * par + 0.15 * nada
    a[:, K_BASURA] = b[:, K_BASURA] = 0.02
    return np.log(a).astype(np.float32), np.log(b).astype(np.float32)


_IGUALES = str.maketrans({"“": '"', "”": '"', "«": '"', "»": '"', "‘": "'", "’": "'", "–": "-", "—": "-", "−": "-", "º": "°", "`": "´", "…": "."})


def _parejo(texto):
    """El texto sin espacios y con los signos que la red conoce."""
    return "".join(unicodedata.normalize("NFC", texto).translate(_IGUALES).split())


# ------------------------------------------------------------------ leer
# cuánto pesan la forma, el tamaño y la costumbre al decidir
P_TAMANO, P_COSTUMBRE = 0.55, 0.6
MAX_JUNTAS = 8


class Signo:
    """Un signo encontrado en la foto."""
    __slots__ = ("ch", "seguro", "otros", "caja", "ids", "renglon", "base", "xh", "desde", "hasta")

    def __init__(self, ch, seguro, otros, caja, ids, renglon, base, xh, desde=0, hasta=0):
        self.ch, self.seguro, self.otros, self.caja, self.ids, self.renglon, self.base, self.xh, self.desde, self.hasta = ch, seguro, otros, caja, ids, renglon, base, xh, desde, hasta


class _Renglon:
    """Los pedazos de un renglón, de izquierda a derecha, y los candidatos que se arman juntándolos."""

    def __init__(self, cajas, ids, pieza):
        self.c = np.asarray(cajas, float).reshape(-1, 4)      # x0, y0, x1, y1 de cada pedazo
        self.ids, self.pieza = ids, pieza                     # su etiqueta y la pieza de la que salió
        self.n = len(ids)
        self.desde, self.hasta, self.cajas = [], [], []
        self.base, self.xh, self.pend, self.xm = 0.0, 1.0, 0.0, 0.0

    def candidatos(self, xh):
        c, n = self.c, self.n
        for i in range(n):
            x0, y0, x1, y1 = c[i]
            for j in range(i, min(n, i + MAX_JUNTAS)):
                if j > i:
                    # dos pedazos separados solo pueden ser del mismo signo si están casi pegados
                    aire = c[j, 0] - x1
                    if aire > 0.42 * xh or len(set(self.pieza[i:j + 1])) > 4:
                        break
                    x0, y0, x1, y1 = min(x0, c[j, 0]), min(y0, c[j, 1]), max(x1, c[j, 2]), max(y1, c[j, 3])
                    if x1 - x0 > 3.1 * xh:
                        break
                self.desde.append(i); self.hasta.append(j + 1); self.cajas.append((x0, y0, x1, y1))
        self.cajas = np.array(self.cajas).reshape(-1, 4)
        self.desde, self.hasta = np.array(self.desde, int), np.array(self.hasta, int)

    def grupos(self):
        return [self.ids[a:b] for a, b in zip(self.desde, self.hasta)]

    def linea(self, x):
        return self.base + self.pend * (np.asarray(x) - self.xm)

    def tamanos(self, altas):
        q = self.cajas
        b = self.linea((q[:, 0] + q[:, 2]) / 2)
        return encaje((b - q[:, 1]) / self.xh, (b - q[:, 3]) / self.xh, (q[:, 2] - q[:, 0]) / self.xh, altas)


class Lectura:
    """Todo lo que se sabe de una foto. `texto`: lo que dice, si la persona lo escribió; con eso la lectura casi no se equivoca."""

    def __init__(self, gris, red: Red, texto=None):
        self.t = t = Tinta(gris)
        self.red = red
        self.et = t.et.copy()
        self.altas = _ALTAS
        self.coincide = 1.0                      # qué parte del texto que dio la persona se encontró en la hoja
        self.renglones, self.signos = [], []
        if not len(t.sirve):
            return
        cajas = t.cajas[t.sirve, :4]
        self.xh = 0.57 * t.alto
        self.inclina = self._inclinacion(cajas)
        siguiente = int(t.cajas.shape[0]) + 1
        for r in renglones(cajas, t.alto):
            c, ids, pz = [], [], []
            for i in r:
                for caja, k in self._partir(int(t.sirve[i]) + 1, cajas[i], siguiente):
                    c.append(caja); ids.append(k); pz.append(int(i))
                    siguiente = max(siguiente, k + 1)
            o = np.argsort([(b[0] + b[2]) / 2 for b in c], kind="stable")
            self.renglones.append(_Renglon([c[k] for k in o], [ids[k] for k in o], [pz[k] for k in o]))
        for r in self.renglones:
            r.candidatos(self.xh)
        img = recortes(t.oscuro, self.et, np.concatenate([r.cajas for r in self.renglones]).astype(np.int32), [g for r in self.renglones for g in r.grupos()], 255)
        p, k = red(img), 0
        for r in self.renglones:
            r.red = p[k:k + len(r.desde)]
            k += len(r.desde)
        self._medir_al_principio()
        for peso in (0.15, 0.4):
            self.signos = [s for n, r in enumerate(self.renglones) for s in self._leer(r, n, peso)]
            self._medir()
        if texto and texto.strip():
            self.signos = self._con_texto(texto)
        else:
            self.signos = [s for n, r in enumerate(self.renglones) for s in self._leer(r, n, P_TAMANO)]
            self._parejas()

    # --- pedazos ------------------------------------------------------------------------------
    def _inclinacion(self, cajas):
        """Cuánto se acuesta la letra: con esa inclinación las verticales caen todas en las mismas columnas."""
        t = self.t
        mejor, cual = -1.0, 0.0
        muestras = []
        for i in np.argsort(-(cajas[:, 3] - cajas[:, 1]))[:60]:
            x0, y0, x1, y1 = cajas[i]
            if y1 - y0 < 0.6 * t.alto or y1 - y0 > 2 * t.alto:
                continue
            ys, xs = np.nonzero(t.et[y0:y1, x0:x1] == t.sirve[i] + 1)
            muestras.append((xs.astype(np.float32), ys - (y1 - y0) / 2))
        for s in np.arange(-0.4, 0.81, 0.1):
            v = 0.0
            for xs, ys in muestras:
                h = np.bincount((xs + s * ys - (xs + s * ys).min()).astype(int))
                v += float((h.astype(float) ** 2).sum()) / max(len(xs), 1) ** 1.5
            v *= 1 - 0.12 * abs(s)
            if v > mejor:
                mejor, cual = v, float(s)
        return cual

    def _partir(self, etiqueta, caja, nueva):
        """Una pieza ancha puede ser dos letras pegadas: se corta donde solo la cruza un trazo. Partirla no obliga a nada, los
        pedazos se vuelven a juntar si juntos son una letra."""
        x0, y0, x1, y1 = (int(v) for v in caja)
        xh, pluma = self.xh, self.t.pluma
        if x1 - x0 < 0.95 * xh or y1 - y0 < 0.5 * xh:
            return [(caja, etiqueta)]
        z = self.et[y0:y1, x0:x1]
        ys, xs = np.nonzero(z == etiqueta)
        u = (xs + self.inclina * (ys - (y1 - y0) / 2)).astype(int)
        u -= u.min()
        h = np.convolve(np.bincount(u).astype(float), np.ones(3) / 3, mode="same")
        orilla, sep = max(3, int(0.2 * xh)), max(3, int(0.24 * xh))
        dentro = np.arange(orilla, len(h) - orilla)
        bajo = [i for i in dentro if h[i] <= 1.55 * pluma and h[i] <= h[max(0, i - 2):i + 3].min() + 0.35]
        cortes = []
        for i in sorted(bajo, key=lambda i: (round(h[i] / max(0.25 * pluma, 1)), abs(i - len(h) / 2))):
            if all(abs(i - j) >= sep for j in cortes):
                cortes.append(i)
            if len(cortes) >= min(5, int((x1 - x0) / (0.55 * xh))):
                break
        if not cortes:
            return [(caja, etiqueta)]
        cual = np.searchsorted(np.sort(cortes), u, side="right")
        res = []
        for k in range(len(cortes) + 1):
            m = cual == k
            if m.sum() < 0.3 * pluma * pluma:
                continue
            e = etiqueta if k == 0 else nueva + len(res)
            z[ys[m], xs[m]] = e
            res.append(((x0 + int(xs[m].min()), y0 + int(ys[m].min()), x0 + int(xs[m].max()) + 1, y0 + int(ys[m].max()) + 1), e))
        return res

    # --- medidas de la letra --------------------------------------------------------------------
    def _medir_al_principio(self):
        for r in self.renglones:
            g = r.c[(r.c[:, 3] - r.c[:, 1]) > 0.45 * self.xh]
            g = g if len(g) else r.c
            r.base, r.xh, r.xm = float(np.median(g[:, 3])), self.xh, float(np.mean(g[:, [0, 2]]))

    def _medir(self):
        """Altura de la «a», línea base e inclinación de cada renglón, a partir de las letras que no dejan duda."""
        ind = {c: i for i, c in enumerate(CLASES)}
        por = {}
        for s in self.signos:
            if _SEGUROS[ind.get(s.ch, K_BASURA)] and s.seguro > 0.55:
                por.setdefault(s.renglon, []).append(s)
        todos = [s for l in por.values() for s in l]
        if len(todos) < 3:
            return
        espera = lambda s: (GEO[ind[s.ch], 0] * (self.altas / _ALTAS if _ES_ALTA[ind[s.ch]] else 1.0), GEO[ind[s.ch], 1])
        for _ in range(3):
            v = [(s.caja[3] - s.caja[1]) / (espera(s)[0] - espera(s)[1]) for s in todos]
            self.xh = float(np.median(v))
            a = [(s.caja[3] - s.caja[1]) / self.xh for s in todos if _ES_ALTA[ind[s.ch]]]
            self.altas = float(np.clip((sum(a) + 3 * _ALTAS) / (len(a) + 3) if len(a) < 5 else np.median(a), 1.3, 2.6))
        pend = []
        for n, l in por.items():
            if len(l) >= 5:
                x = np.array([(s.caja[0] + s.caja[2]) / 2 for s in l])
                y = np.array([s.caja[3] + espera(s)[1] * self.xh for s in l])
                dx, dy = np.subtract.outer(x, x), np.subtract.outer(y, y)
                m = dx > 1.5 * self.xh
                if m.any():
                    pend.append((float(np.median(dy[m] / dx[m])), len(l)))
        p = sum(a * b for a, b in pend) / sum(b for _, b in pend) if pend else 0.0
        for n, r in enumerate(self.renglones):
            l = por.get(n, [])
            r.pend, r.xm = p, float(np.mean(r.c[:, [0, 2]]))
            r.xh = self.xh
            if len(l) >= 6:
                v = float(np.median([(s.caja[3] - s.caja[1]) / (espera(s)[0] - espera(s)[1]) for s in l]))
                r.xh = float(np.clip(v, 0.75 * self.xh, 1.35 * self.xh))
            if l:
                r.base = float(np.median([s.caja[3] + espera(s)[1] * r.xh - p * ((s.caja[0] + s.caja[2]) / 2 - r.xm) for s in l]))
            else:
                g = r.c[(r.c[:, 3] - r.c[:, 1]) > 0.45 * self.xh]
                g = g if len(g) else r.c
                r.base = float(np.median(g[:, 3] - p * ((g[:, 0] + g[:, 2]) / 2 - r.xm)))

    # --- decidir ----------------------------------------------------------------------------------
    def _notas(self, r, peso):
        """Qué tan bueno es cada signo para cada candidato. Cuentan más los candidatos que explican más tinta: si no, convendría
        leer todo como pocas letras enormes."""
        forma, tam = np.maximum(r.red, -14.0), r.tamanos(self.altas)
        a, b = forma[:, _MIN], forma[:, _MAY]
        juntas, d = np.logaddexp(a, b), P_FORMA_GEMELA * (a - b) + P_TAMANO_GEMELA * peso * (tam[:, _MIN] - tam[:, _MAY])
        forma[:, _MIN], forma[:, _MAY] = juntas - np.logaddexp(0, -d), juntas - np.logaddexp(0, d)
        s = forma + peso * tam
        s[:, _RAROS] -= 1.6                      # una «x» casi nunca es un «por», ni una «i» un «¡»; donde sí lo son, lo dicen los vecinos
        s[:, K_BASURA] = r.red[:, K_BASURA] - 3.2
        ancho = np.clip((r.cajas[:, 2] - r.cajas[:, 0]) / r.xh, 0.25, 2.2)
        varias = np.array([len(set(r.pieza[a:b])) for a, b in zip(r.desde, r.hasta)])
        return s * (0.62 + 0.38 * ancho)[:, None] - 0.35 * (varias - 1)[:, None]

    @staticmethod
    def _huecos(r):
        """Entre cada pedazo y el anterior, qué tanto parece cambio de palabra (0 a 1)."""
        fin = np.maximum.accumulate(r.c[:, 2])
        aire = np.concatenate([[9.0], (r.c[1:, 0] - fin[:-1]) / r.xh])
        return np.clip((aire - 0.42) / 0.4, 0, 1)

    def _leer(self, r, num, peso):
        nota, hueco = self._notas(r, peso), self._huecos(r)
        n, C = r.n, len(CLASES)
        mejor = np.full((n + 1, C + 1), -1e9, np.float32)
        mejor[0, C] = 0
        por, antes = np.full((n + 1, C), -1, np.int32), np.full((n + 1, C), -1, np.int32)
        sale = [np.flatnonzero(r.desde == i) for i in range(n)]
        for i in range(n):
            if mejor[i].max() < -1e8:
                continue
            liga = P_COSTUMBRE * ((1 - hueco[i]) * JUNTO + hueco[i] * HUECO)
            m = mejor[i][:, None] + liga
            de = m.argmax(axis=0)
            m = m[de, np.arange(C)]
            for k in sale[i]:
                j, v = r.hasta[k], m + nota[k]
                gana = v > mejor[j, :C]
                mejor[j, :C][gana] = v[gana]
                por[j][gana], antes[j][gana] = k, de[gana]
        camino, j, c = [], n, int(mejor[n, :C].argmax())
        while j > 0:
            k = int(por[j, c])
            camino.append((k, c))
            c, j = int(antes[j, c]), int(r.desde[k])
        camino.reverse()
        return [self._signo(r, num, nota, hueco, k, c, camino[q - 1][1] if q else C, camino[q + 1] if q + 1 < len(camino) else None)
                for q, (k, c) in enumerate(camino) if c != K_BASURA]

    def _parejas(self):
        """En una hoja escrita «Aa Bb Cc», las parejas que se leyeron «CC» o «cc» también son «Cc»: la primera, la mayúscula."""
        dobles, l = [], self.signos
        # una letra repetida muchas veces seguidas es siempre la misma: decide la mayoría
        i = 0
        while i < len(l):
            j = i
            while j < len(l) and l[j].renglon == l[i].renglon and l[j].ch.lower() == l[i].ch.lower():
                j += 1
            altas = sum(s.ch != s.ch.lower() for s in l[i:j])
            if j - i >= 3 and 0 < altas < j - i and 2 * altas != j - i:
                for s in l[i:j]:
                    ch = s.ch.upper() if 2 * altas > j - i else s.ch.lower()
                    if s.ch != ch:
                        s.otros, s.ch, s.seguro = [s.ch] + [o for o in s.otros if o != ch][:3], ch, max(s.seguro, 0.62)
            i = j
        for i in range(len(l) - 1):
            a, b = l[i], l[i + 1]
            igual = lambda j: 0 <= j < len(l) and l[j].renglon == a.renglon and l[j].ch.lower() == a.ch.lower()
            if a.ch.lower() != a.ch.upper() and igual(i + 1) and not igual(i - 1) and not igual(i + 2):
                dobles.append((a, b))
        for primero in (str.upper, str.lower):
            bien = [(a, b) for a, b in dobles if a.ch == primero(a.ch) and b.ch != a.ch]
            if len(bien) < 4 or 2 * len(bien) < len(dobles):
                continue
            for a, b in dobles:
                if a.ch == b.ch:
                    grande, chica = (a, b) if primero is str.upper else (b, a)
                    claro = grande.caja[3] - grande.caja[1] > 1.04 * (chica.caja[3] - chica.caja[1])
                    for s, ch in ((grande, a.ch.upper()), (chica, a.ch.lower())):
                        if s.ch != ch:
                            s.otros, s.ch = [s.ch] + [o for o in s.otros if o != ch][:3], ch
                        s.seguro = max(s.seguro, 0.7) if claro else min(s.seguro, 0.55)

    def _con_texto(self, texto):
        """La mejor manera de repartir lo que la persona dijo que está escrito entre los pedazos de la hoja. Puede faltar o sobrar
        algo: una letra que no se escribió, un tachón."""
        ind = {c: i for i, c in enumerate(CLASES)}
        dicho = [ind[c] for c in _parejo(texto) if c in ind]
        libre = lambda: [s for n, r in enumerate(self.renglones) for s in self._leer(r, n, P_TAMANO)]
        if len(dicho) < 2:
            return libre()
        N_, T_, FALTA, SOBRA = sum(r.n for r in self.renglones), len(dicho), 7.5, 4.0
        t = np.array(dicho)
        S = np.full((N_ + 1, T_ + 1), -1e9, np.float32)
        S[0, 0] = 0
        por = np.full((N_ + 1, T_ + 1), -9, np.int32)         # candidato con el que se llegó; -1 letra que no está; -2 pedazo que sobra
        rampa = FALTA * np.arange(T_ + 1, dtype=np.float32)
        i, dueno, notas = 0, [], []
        for num, r in enumerate(self.renglones):
            nota = self._notas(r, P_TAMANO)
            notas.append(nota)
            for a in range(r.n):
                q = np.maximum.accumulate(S[i] + rampa) - rampa
                salto = q > S[i] + 1e-3
                S[i][salto], por[i][salto] = q[salto], -1
                for k in np.flatnonzero(r.desde == a):
                    j = i + int(r.hasta[k]) - a
                    v = S[i, :-1] + nota[k][t]
                    gana = v > S[j, 1:]
                    S[j, 1:][gana] = v[gana]
                    por[j, 1:][gana] = len(dueno) + k
                c = r.c[a]
                v = S[i] - SOBRA * float(np.clip(max(c[2] - c[0], c[3] - c[1]) / r.xh, 0.15, 1.5))
                gana = v > S[i + 1]
                S[i + 1][gana], por[i + 1][gana] = v[gana], -2
                i += 1
            dueno += [(num, k) for k in range(len(r.desde))]
        q = np.maximum.accumulate(S[i] + rampa) - rampa
        por[i][q > S[i] + 1e-3] = -1
        sale, j = [], T_
        while i > 0 or j > 0:
            q = int(por[i, j])
            if q == -1:
                j -= 1
            elif q == -2:
                i -= 1
            elif q >= 0:
                num, k = dueno[q]
                r = self.renglones[num]
                sale.append((num, k, dicho[j - 1]))
                i, j = i - int(r.hasta[k] - r.desde[k]), j - 1
            else:
                break
        sale.reverse()
        # cuántas letras se parecen de verdad a lo que les tocó: con un texto equivocado también se acomodan todas, pero a la fuerza
        def parecida(num, k, c):
            f = self.renglones[num].red[k]
            return max(f[c], f[_OTRA[c]]) > f.max() - 4.0
        self.coincide = sum(parecida(*q) for q in sale) / max(T_, 1)
        if self.coincide < 0.8:                                # la foto dice otra cosa: mejor leerla sin ayuda
            return libre()
        res = []
        for num, k, c in sale:
            v = notas[num][k].copy()
            v[c] += 6.0
            p = np.exp(v - v.max())
            p /= p.sum()
            r = self.renglones[num]
            x = r.cajas[k]
            otros = [CLASES[q] for q in np.argsort(-p)[:5] if q != c and q != K_BASURA][:4]
            res.append(Signo(CLASES[c], float(p[c]) * float(np.clip(1.3 + 0.12 * float(r.red[k, c]), 0.1, 1.0)), otros, tuple(int(q) for q in x), list(r.ids[r.desde[k]:r.hasta[k]]), num,
                             float(r.linea((x[0] + x[2]) / 2)), r.xh, int(r.desde[k]), int(r.hasta[k])))
        # lo que está en la hoja y no en el texto suele ser un tachón; si son varias letras seguidas y claras, es que faltó decirlo
        for num, r in enumerate(self.renglones):
            ya = {i for s in res if s.renglon == num for i in range(s.desde, s.hasta)}
            if r.n - len(ya) >= 4:
                de_mas = [s for s in self._leer(r, num, P_TAMANO) if not ya & set(range(s.desde, s.hasta))]
                if len(de_mas) >= 4 and np.mean([s.seguro for s in de_mas]) > 0.7:
                    res += de_mas
        return sorted(res, key=lambda s: (s.renglon, s.caja[0]))

    def _signo(self, r, num, nota, hueco, k, c, previo, siguiente):
        """El signo elegido, con las otras posibilidades y qué tan claro quedó."""
        i, j = int(r.desde[k]), int(r.hasta[k])
        v = nota[k] + P_COSTUMBRE * ((1 - hueco[i]) * JUNTO[previo] + hueco[i] * HUECO[previo])
        if siguiente is not None:
            v = v + P_COSTUMBRE * ((1 - hueco[j]) * JUNTO[:-1, siguiente[1]] + hueco[j] * HUECO[:-1, siguiente[1]])
        p = np.exp(v - v.max())
        p /= p.sum()
        orden = [int(q) for q in np.argsort(-p)[:5] if q != K_BASURA]
        # que la forma se parezca de verdad: con una mancha rara lo menos malo no es seguro
        parecido = float(np.exp(min(0.0, float(r.red[k, c] - r.red[k].max()) * 0.5)) * np.clip(1.15 + 0.12 * float(r.red[k, c]), 0.2, 1.0))
        x = r.cajas[k]
        return Signo(CLASES[c], float(p[c]) * parecido, [CLASES[q] for q in orden if q != c][:4], tuple(int(q) for q in x), list(r.ids[i:j]), num,
                     float(r.linea((x[0] + x[2]) / 2)), r.xh, i, j)


_c = _costumbre()
JUNTO, HUECO = _c[0], _c[1]
del _c


# ------------------------------------------------------------------ del papel a la tipografía
_CON_OJO = set("abdegopq0689ADOPQRB@&áéó")
_CON_MARCA = {"á": ("a", "´"), "é": ("e", "´"), "í": ("i", "´"), "ó": ("o", "´"), "ú": ("u", "´"), "Á": ("A", "´"), "É": ("E", "´"), "Í": ("I", "´"), "Ó": ("O", "´"), "Ú": ("U", "´"),
              "ñ": ("n", "~"), "Ñ": ("N", "~")}


def con_marca(ch, trazos):
    """De una letra con acento o virgulilla también salen la marca sola y, menos la «i», la letra sola: {signo: trazos}."""
    if ch not in _CON_MARCA or len(trazos) < 2:
        return {}
    base, marca = _CON_MARCA[ch]
    cuerpo = max(trazos, key=lambda t: float(np.hypot(*np.diff(t[:, :2], axis=0).T).sum()))
    techo = float(cuerpo[:, 1].min())
    alto = max(float(np.ptp(cuerpo[:, 1])), 0.3)
    arriba = [t for t in trazos if t is not cuerpo and float(t[:, 1].max()) < techo + 0.12 * alto]
    abajo = [t for t in trazos if not any(t is a for a in arriba)]
    largo = sum(float(np.hypot(*np.diff(t[:, :2], axis=0).T).sum()) for t in arriba)
    if not arriba or largo < 0.12:
        return {}
    return {marca: arriba} | ({} if base in "iI" else {base: abajo})


_ABIERTAS: dict = {}


def abrir_red():
    if "red" not in _ABIERTAS:
        _ABIERTAS["red"] = Red(Path(__file__).resolve().parent / "letras.bin")
    return _ABIERTAS["red"]


def leer_foto(ruta, texto="") -> Lectura:
    """Lee un archivo de imagen ya recortado y derecho."""
    im = Image.open(ruta).convert("L")
    if max(im.size) > LADO_FOTO:
        im.thumbnail((LADO_FOTO, LADO_FOTO), Image.LANCZOS)
    return Lectura(np.asarray(im), abrir_red(), texto)


class Resumen:
    """Lo que se conserva de una foto ya leída: cada signo con su recorte y sus medidas. La foto se suelta."""

    def __init__(self, l: Lectura):
        self.signos, self.pluma, self.coincide = l.signos, l.t.pluma, l.coincide
        self.alto, self.ancho = l.t.oscuro.shape
        self.tinta = []
        for s in l.signos:
            x0, y0, x1, y1 = s.caja
            self.tinta.append(np.where(np.isin(l.et[y0:y1, x0:x1], np.array(s.ids)), l.t.oscuro[y0:y1, x0:x1], 0).astype(np.uint8))

    def cuadros(self, lado):
        """Todos los recortes en cuadros de lado x lado, a la misma escala dentro de cada renglón. Un byte por punto."""
        sale = np.zeros((len(self.signos), lado, lado), np.uint8)
        for k, (s, m) in enumerate(zip(self.signos, self.tinta)):
            z = min((lado - 8) / max(m.shape), (lado - 8) / max(2.4 * s.xh, 1))
            h, w = max(1, round(m.shape[0] * z)), max(1, round(m.shape[1] * z))
            q = np.asarray(Image.fromarray(m).resize((w, h), Image.LANCZOS if z < 1 else Image.BICUBIC))
            y, x = (lado - h) // 2, (lado - w) // 2
            sale[k, y:y + h, x:x + w] = q
        return sale

    def trazos(self, k, ch):
        """Los trazos del signo k leído como `ch`, y los que de paso salen de él (el acento de una «á»)."""
        import vectorizar as V
        s, r = self.signos[k], self.pluma / 2
        res = []
        for t in V.vectorizar(self.tinta[k], r, ch in _CON_OJO):
            q = np.empty((len(t), 4))
            q[:, 0], q[:, 1] = t[:, 0] / s.xh, (t[:, 1] + s.caja[1] - s.base) / s.xh
            q[:, 2], q[:, 3] = np.clip(t[:, 2] / r, 0.6, 1.6), 0
            res.append(q)
        return {ch: res} | con_marca(ch, res) if res else {}
