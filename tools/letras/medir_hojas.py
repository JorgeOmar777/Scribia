"""Mide la lectura completa de fotos con hojas de prueba (hojas.py): cuántos signos encuentra, cuántos lee bien y si duda cuando debe.

    python tools/letras/medir_hojas.py [cuántas hojas] [con texto: si/no]
"""
from __future__ import annotations

import sys
import time
from collections import Counter
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import hojas as H  # noqa: E402
import letras as L  # noqa: E402

DUDA = 0.6
GEMELAS = [set("cC"), set("oO0°"), set("sS"), set("vV"), set("wW"), set("xX×"), set("zZ"), set("kK"), set("pP"), set("uU"), set("lI1|/"), set("ñÑ"), set("mM"), set("yY"), set("fF"), set("jJ")]


def personas(uji=None):
    p = [("Jorge", lambda: H.DePlantilla("Jorge")), ("Ian", lambda: H.DePlantilla("Ian"))]
    if uji:
        import datos as D
        u = D.uji() if uji is True else uji
        med, _ = D.medidas_uji(u)
        for q in sorted({d[1] for d in u if d[2]}):
            suyos = [(d[0], d[3]) for d in u if d[1] == q]
            p.append((q, lambda s=suyos, m=med[q]: H.DeTrazos(s, m)))
    return p


def comparar(dice, signos):
    """[(verdad, leído, seguro)], signos que faltaron, signos de más."""
    usados, pares, faltan = set(), [], []
    for ch, *c in dice:
        mejor, cual = 0.45, None
        for i, s in enumerate(signos):
            if i in usados:
                continue
            b = s.caja
            ix, iy = min(c[2], b[2]) - max(c[0], b[0]), min(c[3], b[3]) - max(c[1], b[1])
            if ix <= 0 or iy <= 0:
                continue
            v = ix * iy / ((c[2] - c[0]) * (c[3] - c[1]) + (b[2] - b[0]) * (b[3] - b[1]) - ix * iy)
            if v > mejor:
                mejor, cual = v, i
        if cual is None:
            faltan.append(ch)
        else:
            usados.add(cual)
            pares.append((ch, signos[cual].ch, signos[cual].seguro))
    return pares, faltan, [signos[i].ch for i in range(len(signos)) if i not in usados]


def medir(n=40, con_texto=False, uji=None, ver=True):
    red, P = L.abrir_red(), personas(uji)
    total, res = Counter(), {}
    mal, falta, t0 = Counter(), Counter(), time.time()
    for k in range(n):
        r = np.random.default_rng(1000 + k)
        nombre, hace = P[k % len(P)]
        clase, lineas = [("abc", H.ABECEDARIO), ("parejas", H.PAREJAS), ("texto", H.TEXTO), ("repetidas", H.REPETIDAS)][(k // len(P)) % 4]
        g, dice = H.hoja(hace(), lineas, r, papel=["rayas", "cuadros", "liso"][k % 3], xh=float(r.uniform(20, 46)), sueltas=clase != "texto", ancho=int(r.integers(1300, 2000)), junto=float(r.uniform(0.05, 0.3)))
        l = L.Lectura(g, red, "\n".join(lineas) if con_texto else None)
        pares, faltan, sobran = comparar(dice, l.signos)
        c = res.setdefault(clase, Counter())
        for a, b, s in pares:
            bien = a == b
            gem = bien or any(a in m and b in m for m in GEMELAS)
            for z in (total, c):
                z["n"] += 1; z["bien"] += bien; z["gemelas"] += gem
                z["duda"] += s < DUDA; z["duda_bien"] += bien and s < DUDA; z["mal_sin_duda"] += (not bien) and s >= DUDA
            if not bien:
                mal[(a, b)] += 1
        for z in (total, c):
            z["n"] += len(faltan); z["faltan"] += len(faltan); z["sobran"] += len(sobran)
        falta.update(faltan)
        if ver:
            q = [(a, b) for a, b, _ in pares if a != b]
            print(f"{k:3d} {nombre:12s} {clase:9s} {len(dice):3d} signos, bien {sum(a == b for a, b, _ in pares):3d}, faltan {''.join(faltan) or '-'}, sobran {''.join(sobran) or '-'}  " + " ".join(f"{a}→{b}" for a, b in q[:16]), flush=True)
    for nombre, z in list(res.items()) + [("TODO", total)]:
        m = max(z["n"], 1)
        print(f"{nombre:10s} {m:5d} signos: leídos bien {100 * z['bien'] / m:5.1f} %, sin contar mayúscula o minúscula {100 * z['gemelas'] / m:5.1f} %, no encontrados {100 * z['faltan'] / m:4.1f} %, de más {100 * z['sobran'] / m:4.1f} %, "
              f"dudosos {100 * z['duda'] / m:4.1f} %, mal y sin avisar {100 * z['mal_sin_duda'] / m:4.1f} %")
    print("confunde:", " ".join(f"{a}→{b}:{v}" for (a, b), v in mal.most_common(30)))
    print("no encuentra:", falta.most_common(12), f"  {(time.time() - t0) / n:.1f} s por hoja")
    return total


if __name__ == "__main__":
    t = medir(int(sys.argv[1]) if len(sys.argv) > 1 else 40, len(sys.argv) > 2 and sys.argv[2] == "si")
    sys.exit(0 if t["bien"] > 0.8 * t["n"] else 1)
