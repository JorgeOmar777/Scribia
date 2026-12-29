"""Una tipografía de TypeFlow como archivo de fuente (.ttf), para usarla en otros programas.

Dentro no hay imágenes: cada signo es un contorno de curvas. El contorno sale de los trazos de la persona y del grosor de la
pluma: se calcula a qué distancia está cada punto del plano de la línea del trazo y se sigue la orilla donde esa distancia es
la mitad del grosor. Así los cruces y las vueltas quedan unidos en una sola figura, como los espera cualquier programa.

Lleva las medidas de la letra (línea base, altura de la «a» y de las mayúsculas, lo que baja la «g»), el acercamiento entre
pares como «To» o «AV» (tabla GPOS) y todas las versiones de cada signo, que se turnan solas al escribir (tabla GSUB,
«calt») en los programas que admiten alternativas contextuales.

La cursiva sale enlazada. En una fuente no se puede trazar una unión distinta para cada pareja, como hace la app, así que
todas las letras terminan y empiezan en un mismo punto de paso, a la misma altura y con la misma dirección: cualquiera
enlaza con cualquiera. Hay dos puntos de paso, uno abajo y otro arriba para lo que sigue a una «o», una «b», una «v» o una
«w», y una forma aparte para empezar palabra. En los programas que no usan alternativas contextuales, esas cuatro letras
salen en una forma que baja hasta el paso de abajo: la palabra nunca se corta.

Fuera de TypeFlow no hay grafito ni presión: es la forma de la letra con una pluma pareja.
"""
from __future__ import annotations

import math
import random
import struct
import time
import unicodedata

import numpy as np

import cursiva as C
import escribir as W
import trazos as T

EM = 1000
CAP = 700                      # altura de una mayúscula
PLUMA = 0.050 * CAP            # radio de la punta
PASO = 4.0                     # unidades por punto de la rejilla donde se busca la orilla
TOLERANCIA = 0.8               # cuánto puede apartarse el contorno simplificado
SEPARACION = 0.12 * CAP        # aire entre letra y letra, el mismo que deja la app
_IGUALES = {ord(a): b for a, b in zip("º–—−“”‘’«»·´", "°---\"\"''\"\".'")}
SIGNOS = ("abcdefghijklmnñopqrstuvwxyzáéíóúüABCDEFGHIJKLMNÑOPQRSTUVWXYZÁÉÍÓÚÜ0123456789.,;:¿?¡!()\"'-_/+=*%@#$€&<>[]{}|~°×÷√π≠≤≥±∞")


# ------------------------------------------------------------------ de trazos a contornos
def _campo(trazos, x0, y0, w, h):
    """Qué tan adentro de la tinta está cada punto de la rejilla (positivo: adentro), en unidades de la fuente."""
    f = np.full((h, w), -4 * PASO, np.float32)
    for xy, r in trazos:
        if len(xy) == 1:
            xy, r = np.repeat(xy, 2, axis=0), np.repeat(r, 2)
        for a, b, ra, rb in zip(xy[:-1], xy[1:], r[:-1], r[1:]):
            m = max(ra, rb) + 3 * PASO
            i0, i1 = max(0, int((min(a[0], b[0]) - m - x0) / PASO)), min(w, int((max(a[0], b[0]) + m - x0) / PASO) + 2)
            j0, j1 = max(0, int((min(a[1], b[1]) - m - y0) / PASO)), min(h, int((max(a[1], b[1]) + m - y0) / PASO) + 2)
            if i0 >= i1 or j0 >= j1:
                continue
            px = (x0 + PASO * np.arange(i0, i1, dtype=np.float32))[None, :] - a[0]
            py = (y0 + PASO * np.arange(j0, j1, dtype=np.float32))[:, None] - a[1]
            dx, dy = float(b[0] - a[0]), float(b[1] - a[1])
            l2 = dx * dx + dy * dy
            t = np.minimum(np.maximum((px * dx + py * dy) / l2, 0), 1) if l2 > 1e-6 else 0.0
            d = (ra + (rb - ra) * t) - np.hypot(px - t * dx, py - t * dy)
            np.maximum(f[j0:j1, i0:i1], d, out=f[j0:j1, i0:i1])
    return f


# de qué lado a qué lado de la celda pasa la orilla, con la tinta a la izquierda del recorrido. Lados: 0 abajo, 1 derecha, 2 arriba, 3 izquierda
_PASA = {1: ((0, 3),), 2: ((1, 0),), 3: ((1, 3),), 4: ((2, 1),), 5: ((0, 3), (2, 1)), 6: ((2, 0),), 7: ((2, 3),),
         8: ((3, 2),), 9: ((0, 2),), 10: ((1, 0), (3, 2)), 11: ((1, 2),), 12: ((3, 1),), 13: ((0, 1),), 14: ((3, 0),)}


def _orillas(f):
    """Curvas de nivel cero de un campo: lista de (n, 2) en puntos de la rejilla, cerradas, con el interior siempre del mismo lado."""
    d = f > 0
    c = (d[:-1, :-1] * 1 + d[:-1, 1:] * 2 + d[1:, 1:] * 4 + d[1:, :-1] * 8).astype(np.uint8)
    h, w = f.shape
    sigue = {}
    for j, i in zip(*(v.tolist() for v in np.nonzero((c > 0) & (c < 15)))):
        # cada lado de una celda tiene un número propio, que comparte con la celda de junto
        lado = ((j * w + i) * 2, (j * w + i + 1) * 2 + 1, ((j + 1) * w + i) * 2, (j * w + i) * 2 + 1)
        for a, b in _PASA[int(c[j, i])]:
            sigue[lado[a]] = lado[b]
    curvas = []
    while sigue:
        ini, k = next(iter(sigue.items()))
        del sigue[ini]
        vuelta = [ini]
        while k != ini and k in sigue:
            vuelta.append(k)
            k = sigue.pop(k)
        e = np.array(vuelta)
        j, i, vert = (e // 2) // w, (e // 2) % w, e % 2
        v0 = f[j, i]
        v1 = f[j + vert, i + 1 - vert]
        t = v0 / np.where(np.abs(v0 - v1) < 1e-9, 1, v0 - v1)
        curvas.append(np.stack([i + (1 - vert) * t, j + vert * t], axis=1))
    return curvas


def _simplificar(p, tol):
    """Quita los puntos que no hacen falta (Douglas-Peucker) de una curva cerrada."""
    n = len(p)
    if n < 6:
        return p
    a = int(np.argmin(p[:, 0]))
    p = np.roll(p, -a, axis=0)
    b = int(np.argmax(np.hypot(*(p - p[0]).T)))
    q = np.vstack([p, p[:1]])
    deja = np.zeros(n + 1, bool)
    deja[[0, b, n]] = True
    pila = [(0, b), (b, n)]
    while pila:
        i, j = pila.pop()
        if j - i < 2:
            continue
        v = q[j] - q[i]
        l = math.hypot(*v)
        r = q[i + 1:j] - q[i]
        d = np.abs(r[:, 0] * v[1] - r[:, 1] * v[0]) / l if l > 1e-9 else np.hypot(r[:, 0], r[:, 1])
        k = int(np.argmax(d))
        if d[k] > tol:
            deja[i + 1 + k] = True
            pila += [(i, i + 1 + k), (i + 1 + k, j)]
    return q[:-1][deja[:-1]]


def _aligerar(xy, r, tol=0.5):
    """Los mismos trazos con menos puntos: donde va derecho basta con los extremos."""
    n = len(xy)
    if n < 4:
        return xy, r
    deja = np.zeros(n, bool)
    deja[[0, n - 1]] = True
    pila = [(0, n - 1)]
    while pila:
        i, j = pila.pop()
        if j - i < 2:
            continue
        v, q = xy[j] - xy[i], xy[i + 1:j] - xy[i]
        l2 = float(v @ v)
        t = np.clip(q @ v / l2, 0, 1) if l2 > 1e-9 else np.zeros(len(q))
        d = np.hypot(*(q - t[:, None] * v).T) + 0.6 * np.abs(r[i + 1:j] - (r[i] + (r[j] - r[i]) * t))
        k = int(np.argmax(d))
        if d[k] > tol:
            deja[i + 1 + k] = True
            pila += [(i, i + 1 + k), (i + 1 + k, j)]
    return xy[deja], r[deja]


def contornos(trazos):
    """trazos: [(puntos en unidades con y hacia arriba, radio en cada punto)]. Devuelve los contornos de TrueType: cada uno (n, 2) de
    puntos de control de una curva cuadrática, con los exteriores en el sentido del reloj."""
    trazos = [_aligerar(xy, r) for xy, r in trazos if len(xy)]
    if not trazos:
        return []
    m = max(float(r.max()) for _, r in trazos) + 3 * PASO
    todo = np.concatenate([xy for xy, _ in trazos])
    x0, y0 = todo[:, 0].min() - m, todo[:, 1].min() - m
    w, h = int((todo[:, 0].max() + m - x0) / PASO) + 2, int((todo[:, 1].max() + m - y0) / PASO) + 2
    res = []
    for c in _orillas(_campo(trazos, x0, y0, w, h)):
        p = c * PASO + [x0, y0]
        area = 0.5 * float(np.sum(p[:, 0] * np.roll(p[:, 1], -1) - np.roll(p[:, 0], -1) * p[:, 1]))
        if abs(area) < 60:                                        # un huequito que no llegaría a verse
            continue
        q = _simplificar(p, TOLERANCIA)
        if len(q) >= 3:
            res.append(q[::-1])
    return res


# ------------------------------------------------------------------ los signos de una tipografía
def _a_unidades(ts, k, x):
    """Trazos de una muestra (y hacia abajo, línea base en cero) en unidades de la fuente."""
    sale = []
    for t in ts:
        q = T.remuestrear(t, 1.6)
        q = T.suavizar(q, 1.2) if len(q) > 6 else q
        sale.append((np.stack([q[:, 0] * k + x, -q[:, 1] * k], axis=1).astype(np.float64), np.clip(q[:, 3], 0.7, 2.0).astype(np.float64) * PLUMA))
    return sale


def _versiones(e: W.Escritor, ch, tope):
    """Las formas de un signo: [(trazos en unidades, avance, lados)]. Con la escala y la línea base de la app."""
    g = e.g
    s = W.P.L.slug(ch) if W.P.L.tiene_slug(ch) else None
    n = len(g.m.get(s, [])) if s and g.m.get(s) else 0
    if not n and ch in W.P.ACENTOS:
        n = len(g.m.get(W.P.L.slug(W.P.ACENTOS[ch][0]), []))
    if not n and g.respaldo is not None:
        n = 5
    res, vistas = [], set()
    rng = random.Random(11)
    k = CAP / g.cap
    for _ in range(min(max(n, 1), tope) * 3):
        m = g.caracter(ch, rng)
        if m is None:
            break
        firma = round(float(sum(t[:, :2].sum() for t in m.trazos)), 1)
        if firma in vistas:
            continue
        vistas.add(firma)
        ts = T.mover(m.trazos, 0, -m.base)
        lados = e._lados(T.transformar(ts, e.cap / g.cap), m.w * e.cap / g.cap) if ch.isalpha() else None
        res.append((_a_unidades(ts, k, SEPARACION / 2), m.w * k + SEPARACION, lados))
        if len(res) >= min(max(n, 1), tope):
            break
    return res


# ------------------------------------------------------------------ cursiva: letras que se enlazan solas
class _Paso:
    """Lo que hay del otro lado de un punto de paso: una rayita en la dirección en la que se cruza."""

    def __init__(self, alto, grados, llega):
        d = np.array([math.cos(math.radians(grados)), -math.sin(math.radians(grados))])
        s = np.linspace(-7 * C.PASO, 0, 8) if llega else np.linspace(0, 7 * C.PASO, 8)
        self.rec = T.trazo(np.array([0.0, -alto]) + s[:, None] * d)
        self.valle, self.cima, self.tope = 7 if llega else 0, 0, 0


class _Enlazada:
    """Las letras de una cursiva, cortadas en los puntos de paso."""

    def __init__(self, e: W.Escritor):
        self.e = e
        self.cur = W._cursiva_de(e.g)
        self.cur.separacion = 1.0
        self.xh = C.XH * self.cur.k_modelo
        self.k = 0.54 * CAP / self.xh                      # la misma proporción que en la hoja: la cursiva se mide por la «a»
        fin = [-float(f.rec[-1, 1]) for ch in "acdehiklmntu" for f in (self.cur.formas.get(ch) or self.cur._del_modelo(ch) or []) if f.valle < len(f.rec) - 3]
        self.bajo = float(np.clip(np.median(fin) if fin else 0.4 * self.xh, 0.28 * self.xh, 0.55 * self.xh))
        self.alto = 0.80 * self.xh
        self.pasos = {False: (self.bajo, 52.0), True: (self.alto, 24.0)}
        self.rng = random.Random(11)

    def _sale_arriba(self, f):
        return -float(f.rec[f.valle, 1]) > 0.45 * self.xh

    def _salida(self, f, siempre_abajo=False):
        """(último punto propio de la letra, curva hasta el punto de paso, x del punto de paso).
        siempre_abajo: una «o» que baja hasta el paso común, para los programas que no conocen las formas alternativas."""
        arriba, r = self._sale_arriba(f), f.rec
        alto, g = self.pasos[arriba and not siempre_abajo]
        fin, v = r[-1], r[f.valle]
        if arriba:
            x = float(v[0]) + 0.42 * float(fin[0] - v[0]) + (0.40 if siempre_abajo else 0.24) * self.xh
        else:
            sube = np.flatnonzero(-r[f.valle:, 1] >= alto)
            x = float(r[f.valle + sube[0], 0]) if len(sube) else float(fin[0]) + max(0.0, alto + float(fin[1])) / math.tan(math.radians(g)) + 0.04 * self.xh
            cuerpo = r[(-r[:, 1] > 0.1 * self.xh) & (-r[:, 1] < 0.9 * self.xh), 0]
            x = max(x, float(cuerpo.max()) + 0.02 * self.xh if len(cuerpo) else x, float(v[0]) + 0.18 * self.xh)
        i, _, q = C._bezier(f, _Paso(alto, g, False), x)
        return i, np.vstack([q, [[x, -alto]]]), x

    def _llegada(self, f, arriba):
        """(primer punto propio de la letra, curva desde el punto de paso, cuánto se recorre la letra para que ese punto quede en x = 0)."""
        alto, g = self.pasos[arriba]
        r = f.rec
        if arriba:
            dx = 0.20 * self.xh - float(r[f.tope, 0])
        elif f.cima < 3 or -float(r[0, 1]) > alto:
            dx = 0.42 * self.xh - float(r[f.cima, 0])
        else:
            dx = -float(r[int(np.flatnonzero(-r[:f.cima + 1, 1] >= alto)[0]), 0])
        # la panza de una «e» o una «a» queda a la izquierda de donde llega la subida: que no se encime con la letra anterior
        panza = r[f.tope:f.valle + 1]
        panza = panza[(-panza[:, 1] > 0.08 * self.xh) & (-panza[:, 1] < 0.92 * self.xh), 0]
        if len(panza):
            dx = max(dx, 0.10 * self.xh - float(panza.min()))
        a = _Paso(alto, g, True)
        _, j, q = C._bezier(a, f, dx)
        return j, np.vstack([[[0.0, -alto]], q]), dx

    def _trazos(self, f, ch, llega, dx, rec):
        """Todo lo que lleva la letra: lo que va antes, el recorrido que enlaza y al final puntos, rayas y acentos."""
        mueve = np.array([dx, 0, 0, 0], np.float32)
        ts = [t + mueve for t in f.antes] + [rec]
        con_acento = ch in W.P.ACENTOS
        if not (con_acento and f.ch in "ij"):
            ts += [t + mueve for t in f.marcas]
        if con_acento:
            ts += self.cur._acento(W.P.ACENTOS[ch][1], f, dx, self.rng)
        return ts

    def formas(self, ch, tope=5):
        """{"media": [...], "alta": [...], "inicial": [...]}, cada una con (trazos en unidades, avance, cómo termina: "", "bajo" o "alto", el aire a sus lados).
        Las que terminan arriba traen además "comun": la que baja hasta el paso de siempre."""
        letra = W.P.ACENTOS[ch][0] if ch in W.P.ACENTOS else ch
        medias, propia = self.cur.opciones(letra, "media")
        inicio, _ = self.cur.opciones(letra, "inicial")
        res, k = {}, self.k
        if not medias:
            return res, propia
        # las formas que se copiaron de palabras completas y las sueltas pueden repetirse en la lista: una vez cada una
        unicas = lambda fs: list({id(f): f for f in fs}.values())[:tope]
        medias, inicio = unicas(medias), unicas(inicio or medias)
        como = lambda f: ("alto" if self._sale_arriba(f) else "bajo") if f.enlaza_despues else ""
        termina = como(medias[0])                     # todas las versiones terminan igual: el turno no cambia el enlace
        liga = medias[0].enlaza_antes
        for nombre, fs in (("comun", (medias if liga else inicio)[:1]), ("media", medias), ("alta", medias), ("inicial", inicio)):
            if nombre in ("media", "alta") and not liga or nombre == "comun" and termina != "alto":
                continue
            for f in fs:
                if como(f) != termina:
                    continue
                j, entra, dx = self._llegada(f, nombre == "alta") if nombre != "inicial" and liga else (0, None, 0.0)
                if termina:
                    i, sale, x = self._salida(f, nombre == "comun")
                    i = max(i, j + 2)
                else:
                    i, sale, x = len(f.rec) - 1, None, 0.0
                partes = ([entra] if entra is not None else []) + [f.rec[j:i + 1, :2] + [dx, 0]] + ([sale + [dx, 0]] if sale is not None else [])
                rec = T.trazo(np.vstack(partes))
                ts = self._trazos(f, ch, entra is not None, dx, rec)
                izq = 0.0 if entra is not None else float(min(t[:, 0].min() for t in ts)) * k - SEPARACION / 2
                der = (x + dx) * k if termina else float(max(t[:, 0].max() for t in ts)) * k + SEPARACION / 2
                # las que no enlazan (una «T») y las que empiezan palabra se acercan entre sí como en la letra de molde
                aire = None
                if entra is None:
                    x0 = izq + SEPARACION / 2
                    aire = self.e._lados(T.mover(T.transformar(ts, k * self.e.cap / CAP), -x0 * self.e.cap / CAP, 0), (der - SEPARACION / 2 - x0) * self.e.cap / CAP)
                res.setdefault(nombre, []).append((_a_unidades(ts, k, -izq), der - izq, termina, aire))
        return res, propia


# ------------------------------------------------------------------ las tablas
def _glifo(cs) -> bytes:
    """Un signo en la tabla glyf. El primer punto de cada contorno está sobre la curva; los demás la jalan."""
    if not cs:
        return b""
    pts, sobre, fines = [], [], []
    for c in cs:
        q = np.vstack([(c[-1] + c[0]) / 2, c])
        pts.append(np.rint(q).astype(int))
        sobre += [1] + [0] * len(c)
        fines.append(len(sobre) - 1)
    p = np.concatenate(pts)
    x0, y0, x1, y1 = p[:, 0].min(), p[:, 1].min(), p[:, 0].max(), p[:, 1].max()
    d = np.diff(p, axis=0, prepend=np.zeros((1, 2), int))
    banderas, xs, ys = bytearray(), bytearray(), bytearray()
    for (dx, dy), s in zip(d.tolist(), sobre):
        b = s
        if dx == 0:
            b |= 0x10
        elif -256 < dx < 256:
            b |= 0x02 | (0x10 if dx > 0 else 0)
            xs.append(abs(dx))
        else:
            xs += struct.pack(">h", dx)
        if dy == 0:
            b |= 0x20
        elif -256 < dy < 256:
            b |= 0x04 | (0x20 if dy > 0 else 0)
            ys.append(abs(dy))
        else:
            ys += struct.pack(">h", dy)
        banderas.append(b)
    r = struct.pack(">hhhhh", len(cs), x0, y0, x1, y1) + struct.pack(f">{len(fines)}H", *fines) + b"\0\0" + bytes(banderas) + bytes(xs) + bytes(ys)
    return r + b"\0" * (-len(r) % 4)


def _cmap(mapa: dict) -> bytes:
    """Formato 4: tramos de caracteres seguidos cuyos signos también van seguidos."""
    tramos = []
    for u in sorted(mapa):
        if tramos and u == tramos[-1][1] + 1 and mapa[u] == mapa[tramos[-1][0]] + u - tramos[-1][0]:
            tramos[-1][1] = u
        else:
            tramos.append([u, u])
    tramos.append([0xFFFF, 0xFFFF])
    n = len(tramos)
    p = 2 ** int(math.log2(n))
    fin, ini = [b for _, b in tramos], [a for a, _ in tramos]
    delta = [(mapa[a] - a) % 65536 if a != 0xFFFF else 1 for a, _ in tramos]
    cuerpo = struct.pack(f">{n}HH{n}H{n}H{n}H", *fin, 0, *ini, *delta, *([0] * n))
    sub = struct.pack(">HHHHHHH", 4, 14 + len(cuerpo), 0, 2 * n, 2 * p, int(math.log2(p)), 2 * n - 2 * p) + cuerpo
    return struct.pack(">HH", 0, 2) + struct.pack(">HHI", 0, 3, 20) + struct.pack(">HHI", 3, 1, 20) + sub


def _cobertura(gs) -> bytes:
    gs = sorted(set(gs))
    return struct.pack(f">HH{len(gs)}H", 1, len(gs), *gs)


def _clases(pares: dict) -> bytes:
    """Definición de clases por rangos: {signo: clase}."""
    rangos = []
    for g in sorted(pares):
        if rangos and rangos[-1][1] == g - 1 and rangos[-1][2] == pares[g]:
            rangos[-1][1] = g
        else:
            rangos.append([g, g, pares[g]])
    return struct.pack(">HH", 2, len(rangos)) + b"".join(struct.pack(">HHH", *r) for r in rangos)


def _con_indices(cabeza: bytes, partes: list) -> bytes:
    """Cabecera, desplazamientos de 16 bits a cada parte y las partes."""
    i, sale = len(cabeza) + 2 * len(partes), b""
    ds = []
    for p in partes:
        ds.append(i + len(sale))
        sale += p
    return cabeza + struct.pack(f">{len(ds)}H", *ds) + sale


def _disposicion(etiqueta: bytes, consultas: list, activas: list) -> bytes:
    """Una tabla GSUB o GPOS con una sola función para todos los idiomas. activas: qué consultas usa."""
    idioma = struct.pack(">HHH", 0, 0xFFFF, 1) + struct.pack(">H", 0)
    guion = struct.pack(">HH", 4, 0) + idioma
    guiones = struct.pack(">H", 2) + b"DFLT" + struct.pack(">H", 14) + b"latn" + struct.pack(">H", 14) + guion
    funcion = struct.pack(">HH", 0, len(activas)) + struct.pack(f">{len(activas)}H", *activas)
    funciones = struct.pack(">H", 1) + etiqueta + struct.pack(">H", 8) + funcion
    lista = _con_indices(struct.pack(">H", len(consultas)), consultas)
    a, b = 10, 10 + len(guiones)
    return struct.pack(">HHHHH", 1, 0, a, b, b + len(funciones)) + guiones + funciones + lista


def _consulta(tipo, subtablas) -> bytes:
    return _con_indices(struct.pack(">HHH", tipo, 0, len(subtablas)), subtablas)


def _cambio(pares) -> bytes:
    """Sustituye un signo por otro. pares: [(de, a)]."""
    pares = sorted(pares)
    return _consulta(1, [struct.pack(">HHH", 2, 6 + 2 * len(pares), len(pares)) + struct.pack(f">{len(pares)}H", *(b for _, b in pares)) + _cobertura([a for a, _ in pares])])


def _si_viene_de(antes, aqui, cambio=None) -> bytes:
    """Regla en contexto: si justo antes hay uno de `antes` (vacío: lo que sea), a un signo de `aqui` se le aplica la consulta `cambio`, o nada."""
    a, b = _cobertura(antes) if antes else b"", _cobertura(aqui)
    i = 12 + 2 * bool(antes) + 4 * (cambio is not None)
    return struct.pack(">HH", 3, 1 if antes else 0) + (struct.pack(">H", i) if antes else b"") + struct.pack(">HHHH", 1, i + len(a), 0, 0 if cambio is None else 1) + (
        struct.pack(">HH", 0, cambio) if cambio is not None else b"") + a + b


def _alternar(versiones: dict, espacios, enlaces=None) -> bytes | None:
    """calt: después de un signo en su versión k, el siguiente sale en la k + 1. versiones: {base: [signo de cada versión]}.

    enlaces, en la cursiva: {"terminan": signos que dejan la mano lista para enlazar, "arriba": los que la dejan arriba,
    "inicial": [(forma normal, la de empezar palabra)], "alta": [(forma normal, la que sigue a uno que termina arriba)],
    "comun": [(la que enlaza con cualquiera sin reglas, la normal)]}.
    """
    total = max((len(v) for v in versiones.values()), default=1)
    cambios, cadena = [], []
    antes_del_turno, directas = [], []
    if enlaces:
        cambios += [_cambio(enlaces["inicial"]), _cambio(enlaces["alta"])]
        if enlaces["comun"]:
            directas = [len(cambios)]
            cambios.append(_cambio(enlaces["comun"]))
        normal = [a for a, _ in enlaces["inicial"]]
        antes_del_turno = [_consulta(6, [_si_viene_de(enlaces["terminan"], normal), _si_viene_de([], normal, 0)]),
                           _consulta(6, [_si_viene_de(enlaces["arriba"], normal, 1)])]
    elif total < 2:
        return None
    n0 = len(cambios)
    base = [v[0] for v in versiones.values()]
    for k in range(1, total):
        # quien tiene menos versiones vuelve a empezar
        cambios.append(_cambio((v[0], v[k % len(v)]) for v in versiones.values()))
    puestos = [sorted({v[k % len(v)] for v in versiones.values()}) for k in range(total)]
    aqui, hueco = _cobertura(base), _cobertura(espacios)
    for k in range(1, total):
        # antes: la versión k - 1; aquí: la primera. Un signo con pocas versiones puede repetir la primera: cuenta la más avanzada
        antes = _cobertura([g for g in puestos[k - 1] if k == 1 or g not in base])
        cadena.append(struct.pack(">HHHHHHHHH", 3, 1, 18, 1, 18 + len(antes), 0, 1, 0, n0 + k - 1) + antes + aqui)
        # la cuenta sigue de una palabra a otra: así «la la la» no sale tres veces igual
        cadena.append(struct.pack(">HHHHHHHHHH", 3, 2, 20, 20 + len(hueco), 1, 20 + len(hueco) + len(antes), 0, 1, 0, n0 + k - 1) + hueco + antes + aqui)
    cadena.reverse()                         # la versión más avanzada manda
    reglas = antes_del_turno + ([_consulta(6, cadena)] if cadena else [])
    return _disposicion(b"calt", cambios + reglas, directas + list(range(len(cambios), len(cambios) + len(reglas))))


def _acercar(e: W.Escritor, lados: dict, versiones: dict, enlazan=frozenset()) -> bytes | None:
    """kern: el mismo ajuste óptico de la app para cada pareja de letras, con todas las versiones de una letra en la misma clase.
    Las que `enlazan` con la siguiente no se mueven: ya terminan donde la otra empieza."""
    chs = [c for c in lados if lados[c]]
    if len(chs) < 2:
        return None
    k = CAP / e.cap
    izq = {c: np.mean([l[0] for l in lados[c]], axis=0) for c in chs}
    der = {c: np.mean([l[1] for l in lados[c]], axis=0) for c in chs}
    n = len(chs)
    v = np.zeros((n + 1, n + 1), int)
    for i, a in enumerate(chs):
        for j, b in enumerate(chs):
            if versiones[a][0] not in enlazan:
                v[i + 1, j + 1] = int(round(e._acercar(der[a], izq[b]) * k))
    v[np.abs(v) < 4] = 0
    clase = {g: i + 1 for i, c in enumerate(chs) for g in versiones[c]}
    cob, c1 = _cobertura(clase), _clases(clase)
    largo = 16 + 2 * (n + 1) ** 2
    sub = struct.pack(">HHHHHHHH", 2, largo, 4, 0, largo + len(cob), largo + len(cob), n + 1, n + 1) + v.astype(">i2").tobytes() + cob + c1
    return _disposicion(b"kern", [_consulta(2, [sub])], [0])


def _nombres(nombre: str) -> bytes:
    nombre = " ".join(nombre.split())[:31] or "Mi letra"               # más largo, algunos programas no la enseñan
    limpio = "".join(c for c in unicodedata.normalize("NFKD", nombre) if c.isascii() and c.isalnum()) or "MiLetra"
    ahora = time.strftime("%Y-%m-%d")
    textos = {1: nombre, 2: "Regular", 3: f"TypeFlow: {nombre} {ahora}", 4: nombre, 5: "Version 1.000", 6: limpio[:40] + "-Regular", 10: "Letra hecha a mano y convertida en fuente con TypeFlow."}
    regs, datos = [], b""
    for plataforma, cod, idioma in ((1, 0, 0), (3, 1, 0x409)):
        for i, t in sorted(textos.items()):
            b = t.encode("mac_roman", "replace") if plataforma == 1 else t.encode("utf-16-be")
            regs.append(struct.pack(">HHHHHH", plataforma, cod, idioma, i, len(b), len(datos)))
            datos += b
    return struct.pack(">HHH", 0, len(regs), 6 + 12 * len(regs)) + b"".join(regs) + datos


def _suma(b: bytes) -> int:
    b += b"\0" * (-len(b) % 4)
    return int(np.frombuffer(b, ">u4").sum(dtype=np.uint64)) & 0xFFFFFFFF


def _armar(tablas: dict) -> bytes:
    n = len(tablas)
    p = 2 ** int(math.log2(n))
    cab = struct.pack(">IHHHH", 0x00010000, n, 16 * p, int(math.log2(p)), 16 * (n - p))
    i, dirs, cuerpo, donde = 12 + 16 * n, b"", b"", 0
    for t in sorted(tablas):
        b = tablas[t]
        if t == "head":
            donde = i + len(cuerpo)
        dirs += t.encode() + struct.pack(">III", _suma(b), i + len(cuerpo), len(b))
        cuerpo += b + b"\0" * (-len(b) % 4)
    todo = bytearray(cab + dirs + cuerpo)
    struct.pack_into(">I", todo, donde + 8, (0xB1B0AFBA - _suma(bytes(todo))) & 0xFFFFFFFF)
    return bytes(todo)


def construir(tipografia, nombre: str, avance=None) -> tuple:
    """(bytes del archivo .ttf, resumen). avance(hechos, total) se llama con cada signo."""
    g = W.P.abrir(tipografia)
    e = W.Escritor(g, {"tamano": 0.62, "interlineado": 62.0}, conectada=False)
    e.cursiva = None
    cursiva = g.perfil.get("estilo") == "cursiva" and bool(g.perfil.get("config", {}).get("conectada", True))
    enlazada = _Enlazada(e) if cursiva else None
    signos = list(dict.fromkeys(SIGNOS))
    glifos, avances, mapa, versiones, lados = [], [], {}, {}, {}
    enlaces = {"terminan": [], "arriba": [], "inicial": [], "alta": [], "comun": []}

    def poner(cs, adv):
        glifos.append(cs)
        avances.append(int(round(adv)))
        return len(glifos) - 1
    # el signo que sale cuando un programa pide algo que la fuente no tiene: un recuadro
    r = 34
    marco = [np.array([(60, 0), (60, CAP), (440, CAP), (440, 0)], float), np.array([(60 + r, r), (440 - r, r), (440 - r, CAP - r), (60 + r, CAP - r)], float)]
    poner([np.repeat(c, 2, axis=0) for c in marco], 500)
    espacio = 0.5 * CAP + SEPARACION
    mapa[32] = mapa[160] = poner([], espacio)
    prestados = set()
    for i, ch in enumerate(signos):
        g.prestados.clear()
        fs, propia = enlazada.formas(ch) if enlazada and ch.isalpha() else ({}, True)
        comun = poner(contornos(fs["comun"][0][0]), fs["comun"][0][1]) if "comun" in fs else None
        if comun is not None:                                  # la que se usa donde no hay alternativas tiene que enlazar con cualquiera
            mapa[ord(ch)] = comun
        for forma in ("media", "alta", "inicial"):
            if forma in fs:
                versiones[ch, forma] = v = [poner(contornos(ts), adv) for ts, adv, _, _ in fs[forma]]
                if forma == "inicial":
                    lados[ch, forma] = [aire for _, _, _, aire in fs[forma]]
                termina = fs[forma][0][2]
                enlaces["terminan"] += v if termina else []
                enlaces["arriba"] += v if termina == "alto" else []
                mapa.setdefault(ord(ch), v[0])
        if comun is not None:
            enlaces["comun"].append((comun, versiones[ch, "media" if "media" in fs else "inicial"][0]))
        if "media" in fs:
            normal = versiones[ch, "media"][0]
            enlaces["inicial"].append((normal, versiones[ch, "inicial"][0]))
            enlaces["alta"].append((normal, versiones[ch, "alta"][0]))
        if fs and not propia:
            prestados.add(ch)
        vs = [] if fs else _versiones(e, ch, 10)
        if vs:
            if g.prestados:
                prestados.add(ch)
            versiones[ch] = [poner(contornos(ts), adv) for ts, adv, _ in vs]
            mapa[ord(ch)] = versiones[ch][0]
            if vs[0][2] is not None:
                lados[ch] = [l for _, _, l in vs]
        if avance is not None:
            avance(i + 1, len(signos))
    for otro, ch in _IGUALES.items():
        if ch in versiones and otro not in mapa:
            mapa[otro] = versiones[ch][0]

    loca, cajas, piezas, puntos, partes = [0], [], [], 0, 0
    for cs in glifos:
        b = _glifo(cs)
        piezas.append(b)
        loca.append(loca[-1] + len(b))
        if cs:
            p = np.concatenate(cs)
            cajas.append((p[:, 0].min(), p[:, 1].min(), p[:, 0].max(), p[:, 1].max()))
            puntos, partes = max(puntos, sum(len(c) + 1 for c in cs)), max(partes, len(cs))
        else:
            cajas.append(None)
    con = np.array([c for c in cajas if c])
    X0, Y0, X1, Y1 = int(math.floor(con[:, 0].min())), int(math.floor(con[:, 1].min())), int(math.ceil(con[:, 2].max())), int(math.ceil(con[:, 3].max()))
    sube, baja = max(900, Y1), min(-260, Y0)
    izq = [int(round(c[0])) if c else 0 for c in cajas]
    n = len(glifos)
    ahora = int(time.time()) + 2082844800
    xh = int(round(CAP * g.xh / g.cap))
    hmtx = b"".join(struct.pack(">Hh", a, b) for a, b in zip(avances, izq))
    derecha = min(a - (c[2] if c else a) for a, c in zip(avances, cajas))
    letras = [avances[mapa[ord(c)]] for c in "abcdefghijklmnopqrstuvwxyz" if ord(c) in mapa]
    tablas = {
        "head": struct.pack(">IIIIHHqqhhhhHHhhh", 0x00010000, 0x00010000, 0, 0x5F0F3CF5, 0x000B, EM, ahora, ahora, X0, Y0, X1, Y1, 0, 8, 2, 1, 0),
        "hhea": struct.pack(">IhhhHhhhhhhhhhhhH", 0x00010000, sube, baja, 90, max(avances), min(izq), int(derecha), X1, 1, 0, 0, 0, 0, 0, 0, 0, n),
        "maxp": struct.pack(">IHHHHHHHHHHHHHH", 0x00010000, n, puntos, partes, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0),
        "OS/2": struct.pack(
            ">HhHHHhhhhhhhhhhh10sIIII4sHHHhhhHHIIhhHHH", 4, int(np.mean(letras or avances)), 400, 5, 0, 650, 600, 0, 75, 650, 600, 0, 350, 50, 300, 0, bytes([3, 0, 0, 0, 0, 0, 0, 0, 0, 0]),
            0x00000003 | (1 << 31), 0, 0, 0, b"TYFL", 0x0040 | 0x0080, min(mapa), min(max(mapa), 0xFFFF), sube, baja, 90, sube, -baja, 1, 0, xh, CAP, 0, 32, 2),
        "hmtx": hmtx, "cmap": _cmap(mapa), "loca": struct.pack(f">{len(loca)}I", *loca), "glyf": b"".join(piezas), "name": _nombres(nombre),
        "post": struct.pack(">IIhhIIIII", 0x00030000, 0, -90, 50, 0, 0, 0, 0, 0), "gasp": struct.pack(">HHHH", 1, 1, 0xFFFF, 0x000F),
    }
    alterna, pares = _alternar(versiones, [mapa[32]], enlaces if enlaces["inicial"] else None), _acercar(e, lados, versiones, set(enlaces["terminan"]))
    if alterna:
        tablas["GSUB"] = alterna
    if pares:
        tablas["GPOS"] = pares
    return _armar(tablas), {"signos": len(mapa) - 2 - sum(1 for o in _IGUALES if o in mapa), "formas": len(glifos) - 2, "prestados": sorted(prestados), "enlazada": bool(enlaces["inicial"])}
