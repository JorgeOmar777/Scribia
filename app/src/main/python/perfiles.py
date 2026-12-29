"""Tipografías: colección de muestras vectoriales de una persona, lista para escribir.

Hay dos orígenes y los dos terminan en lo mismo (`Glifos`):

  incluidas  tipografias/<Nombre>/glyphs/   Ian y Jorge, vectorizadas de sus plantillas (trazos.json)
  propias    <carpeta>/perfil.json y <carpeta>/muestras/*.json   lo que la persona dibuja en la app

Una muestra propia guarda sus trazos en unidades de guía: la altura de la «a» vale 1, la línea base
está en y = 0 y la y crece hacia abajo. Formato de cada archivo de muestras:

  {"clave": "lower_a", "muestras": [
      {"id": "k3f", "pos": "", "texto": "", "lapiz": true, "trazos": [[x, y, presión, ms, ...], ...]}]}

presión = -1 cuando la pantalla no la mide (dedo). `pos` es aislada, inicial, media o final en cursiva. Una muestra que
salió de una fotografía lleva "foto": true, y en lugar de la presión trae el grosor de la tinta (1 = el habitual de esa pluma).

Lo que una persona todavía no ha escrito se completa con una referencia («Completar con»): otra de sus tipografías o uno de los
dos modelos de guias.py, el de molde y el de cursiva.
"""
from __future__ import annotations

import hashlib
import json
import math
import string
from pathlib import Path

import numpy as np

import layout as L
import trazos as T

RAIZ = Path(__file__).resolve().parent / "tipografias"
PREDETERMINADA = "Ian"
VERSIONES_DEL_MODELO = 5
_MODELOS: dict = {}
XH_REF = 48.0            # px por altura de «a» al pasar una muestra propia a píxeles
R_NOM = 2.6              # radio de punta supuesto en esas muestras (px)

ACENTOS = {
    "á": ("a", "acute"), "é": ("e", "acute"), "í": ("i", "acute"), "ó": ("o", "acute"), "ú": ("u", "acute"),
    "Á": ("A", "acute"), "É": ("E", "acute"), "Í": ("I", "acute"), "Ó": ("O", "acute"), "Ú": ("U", "acute"),
    "ñ": ("n", "tilde"), "Ñ": ("N", "tilde"), "ü": ("u", "dots"), "Ü": ("U", "dots"),
}
SUSTITUCIONES = {"—": "-", "–": "-", "−": "-", "“": '"', "”": '"', "’": "'", "‘": "'", "`": "'", "«": '"', "»": '"',
                 "·": "*", "∗": "*", "≈": "=", "\t": "    ", "\u00a0": " ", "º": "°", "ª": "°"}


class Muestra:
    """Una forma concreta de un signo. Origen en la esquina superior izquierda de su caja."""
    __slots__ = ("trazos", "w", "h", "base", "pos", "ctx")

    def __init__(self, trazos, w, h, base=None, pos="", ctx=None):
        self.trazos, self.w, self.h, self.base, self.pos, self.ctx = trazos, float(w), float(h), base, pos, ctx

    def escalada(self, k):
        if abs(k - 1) < 1e-3:
            return self
        return Muestra(T.transformar(self.trazos, k), self.w * k, self.h * k,
                       None if self.base is None else self.base * k, self.pos, self.ctx)


def muestra_de_trazos(trazos, pos="", ctx=None, r=R_NOM):
    """Muestra a partir de trazos en px con la línea base en y = 0."""
    c = T.caja(trazos)
    if c is None:
        return None
    x0, y0, x1, y1 = c
    return Muestra(T.mover(trazos, r - x0, r - y0), x1 - x0 + 2 * r, y1 - y0 + 2 * r, r - y0, pos, ctx)


def leer_trazos_propios(m) -> list:
    """Trazos guardados por la app -> matrices en px, sin el temblor de la pantalla."""
    res = []
    for plano in m.get("trazos", []):
        q = np.asarray(plano, np.float32).reshape(-1, 4)
        if len(q) == 0:
            continue
        a = np.empty((len(q), 4), np.float32)
        a[:, :2] = q[:, :2] * XH_REF
        a[:, 3] = 1.0
        if m.get("foto"):                    # de una fotografía: el recorrido ya viene limpio y el grosor es el de la tinta
            a[:, 2], a[:, 3] = np.nan, np.clip(q[:, 2], 0.80, 1.22) if len(q) > 3 else np.clip(q[:, 2], 1.0, 1.7)
            a = T.remuestrear(a, 1.5) if T.largo(a) > 3 else a
            res.append(T.suavizar(a, 1.0) if len(a) > 6 else a)
            continue
        medida = bool(m.get("lapiz")) and np.all(q[:, 2] >= 0) and float(q[:, 2].std()) > 0.01
        if medida:
            a[:, 2] = np.clip(q[:, 2], 0.02, 1.0)
        else:
            a[:, 2] = np.nan
            dt = np.diff(q[:, 3])
            if len(q) > 4 and np.all(dt >= 0) and float(q[-1, 3] - q[0, 3]) > 40:
                # sin presión real queda el ritmo: donde la mano va lenta, apoya más
                ds = np.hypot(np.diff(a[:, 0]), np.diff(a[:, 1]))
                v = ds / np.maximum(dt, 1.0)
                v = np.convolve(np.concatenate([[v[0]], v, [v[-1]]]), np.ones(3) / 3, mode="valid")
                v = np.concatenate([v[:1], v])[:len(a)]
                med = float(np.median(v[v > 0])) if np.any(v > 0) else 0.0
                if med > 0:
                    a[:, 2] = 0.72 * np.clip((np.maximum(v, med * 0.1) / med) ** -0.16, 0.80, 1.22)
        a = T.remuestrear(a, 1.5)
        if T.largo(a) < 2.4:                 # un toque: es un punto
            c = a[:, :2].mean(axis=0)
            a = T.trazo([[c[0] - 0.6, c[1] - 0.4], [c[0] + 0.6, c[1] + 0.4]], grosor=1.45)
        else:
            a = T.suavizar(a, 1.7)
        res.append(a)
    return res


class Glifos:
    def __init__(self, carpeta=None, respaldo: "Glifos | None" = None):
        """carpeta: la de una tipografía incluida (…/glyphs) o la de un perfil propio."""
        self.m: dict = {}
        self.carpeta = Path(carpeta) if carpeta else None
        self.perfil = {"nombre": "", "estilo": "molde", "config": {}}
        self.respaldo = respaldo
        self.prestados: set = set()      # signos que se escribieron con la tipografía de respaldo
        self.bolsas, self.ultimo = {}, {}
        self.factores = {}
        self.propia = False
        if self.carpeta is not None:
            if (self.carpeta / "trazos.json").is_file():
                self._cargar_incluida()
            elif (self.carpeta / "perfil.json").is_file():
                self.propia = True
                self._cargar_propia()
            else:
                raise FileNotFoundError(f"No encuentro la tipografía en {self.carpeta}.")
        self.preparar()

    # --- carga -----------------------------------------------------------------------------
    @classmethod
    def incluida(cls, nombre=PREDETERMINADA):
        ruta = RAIZ / (nombre or PREDETERMINADA) / "glyphs"
        if not (ruta / "trazos.json").is_file():
            raise ValueError(f"No existe la tipografía «{nombre}» en los recursos incluidos.")
        g = cls(ruta, cls.modelo("molde"))      # los signos que su plantilla no tenía (@, $, #...) salen con el modelo
        g.perfil["nombre"] = nombre
        return g

    @classmethod
    def modelo(cls, estilo="molde"):
        """Uno de los dos modelos de referencia. Cada letra sale en varias versiones apenas distintas: una mano nunca repite."""
        clave = ("modelo", estilo)
        if clave not in _MODELOS:
            import guias as G
            g = cls()
            g.perfil = {"nombre": f"modelo de {estilo}", "estilo": "molde", "config": {}}
            r = np.random.default_rng(11)
            tablas = ([G.CURSIVA] if estilo == "cursiva" else []) + [G.MOLDE, G.MATE]
            for ch in dict.fromkeys(c for t in tablas for c in t):
                de = "cursiva" if estilo == "cursiva" and ch in G.CURSIVA else "molde" if ch in G.MOLDE else "mate"
                if not L.tiene_slug(ch):
                    continue
                lista = []
                for v in range(VERSIONES_DEL_MODELO):
                    ts = []
                    fase, am = r.uniform(0, 6.28, 4), r.normal(0, 0.022, 4) if v else np.zeros(4)
                    for q in G.modelo(de, ch):
                        q = q.copy()
                        x, y = q[:, 0].copy(), q[:, 1].copy()
                        q[:, 0] += am[0] * np.sin(3.1 * y + fase[0]) + am[1] * np.sin(2.3 * x + fase[1])
                        q[:, 1] += am[2] * np.sin(2.7 * x + fase[2]) + am[3] * np.sin(3.7 * y + fase[3])
                        t = T.trazo(q * XH_REF)
                        ts.append(T.trazo(t[:, :2], grosor=1.45) if len(t) <= 2 else T.remuestrear(t, 1.6))
                    lista.append(muestra_de_trazos(ts))
                g.m[L.slug(ch)] = lista
            g.propia = True
            g.preparar()
            _MODELOS[clave] = g
        g = _MODELOS[clave]
        g.bolsas, g.ultimo, g.prestados = {}, {}, set()
        return g

    def _cargar_incluida(self):
        datos = json.loads((self.carpeta / "trazos.json").read_text(encoding="utf-8"))
        u, tipico = float(datos["unidad"]), float(datos["radio"])
        for s, muestras in datos["glifos"].items():
            letra = s.startswith(("lower_", "upper_", "digit_"))
            lista = []
            for m in muestras:
                crudos = [np.asarray(t, np.float32).reshape(-1, 3) * u for t in m["t"]]
                largos = [q for q in crudos if len(q) > 3]
                # cada muestra se mide contra su propia pluma: Jorge usó una fina y una gruesa
                ref = float(np.median(np.concatenate([q[:, 2] for q in largos]))) if largos else tipico
                ts = []
                for q in crudos:
                    g = np.clip(q[:, 2] / max(ref, 0.5), 0.80, 1.22) if len(q) > 3 else \
                        np.full(len(q), 1.30 if largos and letra else float(np.clip(q[0, 2] / tipico, 1.2, 1.9)))
                    a = np.column_stack([q[:, 0], q[:, 1], np.full(len(q), np.nan), g]).astype(np.float32)
                    ts.append(T.suavizar(a, 1.0) if len(a) > 6 else a)
                lista.append(Muestra(ts, m["w"], m["h"]))
            if lista:
                self.m[s] = lista

    def _cargar_propia(self):
        self.perfil.update(json.loads((self.carpeta / "perfil.json").read_text(encoding="utf-8")))
        self.perfil.setdefault("config", {})
        self.compuestas = []             # uniones, palabras y frases: las usa cursiva.py
        for f in sorted((self.carpeta / "muestras").glob("*.json")):
            try:
                d = json.loads(f.read_text(encoding="utf-8"))
            except (ValueError, OSError):
                continue                 # un archivo dañado no impide usar el resto
            clave = d.get("clave", f.stem)
            if clave.startswith(("union_", "palabra_", "frase_")):
                self.compuestas += [dict(m, clave=clave) for m in d.get("muestras", []) if m.get("trazos")]
                continue
            lista = []
            for m in d.get("muestras", []):
                q = muestra_de_trazos(leer_trazos_propios(m), m.get("pos", ""))
                if q is not None:
                    lista.append(q)
            if lista:
                self.m[clave] = lista
        self._asentar()

    def _asentar(self):
        """Apoya en la línea base las letras que la persona dibujó un poco arriba o abajo de la guía."""
        for s, lista in self.m.items():
            if not s.startswith(("lower_", "upper_", "digit_")) or s in ("lower_g", "lower_j", "lower_p", "lower_q",
                                                                         "lower_y", "lower_f", "lower_z", "upper_Q"):
                continue
            pies = np.array([m.h - R_NOM - m.base for m in lista])      # + = se pasó hacia abajo
            if self.perfil.get("estilo") == "cursiva" and s.startswith("upper_"):
                continue                                                # varias bajan con un lazo
            med = float(np.median(pies))
            if abs(med) > 0.45 * XH_REF:
                continue
            for m, p in zip(lista, pies):
                m.base += med + 0.6 * float(np.clip(p - med, -0.2 * XH_REF, 0.2 * XH_REF))

    # --- medidas y tamaños parejos -----------------------------------------------------------
    BANDA_CHICA = 0.90       # por debajo de 90 % del objetivo se agranda
    BANDA_GRANDE = 1.10      # por encima de 110 % del objetivo se reduce
    CRECE_MAX = 1.8          # tope al agrandar una letra minúscula
    CRECE_MAX_REDONDAS = 1.3 # tope para mayúsculas y números (si no, una O chica sale ancha)

    def preparar(self):
        self._normalizar_tamanos()

        def med(slugs):
            v = [m.h for s in slugs for m in self.m.get(s, [])]
            return float(np.median(v)) if v else None
        defecto = XH_REF + 2 * R_NOM
        self.xh = med(["lower_" + c for c in "acemnorsuvwxz"]) or (self.respaldo.xh if self.respaldo and not self.propia else defecto)
        self.cap = med(["upper_" + c for c in "ABCDEFGHKLMNOPRSTUVWXYZ"]) or self.xh * 1.8
        d = [m.h - self.xh for s in ("lower_g", "lower_p", "lower_q", "lower_y") for m in self.m.get(s, [])]
        self.desc = max(float(np.median(d)), 0.2 * self.xh) if d else 0.4 * self.xh
        if not self.propia:
            # un punto hecho de prisa puede parecer guion: se queda con su forma, del tamaño de los demás
            ancho = lambda m: max(float(np.ptp(t[:, 0])) for t in m.trazos)
            self.m["period"] = [m.escalada(0.2 * self.xh / ancho(m)) if ancho(m) > 0.32 * self.xh else m for m in self.m.get("period", [])]
        # la altura de mayúscula fija el tamaño del renglón: se acota para que un perfil a medias no
        # salga gigante ni diminuto
        self.cap = float(np.clip(self.cap, 1.25 * self.xh, 2.4 * self.xh))

    def _alto_mediano(self, s):
        v = [m.h for m in self.m.get(s, [])]
        return float(np.median(v)) if v else None

    def _mediana_de(self, slugs):
        v = [self._alto_mediano(s) for s in slugs if self._alto_mediano(s)]
        return float(np.median(v)) if v else None

    def objetivos_de_tamano(self):
        """Altura esperada de cada carácter según su clase. {} si faltan referencias."""
        bajas = lambda letras: ["lower_" + c for c in letras]
        xh = self._mediana_de(bajas("aouvwx"))           # letras «de renglón» que casi nunca salen mal
        asc = self._mediana_de(bajas("bhkl"))            # letras con palito hacia arriba
        cap = self._mediana_de(["upper_" + c for c in string.ascii_uppercase])
        if not (xh and asc and cap):
            return {}
        desc = max((self._mediana_de(bajas("gpqy")) or xh) - xh, 0.25 * xh)
        num = self._mediana_de(["digit_" + c for c in string.digits]) or cap
        obj = {}
        for c in "acemnorsuvwxz":
            obj["lower_" + c] = xh
        for c in "bdfhkl":
            obj["lower_" + c] = asc
        obj["lower_t"] = 0.9 * asc                       # la t es un poco más baja que la b
        obj["lower_i"] = 1.3 * xh                        # cuerpo + puntito
        obj["lower_j"] = 0.95 * asc + desc               # puntito + cuerpo + colita
        for c in "gpqy":
            obj["lower_" + c] = xh + desc
        for c in string.ascii_uppercase:
            obj["upper_" + c] = cap
        for c in string.digits:
            obj["digit_" + c] = num
        if self.perfil.get("estilo") == "cursiva":
            obj["lower_f"] = asc + desc
            obj["lower_z"] = None                        # con o sin lazo: se respeta
            for c in "GJYZQ":
                obj["upper_" + c] = None
        return obj

    def _normalizar_tamanos(self):
        for s, objetivo in self.objetivos_de_tamano().items():
            alto = self._alto_mediano(s)
            if not alto or not objetivo:
                continue
            razon = alto / objetivo
            if self.BANDA_CHICA <= razon <= self.BANDA_GRANDE:
                continue
            k = min(1.0 / razon, self.CRECE_MAX if s.startswith("lower_") else self.CRECE_MAX_REDONDAS)
            self.m[s] = [m.escalada(k) for m in self.m[s]]
            self.factores[s] = k

    # --- línea base de cada carácter, medida desde la parte de arriba de su caja ----------------
    def base_desde_arriba(self, s, h):
        xh, cap, eje = self.xh, self.cap, 0.5 * self.xh
        if s in ("lower_g", "lower_p", "lower_q", "lower_y"):
            return min(xh, h - 1)
        if s == "lower_j":
            return h - self.desc
        if s == "upper_Q":
            return min(cap, h)
        if s == "comma":
            return 0.4 * h
        if s == "semicolon":
            return 0.72 * h
        if s in ("apostrophe", "quote", "acute", "asterisk"):
            return cap
        if s in ("plus", "minus", "equals", "noteq", "times", "divide", "lt", "gt", "infinity", "tilde", "rule"):
            return h / 2 + eje
        if s in ("lparen", "rparen", "lbracket", "rbracket", "lbrace", "rbrace", "pipe", "integral", "slash"):
            return h / 2 + 0.4 * cap
        if s in ("iquestion", "iexclam"):
            return 0.75 * h
        return float(h)

    # --- elegir una muestra ---------------------------------------------------------------------
    def tiene(self, s):
        return bool(self.m.get(s)) or bool(self.respaldo and self.respaldo.tiene(s))

    def elegir(self, s, rng, indices=None):
        """Recorre todas las muestras antes de repetir una (y nunca dos veces seguidas la misma)."""
        clave = s if indices is None else (s, tuple(indices))
        bolsa = self.bolsas.get(clave)
        if not bolsa:
            bolsa = list(range(len(self.m[s]))) if indices is None else list(indices)
            rng.shuffle(bolsa)
            if len(bolsa) > 1 and self.ultimo.get(s) == bolsa[-1]:
                bolsa[0], bolsa[-1] = bolsa[-1], bolsa[0]
            self.bolsas[clave] = bolsa
        i = bolsa.pop()
        self.ultimo[s] = i
        return i

    def simple(self, s, rng) -> Muestra | None:
        """Muestra de un signo con su línea base resuelta. Si falta, la de respaldo a la misma escala."""
        if self.m.get(s):
            m = self.m[s][self.elegir(s, rng)]
            if m.base is None:
                m = Muestra(m.trazos, m.w, m.h, self.base_desde_arriba(s, m.h), m.pos, m.ctx)
            return m
        if self.respaldo is not None:
            m = self.respaldo.simple(s, rng)
            if m is not None:
                self.prestados.add(L.slug_to_char(s))
                return m.escalada(self.xh / self.respaldo.xh)
        return None

    @staticmethod
    def _sin_punto(m: Muestra) -> Muestra:
        """Quita el puntito de una «i» (para ponerle acento encima)."""
        if len(m.trazos) < 2:
            return m
        cajas = [T.caja([t]) for t in m.trazos]
        cuerpo = max(range(len(cajas)), key=lambda i: cajas[i][3] - cajas[i][1])
        techo = cajas[cuerpo][1]
        deja = [t for i, (t, c) in enumerate(zip(m.trazos, cajas)) if i == cuerpo or (c[1] + c[3]) / 2 > techo]
        sube = max(0.0, techo - R_NOM)
        return Muestra(T.mover(deja, 0, -sube), m.w, m.h - sube, m.base - sube, m.pos, m.ctx)

    def marca(self, marca, ancho, rng):
        """Trazos de un acento, una virgulilla o una diéresis, en una caja propia."""
        if marca == "acute":
            m = self.simple("acute", rng)
            if m is None:
                m = self.simple("apostrophe", rng)
                m = m.escalada(0.8) if m else None
            cx = 0.62
        elif marca == "tilde":
            m = self.simple("tilde", rng) or self.simple("minus", rng)
            if m is not None:
                m = m.escalada(min(0.95 * ancho / m.w, 1.0))
            cx = 0.5
        else:                                            # diéresis
            a, b = self.simple("period", rng), self.simple("period", rng)
            if a is None or b is None:
                return None, 0.5
            a, b = a.escalada(0.8), b.escalada(0.8)
            sep = 0.25 * ancho
            m = Muestra(list(a.trazos) + T.mover(b.trazos, a.w + sep, 0), a.w + sep + b.w, max(a.h, b.h), a.h)
            cx = 0.5
        return m, cx

    def compuesto(self, base, marca, rng) -> Muestra | None:
        """Letra con acento: usa la que dibujó la persona o la arma con la letra y su marca."""
        sb = L.slug(base)
        mb = self.simple(sb, rng)
        if mb is None:
            return None
        if sb == "lower_i":
            mb = self._sin_punto(mb)
        ma, cx = self.marca(marca, mb.w, rng)
        if ma is None:
            return mb
        gap = 0.13 * self.cap
        W = max(mb.w, ma.w)
        xb = (W - mb.w) / 2
        xa = float(np.clip(xb + cx * mb.w - ma.w / 2, 0, W - ma.w))
        alto = ma.h + gap
        return Muestra(T.mover(mb.trazos, xb, alto) + T.mover(ma.trazos, xa, 0), W, alto + mb.h, alto + mb.base)

    def caracter(self, ch, rng) -> Muestra | None:
        """Muestra lista de cualquier carácter escribible, o None si no hay forma de escribirlo."""
        ch = SUSTITUCIONES.get(ch, ch)
        directo = L.slug(ch) if L.tiene_slug(ch) else None
        if directo and self.m.get(directo):
            return self.simple(directo, rng)
        if ch in ACENTOS:
            return self.compuesto(*ACENTOS[ch], rng)
        return self.simple(directo, rng) if directo else None


def firma(carpeta) -> str:
    """Huella de lo que hay en el perfil. La copia que lleva un trabajo tiene la misma que el original, así
    que lo aprendido de una tipografía sirve para todos sus documentos."""
    c = Path(carpeta)
    p = json.loads((c / "perfil.json").read_text(encoding="utf-8"))
    h = hashlib.blake2b(json.dumps([p.get("estilo"), p.get("config")], sort_keys=True).encode(), digest_size=16)
    for f in sorted((c / "muestras").glob("*.json")):
        h.update(f.name.encode() + b"\0" + f.read_bytes())
    return h.hexdigest()


def referencia(cual, estilo="molde") -> Glifos | None:
    """Con qué se completa lo que falta: «modelo:molde», «modelo:cursiva», «propia:<carpeta>», el nombre de una incluida o
    «ninguna». Si esa tipografía ya no existe se usa el modelo del mismo estilo."""
    cual = str(cual or "")
    if cual == "ninguna":
        return None
    if cual.startswith("propia:"):
        c = Path(cual.split(":", 1)[1])
        if (c / "perfil.json").is_file() and any((c / "muestras").glob("*.json")):
            de = json.loads((c / "perfil.json").read_text(encoding="utf-8")).get("estilo", "molde")
            return Glifos(c, Glifos.modelo("cursiva" if de == "cursiva" else "molde"))
    elif cual and not cual.startswith("modelo:") and (RAIZ / cual / "glyphs" / "trazos.json").is_file():
        return Glifos.incluida(cual)
    return Glifos.modelo("cursiva" if (cual.split(":", 1)[-1] if cual.startswith("modelo:") else estilo) == "cursiva" else "molde")


def abrir(tipografia) -> Glifos:
    """Abre la tipografía de una configuración: nombre de una incluida, ruta de una propia o
    {"tipo": "incluida"|"propia"|"modelo", "nombre": .., "ruta": .., "respaldo": ..} (ver referencia())."""
    if isinstance(tipografia, str):
        tipografia = {"tipo": "propia", "ruta": tipografia} if "/" in tipografia else {"tipo": "incluida", "nombre": tipografia}
    if tipografia.get("tipo") == "modelo":
        return Glifos.modelo(tipografia.get("nombre") or "molde")
    if tipografia.get("tipo", "incluida") == "incluida":
        return Glifos.incluida(tipografia.get("nombre") or PREDETERMINADA)
    ruta = Path(tipografia["ruta"])
    if not (ruta / "perfil.json").is_file():
        raise FileNotFoundError("Esta tipografía ya no existe. Elige otra en Mis tipografías.")
    datos = json.loads((ruta / "perfil.json").read_text(encoding="utf-8"))
    conf, conf_estilo = datos.get("config", {}), datos.get("estilo", "molde")
    respaldo = referencia(tipografia.get("respaldo") or conf.get("respaldo"), conf_estilo)
    g = Glifos(ruta, respaldo)
    g.firma = firma(ruta)
    return g


def listar_incluidas() -> list:
    """Tipografías que vienen con la app (Ian primero, el resto en orden alfabético)."""
    nombres = sorted(p.name for p in RAIZ.iterdir() if (p / "glyphs" / "trazos.json").is_file())
    if PREDETERMINADA in nombres:
        nombres.remove(PREDETERMINADA)
        nombres.insert(0, PREDETERMINADA)
    return nombres
