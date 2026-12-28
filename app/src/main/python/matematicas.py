"""Escribe código matemático (un subconjunto de LaTeX) con letra manuscrita.

Soporta fracciones, raíces de cualquier índice, exponentes y subíndices, integrales, sumatorios y
límites con sus extremos, derivadas, letras griegas, delimitadores que crecen con su contenido y el
resultado normal, subrayado o en recuadro.

Cada caja guarda trazos, no píxeles: por eso una raíz o un paréntesis se estiran sin engordar la
línea, y después cada signo se puede mover, borrar o pintar de otro color en el editor.

De dónde sale cada signo, en este orden:
  1. los símbolos que dibujó la persona en «Practicar matemáticas»;
  2. la tipografía elegida;   3. su tipografía de respaldo;   4. el modelo de guias.py.
"""
from __future__ import annotations

import json
import math
import random
import re
from dataclasses import dataclass, field
from pathlib import Path

import numpy as np

import escena as E
import escribir as W
import fondos as F
import guias as G
import layout as L
import perfiles as P
import tinta as I
import trazos as T

MAX_PAGINAS = 40
CAP = 62.0                 # altura de una mayúscula o cifra a tamaño normal (px de la hoja)
EJE = 0.37                 # altura del eje de fracciones y operadores (fracción de la mayúscula)

TOKEN = re.compile(r"\\[a-zA-Z]+|\\.|[{}_^\[\]&]|[0-9]+(?:\.[0-9]+)?|[a-zA-Z]+|\s+|[^\s]")
FUNCIONES = {"\\" + f: f for f in ("sin", "sen", "cos", "tan", "cot", "sec", "csc", "ln", "lim", "log", "exp", "arcsin", "arcsen",
                                   "arccos", "arctan", "sinh", "senh", "cosh", "tanh", "max", "min", "det", "mod", "mcd", "mcm")}
CON_LIMITES = {"lim", "max", "min"}
OPERADORES = {"∑", "∏", "∫", "∮"}
SIMBOLOS = {
    r"\cdot": "·", r"\times": "×", r"\div": "÷", r"\neq": "≠", r"\ne": "≠", r"\pi": "π", r"\infty": "∞", r"\int": "∫",
    r"\oint": "∮", r"\to": "→", r"\rightarrow": "→", r"\leftarrow": "←", r"\leftrightarrow": "↔", r"\Rightarrow": "⇒",
    r"\implies": "⇒", r"\Leftrightarrow": "⇔", r"\iff": "⇔", r"\le": "≤", r"\leq": "≤", r"\ge": "≥", r"\geq": "≥",
    r"\pm": "±", r"\mp": "∓", r"\approx": "≈", r"\equiv": "≡", r"\partial": "∂", r"\nabla": "∇", r"\sum": "∑",
    r"\prod": "∏", r"\in": "∈", r"\notin": "∉", r"\subset": "⊂", r"\subseteq": "⊆", r"\cup": "∪", r"\cap": "∩",
    r"\emptyset": "∅", r"\varnothing": "∅", r"\forall": "∀", r"\exists": "∃", r"\therefore": "∴", r"\propto": "∝",
    r"\perp": "⊥", r"\parallel": "∥", r"\angle": "∠", r"\degree": "°", r"\circ": "°", r"\ldots": "…", r"\dots": "…",
    r"\cdots": "…", r"\prime": "′", r"\mid": "|", r"\vert": "|", r"\%": "%", r"\{": "{", r"\}": "}", r"\_": "-",
    r"\alpha": "α", r"\beta": "β", r"\gamma": "γ", r"\delta": "δ", r"\epsilon": "ε", r"\varepsilon": "ε", r"\zeta": "ζ",
    r"\eta": "η", r"\theta": "θ", r"\iota": "ι", r"\kappa": "κ", r"\lambda": "λ", r"\mu": "μ", r"\nu": "ν", r"\xi": "ξ",
    r"\rho": "ρ", r"\sigma": "σ", r"\tau": "τ", r"\upsilon": "υ", r"\phi": "φ", r"\varphi": "φ", r"\chi": "χ", r"\psi": "ψ",
    r"\omega": "ω", r"\Gamma": "Γ", r"\Delta": "Δ", r"\Theta": "Θ", r"\Lambda": "Λ", r"\Xi": "Ξ", r"\Pi": "Π",
    r"\Sigma": "Σ", r"\Phi": "Φ", r"\Psi": "Ψ", r"\Omega": "Ω",
    r"\,": " ", r"\;": " ", r"\:": " ", r"\ ": " ", r"\!": "", r"\quad": "  ", r"\qquad": "    ", r"\\": " ",
    r"\displaystyle": "", r"\limits": "", r"\middle": "",
}
CIERRA = {"(": ")", "[": "]", "{": "}", "|": "|"}
BINARIOS = set("+-=<>×÷·≠≤≥±∓≈≡→←↔⇒⇔∈∉⊂⊆∪∩")


# ------------------------------------------------------------------ cajas de trazos
@dataclass
class Elem:
    ch: str
    trazos: list
    clase: str = "letra"
    grupo: int = -1


@dataclass
class Box:
    w: float
    h: float
    base: float                                # línea base medida desde arriba
    elems: list = field(default_factory=list)
    texto: str = ""

    def mover(self, dx, dy):
        return [Elem(e.ch, T.mover(e.trazos, dx, dy), e.clase, e.grupo) for e in self.elems]


# ------------------------------------------------------------------ código -> árbol
class Parser:
    def __init__(self, source):
        s = source.replace("\\[", "").replace("\\]", "").replace("$", "")
        s = re.sub(r"\\(?:text|mathrm|operatorname|mathbf|textbf)\s*(?=\{)", "", s)
        s = s.replace("\\dfrac", "\\frac").replace("\\tfrac", "\\frac")
        s = s.replace("−", "-").replace("<=", "≤").replace(">=", "≥").replace("!=", "≠")
        self.tokens = TOKEN.findall(s)
        self.i = 0

    def peek(self):
        return self.tokens[self.i] if self.i < len(self.tokens) else None

    def pop(self):
        t = self.peek()
        if t is not None:
            self.i += 1
        return t

    def saltar_espacios(self):
        while self.peek() is not None and self.peek().isspace():
            self.i += 1

    def group(self):
        self.saltar_espacios()
        if self.peek() == "{":
            self.pop()
            v = self.expr("}")
            if self.peek() == "}":
                self.pop()
            return v
        # sin llaves: un solo carácter (x^2y es x²·y)
        t = self.peek()
        if t is not None and len(t) > 1 and not t.startswith("\\"):
            self.tokens[self.i] = t[1:]
            return ("text", t[0])
        return self.atom()

    def expr(self, stop=None):
        nodes = []
        while self.peek() is not None and self.peek() != stop:
            if self.peek() in ("^", "_"):
                op = self.pop()
                script = self.group()
                while nodes and nodes[-1] == ("text", " "):
                    nodes.pop()
                if nodes and nodes[-1][0] == "text" and len(nodes[-1][1]) > 1 and nodes[-1][1] not in CON_LIMITES:
                    # en «3x^2» el exponente es solo de la última letra; en «sin^2» o «12^2», de todo
                    t = nodes[-1][1]
                    if not (t.isdigit() or t.replace(".", "").isdigit() or "\\" + t in FUNCIONES):
                        nodes[-1] = ("text", t[:-1])
                        nodes.append(("text", t[-1]))
                if nodes and nodes[-1][0] == "scripts":
                    old = nodes[-1]
                    nodes[-1] = ("scripts", old[1], script if op == "^" else old[2], old[3] if op == "^" else script)
                else:
                    b = nodes.pop() if nodes else ("text", "")
                    nodes.append(("scripts", b, script if op == "^" else None, script if op == "_" else None))
                continue
            nodes.append(self.atom())
        return ("seq", nodes)

    def atom(self):
        t = self.pop()
        if t is None:
            return ("text", "")
        if t == "{":
            v = self.expr("}")
            if self.peek() == "}":
                self.pop()
            return v
        if t == "}":
            return ("text", "")
        if t == "&":
            return ("text", " ")
        if t.isspace():
            return ("text", " " * min(len(t), 12))
        if t == r"\frac":
            return ("frac", self.group(), self.group())
        if t == r"\binom":
            return ("deli", "(", ("pila", self.group(), self.group()), ")")
        if t == r"\sqrt":
            self.saltar_espacios()
            indice = None
            if self.peek() == "[":
                self.pop()
                indice = self.expr("]")
                if self.peek() == "]":
                    self.pop()
            return ("sqrt", self.group(), indice)
        if t in (r"\boxed", r"\fbox"):
            return ("boxed", self.group())
        if t == r"\underline":
            return ("underline", self.group())
        if t == r"\resultado":
            return ("resultado", self.group())
        if t in (r"\overline", r"\bar"):
            return ("sobre", self.group(), "raya")
        if t in (r"\vec", r"\overrightarrow"):
            return ("sobre", self.group(), "→")
        if t in (r"\hat", r"\widehat"):
            return ("sobre", self.group(), "^")
        if t in (r"\dot", r"\ddot"):
            return ("sobre", self.group(), "." if t == r"\dot" else "..")
        if t == r"\left":
            self.saltar_espacios()
            a = SIMBOLOS.get(self.peek(), self.peek()) or ""
            self.pop()
            dentro = self.expr(r"\right")
            b = ""
            if self.peek() == r"\right":
                self.pop()
                self.saltar_espacios()
                b = SIMBOLOS.get(self.peek(), self.peek()) or ""
                self.pop()
            return ("deli", a if a != "." else "", dentro, b if b != "." else "")
        if t == r"\right":
            return ("text", "")
        if t in FUNCIONES:
            return ("text", FUNCIONES[t])
        if t in SIMBOLOS:
            return ("text", SIMBOLOS[t])
        if t.startswith("\\"):
            return ("text", t[1:])
        return ("text", t)


# ------------------------------------------------------------------ dónde está la respuesta
def marcar_resultado(lineas: list, aplicar: str) -> list:
    """Envuelve en \\resultado{...} la respuesta de cada ejercicio (o solo la última).

    La respuesta es lo que sigue al último signo «=» del renglón final. Si la persona ya la marcó
    (con \\resultado, \\boxed o \\underline), se respeta lo que hizo.
    """
    if any(r"\resultado" in l for l in lineas):
        return lineas
    bloques, actual = [], []
    for i, l in enumerate(lineas):
        nuevo = re.match(r"\s*(?:Ejercicio\s*)?(?:\d+|[a-z])\)", l) is not None
        if not l.strip() or nuevo:
            if actual:
                bloques.append(actual)
            actual = []
        if l.strip():
            actual.append(i)
    if actual:
        bloques.append(actual)
    if aplicar != "cada":
        bloques = bloques[-1:]
    out = list(lineas)
    for b in bloques:
        if any(r"\boxed" in out[i] or r"\underline" in out[i] for i in b):
            continue
        i = b[-1]
        l = out[i]
        nivel, corte, k = 0, None, 0
        while k < len(l):
            c = l[k]
            if c == "\\":
                m = re.match(r"\\[a-zA-Z]+|\\.", l[k:])
                if nivel == 0 and m.group(0) in (r"\approx", r"\le", r"\leq", r"\ge", r"\geq"):
                    corte = k + len(m.group(0))
                k += len(m.group(0))
                continue
            if c == "{":
                nivel += 1
            elif c == "}":
                nivel -= 1
            elif nivel == 0 and c in "=≈≤≥":
                corte = k + 1
            k += 1
        if corte is None:
            m = re.match(r"\s*(?:(?:Ejercicio\s*)?(?:\d+|[a-z])\)\s*)?", l)
            corte = m.end()
        cuerpo = l[corte:].strip()
        if cuerpo:
            sangria = l[corte:len(l) - len(l[corte:].lstrip())]
            out[i] = l[:corte] + (sangria or " " if l[:corte].strip() else sangria) + r"\resultado{" + cuerpo + "}"
    return out


# ------------------------------------------------------------------ árbol -> trazos
class MathRenderer:
    def __init__(self, config: dict, glifos: P.Glifos | None = None, seed=None):
        """config: la misma que usa el texto, con config["mate"] = {"simbolos": ruta, "formato": ...}."""
        self.config = config
        self.seed = int(seed if seed is not None else config.get("semilla") or random.randrange(1, 2 ** 31 - 1))
        self.escritor = W.escritor_de(config, glifos, self.seed)
        self.g = self.escritor.g
        self.rng = self.escritor.rng
        self.mate = dict(config.get("mate") or {})
        self.cap = CAP * float(config.get("tamano_mate") or 1.0)
        self.xh = self.cap * float(np.clip(self.g.xh / self.g.cap, 0.45, 0.75))
        self.simbolos = None
        ruta = self.mate.get("simbolos")
        if ruta and (Path(ruta) / "perfil.json").is_file():
            self.simbolos = P.Glifos(ruta)
        self.missing: set = set()
        self.del_modelo: set = set()
        self.scale = 1.0
        # el escritor trabaja a tamaño de texto; aquí las palabras se piden al tamaño del cálculo
        self.k_texto = self.cap / self.escritor.cap

    # --- signos -------------------------------------------------------------------------------------
    def _caja(self, ch, trazos, w, h, base, clase="letra") -> Box:
        return Box(w, h, base, [Elem(ch, trazos, clase)])

    def _propio(self, slug):
        """Muestra dibujada en «Practicar matemáticas», a la escala de la hoja."""
        if self.simbolos is None or not self.simbolos.m.get(slug):
            return None
        m = self.simbolos.m[slug][self.simbolos.elegir(slug, self.rng)]
        return m.escalada(self.cap / (G.ASC * P.XH_REF))

    def _colocacion(self, cual, minimo, maximo):
        """Tamaño y altura del pie (en alturas de «a») con que la persona pone sus exponentes o subíndices."""
        ms = self.simbolos.m.get(cual) if self.simbolos is not None else None
        if not ms:
            return None
        m = ms[self.simbolos.elegir(cual, self.rng)]
        return (float(np.clip((m.h - 2 * P.R_NOM) / (G.ASC * P.XH_REF), 0.32, 0.95)),
                float(np.clip((m.base - m.h + P.R_NOM) / P.XH_REF, minimo, maximo)))

    def _modelo(self, ch):
        """Forma de respaldo de guias.py, con el pulso irregular de una mano."""
        ts = G.modelo("mate", ch)
        if not ts:
            return None
        r, a = self.rng, self.cap / G.ASC
        f = [r.uniform(0, 6.28) for _ in range(4)]
        res = []
        for q in ts:
            x, y = q[:, 0], q[:, 1]
            d = 0.020 if len(q) > 3 else 0.0
            nx = x + d * np.sin(2.1 * y + f[0]) + 0.6 * d * np.sin(3.7 * x + f[1]) + r.gauss(0, 0.012)
            ny = y + d * np.sin(1.9 * x + f[2]) + 0.6 * d * np.sin(3.3 * y + f[3]) + r.gauss(0, 0.012)
            t = T.trazo(np.column_stack([nx, ny]) * a, grosor=1.4 if len(q) <= 2 else 1.0)
            res.append(t)
        return P.muestra_de_trazos(res)

    def signo(self, ch, scale) -> Box | None:
        """Caja de un carácter o símbolo."""
        if not ch:
            return None
        k = scale
        slug = "minus" if ch == "-" else "asterisk" if ch == "*" else L.slug(ch) if L.tiene_slug(ch) else None
        m = self._propio(slug) if slug else None
        if m is None and slug and (self.g.m.get(slug) or ch.isalnum() and ch.isascii()):
            q = self.g.simple(slug, self.rng)
            m = q.escalada(self.cap / self.g.cap) if q else None
        elif m is None and ch in P.ACENTOS:
            q = self.g.caracter(ch, self.rng)
            m = q.escalada(self.cap / self.g.cap) if q else None
        if m is None and slug and self.g.respaldo is not None and self.g.respaldo.m.get(slug):
            q = self.g.simple(slug, self.rng)
            m = q.escalada(self.cap / self.g.cap)
        if m is None:
            m = self._modelo(ch)
            if m is not None:
                self.del_modelo.add(ch)
        if m is None:
            alterno = P.SUSTITUCIONES.get(ch)
            if alterno and alterno != ch and alterno.strip():
                return self.signo(alterno, scale)
            self.missing.add(ch)
            return None
        if ch == ".":
            k = scale * 0.8
        q = m.escalada(k * (1 + self.rng.uniform(-0.03, 0.03)))
        ang = max(-2.5, min(2.5, self.rng.gauss(0, 1.1)))
        ts = T.transformar(q.trazos, 1.0, angulo=ang, centro=(q.w / 2, q.h / 2)) if ch not in "-=|" else q.trazos
        return self._caja(ch, ts, q.w, q.h, q.base)

    def raya(self, ancho, scale, clase="marca") -> Box:
        """Línea horizontal con el pulso de la persona, estirada al ancho pedido."""
        m = self._propio("rule")
        if m is None:
            q = self.g.simple("rule", self.rng) if self.g.tiene("rule") else None
            m = q or self._modelo("raya")
        t = max(m.trazos, key=T.largo).copy()
        if t[-1, 0] < t[0, 0]:
            t = t[::-1].copy()
        x0, x1 = float(t[:, 0].min()), float(t[:, 0].max())
        t[:, 0] = (t[:, 0] - x0) * ancho / max(x1 - x0, 1.0)
        # el temblor vertical se conserva, pero acotado: una raya larga no debe volverse una ola
        y = t[:, 1] - t[:, 1].mean()
        tope = 0.045 * self.cap * scale
        y *= min(1.0, tope / max(float(np.abs(y).max()), 1e-6))
        t[:, 1] = y - y.min()
        t[:, 3] = 1.0
        return self._caja("raya", [T.remuestrear(t, 2.0)], ancho, max(2.0, float(t[:, 1].max())), 0.0, clase)

    @staticmethod
    def blank(w, h, base) -> Box:
        return Box(max(1.0, float(w)), max(1.0, float(h)), float(base))

    # --- composición -----------------------------------------------------------------------------------
    def text_box(self, text, scale, matem=True) -> Box:
        es = self.escritor
        propia = self._propio(text) if text in G.PALABRAS else None
        if propia is not None:
            q = propia.escalada(scale * (1 + self.rng.uniform(-0.03, 0.03)))
            return self._caja(text, q.trazos, q.w, q.h, q.base)
        if es.cursiva is not None and len(text) > 1 and all(W._es_letra_cursiva(c) for c in text):
            pz = es.palabra(text)                      # una palabra dentro del cálculo sale enlazada
            k = self.k_texto * scale
            elems = {}
            for n, clase, ts in pz.partes:
                e = elems.setdefault((n, clase == "union"), Elem(text[n] if clase != "union" else "", [], "union" if clase == "union" else "letra"))
                e.trazos += T.transformar(ts, k)
            c = T.caja([t for e in elems.values() for t in e.trazos], 2)
            if c:
                b = Box(c[2] - c[0], c[3] - c[1], -c[1], list(elems.values()))
                b.elems = b.mover(-c[0], -c[1])
                return b
        boxes = []
        for ch in text:
            if ch == " ":
                boxes.append(self.blank(max(4, self.xh * scale * .45), self.xh * scale, self.xh * scale * .75))
                continue
            b = self.signo(ch, scale)
            if b:
                boxes.append(b)
        return self.join(boxes, scale)

    def join(self, boxes, scale) -> Box:
        if not boxes:
            return self.blank(2, self.xh * scale, self.xh * scale * .75)
        # la punta no se achica con la letra: en los índices hace falta separar un poco más para que no se junten
        gap = max(2.0, self.xh * scale * .12) + 6.0 * max(0.0, 1.0 - scale)
        base = max(b.base for b in boxes)
        bottom = max(b.h - b.base for b in boxes)
        x, elems = 0.0, []
        for b in boxes:
            elems += b.mover(x, base - b.base)
            x += b.w + gap
        return Box(x - gap, max(1.0, base + bottom), base, elems)

    def _estirar(self, b: Box, alto, ancho=None) -> Box:
        """Cambia el tamaño de un signo sin tocar el grosor de su línea."""
        ky, kx = alto / b.h, (ancho / b.w if ancho else 1.0)
        return Box(b.w * kx, alto, b.base * ky, [Elem(e.ch, T.transformar(e.trazos, kx, escala_y=ky), e.clase, e.grupo) for e in b.elems])

    def _delimitar(self, a, dentro: Box, c, scale) -> Box:
        """Paréntesis, corchetes o llaves del alto de lo que encierran."""
        eje = EJE * self.cap * scale
        medio = dentro.base - eje
        alto = 2.0 * max(medio, dentro.h - medio) + 0.16 * self.cap * scale
        cajas = []
        for ch in (a, None, c):
            if ch is None:
                cajas.append(dentro)
                continue
            b = self.signo(ch, scale) if ch else None
            if b is None:
                continue
            if alto > b.h * 1.12:
                b = self._estirar(b, alto, b.w * min(1.6, (alto / b.h) ** 0.35))
                b.base = b.h / 2 + eje
            cajas.append(b)
        return self.join(cajas, scale)

    def _emparejar(self, nodos, cajas, scale):
        """En una secuencia, agranda los paréntesis que rodean algo alto (una fracción, por ejemplo)."""
        pila = []
        for i, n in enumerate(nodos):
            if n[0] != "text" or len(n[1]) != 1:
                continue
            ch = n[1]
            if ch in "([{" or (ch == "|" and not (pila and pila[-1][0] == "|")):
                pila.append((ch, i))
            elif pila and ch == CIERRA[pila[-1][0]]:
                _, j = pila.pop()
                medio = [c for c in cajas[j + 1:i]]
                if not medio or cajas[j] is None or cajas[i] is None:
                    continue
                eje = EJE * self.cap * scale
                alto = 2.0 * max(max(c.base - eje, c.h - c.base + eje) for c in medio)
                for k in (j, i):
                    b = cajas[k]
                    if alto > 1.18 * b.h:
                        q = self._estirar(b, alto + 0.10 * self.cap * scale, b.w * min(1.6, (alto / b.h) ** 0.35))
                        q.base = q.h / 2 + eje
                        cajas[k] = q
        return cajas

    def render_node(self, node, scale, nivel=0) -> Box:
        typ = node[0]
        if typ == "text":
            return self.text_box(node[1], scale)
        if typ == "seq":
            nodos = [n for n in node[1] if n != ("text", "")]
            cajas = [self.render_node(n, scale, nivel + 1) for n in nodos]
            cajas = self._operadores_altos(nodos, cajas, scale)
            cajas = self._emparejar(nodos, cajas, scale)
            if nivel == 0:
                self._agrupar(nodos, cajas)
            return self.join(cajas, scale)
        if typ == "scripts":
            return self._scripts(node, scale, nivel)
        if typ == "frac":
            return self._fraccion(node, scale, nivel)
        if typ == "pila":
            a, b = self.render_node(node[1], scale * .8, nivel + 1), self.render_node(node[2], scale * .8, nivel + 1)
            w, gap = max(a.w, b.w), 0.22 * self.xh * scale
            h = a.h + gap + b.h
            return Box(w, h, h / 2 + EJE * self.cap * scale, a.mover((w - a.w) / 2, 0) + b.mover((w - b.w) / 2, a.h + gap))
        if typ == "deli":
            return self._delimitar(node[1], self.render_node(node[2], scale, nivel + 1), node[3], scale)
        if typ == "sqrt":
            return self._raiz(node, scale, nivel)
        if typ == "sobre":
            return self._sobre(node, scale, nivel)
        if typ == "underline":
            c = self.render_node(node[1], scale, nivel + 1)
            return self._subrayar(c, scale, None)
        if typ == "boxed":
            c = self.render_node(node[1], scale, nivel + 1)
            return self._recuadrar(c, scale, None)
        if typ == "resultado":
            c = self.render_node(node[1], scale, nivel + 1)
            formato = self.mate.get("formato", "normal")
            if formato == "subrayada":
                return self._subrayar(c, scale, self.mate.get("subrayado"))
            if formato == "recuadro":
                return self._recuadrar(c, scale, self.mate.get("recuadro"))
            return c
        return self.blank(2, self.xh * scale, self.xh * scale * .75)

    @staticmethod
    def _agrupar(nodos, cajas):
        """Numera las «palabras» del cálculo: cada término, fracción, raíz u operador va por su cuenta."""
        g, nuevo = 0, True
        for n, c in zip(nodos, cajas):
            if n[0] == "text" and not n[1].strip():
                g, nuevo = g + 1, True
                continue
            suelto = n[0] in ("frac", "sqrt", "boxed", "underline", "resultado", "deli", "pila") or (n[0] == "text" and n[1] in BINARIOS)
            if suelto and not nuevo:
                g += 1
            for e in c.elems:
                e.grupo = g
            nuevo = False
            if suelto:
                g, nuevo = g + 1, True

    def _operadores_altos(self, nodos, cajas, scale):
        """∑, ∏ e ∫ crecen; la integral, hasta la altura de lo que integra."""
        for i, n in enumerate(nodos):
            ch = n[1] if n[0] == "text" else n[1][1] if n[0] == "scripts" and n[1][0] == "text" else ""
            if ch in ("∫", "∮") and n[0] == "text":
                resto = [c for c in cajas[i + 1:i + 4]]
                alto = max([c.h for c in resto] + [0]) * 1.10
                if alto > cajas[i].h:
                    q = self._estirar(cajas[i], min(alto, 2.3 * cajas[i].h))
                    q.base = q.h / 2 + EJE * self.cap * scale
                    cajas[i] = q
        return cajas

    def _operador(self, ch, scale) -> Box | None:
        b = self.signo(ch, scale)
        if b is None:
            return None
        if ch in ("∑", "∏"):
            b = self._estirar(b, 1.32 * self.cap * scale, b.w * 1.32 * self.cap * scale / b.h)
        elif b.h < 1.5 * self.cap * scale:
            b = self._estirar(b, 1.5 * self.cap * scale, b.w * 1.12)
        b.base = b.h / 2 + EJE * self.cap * scale
        return b

    def _scripts(self, node, scale, nivel) -> Box:
        nb, nsup, nsub = node[1], node[2], node[3]
        nombre = nb[1] if nb[0] == "text" else ""
        op = nombre in OPERADORES
        base = (self._operador(nombre, scale) if op else None) or self.render_node(nb, scale, nivel + 1)
        pilar = nombre in CON_LIMITES or nombre in ("∑", "∏")
        ks = scale * (.60 if pilar else .66)
        c_sup = self._colocacion("exponente", 0.0, 1.7) if nsup and not (pilar or op) else None
        c_sub = self._colocacion("subindice", -1.5, 0.3) if nsub and not (pilar or op) else None
        sup = self.render_node(nsup, scale * c_sup[0] if c_sup else ks, nivel + 1) if nsup else None
        sub = self.render_node(nsub, scale * c_sub[0] if c_sub else ks, nivel + 1) if nsub else None
        if pilar:                                        # arriba y abajo
            gap = 0.27 * self.xh * scale
            w = max(b.w for b in (base, sup, sub) if b)
            y, elems = 0.0, []
            if sup:
                elems += sup.mover((w - sup.w) / 2, 0)
                y = sup.h + gap
            elems += base.mover((w - base.w) / 2, y)
            b0 = y + base.base
            y += base.h
            if sub:
                elems += sub.mover((w - sub.w) / 2, y + gap)
                y += gap + sub.h
            return Box(w, y, b0, elems)
        if op:                                           # integral: extremos a la derecha
            x_sup, x_sub = base.w + 2, base.w * 0.62
            top = (sup.h * .45 if sup else 0)
            elems = base.mover(0, top)
            w, h = base.w, top + base.h
            if sup:
                elems += sup.mover(x_sup, 0)
                w = max(w, x_sup + sup.w)
            if sub:
                y = top + base.h - sub.h * .60
                elems += sub.mover(x_sub, y)
                w, h = max(w, x_sub + sub.w), max(h, y + sub.h)
            return Box(w, h, top + base.base, elems)
        alto_x = min(base.base, max(self.xh * scale, base.base * .78))
        pie = 0.42 * alto_x if c_sup is None else c_sup[1] * self.xh * scale + 0.6 * (alto_x - self.xh * scale)
        top = max(0.0, (sup.h + pie - base.base) if sup else 0.0)
        elems, w, h = base.mover(0, top), base.w, top + base.h
        if sup:
            y = top + base.base - pie - sup.h
            elems += sup.mover(base.w + 2, max(0.0, y))
            w = max(w, base.w + 2 + sup.w)
        if sub:
            y = top + base.base - (0.30 * sub.h if c_sub is None else c_sub[1] * self.xh * scale + sub.h)
            elems += sub.mover(base.w + 2, y)
            w, h = max(w, base.w + 2 + sub.w), max(h, y + sub.h)
        return Box(w + 3, h, top + base.base, elems)

    def _fraccion(self, node, scale, nivel) -> Box:
        k = scale * .78 if scale > 0.55 else scale * .92
        num, den = self.render_node(node[1], k, nivel + 1), self.render_node(node[2], k, nivel + 1)
        pad, gap = max(6.0, self.xh * scale * .24), max(6.0, self.xh * scale * .22)
        w = max(num.w, den.w) + pad * 2
        bar = self.raya(w, scale)
        h = num.h + den.h + gap * 2 + bar.h
        y = num.h + gap
        elems = num.mover((w - num.w) / 2, 0) + bar.mover(0, y) + den.mover((w - den.w) / 2, y + bar.h + gap)
        return Box(w, h, y + bar.h / 2 + EJE * self.cap * scale, elems)

    # --- raíz ----------------------------------------------------------------------------------------------
    def _muestra_raiz(self):
        """(gancho, raya): el trazo inclinado en V con su subida, y la línea de arriba si la dibujó."""
        m = self._propio("root")
        if m is None:
            q = self.g.simple("check", self.rng) if self.g.tiene("check") else None
            m = q.escalada(self.cap / self.g.cap) if q else self._modelo("√")
        return separar_raiz(m.trazos)

    def _raiz(self, node, scale, nivel) -> Box:
        dentro = self.render_node(node[1], scale, nivel + 1)
        gancho, linea = self._muestra_raiz()
        aire = max(5.0, self.xh * scale * .20)
        alto = dentro.h + aire + 3
        # el gancho se estira a lo alto; a lo ancho crece poco, como hace una mano
        x0, y0 = float(gancho[:, 0].min()), float(gancho[-1, 1])
        fondo = float(gancho[:, 1].max())
        ky = alto / max(fondo - y0, 1.0)
        kx = scale * float(np.clip((ky / scale) ** 0.45, 0.8, 1.55))
        g = gancho.copy()
        g[:, 0] = (gancho[:, 0] - x0) * kx
        g[:, 1] = (gancho[:, 1] - y0) * ky
        # la palomita inicial no debe crecer con una fracción de tres pisos: se comprime hacia abajo
        v = int(np.argmax(g[:, 1]))
        tope = alto - 1.05 * self.cap * scale
        if v > 2 and g[:v, 1].min() < tope:
            a, b = float(g[:v, 1].min()), float(g[v, 1])
            g[:v, 1] = b - (b - g[:v, 1]) * (b - tope) / max(b - a, 1.0)
        x_esq = float(g[-1, 0])
        pad = max(4.0, self.xh * scale * .16)
        largo = pad + dentro.w + pad
        r = self._linea_superior(linea, largo, scale)
        r[:, 0] += x_esq
        sube = -float(min(r[:, 1].min(), 0.0))
        trazo = T.remuestrear(np.vstack([g, r[1:]]), 2.0)
        trazo[:, 3] = 1.0
        izq = 0.0
        elems = []
        if node[2] is not None:
            ind = self.render_node(node[2], scale * .50, nivel + 1)
            aire_i = 0.07 * self.cap * scale
            y_v = float(g[:max(v, 1), 1].min())              # punta de la palomita
            y_ind = y_v - aire_i - ind.h                      # el índice se apoya encima de ella
            arriba = max(0.0, -(y_ind + sube))
            sube += arriba
            # y no toca la subida: se mide dónde va la línea a la altura del índice
            subida = g[v:]
            cerca = subida[subida[:, 1] <= y_v - aire_i * 0.5]
            hueco = float(cerca[:, 0].min() if len(cerca) else g[v, 0]) - 1.6 * aire_i
            izq = max(0.0, ind.w - hueco)
            elems += ind.mover(izq + hueco - ind.w, y_ind + sube)
        elems.append(Elem("√", T.mover([trazo], izq, sube), "marca"))
        elems += dentro.mover(izq + x_esq + pad, sube + aire)
        return Box(izq + x_esq + largo, sube + alto, sube + aire + dentro.base, elems)

    def _linea_superior(self, linea, largo, scale):
        """La raya de la raíz del ancho exacto de lo que cubre, con su ondulación original."""
        if linea is None or len(linea) < 3 or T.largo(linea) < 0.25 * self.cap:
            t = self.raya(largo, scale).elems[0].trazos[0].copy()
            t[:, :2] -= t[0, :2]
            return t
        t = linea.copy()
        t[:, :2] -= t[0, :2]
        ancho = max(float(t[-1, 0]), 1.0)
        # quita la pendiente larga: si no, en una raíz ancha la línea subiría o bajaría demasiado
        pend = float(t[-1, 1]) / ancho
        ond = t[:, 1] - pend * t[:, 0]
        t[:, 0] *= largo / ancho
        t[:, 1] = ond * min(1.0, scale) + float(np.clip(pend * largo, -0.07 * self.cap, 0.07 * self.cap)) * t[:, 0] / largo
        return t

    def _sobre(self, node, scale, nivel) -> Box:
        c = self.render_node(node[1], scale, nivel + 1)
        gap = max(4.0, self.xh * scale * .16)
        if node[2] == "raya":
            m = self.raya(c.w, scale)
        elif node[2] == "→":
            m = self.signo("→", scale * .62)
            m = self._estirar(m, m.h, max(c.w, m.w * .7))
        elif node[2] == "^":
            a = self.cap * scale * .16
            t = T.trazo(T.curva_por([[0, a], [a * 1.1, 0]], 2.0).tolist() + T.curva_por([[a * 1.1, 0], [a * 2.3, a]], 2.0)[1:].tolist())
            m = self._caja("^", [t], a * 2.3, a, 0, "marca")
        else:
            m = self.join([self.signo(".", scale) for _ in node[2]], scale)
        w = max(c.w, m.w)
        marcas = m.mover((w - m.w) / 2, 0)
        for e in marcas:
            e.clase = "marca"
        return Box(w, c.h + gap + m.h, c.base + gap + m.h, marcas + c.mover((w - c.w) / 2, m.h + gap))

    # --- formato de la respuesta --------------------------------------------------------------------------
    def _subrayar(self, c: Box, scale, diseno) -> Box:
        if diseno and diseno.get("trazos"):
            return self._con_diseno(c, scale, diseno, "subrayado")
        d = diseno or {}
        tam, grosor = float(d.get("tamano") or 1), float(d.get("grosor") or 1)
        gap = max(4.0, self.xh * scale * .20) + float(d.get("dy") or 0) * self.xh * scale
        ext = max(3.0, self.xh * scale * .15) * tam
        bar = self.raya(c.w + 2 * ext, scale)
        elems = c.mover(ext, 0) + bar.mover(float(d.get("dx") or 0) * self.xh * scale, c.h + gap)
        for t in elems[-1].trazos:
            t[:, 3] = grosor
        return Box(c.w + 2 * ext, c.h + max(gap, 0) + bar.h, c.base, elems)

    def _recuadrar(self, c: Box, scale, diseno) -> Box:
        if diseno and diseno.get("trazos"):
            return self._con_diseno(c, scale, diseno, "recuadro")
        d = diseno or {}
        tam, grosor = float(d.get("tamano") or 1), float(d.get("grosor") or 1)
        px, py = max(9.0, self.xh * scale * .50) * tam, max(7.0, self.xh * scale * .36) * tam
        W0, H0 = c.w + 2 * px, c.h + 2 * py
        # cuatro rayas de la persona; las esquinas se pasan o se quedan cortas unas décimas
        s = lambda: self.rng.uniform(-0.6, 2.6) * scale
        lados = []
        for ancho, giro, x, y in ((W0, 0, 0, 0), (H0, 90, W0, 0), (W0, 0, 0, H0), (H0, 90, 0, 0)):
            a, b = s(), s()
            t = self.raya(ancho + a + b, scale).elems[0].trazos[0].copy()
            t[:, 0] -= a
            t[:, 1] -= t[:, 1].mean()
            if giro:
                t[:, [0, 1]] = np.column_stack([-t[:, 1], t[:, 0]])
            t[:, 0] += x
            t[:, 1] += y
            t[:, 3] = grosor
            lados.append(t)
        dx, dy = float(d.get("dx") or 0) * self.xh * scale, float(d.get("dy") or 0) * self.xh * scale
        elems = [Elem("recuadro", T.mover(lados, dx, dy), "marca")] + c.mover(px, py)
        return Box(W0, H0, c.base + py, elems)

    def _con_diseno(self, c: Box, scale, d, nombre) -> Box:
        """Línea o recuadro que dibujó la persona alrededor de un ejemplo.

        Sus trazos vienen con el contenido en el cuadrado 0..1. Lo que cae dentro se estira con la
        respuesta; lo que sobresale conserva su distancia. Así el mismo dibujo sirve para «5» y para una
        fracción larga sin deformar las esquinas.
        """
        ref = d.get("ref") or [4.0, 1.6]                # tamaño del ejemplo en alturas de «a»
        tam, grosor = float(d.get("tamano") or 1), float(d.get("grosor") or 1)
        u = self.xh * scale
        ox, oy = float(d.get("dx") or 0) * u, float(d.get("dy") or 0) * u
        lados = []
        for plano in d["trazos"]:
            q = np.asarray(plano, np.float32).reshape(-1, 4)
            if len(q) < 2:
                continue
            t = np.empty((len(q), 4), np.float32)
            for k, (lado, r) in enumerate(((c.w, ref[0]), (c.h, ref[1]))):
                v = q[:, k]
                t[:, k] = np.where(v < 0, v * r * u * tam, np.where(v > 1, lado + (v - 1) * r * u * tam, v * lado))
            t[:, 0] += ox
            t[:, 1] += oy
            t[:, 2] = np.where(q[:, 2] >= 0, q[:, 2], np.nan)
            t[:, 3] = grosor
            t = T.suavizar(T.remuestrear(t, 2.0), 1.4)
            lados.append(t)
        if not lados:
            sin = {k: v for k, v in d.items() if k != "trazos"}
            return self._subrayar(c, scale, sin) if nombre == "subrayado" else self._recuadrar(c, scale, sin)
        x0, y0, x1, y1 = T.caja(lados, 2)
        izq, arr = max(0.0, -x0), max(0.0, -y0)
        elems = [Elem(nombre, T.mover(lados, izq, arr), "marca")] + c.mover(izq, arr)
        return Box(max(c.w, x1) + izq, max(c.h, y1) + arr, c.base + arr, elems)

    # --- renglones --------------------------------------------------------------------------------------------
    def render_line(self, source) -> Box:
        return self.render_node(Parser(source).expr(), self.scale)

    @staticmethod
    def _puntos_corte_superior(text, estricto=True, espacios=False):
        """Puntos donde se puede continuar un renglón sin partir fracciones, raíces ni exponentes.
        estricto: tampoco corta dentro de paréntesis.  espacios: permite cortar en cualquier espacio."""
        cortes, braces, parens, i = [], 0, 0, 0
        operadores = (r"\cdot", r"\times", r"\div", r"\lim", r"\Rightarrow", " = ", " + ", " - ", " × ", " ÷ ", " [", " ...")
        while i < len(text):
            if text.startswith(r"\{", i) or text.startswith(r"\}", i):
                i += 2
                continue
            ch = text[i]
            if ch == "{": braces += 1
            elif ch == "}": braces = max(0, braces - 1)
            elif ch == "(": parens += 1
            elif ch == ")": parens = max(0, parens - 1)
            if braces == 0 and (parens == 0 or not estricto):
                matched = next((op for op in operadores if text.startswith(op, i)), None)
                if matched:
                    # El corte va antes del operador: el operador abre el renglón siguiente.
                    pos = i + (1 if matched.startswith(" ") else 0)
                    if pos > 0:
                        cortes.append(pos)
                    i += len(matched)
                    continue
                if espacios and ch == " " and i > 0 and text[i - 1] != " " and text[i + 1:].strip():
                    cortes.append(i + 1)
            i += 1
        return sorted(set(cortes))

    MIN_SCALE = 0.92

    def _ajustar_y_partir(self, content, indent_px, maxw):
        """Prefiere renglones nuevos; nunca reduce la escritura por debajo del mínimo legible."""
        cache = {}

        def box(txt):
            b = cache.get(txt)
            if b is None:
                self.scale = 1.0
                b = self.render_line(txt)
                if b.w + indent_px > maxw:
                    self.scale = self.MIN_SCALE
                    b = self.render_line(txt)
                b.texto = txt
                cache[txt] = b
                self.scale = 1.0
            return b

        def partir(estricto, espacios):
            chunks, rest = [], content.strip()
            while rest:
                if box(rest).w + indent_px <= maxw:
                    chunks.append(box(rest))
                    return chunks, True
                # el corte MÁS LARGO que quepa: se prueba de mayor a menor y se para en el primero
                elegido = None
                for cut in reversed(self._puntos_corte_superior(rest, estricto, espacios)):
                    left = rest[:cut].rstrip()
                    if left and box(left).w + indent_px <= maxw:
                        elegido = (cut, left)
                        break
                if elegido is None:
                    chunks.append(box(rest))
                    return chunks, False
                cut, left = elegido
                chunks.append(box(left))
                rest = rest[cut:].strip()
            return chunks, True

        full = box(content)
        if full.w + indent_px <= maxw:
            return [full]
        mejor = None
        for estricto, espacios in ((True, False), (False, False), (True, True), (False, True)):
            chunks, ok = partir(estricto, espacios)
            if ok:
                return chunks
            mejor = mejor or chunks
        # Último recurso: reducir un poco el segmento que no cabe, en vez de salirse de la hoja.
        ajustados = []
        for b in mejor:
            if b.w + indent_px > maxw:
                k = (maxw - indent_px) / b.w
                b = Box(b.w * k, b.h * k, b.base * k, [Elem(e.ch, T.transformar(e.trazos, k), e.clase, e.grupo) for e in b.elems], b.texto)
            ajustados.append(b)
        return ajustados

    def a_renglon(self, b: Box, x, y) -> E.Renglon:
        """Caja colocada en la hoja: presión, semillas y agrupación por términos."""
        base = I.presion_base(self.config["tinta"])
        nrng = self.escritor.nrng
        r = E.Renglon(b.texto, base=y, x=x, clase="calculo")
        grupos: dict = {}
        for e in b.elems:
            ts = []
            for t in T.mover(e.trazos, x, y - b.base):
                q = T.remuestrear(t, W.PASO)
                ts.append(T.fijar(T.presion_natural(T.suavizar(q, 0.9), nrng, W.PASO, base)))
            if ts:
                grupos.setdefault(e.grupo, []).append(E.Letra(e.ch, ts, self.rng.randrange(1, W.SEMILLA_MAX), clase=e.clase))
        for g in sorted(grupos):
            letras = grupos[g]
            r.palabras.append(E.Palabra("".join(l.ch if len(l.ch) == 1 or l.ch in G.PALABRAS else "" for l in letras), letras))
        return r

    def render_page(self, source) -> list:
        """Lista de páginas (cada una, una lista de renglones)."""
        geo = self.config["geometria"]
        lineas = source.splitlines() or [source]
        if self.mate.get("formato", "normal") != "normal":
            lineas = marcar_resultado(lineas, self.mate.get("aplicar", "ultima"))
        margen, maxw = geo["izq"], geo["ancho"] - geo["izq"] - geo["der"]
        rendered = []
        space_width = max(4.0, self.xh * .45)
        for line in lineas:
            indent = len(line.expandtabs(4)) - len(line.expandtabs(4).lstrip(" "))
            content = line.strip()
            indent_px = min(indent * space_width, 0.45 * maxw)   # los espacios iniciales son sangría
            if not content:
                rendered.append((None, 0.0))
                continue
            for j, b in enumerate(self._ajustar_y_partir(content, indent_px, maxw)):
                rendered.append((b, indent_px if j == 0 else space_width * 1.5))
        # con renglones impresos, la línea base cae sobre ellos; en hoja lisa se avanza libremente
        f = self.config["fondo"]
        paso = float(geo["interlineado"])
        impresa = f.get("tipo") == "foto" or F._tiene_lineas(f)
        y0 = float(geo["primera"])
        techo, piso = max(30.0, y0 - 1.5 * self.cap), geo["alto"] - geo["inf"] * 0.75
        gap_min = max(8.0, self.xh * .50)          # dos recuadros seguidos no deben parecer uno solo
        paginas, renglones, fondo_ant, y_ant = [], [], None, None

        def ajustar(y):
            return y0 + math.ceil((y - y0) / paso - 0.12) * paso if impresa else y

        for b, sangria in rendered:
            if b is None:
                y_ant = (y_ant if y_ant is not None else y0 - paso) + (paso if impresa else max(24.0, 0.72 * paso))
                fondo_ant = max(fondo_ant or 0.0, y_ant)
                continue
            minimo = y0 if y_ant is None else y_ant + (paso if impresa else max(paso * 1.05, 1.25 * self.cap))
            if fondo_ant is not None:
                minimo = max(minimo, fondo_ant + gap_min + b.base)
            else:
                minimo = max(minimo, techo + b.base)
            y = ajustar(minimo)
            if y + b.h - b.base > piso and renglones:
                if len(paginas) >= MAX_PAGINAS - 1:
                    self.missing.add(f"[el contenido superó el máximo de {MAX_PAGINAS} páginas]")
                    break
                paginas.append(renglones)
                renglones = []
                y = ajustar(max(y0, techo + b.base))
            if y + b.h - b.base > piso + 0.5 * paso:
                self.missing.add("[una expresión supera la altura disponible]")
                continue
            x = margen + sangria
            if x + b.w > geo["ancho"] - 40:
                x = max(40.0, geo["ancho"] - 40 - b.w)
            renglones.append(self.a_renglon(b, x, y))
            y_ant, fondo_ant = y, y + b.h - b.base
        if renglones or not paginas:
            paginas.append(renglones)
        return paginas


def _encadenar(ts):
    """Une los trazos del gancho en un solo recorrido que empieza en la punta izquierda."""
    libres = [t for t in ts if len(t) > 1]
    puntas = [(float(t[e, 0]), i, e) for i, t in enumerate(libres) for e in (0, -1)]
    _, i, e = min(puntas)
    t = libres.pop(i)
    camino = [t if e == 0 else t[::-1]]
    while libres:
        fin = camino[-1][-1, :2]
        d, i, e = min((float(np.hypot(*(t[e, :2] - fin))), i, e) for i, t in enumerate(libres) for e in (0, -1))
        t = libres.pop(i)
        camino.append(t if e == 0 else t[::-1])
    return np.vstack(camino)


def separar_raiz(trazos):
    """Divide una raíz dibujada en su gancho (V y subida) y su línea superior.

    Devuelve (gancho, línea o None). El gancho va de izquierda a derecha y termina exactamente donde
    empieza la línea, sin importar en qué orden ni en cuántos trazos se dibujó.
    """
    ts = [t for t in trazos if len(t) > 1]
    c = T.caja(ts)
    ancho, alto = max(c[2] - c[0], 1.0), max(c[3] - c[1], 1.0)
    linea = None
    if len(ts) > 1:
        # línea en un trazo aparte: ancha, baja y en la parte de arriba
        planos = [t for t in ts if np.ptp(t[:, 0]) > 2.2 * np.ptp(t[:, 1]) and t[:, 1].mean() < c[1] + 0.40 * alto
                  and t[:, 0].max() > c[0] + 0.55 * ancho]
        if planos:
            linea = max(planos, key=lambda t: float(np.ptp(t[:, 0])))
            ts = [t for t in ts if t is not linea]
    if not ts:
        return linea, None
    g = T.remuestrear(_encadenar(ts), 1.5)
    fondo = int(np.argmax(g[:, 1]))
    if fondo > len(g) - 4:                                # se quedó al revés: la subida quedó primero
        g = g[::-1].copy()
        fondo = len(g) - 1 - fondo
    cima = fondo + int(np.argmin(g[fondo:, 1]))
    # dentro del mismo trazo, la línea empieza donde la subida se acuesta
    d = np.diff(g[:, :2], axis=0)
    d = np.stack([np.convolve(np.pad(d[:, k], 2, mode="edge"), np.ones(5) / 5, mode="valid") for k in (0, 1)], 1)
    plano = np.abs(d[:, 1]) < 0.62 * np.abs(d[:, 0])
    umbral = g[fondo, 1] - 0.55 * (g[fondo, 1] - g[cima, 1])
    ini = None
    for i in range(fondo + 3, len(plano) - 2):
        if plano[i:i + 4].all() and g[i, 1] < umbral:
            ini = i
            break
    if ini is not None and len(g) - ini > 3:
        if linea is None:
            linea = g[ini:].copy()
        g = g[:ini + 1].copy()
    elif cima > fondo:
        g = g[:cima + 1].copy()
    if linea is not None and linea[0, 0] > linea[-1, 0]:
        linea = linea[::-1].copy()
    return g, linea


def generar(source: str, config: dict):
    """(Escena, avisos) de un cálculo."""
    c = W.preparar(config)
    r = MathRenderer(c)
    paginas = r.render_page(source.replace("\r", ""))
    geo = c["geometria"]
    esc = E.Escena(int(geo["ancho"]), int(geo["alto"]), c["fondo"], c["tinta"], c["semilla"], "calculo", c)
    esc.paginas = [E.Pagina(p, W.semilla_de_pagina(c["semilla"], i)) for i, p in enumerate(paginas, 1)]
    avisos = r.escritor.avisos()
    avisos["faltan"] = sorted(set(avisos["faltan"]) | r.missing)
    avisos["modelo"] = sorted(set(avisos["modelo"]) | r.del_modelo)
    return esc, avisos


if __name__ == "__main__":
    import argparse
    import pintor
    ap = argparse.ArgumentParser(description="Convierte código matemático a escritura manuscrita.")
    ap.add_argument("--archivo", required=True)
    ap.add_argument("--salida", required=True)
    ap.add_argument("--config", default="{}")
    a = ap.parse_args()
    esc, avisos = generar(Path(a.archivo).read_text(encoding="utf-8"), json.loads(a.config))
    for i in range(len(esc.paginas)):
        s = Path(a.salida)
        pintor.imagen(esc, i).save(s if i == 0 else s.with_name(f"{s.stem}_{i + 1}{s.suffix}"), compress_level=1)
    print(avisos)
