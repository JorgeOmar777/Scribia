"""Qué tan pareja y legible es una tipografía, y qué signos conviene corregir.

La legibilidad no es una opinión: cada muestra se dibuja y se le enseña a la misma red que lee las fotos (letras.py). Si la red
la confunde con otra letra, es probable que a una persona también le cueste.
"""
from __future__ import annotations

import numpy as np
from PIL import Image, ImageDraw

import layout as L
import letras as Le
import perfiles as P
import trazos as T

MOSTRAR = "abcdefghijklmnñopqrstuvwxyzABCDEFGHIJKLMNÑOPQRSTUVWXYZ0123456789.,:;¿?¡!()\"'-/+=%*"
# los que sin su tamaño ni su lugar en el renglón son el mismo dibujo: entre ellos no hay confusión que señalar
GEMELAS = [set("cC("), set("oO0°"), set("sS"), set("vV"), set("wW"), set("xX×"), set("zZ"), set("kK"), set("pP"), set("uU"), set("lI1|/¡!i"), set("ñÑ"), set("mM"), set("yY"), set("fF"), set("jJ;"), set(".*°"),
           set("',´/"), set("-_~"), set("tT+"), set(":÷"), set("nN"), set("rR"), set("hH")]


def _gemelas(a, b):
    return a == b or any(a in m and b in m for m in GEMELAS)


def dibujar(m: P.Muestra) -> np.ndarray:
    """Una muestra como mancha de tinta, 0 a 255."""
    k = 2
    w, h = int(m.w * k) + 12, int(m.h * k) + 12
    im = Image.new("L", (w, h))
    d = ImageDraw.Draw(im)
    for t in m.trazos:
        p = [(float(x) * k + 6, float(y) * k + 6) for x, y in t[:, :2]]
        r = P.R_NOM * k * float(np.clip(np.nanmedian(t[:, 3]), 0.7, 1.9))
        if len(p) > 1:
            d.line(p, fill=255, width=max(2, round(2 * r)), joint="curve")
        for x, y in (p[0], p[-1]):
            d.ellipse([x - r, y - r, x + r, y + r], fill=255)
    return np.asarray(im.resize((max(2, w // k), max(2, h // k)), Image.BOX))


def leer(muestras) -> np.ndarray:
    """Logaritmo de la probabilidad de cada signo para cada muestra."""
    res = []
    for m in muestras:
        g = dibujar(m)
        et, c = Le.piezas(g > 90)
        if not len(c):
            res.append(np.zeros((1, Le.LADO, Le.LADO), np.uint8))
            continue
        res.append(Le.recortes(g, et, [[c[:, 0].min(), c[:, 1].min(), c[:, 2].max(), c[:, 3].max()]], [list(range(1, len(c) + 1))], 255))
    return Le.abrir_red()(np.concatenate(res)) if res else np.zeros((0, len(Le.CLASES)), np.float32)


def variantes(g: P.Glifos, ch: str) -> list:
    """Las muestras de un signo en unidades de guía, para enseñarlas una junto a otra."""
    s = L.slug(ch) if L.tiene_slug(ch) else None
    sale = []
    for m in (g.m.get(s) or []) if s else []:
        base = m.base if m.base is not None else g.base_desde_arriba(s, m.h)
        sale.append([np.column_stack([t[:, 0] / g.xh, (t[:, 1] - base) / g.xh, np.full(len(t), -1.0), np.zeros(len(t))]) for t in m.trazos])
    return sale


def revisar(g: P.Glifos, pide: int = 0) -> dict:
    """Medidas de la tipografía y, por signo, lo que se le nota. `pide`: cuántas variantes debe tener cada uno."""
    ind = {c: i for i, c in enumerate(Le.CLASES)}
    objetivo = g.objetivos_de_tamano()
    signos, bien, total = [], 0, 0
    tienen = [c for c in MOSTRAR if L.tiene_slug(c) and g.m.get(L.slug(c))]
    todas = [(c, k, m) for c in tienen for k, m in enumerate(g.m[L.slug(c)])]
    p = leer([m for _, _, m in todas])
    por = {}
    for (c, k, _), q in zip(todas, p):
        por.setdefault(c, []).append(q)
    for c in MOSTRAR:
        s = L.slug(c) if L.tiene_slug(c) else None
        l = g.m.get(s) or []
        d = {"c": c, "n": len(l), "motivos": []}
        if not l:
            if c not in P.ACENTOS:
                d["motivos"].append("falta")
            signos.append(d)
            continue
        if len(l) < pide:
            d["motivos"].append("pocas")
        mal, como = [], {}
        for k, q in enumerate(por[c]):
            parecidas = [i for i in range(len(Le.CLASES)) if _gemelas(c, Le.CLASES[i])]
            suya = float(np.exp(q[parecidas]).sum())
            otra = max((i for i in range(len(Le.CLASES) - 1) if i not in parecidas), key=lambda i: q[i])
            total += 1
            bien += suya >= 0.5
            if suya < 0.3 and float(np.exp(q[otra])) > 0.45:
                mal.append(k)
                como[Le.CLASES[otra]] = como.get(Le.CLASES[otra], 0) + 1
        if mal:
            d["motivos"].append("confunde")
            d["mal"], d["como"] = mal, max(como, key=como.get)
        altos = np.array([m.h for m in l])
        t = objetivo.get(s)
        if t:
            raro = [k for k, a in enumerate(altos) if a < 0.68 * t or a > 1.45 * t]
            if raro and len(raro) < len(l):
                d["motivos"].append("tamano")
                d["raro"] = raro
        if len(l) > 2 and c.isalnum() and c not in "gjpqyfzQJ":
            pies = np.array([(m.h - (m.base if m.base is not None else g.base_desde_arriba(s, m.h))) / g.xh for m in l])
            if float(np.ptp(pies)) > 0.55:
                d["motivos"].append("altura")
        signos.append(d)
    letras = [m for c in "abcdefghijklmnopqrstuvwxyz" for m in g.m.get("lower_" + c, [])]
    ancho = float(np.median([m.w for m in letras])) / g.xh if letras else 0.0
    altos = {c: [m.h / g.xh for m in g.m.get("lower_" + c, [])] for c in "acemnorsuvwxz"}
    v = [float(np.std(a) / np.mean(a)) for a in altos.values() if len(a) > 1]
    return {
        "legible": round(100 * bien / total) if total else 0, "pareja": round(100 * float(np.clip(1 - 2.2 * np.mean(v), 0, 1))) if v else 0,
        "ancho": round(ancho, 2), "mayusculas": round(g.cap / g.xh, 2), "inclinacion": round(_inclinacion(letras), 1),
        "variantes": round(float(np.mean([len(g.m[L.slug(c)]) for c in tienen])), 1) if tienen else 0, "tiene": len(tienen), "signos": signos,
    }


def _inclinacion(letras) -> float:
    """Grados que se acuestan los palos, hacia la derecha en positivo."""
    a, b = 0.0, 0.0
    for m in letras:
        for t in m.trazos:
            if len(t) < 6:
                continue
            d = np.diff(t[:, :2], axis=0)
            n = np.hypot(d[:, 0], d[:, 1])
            baja = np.abs(d[:, 1]) > 0.85 * n
            s = np.sign(d[baja, 1])
            a, b = a + float((d[baja, 0] * s).sum()), b + float(np.abs(d[baja, 1]).sum())
    return float(np.degrees(np.arctan2(-a, b))) if b > 0 else 0.0
