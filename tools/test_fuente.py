"""Pruebas del archivo de fuente (.ttf) que sale de una tipografía. Se leen con programas ajenos a la app: FreeType, HarfBuzz y fontTools.

    python tools/test_fuente.py            # todo
    python tools/test_fuente.py cursiva    # solo las que contienen ese texto
"""
from __future__ import annotations

import io
import json
import sys
import tempfile
import time
import traceback
from pathlib import Path

import cv2
import numpy as np
from fontTools.pens.recordingPen import DecomposingRecordingPen
from fontTools.ttLib import TTFont
from PIL import Image, ImageDraw, ImageFont, features

ROOT = Path(__file__).resolve().parents[1]
sys.path[:0] = [str(ROOT / "app" / "src" / "main" / "python"), str(ROOT / "tools")]
import escribir as W                # noqa: E402
import fuente as Fu                 # noqa: E402
import persona_sintetica as S       # noqa: E402
import typeflow_api as A            # noqa: E402

TMP = Path(tempfile.mkdtemp(prefix="typeflow_fuente_"))
IAN, JORGE = {"tipo": "incluida", "nombre": "Ian"}, {"tipo": "incluida", "nombre": "Jorge"}
CON_REGLAS = features.check("raqm")          # sin HarfBuzz, Pillow no turna las formas ni acerca pares: eso se revisa solo donde lo hay


def propia(ruta):
    return {"tipo": "propia", "ruta": str(ruta)}


def pinta(datos, texto, tam=120, reglas=True):
    f = ImageFont.truetype(io.BytesIO(datos), tam, layout_engine=ImageFont.Layout.RAQM if CON_REGLAS and reglas else ImageFont.Layout.BASIC)
    im = Image.new("L", (int(f.getlength(texto)) + 60, int(tam * 2.4)), 0)
    ImageDraw.Draw(im).text((30, int(tam * 0.4)), texto, font=f, fill=255)
    return np.asarray(im, np.float32) / 255


def trozos(im, hueco=1):
    """Columnas con tinta, separadas por columnas vacías: [(inicio, fin)]."""
    c = np.flatnonzero(im.max(axis=0) > 0.3)
    return [] if not len(c) else [(int(a[0]), int(a[-1]) + 1) for a in np.split(c, np.flatnonzero(np.diff(c) > hueco) + 1)]


def manchas(im):
    """Cuántas piezas de tinta hay que no se tocan entre sí."""
    return cv2.connectedComponents((im > 0.3).astype(np.uint8))[0] - 1


def test_estructura_completa():
    """Todas las tablas se dejan leer, las sumas cuadran y las curvas no se salen de sus medidas."""
    for tip in (IAN, JORGE):
        datos, r = Fu.construir(tip, "Letra de Ñandú")
        f = TTFont(io.BytesIO(datos), checkChecksums=2)
        for t in f.keys():
            f[t]
        f.saveXML(io.StringIO())                                       # obliga a interpretar cada tabla hasta el fondo
        mapa = f.getBestCmap()
        assert all(ord(c) in mapa for c in Fu.SIGNOS), [c for c in Fu.SIGNOS if ord(c) not in mapa]
        assert r["signos"] == len(set(Fu.SIGNOS)) and f["maxp"].numGlyphs == r["formas"] + 2, r
        assert f["name"].getDebugName(1) == "Letra de Ñandú" and f["name"].getDebugName(6) == "LetradeNandu-Regular"
        gs = f.getGlyphSet()
        arriba, abajo = f["hhea"].ascent, f["hhea"].descent
        for n in f.getGlyphOrder():
            g = f["glyf"][n]
            if g.numberOfContours > 0:
                assert abajo <= g.yMin <= g.yMax <= arriba, n
                p = DecomposingRecordingPen(gs)
                gs[n].draw(p)
                assert p.value and p.value[-1][0] == "closePath"
        assert f["OS/2"].sCapHeight == Fu.CAP and 250 < f["OS/2"].sxHeight < 600


def test_es_la_misma_letra_que_escribe_la_app():
    """La forma del archivo, puesta a la misma medida, cae encima de los trazos con que escribe el motor."""
    g = W.P.abrir(JORGE)
    e = W.Escritor(g, {"tamano": 0.62, "interlineado": 62.0}, conectada=False)
    for ch in "aRgñ8?":
        ts, _, _ = Fu._versiones(e, ch, 1)[0]
        cs = Fu.contornos(ts)
        # del contorno: qué puntos del plano quedan dentro; del trazo: cuáles están a menos de un radio de la línea
        k, todo = 0.45, np.concatenate([xy for xy, _ in ts])
        x0, y0 = todo.min(axis=0) - 60
        w, h = ((todo.max(axis=0) + 60 - [x0, y0]) * k).astype(int)
        # se rellena con las reglas de TrueType: el sentido de cada contorno decide si suma o resta
        lleno = np.zeros((h, w), int)
        for c in cs:
            q = np.vstack([np.stack([(1 - t) ** 2 * a + 2 * t * (1 - t) * b + t * t * d for t in np.linspace(0, 1, 7)[:-1]])
                           for a, b, d in zip((np.roll(c, 1, 0) + c) / 2, c, (c + np.roll(c, -1, 0)) / 2)])
            area = float(np.sum(q[:, 0] * np.roll(q[:, 1], -1) - np.roll(q[:, 0], -1) * q[:, 1]))
            m = Image.new("L", (w, h))
            ImageDraw.Draw(m).polygon([tuple(p) for p in (q - [x0, y0]) * k], fill=1)
            lleno += np.asarray(m, int) * (1 if area < 0 else -1)
        yy, xx = np.mgrid[0:h, 0:w]
        p = np.stack([xx.ravel() / k + x0, yy.ravel() / k + y0], axis=1)
        d = np.full(len(p), 1e9)
        for xy, r in ts:
            for i in range(len(xy)):
                d = np.minimum(d, np.hypot(*(p - xy[i]).T) - r[i])
        dentro = (d < 0).reshape(h, w)
        parecido = (dentro & (lleno > 0)).sum() / (dentro | (lleno > 0)).sum()
        assert parecido > 0.95, (ch, parecido)


def test_las_formas_se_turnan():
    if not CON_REGLAS:
        return print("      (sin HarfBuzz: no se revisa)")
    datos, _ = Fu.construir(JORGE, "Jorge")
    im = pinta(datos, "a a a a a a")
    cs = trozos(im, 12)
    assert len(cs) == 6, cs
    caras = []
    for a, b in cs:
        c = im[:, a:b]
        f = np.flatnonzero(c.max(axis=1) > 0.3)
        caras.append(np.asarray(Image.fromarray((c[f[0]:f[-1] + 1] * 255).astype(np.uint8)).resize((40, 40)), np.float32))
    for i in range(5):
        for j in range(i):
            assert np.abs(caras[i] - caras[j]).mean() > 6, ("salen iguales", i, j)
    assert np.abs(caras[0] - caras[5]).mean() < 6, "después de cinco empieza de nuevo"


def test_pares_que_se_acercan():
    datos, _ = Fu.construir(JORGE, "Jorge")
    f = TTFont(io.BytesIO(datos))
    s = f["GPOS"].table.LookupList.Lookup[0].SubTable[0]
    mapa = f.getBestCmap()

    def ajuste(a, b):
        a, b = mapa[ord(a)], mapa[ord(b)]
        r = s.Class1Record[s.ClassDef1.classDefs.get(a, 0)].Class2Record[s.ClassDef2.classDefs.get(b, 0)]
        return r.Value1.XAdvance if r.Value1 else 0
    # los mismos espacios que deja la app, y los pares con hueco más juntos que los rectos
    e = W.Escritor(W.P.abrir(JORGE), {"tamano": 0.62, "interlineado": 62.0}, conectada=False)
    for a, b in ("To", "AV", "LT", "nn", "ho", "aa"):
        app = np.mean([e._acercar(e._lados(*e._suelto(a))[1], e._lados(*e._suelto(b))[0]) for _ in range(30)]) / e.cap * Fu.CAP
        assert abs(ajuste(a, b) - app) < 0.03 * Fu.CAP, (a + b, ajuste(a, b), app)
    assert max(ajuste(*p) for p in ("To", "AV", "LT")) < ajuste("n", "n") - 25


def test_tipografia_a_medias():
    """Con pocas letras propias se completa con el modelo y dice cuáles son prestadas."""
    ruta = S.molde(TMP / "corta", S.Mano(3), letras="aohl")
    datos, r = Fu.construir(propia(ruta), "Corta")
    assert set("mnR5?") <= set(r["prestados"]) and not set("aohl") & set(r["prestados"]), r
    assert TTFont(io.BytesIO(datos)).getBestCmap()[ord("a")]


def test_cursiva_sale_enlazada():
    """Una palabra es una sola mancha de tinta de principio a fin, y dos palabras son dos."""
    ruta = S.cursiva(TMP / "cur", S.Mano(3, temblor=0.03, inclinacion=0.2))
    datos, r = Fu.construir(propia(ruta), "Mi cursiva")
    assert r["enlazada"], r
    for tam in (60, 200):
        for reglas in (True, False):                               # también donde el programa no conoce las formas alternativas
            for palabra in ("murmullo", "casa", "volver", "robusto", "zumo", "leyenda", "web", "Luna"):
                n = manchas(pinta(datos, palabra, tam, reglas))
                assert n == 1, (palabra, tam, reglas, n)
    if CON_REGLAS:
        assert len(trozos(pinta(datos, "casa casa"), 14)) == 2
        f = TTFont(io.BytesIO(datos))
        assert {x.FeatureTag for x in f["GSUB"].table.FeatureList.FeatureRecord} == {"calt"}


def test_cursiva_separada_se_respeta():
    ruta = S.cursiva(TMP / "sep", S.Mano(4), letras="casholmn", con_palabras=False)
    p = ruta / "perfil.json"
    d = json.loads(p.read_text(encoding="utf-8"))
    d["config"] = {"conectada": False}
    p.write_text(json.dumps(d), encoding="utf-8")
    datos, r = Fu.construir(propia(ruta), "Separada")
    assert not r["enlazada"] and manchas(pinta(datos, "mano")) == 4, (r["enlazada"], manchas(pinta(datos, "mano")))


def test_api_deja_el_archivo_completo_o_ninguno():
    class Avance:
        def __init__(self, tope=10 ** 9):
            self.n, self.tope = 0, tope

        def alAvanzar(self, i, de):
            self.n = i
            if i >= self.tope:
                raise RuntimeError("Se canceló.")
            assert i <= de
    ruta, a = TMP / "salida.ttf", Avance()
    r = json.loads(A.exportar_fuente(json.dumps(IAN), "Letra", str(ruta), a))
    assert r["bytes"] == ruta.stat().st_size and a.n == r["signos"] and ImageFont.truetype(str(ruta), 40).getlength("hola") > 40
    otra = TMP / "otra.ttf"
    try:
        A.exportar_fuente(json.dumps(IAN), "Letra", str(otra), Avance(5))
        raise AssertionError("debía detenerse")
    except RuntimeError:
        assert not otra.exists() and not list(TMP.glob("*.parcial"))


if __name__ == "__main__":
    filtro = sys.argv[1] if len(sys.argv) > 1 else ""
    fallas = 0
    for nombre, f in list(globals().items()):
        if not nombre.startswith("test_") or filtro not in nombre:
            continue
        t = time.time()
        try:
            f()
            print(f"OK    {nombre} ({time.time() - t:.1f} s)")
        except Exception:
            fallas += 1
            print(f"FALLA {nombre}")
            traceback.print_exc()
    sys.exit(1 if fallas else 0)
