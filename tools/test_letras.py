"""Pruebas de la lectura de letras en fotografías, con letras que Ian y Jorge escribieron en papel puestas en hojas fotografiadas de mentira.

    python tools/test_letras.py [filtro]        # con build/letras/uji.zip también se mide con sesenta personas: tools/letras/medir_hojas.py
"""
from __future__ import annotations

import json
import os
import sys
import tempfile
import time
import traceback
from pathlib import Path

import cv2
import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "app/src/main/python"))
sys.path.insert(0, str(ROOT / "tools/letras"))
sys.dont_write_bytecode = True

import hojas as H  # noqa: E402
import letras as L  # noqa: E402
import medir_hojas as MH  # noqa: E402
import typeflow_api as A  # noqa: E402

TMP = Path(tempfile.mkdtemp())


def leer(nombre, lineas, sem, texto=None, **k):
    g, dice = H.hoja(H.DePlantilla(nombre), lineas, np.random.default_rng(sem), **k)
    l = L.Lectura(g, L.abrir_red(), texto)
    pares, faltan, sobran = MH.comparar(dice, l.signos)
    return g, dice, l, pares, faltan, sobran


def test_diciendo_lo_que_dice_la_hoja():
    """Con el texto a la vista, casi todo se reconoce y nada queda mal sin avisar."""
    n = bien = callados = 0
    for i, (nombre, lineas, papel) in enumerate([("Jorge", H.ABECEDARIO, "rayas"), ("Ian", H.ABECEDARIO, "cuadros"), ("Jorge", H.PAREJAS, "liso"), ("Ian", H.REPETIDAS, "rayas")]):
        _, dice, l, pares, faltan, _ = leer(nombre, lineas, 70 + i, "\n".join(lineas), papel=papel, xh=32)
        n += len(dice)
        bien += sum(a == b for a, b, _ in pares)
        callados += sum(a != b and s >= MH.DUDA for a, b, s in pares)
    print(f"      {100 * bien / n:.1f} % de {n} signos; mal y sin avisar {callados}")
    assert bien > 0.94 * n and callados <= 0.012 * n


def test_sin_decir_nada():
    """Sin ayuda se reconoce la mayoría, y lo dudoso se señala."""
    n = bien = callados = 0
    for i, (nombre, lineas) in enumerate([("Jorge", H.ABECEDARIO), ("Ian", H.ABECEDARIO), ("Jorge", H.PAREJAS), ("Ian", H.PAREJAS), ("Jorge", H.REPETIDAS), ("Ian", H.REPETIDAS)]):
        _, dice, l, pares, faltan, _ = leer(nombre, lineas, 80 + i, papel=["rayas", "cuadros", "liso"][i % 3], xh=34)
        n += len(dice)
        bien += sum(a == b for a, b, _ in pares)
        callados += sum(a != b and s >= MH.DUDA for a, b, s in pares)
    print(f"      {100 * bien / n:.1f} % de {n} signos; mal y sin avisar {100 * callados / n:.1f} %")
    assert bien > 0.82 * n and callados < 0.07 * n


def test_una_foto_que_no_dice_eso():
    """Si la persona se equivoca de texto, no se fuerza la lectura: se lee sin ayuda."""
    _, dice, l, *_ = leer("Jorge", H.ABECEDARIO, 91, "Esto no tiene nada que ver con lo que está escrito en la hoja 123456789")
    assert l.coincide < 0.55 and len(l.signos) > 0.7 * len(dice)


def test_sin_letras_no_inventa():
    r = np.random.default_rng(3)
    vacia = np.clip(225 + r.normal(0, 4, (900, 1200)), 0, 255).astype(np.uint8)
    for y in range(90, 900, 70):
        cv2.line(vacia, (0, y), (1200, y + 3), 175, 2)
    assert len(L.Lectura(vacia, L.abrir_red()).signos) <= 2


def test_los_trazos_son_los_de_la_foto():
    """De cada letra sale la línea de la pluma: vuelta a pintar, cae encima de la tinta de la foto."""
    g, dice, l, *_ = leer("Jorge", H.ABECEDARIO, 95, "\n".join(H.ABECEDARIO), papel="rayas", xh=40)
    ruta = TMP / "hoja.png"
    Image.fromarray(g).save(ruta)
    o = json.loads(A.letras_leer(str(ruta), "\n".join(H.ABECEDARIO)))
    r = A._LEIDAS[o["foto"]]
    elegidas = [[k, s["c"]] for k, s in enumerate(o["signos"]) if s["s"] > 0.8]
    assert len(elegidas) > 50
    sale = json.loads(A.letras_trazos(o["foto"], json.dumps(elegidas)))
    malas = []
    for (k, ch), t in zip(elegidas, sale):
        assert ch in t and t[ch], (ch, "no salió ningún trazo")
        s, tinta = r.signos[k], r.tinta[k] > 110
        z = np.zeros((tinta.shape[0] * 4, tinta.shape[1] * 4), np.uint8)
        for q in t[ch]:
            p = np.array(q).reshape(-1, 4)
            x, y = p[:, 0] * s.xh, p[:, 1] * s.xh - s.caja[1] + s.base
            pts = np.round(np.stack([x, y], 1) * 4 + 2).astype(np.int32)
            g0 = max(1, int(round(r.pluma * float(np.median(p[:, 2])) * 4)))
            cv2.polylines(z, [pts[:, None]], False, 255, g0) if len(pts) > 1 else cv2.circle(z, tuple(int(v) for v in pts[0]), g0 // 2, 255, -1)
        z = cv2.resize(z, tinta.shape[::-1], interpolation=cv2.INTER_AREA) > 110
        iou = (z & tinta).sum() / max((z | tinta).sum(), 1)
        if iou < 0.5:
            malas.append((ch, round(float(iou), 2)))
    A.letras_soltar(o["foto"])
    print(f"      {len(elegidas)} letras; se parecen poco: {malas}")
    assert len(malas) <= 0.06 * len(elegidas), malas


def test_rapidez():
    g, *_ = H.hoja(H.DePlantilla("Ian"), H.REPETIDAS, np.random.default_rng(5), xh=60, ancho=3000)
    t = time.time()
    L.Lectura(g, L.abrir_red())
    t = time.time() - t
    print(f"      una foto de {g.shape[1]} x {g.shape[0]}: {t:.1f} s")
    assert t < 25


if __name__ == "__main__":
    filtro = sys.argv[1] if len(sys.argv) > 1 else ""
    fallas = 0
    for nombre, f in list(globals().items()):
        if not nombre.startswith("test_") or filtro not in nombre:
            continue
        t = time.time()
        try:
            f()
            print(f"OK    {nombre} ({time.time() - t:.1f} s)", flush=True)
        except Exception:
            fallas += 1
            print(f"FALLA {nombre}")
            traceback.print_exc()
    sys.exit(1 if fallas else 0)
