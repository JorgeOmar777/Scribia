"""Escritura cursiva: una palabra es UN trazo continuo, no letras pegadas.

Cómo se arma. En la cursiva cada letra tiene tres partes: la subida con la que se llega a ella, su
núcleo y la salida hacia la siguiente. Entre el último valle de una letra y la primera cima de la
siguiente hay una sola subida que pertenece a las dos. Este módulo recorta la salida de una y la
llegada de la otra y dibuja esa subida común:

  1. con la unión que la persona trazó para ese par (en uniones, palabras o frases de práctica);
  2. si no hay de ese par, con la de un par parecido, ajustada a la distancia nueva;
  3. si tampoco, con una curva de Bézier tangente a las dos letras.

Cómo aprende. Las palabras y frases de práctica se alinean con el texto que dicen (alineación
dinámica contra la misma palabra escrita con las letras sueltas). De ahí salen formas de cada letra
en su contexto —inicial, media o final—, las uniones reales y la distancia entre letras y palabras.
Todo ocurre en el teléfono; no hay modelos ni servicios externos.
"""
from __future__ import annotations

import math

import numpy as np

import guias as G
import layout as L
import trazos as T
from perfiles import ACENTOS, R_NOM, XH_REF, Glifos, Muestra, leer_trazos_propios, muestra_de_trazos

XH = XH_REF
PASO = 1.6                       # separación de los puntos del recorrido (px de muestra)
CON_MARCA = set("ijtxf")         # letras con punto o raya que se pone al final
OVALADAS, REDONDAS, ALTAS = set("acdgoq"), set("mnvxyz"), set("bfhkl")


def modelo_cursiva() -> Glifos:
    """La cursiva de las guías como si fuera una tipografía (respaldo y referencia)."""
    g = Glifos()
    g.perfil = {"nombre": "modelo", "estilo": "cursiva", "config": {}}
    g.propia = True
    for ch in G.CURSIVA:
        ts = [T.trazo(q * XH) for q in G.modelo("cursiva", ch)]
        ts = [T.trazo(t[:, :2], grosor=1.45) if len(t) <= 2 else T.remuestrear(t, PASO) for t in ts]
        g.m[L.slug(ch)] = [muestra_de_trazos(ts)]
    g.preparar()
    return g


# ------------------------------------------------------------------ forma de una letra
def _extremos(y, umbral):
    """Índices alternados de cimas y valles (y crece hacia abajo): [(i, 'c'|'v'), ...]."""
    res, imin, imax, sentido = [], 0, 0, 0
    for i in range(1, len(y)):
        if y[i] < y[imin]:
            imin = i
        if y[i] > y[imax]:
            imax = i
        if sentido >= 0 and y[imax] - y[i] > umbral and (sentido > 0 or imax < i):
            if sentido > 0 or imax > 0:
                res.append((imax, "v"))
            sentido, imin, imax = -1, i, i
        elif sentido <= 0 and y[i] - y[imin] > umbral:
            if sentido < 0 or imin > 0:
                res.append((imin, "c"))
            sentido, imin, imax = 1, i, i
    return res


def _valle(y, desde, hasta):
    """Donde empieza la subida hacia la letra siguiente: el último punto casi tan bajo como el más bajo."""
    v = y[desde:hasta + 1]
    return desde + int(np.flatnonzero(v >= v.max() - 0.05 * XH)[-1])


def _cierre_alto(y):
    """En o, b, v y w la letra termina arriba: índice de esa última cima aunque casi no baje después."""
    hondos = np.flatnonzero(y > -0.45 * XH)
    if len(hondos) == 0 or hondos[-1] >= len(y) - 4:
        return 0
    v = int(hondos[-1])
    k = v + int(np.flatnonzero(y[v:] <= y[v:].min() + 0.10 * XH)[0])
    while k + 1 < len(y) and y[k + 1] <= y[k] + 0.15:
        k += 1
    return min(k, len(y) - 2)


class Forma:
    """Una muestra de letra preparada para enlazarse. Línea base en y = 0."""
    __slots__ = ("ch", "rec", "marcas", "cima", "valle", "pos", "ctx", "antes", "enlaza_antes", "enlaza_despues",
                 "propia", "tope", "ultima")

    def __init__(self, ch, trazos, pos="", ctx=None, propia=True, hitos=None):
        """hitos: (primera cima, última cima, valle) ya conocidos, como índices del trazo principal."""
        self.ch, self.pos, self.ctx, self.propia = ch, pos, ctx, propia
        cuerpo, marcas = separar_marcas(ch, trazos)
        # el recorrido principal es el que enlaza; los demás trazos del cuerpo van antes o después
        k = _principal(ch, cuerpo)
        self.antes = cuerpo[:k]
        self.marcas = cuerpo[k + 1:] + marcas
        self.rec = T.remuestrear(cuerpo[k], PASO, 4)
        y = self.rec[:, 1]
        if hitos is not None:
            k = (len(y) - 1) / max(1, len(cuerpo[0]) - 1)
            self.cima, self.ultima, self.valle = (int(np.clip(round(h * k), 0, len(y) - 1)) for h in hitos)
        else:
            ext = _extremos(y, 0.13 * XH)
            cimas = [i for i, t in ext if t == "c"]
            valles = [i for i, t in ext if t == "v"]
            # llegada: si el trazo empieza subiendo, termina en la primera cima
            self.cima = cimas[0] if cimas and (not valles or cimas[0] < valles[0]) else 0
            # salida: lo que sigue al punto más bajo después de la última cima
            self.ultima = cimas[-1] if cimas else 0
            if ch in "obvw":
                self.ultima = max(self.ultima, _cierre_alto(y))
            self.valle = _valle(y, self.ultima, len(y) - 1)
        if self.valle <= self.cima:
            self.cima, self.ultima, self.valle = 0, 0, len(y) - 1
        self.tope = self._tope_llegada()
        minuscula = ch.islower()
        fin = self.rec[-1]
        self.enlaza_antes = minuscula
        self.enlaza_despues = minuscula or (-1.15 * XH < fin[1] < 0.25 * XH and self.valle < len(y) - 3
                                            and fin[0] > 0.62 * self.rec[:, 0].max())


    @property
    def suelta(self):
        """Donde termina lo propio de la letra. En o, b, v y w es la cima con la que cierran: la bajadita
        que sigue ya es parte del enlace."""
        return self.ultima if self.ch in "obvw" and self.ultima > self.cima else self.valle

    def _tope_llegada(self):
        """Hasta qué punto de la llegada se puede tomar la letra sin perder su forma. En una «e» o una
        «l» la subida cruza la bajada: si se corta después del cruce, el lazo desaparece."""
        ch = self.ch.lower()
        maximo = 0.55 if ch in "ijprstuwe" else 0.60 if ch in ALTAS else 0.86 if ch in OVALADAS else 0.92
        if self.cima < 8:
            return self.cima
        sube, baja = self.rec[:int(self.cima * 0.86), :2], self.rec[self.cima + 4:self.valle + 1, :2]
        if len(baja) > 3 and (ch in ALTAS or ch == "e"):
            d = np.hypot(sube[:, None, 0] - baja[None, :, 0], sube[:, None, 1] - baja[None, :, 1]).min(axis=1)
            cerca = np.flatnonzero(d < PASO * 1.1)
            if len(cerca):
                return max(2, min(int(cerca[0] * 0.92), int(self.cima * maximo)))
        return int(self.cima * maximo)


def separar_marcas(ch, trazos):
    """Aparta puntos, rayas de la t y acentos: se escriben al terminar la palabra."""
    if len(trazos) < 2:
        return list(trazos), []
    largos = [T.largo(t) for t in trazos]
    mayor = int(np.argmax(largos))
    cuerpo, marcas = [], []
    for i, t in enumerate(trazos):
        c = T.caja([t])
        punto = largos[i] < 0.34 * XH
        arriba = c[3] < -1.08 * XH and i != mayor and largos[i] < 0.9 * XH
        raya = i != mayor and ch.lower() in "tfxz" and (c[2] - c[0]) > 0
        if i != mayor and (punto or arriba or raya):
            marcas.append(t)
        else:
            cuerpo.append(t)
    return cuerpo, marcas


def _principal(ch, cuerpo):
    """Trazo por el que la letra se enlaza con la siguiente."""
    if len(cuerpo) == 1:
        return 0
    if ch.islower():
        return int(np.argmax([T.largo(t) for t in cuerpo]))
    # mayúsculas de varios trazos (H, K, F...): el que termina más a la derecha y cerca del renglón
    def nota(t):
        fin = t[-1]
        cerca = -1.1 * XH < fin[1] < 0.3 * XH
        return (cerca, fin[0] if T.largo(t) > 0.9 * XH else -1e6)
    return max(range(len(cuerpo)), key=lambda i: nota(cuerpo[i]))


# ------------------------------------------------------------------ enlaces
def _tangente(rec, i, alcance=4):
    a, b = max(0, i - alcance), min(len(rec) - 1, i + alcance)
    v = (rec[b, :2] - rec[a, :2]).astype(np.float64)
    n = np.hypot(*v)
    return v / n if n > 1e-6 else np.array([1.0, 0.0])


def distancia_natural(a: Forma, b: Forma) -> float:
    """De donde `a` suelta la unión a la primera cima de `b` cuando no hay una aprendida: la salida de
    una se encima con la llegada de la otra a la misma altura."""
    return float(a.rec[a.valle, 0] - a.rec[a.suelta, 0]) + _distancia_valle(a, b)


def _distancia_valle(a: Forma, b: Forma) -> float:
    fin, v = a.rec[-1], a.rec[a.valle]
    lleg = b.rec[:b.cima + 1]
    cola = float(fin[0] - v[0])
    if len(lleg) < 3:
        return cola + 0.42 * XH
    cima = b.rec[b.cima]
    if -float(v[1]) > 0.45 * XH:                         # sale por arriba (o, b, v, w): baja un poco y toma vuelo
        return 0.42 * cola + float(cima[0] - b.rec[b.tope, 0]) + 0.40 * XH
    i = int(np.argmin(np.abs(lleg[:, 1] - fin[1])))
    return cola + float(cima[0] - lleg[i, 0])


def _bezier(a: Forma, b: Forma, dx: float):
    """Mejor enlace tangente: prueba dónde soltar la salida de `a` y dónde tomar la llegada de `b`.
    Devuelve (índice en a, índice en b, puntos intermedios)."""
    na = len(a.rec) - 1
    alta = -float(a.rec[a.valle, 1]) > 0.45 * XH
    ia = sorted({a.valle + int(round(f * (na - a.valle))) for f in ((0.0, 0.2, 0.4, 0.7, 1.0) if alta else (0.30, 0.5, 0.7, 0.85, 1.0))}) \
        if na > a.valle else [na]
    ib = sorted({int(round(f * b.tope)) for f in (0.15, 0.35, 0.55, 0.75, 0.9, 1.0)}) if b.cima > 2 else [0]
    mejor = None
    for i in ia:
        p0, t0 = a.rec[i, :2].astype(np.float64), _tangente(a.rec, i)
        if i >= na - 2 and na > 6:
            t0 = _tangente(a.rec, na - 3, 3)
        for j in ib:
            p1, t1 = b.rec[j, :2].astype(np.float64) + [dx, 0], _tangente(b.rec, j)
            c = p1 - p0
            d = np.hypot(*c)
            if d < 1.0:
                continue
            m = 0.36 * d
            q = T.bezier(p0, p0 + t0 * m, p1 - t1 * m, p1, max(6, int(d / PASO) + 2))
            e = np.vstack([p0 - t0 * PASO, q, p1 + t1 * PASO])
            v = np.diff(e, axis=0)
            ang = np.unwrap(np.arctan2(v[:, 1], v[:, 0]))
            costo = float(np.sum(np.diff(ang) ** 2)) * 3.0 + float(np.abs(np.diff(ang)).sum()) * 0.6
            costo += 0.9 * max(0.0, -c[0] / XH) + 0.20 * ((na - i) * PASO / XH) ** 2 + 0.05 * (j * PASO / XH) ** 2
            costo += 0.05 * d / XH
            if mejor is None or costo < mejor[0]:
                mejor = (costo, i, j, q)
    if mejor is None:
        return na, 0, np.zeros((0, 2))
    return mejor[1], mejor[2], mejor[3][1:-1]


def _clase_salida(a: Forma):
    """Solo se prestan uniones entre letras que salen igual: una g vuelve por la izquierda y una q por la derecha."""
    y = -float(a.rec[a.valle, 1]) / XH
    if y > 0.45:
        return "alta"
    if y < -0.35:
        fin = a.rec[a.valle:, 0]
        return "cola_izq" if len(fin) and float(a.rec[a.valle, 0] - fin.min()) > 0.12 * XH else "cola_der"
    return "baja"


def _clase_llegada(b: Forma):
    ch = b.ch.lower()
    if ch == "e":
        return "lazo"
    return "oval" if ch in OVALADAS else "redonda" if ch in REDONDAS else "alta" if ch in ALTAS else "punta"


class Cursiva:
    """Escribe palabras conectadas con las muestras de una tipografía cursiva."""

    def __init__(self, glifos: Glifos):
        self.g = glifos
        self.modelo = modelo_cursiva() if glifos.perfil.get("nombre") != "modelo" else glifos
        self.formas: dict = {}
        self.uniones: dict = {}          # (a, b) -> [recorrido valle→cima, ...]
        self.por_clase: dict = {}
        self.sin_muestra: set = set()    # letras escritas con el modelo de la app
        self.espacio = None              # distancia entre palabras aprendida de las frases (px de muestra)
        self.separacion = 1.0            # ajuste de la persona: letras más juntas o más abiertas
        self.informe = {"palabras": 0, "descartadas": [], "uniones": 0, "formas": 0}
        for s in list(glifos.m):
            if s.startswith(("lower_", "upper_")):
                ch = s[-1]
                self.formas[ch] = [self._forma(ch, m) for m in glifos.m[s]]
        self._respaldo = {}
        # escala del modelo respecto a la mano de la persona
        self.k_modelo = 1.0
        alturas = [self._alto_x(c) for c in "acemnorsuvw" if c in self.formas]
        if alturas:
            self.k_modelo = float(np.clip(np.median(alturas) / XH, 0.6, 1.7))
        self.inclinacion = self._medir_inclinacion()
        if getattr(glifos, "compuestas", None):
            self._aprender(glifos.compuestas)

    # --- preparación ---------------------------------------------------------------------------
    @staticmethod
    def _forma(ch, m: Muestra, propia=True) -> Forma:
        base = m.base if m.base is not None else m.h
        return Forma(ch, T.mover(m.trazos, 0, -base), m.pos, m.ctx, propia)

    def _alto_x(self, ch):
        return float(np.median([-(f.rec[:, 1].min()) for f in self.formas[ch]]))

    def _medir_inclinacion(self):
        """Pendiente media de los trazos que bajan (grados respecto a la vertical, + = a la derecha)."""
        angs, pesos = [], []
        for ch in "bdfhijklmnptu":
            for f in self.formas.get(ch, []):
                d = np.diff(f.rec[:, :2], axis=0)
                baja = d[:, 1] > 0.8 * np.hypot(d[:, 0], d[:, 1])
                if baja.sum() > 6:
                    v = d[baja].sum(axis=0)
                    angs.append(math.degrees(math.atan2(-v[0], v[1])))
                    pesos.append(baja.sum())
        return float(np.average(angs, weights=pesos)) if angs else math.degrees(math.atan(G.INCLINACION))

    def _del_modelo(self, ch):
        if ch not in self._respaldo:
            # la referencia que eligió en «Completar con», si también es cursiva; si no, el modelo
            ref = self.g.respaldo if self.g.respaldo is not None and self.g.respaldo.propia and self.g.respaldo.perfil.get("estilo") == "cursiva" else None
            m = ref.m.get(L.slug(ch)) if ref is not None else None
            if m:
                q, extra = m[0].escalada(self.k_modelo * self.modelo.xh / ref.xh), 0.0
            else:
                m = self.modelo.m.get(L.slug(ch))
                if not m:
                    return None
                q = m[0].escalada(self.k_modelo)
                # misma inclinación que la mano de la persona
                extra = math.tan(math.radians(self.inclinacion)) - G.INCLINACION
            ts = T.mover(q.trazos, 0, -q.base)
            ts = T.transformar(ts, 1.0, inclinacion=float(np.clip(extra, -0.5, 0.5)))
            self._respaldo[ch] = [Forma(ch, ts, propia=False)]
        return self._respaldo[ch]

    def opciones(self, ch, pos, antes="", despues=""):
        """Formas disponibles de una letra, primero las de su posición en la palabra."""
        todas = self.formas.get(ch)
        if not todas:
            return self._del_modelo(ch), False
        contexto = [f for f in todas if f.ctx and ((antes and f.ctx[0] == antes) or (despues and f.ctx[1] == despues)) and f.pos == pos]
        misma = [f for f in todas if f.pos == pos]
        if pos in ("inicial", "media", "final") and not misma:
            misma = [f for f in todas if f.pos in ("", "aislada")] or todas
        res = misma or todas
        # las que vienen de la misma pareja de letras pesan el doble
        return res + contexto, True

    # --- aprendizaje de palabras ------------------------------------------------------------------
    def _aprender(self, compuestas):
        nuevas = {}
        compuestas = [m for m in compuestas if (m.get("texto") or "").strip()]
        # primero las frases: las uniones que enseñan ayudan a reconocer después las palabras sueltas
        for tanda in ([m for m in compuestas if " " in m["texto"].strip()], [m for m in compuestas if " " not in m["texto"].strip()]):
            for m, r in zip(tanda, _resolver([_alinear(self, leer_trazos_propios(m), m["texto"]) for m in tanda])):
                if r is None:
                    self.informe["descartadas"].append(m["texto"])
                    continue
                self.informe["palabras"] += 1
                for ch, f in r["formas"]:
                    nuevas.setdefault(ch, []).append(f)
                for par, rec in r["uniones"]:
                    self.uniones.setdefault(par, []).append(rec)
                if r["espacios"]:
                    self.espacio = (self.espacio or []) + r["espacios"]
        for ch, fs in nuevas.items():
            self.formas.setdefault(ch, [])
            self.formas[ch] += fs
            self.informe["formas"] += len(fs)
        self.informe["uniones"] = sum(len(v) for v in self.uniones.values())
        self.espacio = float(np.median(self.espacio)) if self.espacio else None
        for (a, b), recs in self.uniones.items():
            fa, fb = self.formas.get(a) or self._del_modelo(a), self.formas.get(b) or self._del_modelo(b)
            if fa and fb:
                self.por_clase.setdefault((_clase_salida(fa[0]), _clase_llegada(fb[0])), []).extend(recs)

    def union(self, a: Forma, b: Forma, rng):
        """(recorrido, exacta): unión dibujada por la persona para este par o para uno parecido."""
        recs = self.uniones.get((a.ch, b.ch))
        if recs:
            return recs[rng.randrange(len(recs))], True
        recs = self.por_clase.get((_clase_salida(a), _clase_llegada(b)))
        if recs:
            return recs[rng.randrange(len(recs))], False
        return None, False

    # --- escribir -------------------------------------------------------------------------------------
    def cadena(self, texto, rng, vida=1.0, elegir=None, rastro=None):
        """Escribe una serie de letras enlazadas. Devuelve una lista de piezas en orden:
        (índice de letra, clase, trazo) donde clase es "letra", "union" o "marca", y el ancho total.
        Los trazos «letra» y «union» consecutivos comparten extremo: forman un solo recorrido.
        Con un azar «fijo» (escribir.Fijo) cada letra sale siempre igual en su lugar: al seguir escribiendo la palabra lo anterior no cambia."""
        base = [ACENTOS[c][0] if c in ACENTOS else c for c in texto]
        n = len(base)
        fs, fijo = [], hasattr(rng, "para")
        for i, ch in enumerate(base):
            pos = "aislada" if n == 1 else "inicial" if i == 0 else "final" if i == n - 1 else "media"
            ops, propia = self.opciones(ch, pos, base[i - 1] if i else "", base[i + 1] if i < n - 1 else "")
            if not ops:
                fs.append(None)
                continue
            if not propia:
                self.sin_muestra.add(ch)
            f = ops[elegir(ch, len(ops))] if elegir else ops[rng.turno(ch, base[:i].count(ch), len(ops))] if fijo else ops[self._turno(ch, pos, len(ops), rng)]
            fs.append(self._variar(f, rng.para(i, 0) if fijo else rng, vida))
        piezas, x, previo, fines = [], 0.0, None, []
        corte = 0                                   # desde qué punto de la letra actual se dibuja
        dado = rng
        for i, f in enumerate(fs):
            if f is None:
                fines.append(x)
                continue
            rng = dado.para(i, 1) if fijo else dado
            r_izq = float(min(t[:, 0].min() for t in [f.rec] + f.antes))
            if previo is None:
                dx = x - r_izq + (0.0 if i == 0 else 0.22 * XH)
            else:
                a, ax, ca = previo
                if a.enlaza_despues and f.enlaza_antes:
                    rec, exacta = self.union(a, f, rng)
                    natural = distancia_natural(a, f)
                    if rec is not None:
                        d = float(rec[-1, 0] - rec[0, 0])
                        d = d if exacta else float(np.clip(d, 0.65 * natural, 1.5 * natural))
                    else:
                        d = natural
                    d *= self.separacion * (1 + 0.05 * vida * rng.gauss(0, 1))
                    dx_rel = d + float(a.rec[a.suelta, 0] - f.rec[f.cima, 0])
                    # las letras no se enciman: el cuerpo de la nueva empieza después del de la anterior
                    dx = ax + dx_rel
                    choque = _choque(a, ax, f, dx)
                    dx += max(0.0, choque)
                    if rec is not None and f.cima > 0:
                        p0 = a.rec[a.suelta, :2] + [ax, 0]
                        p1 = f.rec[f.cima, :2] + [dx, 0]
                        q = _acomodar(rec, p0, p1)
                        ia, corte, enlace = a.suelta, f.cima, q[1:-1]
                        absoluto = True
                    else:
                        ia, corte, enlace = _bezier(a, f, dx - ax)
                        absoluto = False
                    # se recorta la salida que ya no se usa
                    k, clase, t = piezas[ca]
                    piezas[ca] = (k, clase, t[:max(2, ia - previo_corte + 1)])
                    ini, fin = piezas[ca][2][-1], T.mover([f.rec[corte:corte + 1]], dx, 0)[0][0]
                    centro = np.vstack([ini[None, :2], enlace if absoluto else enlace + [ax, 0], fin[None, :2]])
                    u = T.trazo(centro)
                    u[:, 2] = np.interp(np.linspace(0, 1, len(u)), [0, 1], [ini[2], fin[2]])
                    piezas.append((i - 1, "union", u))
                else:
                    dx = ax + _separar(a, f) + 0.17 * XH
                    corte = 0
            for t in f.antes:
                piezas.append((i, "suelto", t + np.array([dx, 0, 0, 0], np.float32)))
            piezas.append((i, "letra", f.rec[corte:] + np.array([dx, 0, 0, 0], np.float32)))
            if rastro is not None:
                rastro.append((i, f.cima - corte, f.ultima - corte))
            previo, previo_corte = (f, dx, len(piezas) - 1), corte
            if not (texto[i] in ACENTOS and f.ch in "ij"):       # la í no lleva punto
                for t in f.marcas:
                    piezas.append((i, "marca", t + np.array([dx, 0, 0, 0], np.float32)))
            if texto[i] in ACENTOS:
                piezas += [(i, "marca", t) for t in self._acento(ACENTOS[texto[i]][1], f, dx, rng)]
            x = dx + float(f.rec[:, 0].max())
            fines.append(x)
        # la llegada de la primera letra puede quedar en negativo: se recorre todo a cero
        if piezas:
            m = min(float(t[:, 0].min()) for _, _, t in piezas)
            piezas = [(i, c, t - np.array([m, 0, 0, 0], np.float32)) for i, c, t in piezas]
            fines = [v - m for v in fines]
            x -= m
        return _alisar(piezas), x, fines

    def _turno(self, ch, pos, n, rng):
        g = self.g
        clave = ("cur", ch, pos, n)
        bolsa = g.bolsas.get(clave)
        if not bolsa:
            bolsa = list(range(n))
            rng.shuffle(bolsa)
            if n > 1 and g.ultimo.get(clave) == bolsa[-1]:
                bolsa[0], bolsa[-1] = bolsa[-1], bolsa[0]
            g.bolsas[clave] = bolsa
        i = bolsa.pop()
        g.ultimo[clave] = i
        return i

    def _variar(self, f: Forma, rng, vida) -> Forma:
        """Ninguna letra sale dos veces idéntica: cambia un poco de tamaño e inclinación."""
        kx = 1 + 0.030 * vida * rng.gauss(0, 1)
        ky = 1 + 0.028 * vida * rng.gauss(0, 1)
        inc = 0.022 * vida * rng.gauss(0, 1)
        q = Forma.__new__(Forma)
        for a in Forma.__slots__:
            setattr(q, a, getattr(f, a))
        q.rec, *resto = T.transformar([f.rec] + f.antes + f.marcas, kx, escala_y=ky, inclinacion=inc)
        q.antes, q.marcas = resto[:len(f.antes)], resto[len(f.antes):]
        return q

    def _acento(self, marca, f: Forma, dx, rng):
        """Trazos del acento, la virgulilla o la diéresis sobre el núcleo de la letra."""
        nucleo = f.rec[f.cima:f.valle + 1]
        ancho = float(nucleo[:, 0].max() - nucleo[:, 0].min())
        m, cx = self.g.marca(marca, ancho * self.g.xh / XH, rng)
        if m is None:
            signo = {"acute": "´", "tilde": "~", "dots": ":"}[marca]
            ts = [T.trazo(q * XH) for q in G.modelo("molde", signo)]
            if marca == "dots":                          # dos puntos, pero uno al lado del otro
                ts = [T.trazo([[x, 0], [x + 1, 0.6]], grosor=1.4) for x in (0.0, 0.34 * XH)]
            m, cx = muestra_de_trazos([T.remuestrear(t, PASO) if len(t) > 2 else t for t in ts]), 0.62 if marca == "acute" else 0.5
        else:
            m = m.escalada(XH / max(self.g.xh, 1.0))
        m = m.escalada(self.k_modelo)
        techo = float(nucleo[:, 1].min()) - 0.20 * XH
        x = float(nucleo[:, 0].min()) + cx * ancho - m.w / 2 + dx
        return T.mover(m.trazos, x, techo - m.h)


def _acomodar(rec, p0, p1):
    """Lleva una unión aprendida a los puntos donde se necesita, sin deformar su curva."""
    q = rec[:, :2].astype(np.float64)
    d0, d1 = q[-1] - q[0], np.asarray(p1, float) - np.asarray(p0, float)
    s = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(q, axis=0).T))])
    t = (s / max(s[-1], 1e-6))[:, None]
    esc = np.array([np.clip(d1[k] / d0[k], 0.5, 2.0) if abs(d0[k]) > 0.12 * XH and d1[k] * d0[k] > 0 else 1.0 for k in (0, 1)])
    r = (q - q[0]) * esc
    t = t * t * (3 - 2 * t)
    return np.asarray(p0, float) + r + t * (d1 - r[-1])


def _separar(a: Forma, b: Forma):
    """Desplazamiento con el que `b` queda pegada a `a` sin tocarla, mirando altura por altura (una «e»
    cabe debajo del brazo de una «V»)."""
    pa = np.vstack([t[:, :2] for t in [a.rec] + a.antes + [m for m in a.marcas if T.largo(m) > 0.4 * XH]])
    pb = np.vstack([t[:, :2] for t in [b.rec] + b.antes])
    dx = float(pa[:, 0].min() - pb[:, 0].min()) + 0.35 * XH
    for y0 in np.arange(-1.9, 0.95, 0.19) * XH:
        fa = pa[np.abs(pa[:, 1] - y0) < 0.20 * XH]
        fb = pb[np.abs(pb[:, 1] - y0) < 0.20 * XH]
        if len(fa) and len(fb):
            dx = max(dx, float(fa[:, 0].max() - fb[:, 0].min()))
    return dx


def _choque(a: Forma, ax, b: Forma, bx):
    """Cuánto hay que separar dos letras para que sus núcleos no se encimen."""
    na, nb = a.rec[a.cima:a.valle + 1], b.rec[b.cima:b.valle + 1]
    if len(na) < 3 or len(nb) < 3:
        return 0.0
    peor = -1e9
    for y0 in np.arange(-1.0, 0.01, 0.2) * XH:
        # ventana amplia: el hueco de una «c» también cuenta como parte de ella
        fa = na[np.abs(na[:, 1] - y0) < 0.30 * XH]
        fb = nb[np.abs(nb[:, 1] - y0) < 0.22 * XH]
        if len(fa) and len(fb):
            peor = max(peor, float(fa[:, 0].max() + ax - (fb[:, 0].min() + bx)))
    return peor + 0.13 * XH if peor > -0.13 * XH else 0.0


def _alisar(piezas):
    """Suaviza el recorrido continuo alrededor de cada enlace; así no queda ninguna costura."""
    res = list(piezas)
    grupo = []

    def cerrar():
        if len(grupo) < 2:
            grupo.clear()
            return
        largos = [len(res[k][2]) for k in grupo]
        junto = np.vstack([res[grupo[0]][2]] + [res[k][2][1:] for k in grupo[1:]])
        cortes = np.cumsum([largos[0]] + [n - 1 for n in largos[1:]])
        suave = T.suavizar(junto, 2.2)
        peso = np.zeros(len(junto))
        for c in cortes[:-1]:
            d = np.abs(np.arange(len(junto)) - (c - 1))
            peso = np.maximum(peso, np.clip(1.6 - d / 6.0, 0, 1))
        junto[:, :2] += (suave[:, :2] - junto[:, :2]) * peso[:, None]
        ini = 0
        for k, c in zip(grupo, cortes):
            i, cl, _ = res[k]
            res[k] = (i, cl, junto[ini:c].copy())
            ini = c - 1
        grupo.clear()

    for k, (i, clase, t) in enumerate(piezas):
        if clase in ("marca", "suelto"):
            continue
        if grupo and np.hypot(*(res[grupo[-1]][2][-1, :2] - t[0, :2])) > 0.6:
            cerrar()
        grupo.append(k)
    cerrar()
    return res


# ------------------------------------------------------------------ alinear una palabra escrita con su texto
def _rasgos(rec, ancho):
    d = np.gradient(rec[:, :2], axis=0)
    n = np.hypot(d[:, 0], d[:, 1])[:, None] + 1e-6
    d = d / n
    return np.column_stack([rec[:, 0] / ancho, rec[:, 1] / XH, d])


def _comparar(pares, banda=0.22):
    """Camino de menor costo entre cada pareja de recorridos (A, B). Devuelve, para cada pareja, el índice en B
    de cada punto de A y el costo medio.

    Avanza por antidiagonales y resuelve varias parejas a la vez: aprender ochenta palabras tarda así menos
    que comparar diez por separado, y se nota al abrir una tipografía en el teléfono."""
    orden = sorted(range(len(pares)), key=lambda k: len(pares[k][0]) + len(pares[k][1]))
    res = [None] * len(pares)
    for g in range(0, len(orden), 8):
        grupo = orden[g:g + 8]
        N, M = max(len(pares[k][0]) for k in grupo), max(len(pares[k][1]) for k in grupo)
        K, F = len(grupo), M + 1
        C = np.full((K, N + 1, F), np.inf)
        ini, fin = np.full(N + M + 1, N), np.zeros(N + M + 1, int)
        s = np.arange(N + M + 1)
        for q, k in enumerate(grupo):
            A, B = pares[k]
            n, m = len(A), len(B)
            x, y, u, v = ((A[:, None, eje] - B[None, :, eje]) ** 2 for eje in range(4))
            c = 26.0 * x + 1.5 * y + 0.55 * (u + v)
            # las dos escrituras avanzan más o menos a la par: lejos de la diagonal no hay nada que buscar
            c[np.abs(np.arange(n)[:, None] / n - np.arange(m)[None, :] / m) > banda] = np.inf
            C[q, 1:n + 1, 1:m + 1] = c
            medio, ancho = ((s - 2) / m) / (1 / n + 1 / m) + 1, banda / (1 / n + 1 / m) + 1.5
            np.minimum(ini, np.maximum(1, np.floor(medio - ancho)).astype(int), out=ini)
            np.maximum(fin, np.minimum(n, np.ceil(medio + ancho)).astype(int), out=fin)
        D = np.full((K, (N + 1) * F), np.inf)
        D[:, 0] = 0
        C = C.reshape(K, -1)
        paso = np.zeros((K, (N + 1) * F), np.int8)
        for t in range(2, N + M + 1):
            i0, i1 = max(int(ini[t]), t - M), min(int(fin[t]), t - 1)
            if i1 < i0:
                continue
            u, v = t + i0 * M, t + i1 * M + 1          # celdas (i, t - i): en la tabla plana van de M en M
            recto = D[:, u - M - 2:v - M - 2:M]
            baja, corre = D[:, u - M - 1:v - M - 1:M] + 0.02, D[:, u - 1:v - 1:M] + 0.02
            otro = np.minimum(baja, corre)
            sigue = recto <= otro
            D[:, u:v:M] = C[:, u:v:M] + np.where(sigue, recto, otro)
            paso[:, u:v:M] = np.where(sigue, 0, np.where(baja <= corre, 1, 2))
        for q, k in enumerate(grupo):
            n, m = len(pares[k][0]), len(pares[k][1])
            camino, mapa, pasos = paso[q].tobytes(), np.zeros(n, int), 0
            i, j = n, m
            while i > 0 and j > 0:
                mapa[i - 1] = j - 1
                pasos += 1
                c = camino[i * F + j]
                if c != 2:
                    i -= 1
                if c != 1:
                    j -= 1
            res[k] = (mapa, float(D[q, n * F + m]) / max(pasos, 1))
    return res


def _resolver(tareas):
    """Lleva varias alineaciones a la vez: cada una pide comparar dos recorridos y las respuestas salen juntas."""
    res, piden = [None] * len(tareas), []

    def avanzar(k, respuesta):
        try:
            piden.append((k, tareas[k].send(respuesta)))
        except StopIteration as fin:
            res[k] = fin.value
        except (ValueError, IndexError, np.linalg.LinAlgError):
            pass                             # lo escrito no se deja repartir: esa muestra no se usa
    for k in range(len(tareas)):
        avanzar(k, None)
    while piden:
        turno, piden[:] = list(piden), []
        for (k, _), r in zip(turno, _comparar([par for _, par in turno])):
            avanzar(k, r)
    return res


def separar_palabras(trazos, n):
    """Divide los trazos de una frase en `n` palabras por los n-1 huecos más anchos. None si no se puede."""
    if n == 1:
        return [list(trazos)]
    cajas = [T.caja([t]) for t in trazos]
    grandes = [i for i, t in enumerate(trazos) if T.largo(t) >= 0.9 * XH and not cajas[i][3] < -1.0 * XH]
    if len(grandes) < n:
        return None
    grandes.sort(key=lambda i: cajas[i][0])
    huecos, der = [], cajas[grandes[0]][2]
    for a, b in zip(grandes[:-1], grandes[1:]):
        der = max(der, cajas[a][2])
        huecos.append((cajas[b][0] - der, (der + cajas[b][0]) / 2))
    cortes = sorted(x for h, x in sorted(huecos, reverse=True)[:n - 1])
    if len(cortes) < n - 1 or sorted(huecos, reverse=True)[n - 2][0] < 0.05 * XH:
        return None
    grupos = [[] for _ in range(n)]
    for t, c in zip(trazos, cajas):
        centro = float(np.median(t[:, 0]))
        grupos[int(np.searchsorted(cortes, centro))].append(t)
    return grupos if all(grupos) else None


def alinear(cur: "Cursiva", trazos, texto):
    """Reparte lo escrito entre sus letras, palabra por palabra. Ver _alinear_palabra."""
    return _resolver([_alinear(cur, trazos, texto)])[0]


def _alinear(cur: "Cursiva", trazos, texto):
    palabras = [p for p in texto.split(" ") if p]
    grupos = separar_palabras(trazos, len(palabras)) if palabras else None
    if not grupos:
        return None
    total = {"formas": [], "uniones": [], "espacios": [], "costo": 0.0}
    buenas = 0
    for p, g in zip(palabras, grupos):
        r = yield from _alinear_palabra(cur, g, p)
        if r is None:
            continue
        buenas += 1
        total["formas"] += r["formas"]
        total["uniones"] += r["uniones"]
        total["costo"] = max(total["costo"], r["costo"])
    for a, b in zip(grupos[:-1], grupos[1:]):
        total["espacios"].append(float(np.clip(T.caja(b)[0] - T.caja(a)[2], 0.25 * XH, 2.2 * XH)))
    return total if buenas * 2 >= len(palabras) else None


def _alinear_palabra(cur: "Cursiva", trazos, texto):
    """Reparte los trazos de una palabra entre sus letras.

    Devuelve {"formas": [(letra, Forma)], "uniones": [((a, b), recorrido)], "espacios": [px]} o None si lo
    escrito no se parece al texto (entonces la muestra no se usa y la app lo avisa). La comparación la pide
    con `yield`, para que _resolver junte las de todas las palabras.
    """
    palabras = [p for p in texto.split(" ") if p]
    letras = [ACENTOS[c][0] if c in ACENTOS else c for c in "".join(palabras)]
    if not letras or any(c not in G.CURSIVA for c in letras):
        return None
    # 1. referencia: el mismo texto escrito con las letras que ya hay, y dónde están sus cimas
    rng = _Fijo()
    ref, cimas_ref, dx, total = [], [], 0.0, 0
    for p in palabras:
        rastro = []
        piezas, ancho, _ = cur.cadena("".join(ACENTOS[c][0] if c in ACENTOS else c for c in p), rng, vida=0.0,
                                      elegir=lambda c, n: 0, rastro=rastro)
        inicio = {}
        for i, clase, t in piezas:
            if clase in ("letra", "union"):
                if clase == "letra":
                    inicio[i] = total
                ref.append(t[:, :2] + [dx, 0])
                total += len(t)
        if len(rastro) != len(p):
            return None
        cimas_ref += [(max(0, inicio[i] + c), max(0, inicio[i] + u)) for i, c, u in rastro]
        dx += ancho + 0.75 * XH
    R = np.vstack(ref)

    # 2. cuerpo de lo escrito, en orden; puntos, rayas y acentos se apartan
    if not trazos:
        return None
    largos = [T.largo(t) for t in trazos]
    cuerpo, marcas = [], []
    for t, la in zip(trazos, largos):
        c = T.caja([t])
        plano = (c[3] - c[1]) < 0.42 * (c[2] - c[0])
        sube = c[3] < -0.98 * XH
        if la < 0.34 * XH or (sube and la < 1.1 * XH) or (plano and la < (1.5 if c[3] > -1.25 * XH else 2.2) * XH and c[3] < -0.62 * XH):
            marcas.append(t)
        else:
            cuerpo.append(T.remuestrear(t, PASO, 4))
    if not cuerpo:
        return None
    U = np.vstack(cuerpo)
    trazo_de = np.concatenate([np.full(len(t), i) for i, t in enumerate(cuerpo)])

    # 3. alineación, con menos puntos para que sea inmediata
    def ralo(P, tope=420):
        paso = max(1, int(math.ceil(len(P) / tope)))
        idx = np.arange(0, len(P), paso)
        return idx, P[idx]
    ir, Rr = ralo(R)
    iu, Ur = ralo(U)
    Rn, Un = Rr[:, :2].copy(), Ur[:, :2].copy()
    Rn[:, 0] -= Rn[:, 0].min()
    Un[:, 0] -= Un[:, 0].min()
    n_eq = max(1.0, len(letras) * 1.0)
    mapa, costo = yield (_rasgos(Rn, max(Rn[:, 0].max(), 1) / n_eq * 2.2), _rasgos(Un, max(Un[:, 0].max(), 1) / n_eq * 2.2))
    if costo > 1.05:
        return None
    def a_usuario(i_ref):
        j = int(np.clip(np.searchsorted(ir, i_ref), 0, len(ir) - 1))
        return int(iu[mapa[j]])

    # 4. cimas de lo escrito más cercanas a las de la referencia; entre dos letras, el valle
    y = U[:, 1]
    reales = np.array([i for i, t in _extremos(y, 0.07 * XH) if t == "c"] or [0])
    ventana = int(0.40 * XH / PASO)

    def cima_real(i_ref):
        i = a_usuario(i_ref)
        c = int(reales[int(np.argmin(np.abs(reales - i)))])
        if abs(c - i) <= ventana:
            return c
        a, b = max(0, i - 5), min(len(y), i + 6)
        return a + int(np.argmin(y[a:b]))
    cimas = [(cima_real(a), cima_real(b)) for a, b in cimas_ref]
    cuentas = np.cumsum([0] + [len(p) for p in palabras])
    n = len(letras)
    valles = []
    for i in range(n - 1):
        c0, c1 = cimas[i][1], cimas[i + 1][0]
        if cimas[i][1] < cimas[i][0] or c1 <= c0 + 3:
            return None
        valles.append(_valle(y, c0, c1))

    # 5. repartir
    formas, uniones, espacios = [], [], []
    for i, ch in enumerate(letras):
        w = int(np.searchsorted(cuentas, i, side="right")) - 1
        ini_p, fin_p = int(cuentas[w]), int(cuentas[w + 1]) - 1
        # cada forma conserva completa la subida con la que llega y la subida con la que sale
        a = valles[i - 1] if i > ini_p else 0 if i == 0 else _inicio_tras(trazo_de, cimas[i - 1][1], cimas[i][0])
        b = cimas[i + 1][0] if i < fin_p else len(U) - 1 if i == n - 1 else _fin_antes(trazo_de, cimas[i][1], cimas[i + 1][0])
        ids, c = np.unique(trazo_de[a:b + 1], return_counts=True)
        tramo = U[a:b + 1]
        hitos = (cimas[i][0] - a, cimas[i][1] - a, (valles[i] if i < fin_p else _valle(y, cimas[i][1], b)) - a)
        if len(ids) > 1:                 # levantó el lápiz dentro de la letra: queda su parte principal
            tramo = tramo[trazo_de[a:b + 1] == ids[int(np.argmax(c))]]
            hitos = None
        if len(tramo) < 8:
            continue
        pos = "aislada" if ini_p == fin_p else "inicial" if i == ini_p else "final" if i == fin_p else "media"
        ctx = (letras[i - 1] if i > ini_p else "", letras[i + 1] if i < fin_p else "")
        nucleo = U[cimas[i][0]:(valles[i] if i < fin_p else b) + 1]
        mias = []
        if ch in CON_MARCA:
            x0, x1 = float(nucleo[:, 0].min()) - 0.30 * XH, float(nucleo[:, 0].max()) + 0.55 * XH
            mias = [t for t in marcas if x0 <= float(t[:, 0].mean()) <= x1]
            f0 = (cur.formas.get(ch) or cur._del_modelo(ch))[0]
            if ch in "ij":
                puntos = [t for t in mias if T.largo(t) < 0.34 * XH]
                centro = float(U[cimas[i][0], 0]) + 0.08 * XH
                mias = [min(puntos, key=lambda t: abs(float(t[:, 0].mean()) - centro))] if puntos else []
            elif ch == "t":
                mias = [t for t in mias if T.largo(t) >= 0.34 * XH][:1]
            if ch in "ijt" and not mias:
                mias = T.mover(f0.marcas, float(U[cimas[i][0], 0] - f0.rec[f0.cima, 0]), 0)
        x0 = float(tramo[:, 0].min())
        f = Forma(ch, T.mover([tramo] + mias, -x0, 0), pos, ctx, hitos=hitos)
        if _creible(cur, ch, f):
            formas.append((ch, f))
        if i < fin_p:
            va, c1 = cimas[i][1] if ch in "obvw" else valles[i], cimas[i + 1][0]
            if trazo_de[va] == trazo_de[c1] and U[c1, 0] > U[va, 0] - 0.1 * XH:
                rec = U[va:c1 + 1]
                uniones.append(((ch, letras[i + 1]), rec - np.array([rec[0, 0], rec[0, 1], 0, 0], np.float32)))
        elif i < n - 1:
            s = _inicio_tras(trazo_de, cimas[i][1], cimas[i + 1][0])
            fin_ant = U[max(0, cimas[i][0]):s, 0].max()
            espacios.append(float(np.clip(U[s:cimas[i + 1][0] + 3, 0].min() - fin_ant, 0.25 * XH, 2.2 * XH)))
    if len(formas) < 0.5 * n:            # la mayoría no se reconoce: escribió otra cosa
        return None
    return {"formas": formas, "uniones": uniones, "espacios": espacios, "costo": costo}


def _silueta(f: Forma):
    """Núcleo de la letra en 24 puntos, centrado y a tamaño 1: sirve para comparar formas."""
    q = f.rec[f.cima:f.valle + 1, :2].astype(np.float64)
    s = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(q, axis=0).T))])
    u = np.linspace(0, s[-1], 24)
    z = np.column_stack([np.interp(u, s, q[:, k]) for k in (0, 1)])
    z -= z.mean(axis=0)
    return z / max(np.sqrt((z ** 2).sum(axis=1).mean()), 1e-6), float(s[-1])


def _creible(cur, ch, f: Forma):
    """Una forma sacada de una palabra solo se usa si se parece a esa letra más que a cualquier otra."""
    if f.valle <= f.cima + 3:
        return False
    if not hasattr(cur, "siluetas"):
        cur.siluetas = {c: [_silueta(b) for b in (cur.formas.get(c) or cur._del_modelo(c) or [])[:4] if b.valle > b.cima + 3]
                        for c in "abcdefghijklmnopqrstuvwxyz"}
    propias = cur.siluetas.get(ch)
    if propias is None:
        base = cur.formas.get(ch) or cur._del_modelo(ch) or []
        propias = cur.siluetas[ch] = [_silueta(b) for b in base[:4] if b.valle > b.cima + 3]
    z, largo = _silueta(f)

    def lejos(lista):
        v = [float(np.hypot(*(z - q).T).mean()) + 0.35 * abs(math.log(max(largo, 1) / max(la, 1))) for q, la in lista]
        return min(v) if v else 9.0
    mia = lejos(propias)
    if mia > 0.60:
        return False
    otras = min(lejos(v) for c, v in cur.siluetas.items() if c != ch and c.islower())
    return mia <= 1.12 * otras + 0.02


def _inicio_tras(trazo_de, desde, hasta):
    """Primer punto del trazo que empieza entre dos posiciones (nueva palabra)."""
    cambios = np.flatnonzero(np.diff(trazo_de[desde:hasta + 1])) + desde + 1
    return int(cambios[-1]) if len(cambios) else (desde + hasta) // 2


def _fin_antes(trazo_de, desde, hasta):
    cambios = np.flatnonzero(np.diff(trazo_de[desde:hasta + 1])) + desde
    return int(cambios[0]) if len(cambios) else (desde + hasta) // 2


class _Fijo:
    """Generador sin azar, para la palabra de referencia."""
    def gauss(self, a, b): return 0.0
    def randrange(self, n): return 0
    def shuffle(self, x): return None
    def uniform(self, a, b): return (a + b) / 2


def recorrido_modelo(texto, paso=0.05):
    """Palabra o frase con la cursiva de las guías, en unidades de guía: es lo que se ve detrás del lienzo."""
    cur = Cursiva(modelo_cursiva())
    x, salida = 0.0, []
    for p in texto.split(" "):
        if not p:
            continue
        piezas, ancho, _ = cur.cadena(p, _Fijo(), vida=0.0, elegir=lambda c, n: 0)
        actual = None
        for i, clase, t in piezas:
            q = t[:, :2].astype(np.float64) / XH + [x, 0]
            if clase in ("letra", "union") and actual is not None and np.hypot(*(actual[-1] - q[0])) < 0.02:
                actual = np.vstack([actual, q[1:]])
                salida[idx] = actual
            else:
                salida.append(q)
                if clase in ("letra", "union"):
                    actual, idx = q, len(salida) - 1
        x += ancho / XH + 0.75
    return [T.remuestrear(T.trazo(q), paso)[:, :2] for q in salida], x - 0.75
