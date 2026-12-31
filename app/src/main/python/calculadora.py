"""Calculadora de Free Notes: aritmética exacta, procedimiento paso a paso y lectura de la geometría de los trazos.

No sabe nada de pantallas ni de reconocimiento. La app reconoce cada pedazo de tinta y aquí se arma la
expresión, se resuelve y se decide dónde va cada cosa. Si algo es ambiguo se rechaza: nunca se adivina.
"""
from __future__ import annotations

import math
import re
from fractions import Fraction

import numpy as np

MAX_DIGITOS = 60


class Ambigua(ValueError):
    pass


# ------------------------------------------------------------------ texto
_CAMBIOS = {"×": "*", "✕": "*", "✖": "*", "·": "*", "•": "*", "x": "*", "X": "*", "÷": "/", ":": "/",
            "−": "-", "–": "-", "—": "-", "[": "(", "]": ")"}
_SUPER = str.maketrans("⁰¹²³⁴⁵⁶⁷⁸⁹", "0123456789")


def normalizar(texto: str) -> str:
    """Deja solo números y operadores; lanza Ambigua si hay algo que no se puede leer con certeza."""
    s = str(texto or "").strip()
    s = re.sub(r"\s*[=]\s*[?¿]?$", "", s).strip()
    if "=" in s:
        raise Ambigua("Hay más de un signo igual; las ecuaciones todavía no se resuelven.")
    s = re.sub(r"([⁰¹²³⁴⁵⁶⁷⁸⁹]+)", lambda m: "^" + m.group(1).translate(_SUPER), s)
    s = re.sub(r"%\s*de\b", "%*", s, flags=re.I)
    s = "".join(_CAMBIOS.get(c, c) for c in s)
    if re.search(r"\d,\d{3}(?!\d)", s):
        # 1,000 puede ser mil o uno: solo se acepta como millares con la forma completa
        if not re.fullmatch(r"(?:[^\d,]|\d{1,3}(?:,\d{3})+(?:\.\d+)?(?![\d,])|\d+(?![\d,]))*", s):
            raise Ambigua("No sé si la coma separa millares o decimales.")
        s = re.sub(r"(?<=\d),(?=\d{3})", "", s)
    s = re.sub(r"(?<=\d),(?=\d)", ".", s)
    if re.search(r"[\d.]\s+[\d.]", s):
        raise Ambigua("Hay dos números separados sin ningún signo entre ellos.")
    s = re.sub(r"\s+", "", s)
    if not s:
        raise Ambigua("No hay ninguna operación.")
    raro = re.sub(r"[0-9.+\-*/^%()√]", "", s)
    if raro:
        raise Ambigua(f"No entiendo «{raro[0]}» dentro de la operación.")
    return s


# ------------------------------------------------------------------ análisis
class Nodo:
    def __init__(self, op, hijos=(), valor=None, exacto=True):
        self.op, self.hijos, self.valor, self.exacto = op, list(hijos), valor, exacto
        self.grupo = 0          # pares de paréntesis que escribió la persona alrededor


def _analizar(s: str) -> Nodo:
    fichas = re.findall(r"\d+\.\d+|\d+|\.\d+|.", s)
    i = 0

    def ver():
        return fichas[i] if i < len(fichas) else ""

    def tomar():
        nonlocal i
        i += 1
        return fichas[i - 1]

    def suma(hondo):
        a = producto(hondo)
        while ver() in ("+", "-"):
            op = tomar()
            b = producto(hondo)
            if b.op == "%" and not b.grupo:
                raise Ambigua("«+ %» es ambiguo: escribe, por ejemplo, 200 + 10% de 200.")
            a = Nodo(op, [a, b])
        return a

    def producto(hondo):
        a = signo(hondo)
        while ver() in ("*", "/") or ver() in ("(", "√"):
            op = tomar() if ver() in ("*", "/") else "*"
            a = Nodo(op, [a, signo(hondo)])
        return a

    def signo(hondo):
        if hondo > 60:
            raise Ambigua("La operación tiene demasiados niveles.")
        if ver() == "-":
            tomar()
            return Nodo("neg", [signo(hondo + 1)])
        if ver() == "+":
            tomar()
            return signo(hondo + 1)
        return potencia(hondo)

    def potencia(hondo):
        a = primario(hondo)
        if ver() == "^":
            tomar()
            a = Nodo("^", [a, signo(hondo + 1)])
        if ver() == "%":
            tomar()
            a = Nodo("%", [a])
        return a

    def primario(hondo):
        t = ver()
        if t == "(":
            tomar()
            a = suma(hondo + 1)
            if ver() != ")":
                raise Ambigua("Falta cerrar un paréntesis.")
            tomar()
            a.grupo += 1
            return a
        if t == "√":
            tomar()
            return Nodo("√", [primario(hondo + 1)])
        if t and (t[0].isdigit() or (t[0] == "." and len(t) > 1)):
            tomar()
            if len(t) > MAX_DIGITOS:
                raise Ambigua("El número es demasiado largo.")
            return Nodo("n", valor=Fraction(t))
        raise Ambigua("Falta un número." if not t or t in "+-*/^%)" else f"No entiendo «{t}».")

    raiz = suma(0)
    if i != len(fichas):
        raise Ambigua("Sobra algo al final de la operación.")
    return raiz


# ------------------------------------------------------------------ valores y formato
def _grande(v: Fraction) -> bool:
    return max(v.numerator.bit_length(), v.denominator.bit_length()) > 600


def _decimal(v: Fraction):
    """Texto decimal exacto, o None si no termina."""
    d, dos, cinco = v.denominator, 0, 0
    while d % 2 == 0:
        d, dos = d // 2, dos + 1
    while d % 5 == 0:
        d, cinco = d // 5, cinco + 1
    lugares = max(dos, cinco)
    if d != 1 or lugares > 12:
        return None
    n = abs(v.numerator) * 10 ** lugares // v.denominator
    t = str(n).rjust(lugares + 1, "0")
    if lugares:
        t = t[:-lugares] + "." + t[-lugares:]
    return ("-" if v < 0 else "") + t


def formato(v: Fraction, exacto=True) -> str:
    if exacto:
        d = _decimal(v)
        if d is not None:
            return d
        if v.denominator <= 100000:
            return f"{v.numerator}/{v.denominator}"
    return f"{float(v):.10g}"


def _operar(n: Nodo):
    a = n.hijos[0].valor
    b = n.hijos[1].valor if len(n.hijos) > 1 else None
    exacto = all(h.exacto for h in n.hijos)
    if n.op == "+":
        v = a + b
    elif n.op == "-":
        v = a - b
    elif n.op == "*":
        v = a * b
    elif n.op == "/":
        if b == 0:
            raise ValueError("No se puede dividir entre cero.")
        v = a / b
    elif n.op == "neg":
        v = -a
    elif n.op == "%":
        v = a / 100
    elif n.op == "√":
        if a < 0:
            raise ValueError("La raíz de un número negativo no es un número real.")
        p, q = math.isqrt(a.numerator), math.isqrt(a.denominator)
        if p * p == a.numerator and q * q == a.denominator:
            v = Fraction(p, q)
        else:
            v, exacto = Fraction(math.sqrt(a)), False
    else:
        if a == 0 and b < 0:
            raise ValueError("No se puede dividir entre cero.")
        if b.denominator == 1:
            bits = max(a.numerator.bit_length(), a.denominator.bit_length())
            if abs(b) > 1000 or (bits > 1 and bits * abs(b) > 1200):
                raise ValueError("El resultado es demasiado grande.")
            v = a ** int(b)
        else:
            if a < 0:
                raise ValueError("Esa potencia no es un número real.")
            try:
                v, exacto = Fraction(float(a) ** float(b)), False
            except OverflowError:
                raise ValueError("El resultado es demasiado grande.") from None
    if _grande(v):
        raise ValueError("El resultado es demasiado grande.")
    return v, exacto


_RANGO = {"+": 1, "-": 1, "*": 2, "/": 2, "neg": 3, "%": 4, "^": 5, "√": 5}
_SIGNO = {"+": " + ", "-": " − ", "*": " × ", "/": " ÷ "}


def _mostrar(n: Nodo, pide=0) -> str:
    if n.op == "n":
        t = formato(n.valor, n.exacto).replace("-", "−")
        return f"({t})" if (n.valor < 0 or "/" in t) and pide > 1 else t
    r = _RANGO[n.op]
    if n.op == "neg":
        t = "−" + _mostrar(n.hijos[0], 3)
    elif n.op == "%":
        t = _mostrar(n.hijos[0], 4) + "%"
    elif n.op == "√":
        t = "√" + _mostrar(n.hijos[0], 6)
    elif n.op == "^":
        t = _mostrar(n.hijos[0], 6) + "^" + _mostrar(n.hijos[1], 5)
    else:
        t = _mostrar(n.hijos[0], r) + _SIGNO[n.op] + _mostrar(n.hijos[1], r + 1)
    return f"({t})" if r < pide or n.grupo else t


def _listos(n: Nodo, hondo=0, fuera=None):
    fuera = [] if fuera is None else fuera
    hondo += n.grupo
    for h in n.hijos:
        _listos(h, hondo, fuera)
    if n.hijos and all(h.op == "n" for h in n.hijos):
        fuera.append((hondo, _RANGO[n.op], -len(fuera), n))
    return fuera


def resolver(texto: str) -> dict:
    """{"expresion", "resultado", "aproximado", "pasos"}; lanza ValueError con un mensaje para la persona."""
    arbol = _analizar(normalizar(texto))
    expresion = _mostrar(arbol)
    pasos = []
    while arbol.op != "n":
        # primero lo de adentro de los paréntesis; luego raíces y potencias, × ÷, y al final + −
        n = max(_listos(arbol), key=lambda x: x[:3])[3]
        antes = _mostrar(Nodo(n.op, n.hijos))
        v, exacto = _operar(n)
        n.op, n.hijos, n.valor, n.exacto, n.grupo = "n", [], v, exacto, 0
        nuevo = formato(v, exacto).replace("-", "−")
        if antes != nuevo:                      # cambiar el signo de un número no es un paso
            pasos.append({"operacion": f"{antes} {'=' if exacto else '≈'} {nuevo}", "queda": _mostrar(arbol)})
    exacto = arbol.exacto
    resultado = formato(arbol.valor, exacto)
    aproximado = not exacto
    if exacto and "/" in resultado:
        pasos.append({"operacion": f"{resultado} ≈ {float(arbol.valor):.10g}".replace("-", "−"), "queda": resultado})
    return {"expresion": expresion, "resultado": resultado.replace("-", "−"), "aproximado": aproximado, "pasos": pasos}


def latex(resultado: str) -> str:
    """El resultado como lo escribe el motor de matemáticas (las fracciones van apiladas)."""
    m = re.fullmatch(r"(−?)(\d+)/(\d+)", resultado)
    if m:
        return f"{m.group(1)}\\frac{{{m.group(2)}}}{{{m.group(3)}}}"
    return resultado


# ------------------------------------------------------------------ geometría de la tinta
def _caja(t):
    return float(t[:, 0].min()), float(t[:, 1].min()), float(t[:, 0].max()), float(t[:, 1].max())


def _unir(cajas):
    return min(c[0] for c in cajas), min(c[1] for c in cajas), max(c[2] for c in cajas), max(c[3] for c in cajas)


def _plano(c) -> bool:
    return c[3] - c[1] <= max(5.0, 0.3 * (c[2] - c[0]))


def es_igual(a, b) -> bool:
    """¿Dos trazos (matrices n×k con x, y) forman un signo igual?"""
    ca, cb = _caja(a), _caja(b)
    wa, wb = ca[2] - ca[0], cb[2] - cb[0]
    if not (_plano(ca) and _plano(cb)) or min(wa, wb) < 6 or min(wa, wb) < 0.5 * max(wa, wb):
        return False
    if min(ca[2], cb[2]) - max(ca[0], cb[0]) < 0.55 * min(wa, wb):
        return False
    sep = abs((ca[1] + ca[3]) / 2 - (cb[1] + cb[3]) / 2)
    return 0.08 * max(wa, wb) <= sep <= 1.1 * max(wa, wb)


def renglon_del_igual(trazos, igual) -> list:
    """Índices de los trazos que están a la izquierda del igual y en su mismo renglón.

    trazos: {índice: matriz}; igual: las cajas unidas de los dos trazos del signo.
    """
    x0, y0, x1, y1 = igual
    cy, w = (y0 + y1) / 2, max(x1 - x0, 14.0)
    ref = 1.4 * w
    izq, tomados = x0, []
    libres = {i: _caja(t) for i, t in trazos.items()}
    while True:
        sirven = [i for i, c in libres.items()
                  if c[2] > izq - 1.6 * ref and (c[0] + c[2]) / 2 < x0
                  and c[3] > cy - 1.15 * ref and c[1] < cy + 1.15 * ref and c[3] - c[1] < 5 * ref]
        if not sirven:
            break
        for i in sirven:
            tomados.append(i)
            c = libres.pop(i)
            izq = min(izq, c[0])
        altos = [b[3] - b[1] for b in (_caja(trazos[i]) for i in tomados) if not _plano(b)]
        if altos:
            ref = max(ref * 0.6, float(np.median(altos)))
    return sorted(tomados)


def _es_radical(t, resto) -> bool:
    c = _caja(t)
    w, h = c[2] - c[0], c[3] - c[1]
    if w < 12 or h < 8 or not resto:
        return False
    fin = t[int(len(t) * 0.75):]
    arriba = fin[:, 1].max() - c[1] < 0.3 * h and fin[:, 0].max() - fin[:, 0].min() > 0.15 * w
    baja = int(np.argmax(t[:, 1]))
    dentro = [r for r in resto if r[0] > t[baja, 0] - 2 and r[2] < c[2] + 0.1 * w and (r[1] + r[3]) / 2 > c[1]
              and (r[1] + r[3]) / 2 < c[3] + 0.2 * h]
    return bool(arriba and dentro and t[baja, 0] < c[0] + 0.5 * w)


def estructura(trazos) -> dict:
    """Parte los trazos en pedazos que se reconocen por separado.

    Devuelve {"plantilla": "...{0}...", "hojas": [[índices], ...]}: fracciones apiladas, raíces y
    exponentes se deducen de la posición; todo lo demás lo lee el reconocedor.
    """
    cajas = [_caja(t) for t in trazos]
    hojas: list = []

    def hoja(ids):
        hojas.append(sorted(ids, key=lambda i: (cajas[i][0], i)))
        return "{%d}" % (len(hojas) - 1)

    def armar(ids, hondo=0):
        ids = list(ids)
        if not ids:
            return ""
        if hondo < 4:
            # raíz: un trazo cuyo techo cubre a otros
            for i in sorted(ids, key=lambda i: cajas[i][0]):
                resto = [cajas[j] for j in ids if j != i]
                if _es_radical(trazos[i], resto):
                    c = cajas[i]
                    dentro = [j for j in ids if j != i and c[0] < (cajas[j][0] + cajas[j][2]) / 2 < c[2] + 3
                              and cajas[j][3] > c[1]]
                    antes = [j for j in ids if j != i and j not in dentro and (cajas[j][0] + cajas[j][2]) / 2 <= c[0]]
                    despues = [j for j in ids if j != i and j not in dentro and j not in antes]
                    return armar(antes, hondo + 1) + "√(" + armar(dentro, hondo + 1) + ")" + armar(despues, hondo + 1)
            # fracción: raya larga con trazos enteros arriba y abajo
            barras = sorted((i for i in ids if _plano(cajas[i])), key=lambda i: cajas[i][0] - cajas[i][2])
            for i in barras:
                c = cajas[i]
                margen = 0.12 * (c[2] - c[0])
                en = [j for j in ids if j != i and c[0] - margen < (cajas[j][0] + cajas[j][2]) / 2 < c[2] + margen]
                medio = (c[1] + c[3]) / 2
                num = [j for j in en if cajas[j][3] < medio + 3]
                den = [j for j in en if cajas[j][1] > medio - 3]
                if not num or not den or len(num) + len(den) != len(en):
                    continue
                alto = max(cajas[j][3] - cajas[j][1] for j in en)
                if alto < max(12.0, 0.28 * (c[2] - c[0])) and len(num) == 1 and len(den) == 1:
                    continue            # dos puntos y una raya: es un «÷», lo lee el reconocedor
                antes = [j for j in ids if j != i and j not in en and (cajas[j][0] + cajas[j][2]) / 2 < c[0]]
                despues = [j for j in ids if j != i and j not in en and j not in antes]
                return (armar(antes, hondo + 1) + "((" + armar(num, hondo + 1) + ")/(" + armar(den, hondo + 1) + "))"
                        + armar(despues, hondo + 1))
        return _exponentes(ids)

    def _exponentes(ids):
        # los trazos que se enciman en horizontal forman un signo
        grupos: list = []
        for i in sorted(ids, key=lambda i: cajas[i][0]):
            c = cajas[i]
            if grupos:
                g = grupos[-1][1]
                comun = min(g[2], c[2]) - max(g[0], c[0])
                if comun > 0.25 * min(g[2] - g[0], c[2] - c[0]) or comun > 6:
                    grupos[-1] = (grupos[-1][0] + [i], _unir([g, c]))
                    continue
            grupos.append(([i], c))
        salida, linea, arriba, base = "", [], [], None

        def cerrar():
            nonlocal salida, linea, arriba
            if arriba:
                salida += (hoja(linea) if linea else "") + "^(" + hoja(arriba) + ")"
                linea, arriba = [], []

        for g, c in grupos:
            h = c[3] - c[1]
            if base is not None:
                bh = base[3] - base[1]
                if not _plano(c) and 0.2 * bh < h < 0.75 * bh and c[3] < base[1] + 0.55 * bh and c[1] < base[1] + 0.15 * bh:
                    arriba += g
                    continue
                if arriba and _plano(c) and c[3] < base[1] + 0.35 * bh:       # «−» dentro del exponente
                    arriba += g
                    continue
            cerrar()
            linea += g
            if not _plano(c) and h > 8:
                base = c
        cerrar()
        if linea:
            salida += hoja(linea)
        return salida

    plantilla = armar(range(len(trazos)))
    return {"plantilla": plantilla, "hojas": hojas}


def _legible(candidato: str) -> bool:
    c = re.sub(r"(?<=%)\s*de\b", "", candidato.strip(), flags=re.I)
    return bool(c) and re.fullmatch(r"[0-9.,\s+\-−–—*×✕✖·•xX/÷:^%()\[\]√=⁰¹²³⁴⁵⁶⁷⁸⁹]+", c) is not None


def armar_lectura(plantilla: str, candidatos: list) -> dict:
    """Une lo que reconoció la app. candidatos: una lista de lecturas (de mejor a peor) por hoja.

    Devuelve {"texto", "seguro"}. «seguro» es falso si hubo que descartar la primera lectura de algún
    pedazo: entonces la app pide que la persona confirme antes de escribir nada.
    """
    elegidos, seguro = [], True
    for lista in candidatos:
        lista = [str(c) for c in lista if str(c).strip()]
        bueno = next((k for k, c in enumerate(lista[:5]) if _legible(c)), None)
        if bueno is None:
            seguro = False
            elegidos.append(lista[0] if lista else "?")
        else:
            seguro = seguro and bueno == 0
            elegidos.append(lista[bueno].strip().rstrip("=").strip())
    texto = re.sub(r"\{(\d+)\}", lambda m: elegidos[int(m.group(1))] if int(m.group(1)) < len(elegidos) else "?", plantilla)
    return {"texto": texto, "seguro": seguro}
