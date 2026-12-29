"""Pruebas de integración del motor (sin Android). Se ejecutan en GitHub Actions y también a mano:

    python tools/test_python_core.py            # todo
    python tools/test_python_core.py cursiva    # solo las que contienen ese texto

No hay simulaciones del motor: cada prueba genera, edita, guarda y vuelve a abrir documentos reales. Lo
único sintético son las muestras de letra y la foto de la libreta (persona_sintetica, foto_sintetica).
"""
from __future__ import annotations

import ctypes
import base64
import io
import json
import string
import sys
import tempfile
import time
import traceback
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
sys.path[:0] = [str(ROOT / "app" / "src" / "main" / "python"), str(ROOT / "tools")]
import cursiva as C                 # noqa: E402
import edicion as Ed                # noqa: E402
import escena as E                  # noqa: E402
import escribir as W                # noqa: E402
import fondos as F                  # noqa: E402
import foto_sintetica               # noqa: E402
import guias as G                   # noqa: E402
import layout as L                  # noqa: E402
import matematicas as M             # noqa: E402
import perfiles as P                # noqa: E402
import persona_sintetica as S       # noqa: E402
import pintor                       # noqa: E402
import referencia_tinta as R        # noqa: E402
import tinta as I                   # noqa: E402
import trazos as T                  # noqa: E402
import typeflow_api as A            # noqa: E402

TMP = Path(tempfile.mkdtemp(prefix="typeflow_"))
IAN, JORGE = {"tipo": "incluida", "nombre": "Ian"}, {"tipo": "incluida", "nombre": "Jorge"}
TEXTO = "Hola, ¿cómo estás? El niño comió 23 piñas (y una más).\nSegundo renglón: ¡listo!"


def conf(**k):
    return json.dumps(dict(dict(tipografia=IAN, fondo="rayas", tinta="grafito:HB", semilla=11), **k))


def propia(ruta):
    return {"tipo": "propia", "ruta": str(ruta)}


def pagina(r, i=0):
    return np.asarray(Image.open(r["paginas"][i]).convert("RGB"), np.int16)


def oscuro(a):
    """Fracción de píxeles con escritura."""
    return float((a.mean(axis=2) < 150).mean())


def recorridos(esc):
    return [x for p in esc.paginas for r in p.renglones for x in r.letras()]


# ------------------------------------------------------------------ tipografías incluidas
def test_incluidas_escriben_texto_y_calculo():
    assert P.listar_incluidas()[:2] == ["Ian", "Jorge"]
    for tip in (IAN, JORGE):
        r = json.loads(A.generar("texto", TEXTO, conf(tipografia=tip), str(TMP / tip["nombre"])))
        assert not r["avisos"]["faltan"] and len(r["paginas"]) == 1, r["avisos"]
        assert oscuro(pagina(r)) > 0.0006, oscuro(pagina(r))
        m = json.loads(A.generar("calculo", r"\frac{1}{2} + x^{2}", conf(tipografia=tip, tinta="tinta:azul"), str(TMP / "m")))
        assert not m["avisos"]["faltan"] and oscuro(pagina(m)) > 0.0001


def test_incluidas_conservan_las_cinco_muestras():
    for nombre in ("Ian", "Jorge"):
        original = json.loads((ROOT / "tools/muestras_originales" / nombre / "glyphs/index.json").read_text())["glifos"]
        g = P.Glifos.incluida(nombre)
        for s, archivos in original.items():
            assert len(g.m[s]) == len(archivos), (nombre, s, len(g.m[s]))
        usadas = W.Escritor(g, dict(F.geometria("rayas")))
        elegidas = {usadas.g.elegir("lower_a", usadas.rng) for _ in range(5)}
        assert elegidas == {0, 1, 2, 3, 4}


# ------------------------------------------------------------------ letra de molde: 260 muestras
def test_molde_260_muestras_se_usan_todas():
    ruta = S.molde(TMP / "molde", S.Mano(2, inclinacion=0.06, ancho=1.05))
    g = P.abrir(propia(ruta))
    letras = [L.slug(c) for c in string.ascii_letters]
    assert sum(len(g.m[s]) for s in letras) == 260
    e = W.escritor_de(W.preparar({"tipografia": propia(ruta), "semilla": 3}))
    vistas = {s: set() for s in letras}
    original = e.g.elegir
    def espia(s, rng, indices=None):
        i = original(s, rng, indices)
        vistas[s].add(i)
        return i
    e.g.elegir = espia
    e.renderizar("\n".join(" ".join(string.ascii_letters) for _ in range(6)))
    assert all(v == {0, 1, 2, 3, 4} for v in vistas.values()), {k: v for k, v in vistas.items() if len(v) < 5}
    # y se notan: cinco letras seguidas no son la misma forma
    esc, _ = W.generar("aaaaa", {"tipografia": propia(ruta), "semilla": 3})
    formas = [T.caja(x.trazos) for x in recorridos(esc)]
    anchos = {round(c[2] - c[0], 1) for c in formas}
    assert len(anchos) >= 4, anchos


def test_molde_distingue_a_la_persona():
    """Dos personas distintas producen letras distintas; no hay una fuente de fondo."""
    a = S.molde(TMP / "pa", S.Mano(5, inclinacion=0.30, ancho=0.8), letras="aeiou")
    b = S.molde(TMP / "pb", S.Mano(6, inclinacion=-0.15, ancho=1.3), letras="aeiou")
    anchos = []
    for r in (a, b):
        esc, av = W.generar("aeiou aeiou", {"tipografia": propia(r), "semilla": 4})
        assert not av["prestados"]
        anchos.append(np.mean([T.caja(x.trazos)[2] - T.caja(x.trazos)[0] for x in recorridos(esc)]))
    assert anchos[1] > anchos[0] * 1.3, anchos


def test_perfil_incompleto_avisa_y_completa():
    ruta = S.molde(TMP / "corta", S.Mano(3), letras="aohl")
    r = json.loads(A.generar("texto", "hola mundo 2024", conf(tipografia=propia(ruta)), str(TMP / "inc")))
    assert set("mund") <= set(r["avisos"]["prestados"]) and not r["avisos"]["faltan"], r["avisos"]
    vacio = TMP / "vacio"
    S._perfil(vacio, "Vacía", "molde")
    assert A.muestra_tipografia(json.dumps(propia(vacio)), "Hola") == b""


def test_presion_del_lapiz_tactil_se_respeta():
    con = S.molde(TMP / "stylus", S.Mano(4, lapiz=True), letras="l", por_letra=1)
    g = P.abrir(propia(con))
    assert np.isfinite(g.m["lower_l"][0].trazos[0][:, 2]).all()
    dedo = P.abrir(propia(S.molde(TMP / "dedo", S.Mano(4), letras="l", por_letra=1)))
    t = T.presion_natural(dedo.m["lower_l"][0].trazos[0], np.random.default_rng(1), 1.0)
    assert np.isfinite(t[:, 2]).all() and t[:, 2].std() > 0.01      # sin sensor también varía


# ------------------------------------------------------------------ cursiva
def _cursiva(nombre, **k):
    mano = {x: k.pop(x) for x in ("inclinacion", "ancho", "alto") if x in k}
    return S.cursiva(TMP / nombre, S.Mano(3, temblor=0.03, **mano), **k)


def test_cursiva_es_un_trazo_continuo():
    ruta = _cursiva("cur_a", inclinacion=0.12)
    esc, av = W.generar("hola mundo escribe bonito", {"tipografia": propia(ruta), "semilla": 2})
    assert not av["modelo"] and not av["faltan"], av
    for r in esc.paginas[0].renglones:
        for p in r.palabras:
            assert sum(1 for x in p.letras if x.clase == "union") == len(p.texto) - 1, p.texto
            fin = None
            for x in p.letras:                       # cada tramo empieza donde terminó el anterior
                t = x.trazos[0]
                if fin is not None:
                    assert np.hypot(*(t[0, :2] - fin[-1, :2])) < 0.75, (p.texto, x.ch)
                    assert abs(fin[-1, 2] - t[0, 2]) < 0.02      # la presión tampoco salta
                fin = t


def test_cursiva_enlaces_bezier_sin_quiebres():
    """Sin uniones aprendidas, la curva de enlace sale y llega tangente a las dos letras."""
    import random
    cur, giros = C.Cursiva(C.modelo_cursiva()), []
    for palabra in ("hola", "murmullo", "escribe", "brevedad", "quizas", "jugo", "wow", "extra", "fabrica"):
        piezas, _, _ = cur.cadena(palabra, random.Random(3))
        rec = [t for _, clase, t in piezas if clase in ("letra", "union")]
        assert len(rec) == 2 * len(palabra) - 1, palabra
        for a, b in zip(rec[:-1], rec[1:]):
            assert np.hypot(*(a[-1, :2] - b[0, :2])) < 0.05
            u, v = a[-1, :2] - a[max(0, len(a) - 3), :2], b[min(2, len(b) - 1), :2] - b[0, :2]
            giros.append(abs(np.degrees(np.angle(complex(*v) / complex(*u)))))
    assert np.mean(giros) < 12 and np.percentile(giros, 97) < 40, (np.mean(giros), sorted(giros)[-6:])


def test_cursiva_aprende_de_las_palabras():
    junta, abierta = _cursiva("cur_j", separacion=1.0), _cursiva("cur_b", ancho=1.1, separacion=1.6)
    anchos = []
    for r in (junta, abierta):
        inf = json.loads(A.analizar_cursiva_json(str(r)))
        assert inf["palabras"] >= 28 and inf["uniones"] >= 45 and inf["formas"] >= 60, inf
        esc, _ = W.generar("camino verano letra", {"tipografia": propia(r), "semilla": 2})
        con = np.mean([E.caja_palabra(p)[2] - E.caja_palabra(p)[0] for x in esc.paginas[0].renglones for p in x.palabras])
        g = P.abrir(propia(r))
        g.compuestas, g.firma = [], "sin palabras"
        c2 = W.preparar({"tipografia": propia(r), "semilla": 2})
        sin = np.mean([E.caja_palabra(p)[2] - E.caja_palabra(p)[0] for x in W.escritor_de(c2, g).renderizar("camino verano letra")[0] for p in x.palabras])
        anchos.append(con / sin)
    assert anchos[1] > anchos[0] + 0.12, anchos      # quien une más abierto obtiene una letra más abierta


def test_cursiva_formas_por_posicion():
    ruta = _cursiva("cur_p", por_letra=4)
    cur = C.Cursiva(P.abrir(propia(ruta)))
    for pos in ("inicial", "media", "final", "aislada"):
        ops, propia_ = cur.opciones("a", pos)
        assert propia_ and all(f.pos == pos for f in ops), (pos, [f.pos for f in ops])


def test_cursiva_separada_y_faltantes():
    ruta = _cursiva("cur_s", letras="holamundi", con_palabras=False)
    r = W.preparar({"tipografia": propia(ruta), "semilla": 2, "conectada": False})
    pags = W.escritor_de(r).renderizar("hola mundo")
    assert not any(x.clase == "union" for x in pags[0][0].letras())
    esc, av = W.generar("casa", {"tipografia": propia(ruta), "semilla": 2})
    assert av["modelo"] == ["c", "s"], av            # lo que falta sale con el modelo y se avisa


def test_frase_equivocada_no_ensucia_el_perfil():
    ruta = _cursiva("cur_x", con_palabras=False)
    S._guardar(ruta, "palabra_hola", [S.Mano(1).muestra(S.palabra_escrita("zigzag muy raro"), 0, texto="hola")])
    inf = json.loads(A.analizar_cursiva_json(str(ruta)))
    assert inf["descartadas"] == ["hola"] and inf["formas"] == 0, inf


# ------------------------------------------------------------------ grafito y tintas
def _franja(ident, tip=JORGE, fondo="blanca"):
    esc, _ = W.generar("La derivada mide el cambio.\nUna línea más para medir.", {"tipografia": tip, "tinta": ident, "fondo": fondo, "semilla": 5})
    a = pintor.pintar(esc, 0).astype(np.float32)
    lum = a.mean(axis=2)
    trs = [t for x in recorridos(esc) for t in x.trazos]
    Pm = R.rasterizar(trs, lum.shape, (0, 0), I.radio_px(ident))
    return a, lum, Pm


def test_grafito_perfiles_distintos():
    med = {}
    for k in I.GRAFITOS:
        a, lum, Pm = _franja("grafito:" + k)
        centro = lum[Pm > 0.5]
        med[k] = dict(tono=float(centro.mean()), grano=float(centro.std()), area=int((lum < 200).sum()))
    orden = ["2H", "H", "HB", "B", "2B", "3B", "4B", "5B", "6B"]
    assert set(orden) <= set(I.GRAFITOS)
    for a, b in zip(orden, orden[1:]):               # cada grado es más oscuro y más ancho que el anterior
        assert med[a]["tono"] > med[b]["tono"] + 1.5 and med[a]["area"] < med[b]["area"], (a, b, med)
    assert med["2H"]["tono"] > med["6B"]["tono"] + 70, med
    assert med["mecanico"]["area"] < med["HB"]["area"], med
    assert all(v["grano"] > 9 for v in med.values()), med
    assert med["6B"]["tono"] > 38, med               # nunca negro puro: es grafito


def test_nucleo_nativo_pinta_lo_mismo_que_la_referencia():
    esc, _ = W.generar("Grafito, tinta y papel: 0123.\nOtro renglón con g, j, p, q.", {"tipografia": JORGE, "fondo": "blanca", "semilla": 21})
    trs, sems, lados = A._trazos_de(esc.paginas[0].renglones)
    for ident in ("grafito:2H", "grafito:HB", "grafito:6B", "grafito:mecanico", "tinta:azul", "tinta:#1D8F6E"):
        a = np.full((420, 1300, 3), 250, np.float32)
        b = a.copy()
        I.aplicar(a, [(ident, trs, sems, lados)], (90, 120), 33, 1.0)
        R.aplicar(b, [(ident, trs, sems, lados)], (90, 120), 33, 1.0)
        z = b.min(axis=2) < 235
        assert z.sum() > 4000 and float(np.abs(a - b)[z].mean()) < 0.8, (ident, z.sum(), float(np.abs(a - b)[z].mean()))


def _lib_nativa():
    lib = ctypes.CDLL(str(ROOT / "build/nativo/libtinta.so"))
    lib.tf_vivo_crear.restype = ctypes.c_void_p
    return lib


def _a_mano(rng, n=5):
    """Trazos como los que entrega la pantalla: puntos cada pocos píxeles, con presión y grosor."""
    out = []
    for _ in range(n):
        m = int(rng.integers(12, 60))
        x = 60 + rng.random() * 380 + np.cumsum(rng.normal(3, 3, m))
        y = 60 + rng.random() * 200 + np.cumsum(rng.normal(0, 4, m))
        p = np.clip(0.6 + np.cumsum(rng.normal(0, 0.05, m)), 0.1, 1.2)
        out.append(np.column_stack([x, y, p, np.full(m, 1.0 + rng.random())]).astype(np.float32))
    return out


def test_trazo_a_mano_igual_mientras_se_hace_y_despues():
    """Lo que se ve al escribir es exactamente lo que queda; y una ventana ampliada coincide con la hoja completa."""
    I._papel()
    lib, F_, P = _lib_nativa(), ctypes.c_float, lambda a: a.ctypes.data_as(ctypes.c_void_p)
    rng = np.random.default_rng(8)
    W_, H_ = 620, 420
    marcador = I.perfil_nativo("tinta:#FFE14D")
    marcador[0], marcador[1], marcador[7] = 2, 14, 0.8
    for ident, f in (("grafito:HB", None), ("grafito:6B", None), ("tinta:rojo", None), ("marcador", marcador)):
        f = I.perfil_nativo(ident) if f is None else f
        for k, tx, ty in ((1.0, 0.0, 0.0), (0.8, 3.3, -7.6)):
            hoja = np.full((H_, W_, 4), 255, np.uint8)
            hoja[..., :3] = 251
            vivo = hoja.copy()
            v = ctypes.c_void_p(lib.tf_vivo_crear(W_, H_))
            trs = _a_mano(rng)
            for j, t in enumerate(trs):
                fondo, dest, caja = vivo.copy(), vivo.copy(), np.zeros(4, np.int32)
                lib.tf_vivo_empezar(v, F_(k), F_(tx), F_(ty), P(f), ctypes.c_uint32(77), ctypes.c_int(j * 13))
                for i in range(0, len(t), 5):
                    q = np.ascontiguousarray(t[i:i + 5])
                    lib.tf_vivo_puntos(v, P(q), ctypes.c_int(len(q)))
                    if lib.tf_vivo_preparar(v, P(caja)):
                        # la hoja está repartida en cuadros y a cada uno le toca su parte
                        for x0 in range(0, W_, 256):
                            for y0 in range(0, H_, 256):
                                a, b = np.ascontiguousarray(fondo[y0:y0 + 256, x0:x0 + 256]), np.ascontiguousarray(dest[y0:y0 + 256, x0:x0 + 256])
                                lib.tf_vivo_mezclar(v, P(a), ctypes.c_int(a.shape[1] * 4), P(b), ctypes.c_int(a.shape[1] * 4), ctypes.c_int(a.shape[1]), ctypes.c_int(a.shape[0]),
                                                    ctypes.c_int(x0), ctypes.c_int(y0))
                                dest[y0:y0 + 256, x0:x0 + 256] = b
                vivo = dest
            lib.tf_vivo_soltar(v)
            pts, n = np.ascontiguousarray(np.concatenate(trs)), np.array([len(t) for t in trs], np.int32)
            sem = (np.arange(len(trs)) * 13).astype(np.int32)

            def pintar(m, clip, ox=0, oy=0):
                h, w = m.shape[:2]
                assert lib.tf_pintar_rgba(P(m), ctypes.c_int(w * 4), ctypes.c_int(w), ctypes.c_int(h), ctypes.c_int(ox), ctypes.c_int(oy), P(np.array(clip, np.int32)), F_(k), F_(tx), F_(ty),
                                          P(pts), P(n), P(sem), None, ctypes.c_int(len(n)), P(f), ctypes.c_uint32(77))
            entera = hoja.copy()
            pintar(entera, (0, 0, W_, H_))
            assert (entera[..., :3].min(axis=2) < 200).sum() > 900
            assert np.array_equal(entera, vivo), (ident, k, int(np.abs(entera.astype(int) - vivo).max()))
            zona = hoja.copy()
            pintar(zona, (150, 90, 330, 260))
            assert np.array_equal(zona[90:260, 150:330], entera[90:260, 150:330]) and np.array_equal(zona[:90], hoja[:90]), ident
            pedazo = np.ascontiguousarray(hoja[100:356, 200:456])
            pintar(pedazo, (0, 0, 256, 256), 200, 100)
            assert np.array_equal(pedazo, entera[100:356, 200:456]), ident


def test_color_elegido_por_la_persona():
    assert I.normalizar_id("tinta:#1d8f6e") == "tinta:#1D8F6E"
    a, _, Pm = _franja("tinta:#1D8F6E")
    c = a[Pm > 0.6].mean(axis=0)
    assert abs(c - [29, 143, 110]).max() < 22, c
    for malo in ("tinta:#12", "tinta:#GGGGGG", "grafito:9B"):
        try:
            I.normalizar_id(malo)
        except ValueError:
            continue
        raise AssertionError(malo)


def test_grafito_no_es_tinta_gris():
    """El grano depende del papel y de la presión; una línea gris plana no pasaría esta prueba."""
    _, lum, Pm = _franja("grafito:HB")
    suave, fuerte = (Pm > 0.12) & (Pm < 0.28), Pm > 0.62
    hueco = lambda z: float((lum[z] > 205).mean())
    assert hueco(suave) > 0.25 and hueco(fuerte) < 0.06, (hueco(suave), hueco(fuerte))
    papel = I.zona_papel("diente", lum.shape, (0, 0), W.semilla_de_pagina(5, 1))
    z = (Pm > 0.2) & (Pm < 0.5)
    assert np.corrcoef(papel[z], lum[z])[0, 1] < -0.45      # las crestas reciben más material
    _, tinta, Pt = _franja("tinta:negro")
    assert tinta[Pt > 0.5].std() < 0.55 * lum[Pm > 0.5].std()


def test_colores_de_tinta_en_todas_las_tipografias():
    cur = _cursiva("cur_t")
    esperado = {"negro": lambda c: c.max() < 75, "azul": lambda c: c[2] > c[0] + 60, "rojo": lambda c: c[0] > c[2] + 90}
    for tip in (IAN, JORGE, propia(cur)):
        for k, ok in esperado.items():
            a, _, Pm = _franja("tinta:" + k, tip)
            assert ok(a[Pm > 0.6].mean(axis=0)), (tip, k, a[Pm > 0.6].mean(axis=0))
    assert I.normalizar_id("lapiz") == "grafito:HB" and I.normalizar_id("negro") == "tinta:negro"


# ------------------------------------------------------------------ matemáticas
def _caja_ch(esc, ch):
    return [E.caja_letra(x, 0) for x in recorridos(esc) if x.ch == ch]


def test_raiz_se_adapta_al_contenido():
    simbolos = S.matematicas(TMP / "mate", S.Mano(7, temblor=0.03))
    for mate in ({}, {"simbolos": str(simbolos)}):
        for tip in (IAN, JORGE):
            for sem in range(1, 7):                  # recorre las cinco muestras de la raíz
                largos = {}
                for src in (r"\sqrt{x}", r"\sqrt{x+1+y+2+z}", r"\sqrt{\frac{a+b}{\frac{c}{d}}}"):
                    esc, av = M.generar(src, {"tipografia": tip, "fondo": "blanca", "semilla": sem, "mate": mate})
                    raiz = _caja_ch(esc, "√")
                    assert len(raiz) == 1 and not av["faltan"], (src, av)
                    dentro = E.unir_cajas(E.caja_letra(x, 0) for x in recorridos(esc) if x.ch != "√")
                    r = raiz[0]
                    assert r[2] >= dentro[2] - 2 and r[1] <= dentro[1] + 2 and r[3] >= dentro[3] - 6, (tip, sem, src, r, dentro)
                    largos[src] = (r[2] - r[0], r[3] - r[1])
                    t = next(x for x in recorridos(esc) if x.ch == "√").trazos[0]
                    fondo = int(np.argmax(t[:, 1]))
                    # V a la izquierda, subida y línea horizontal arriba, en ese orden y en un solo trazo
                    assert 0 < fondo < 0.8 * len(t) and t[-1, 0] == t[:, 0].max()
                    assert t[-1, 1] < t[fondo, 1] - 0.5 * (r[3] - r[1])
                a, b, c = largos.values()
                assert b[0] > 2.2 * a[0] and c[1] > 1.6 * a[1], largos


def test_simbolos_propios_tienen_prioridad():
    r = TMP / "mate2"
    S.matematicas(r, S.Mano(8, ancho=2.2), signos=["+", "π", "≥"])
    base = {"tipografia": JORGE, "fondo": "blanca", "semilla": 3}
    a, _ = M.generar(r"a + \pi \ge b", base)
    b, av = M.generar(r"a + \pi \ge b", dict(base, mate={"simbolos": str(r)}))
    ancho = lambda e, ch: np.ptp([_caja_ch(e, ch)[0][0], _caja_ch(e, ch)[0][2]])
    assert ancho(b, "+") > 1.4 * ancho(a, "+") and ancho(b, "π") > 1.4 * ancho(a, "π")
    assert "≥" not in av["modelo"]


def test_repertorio_matematico_completo():
    src = "\n".join([
        r"a + b - c \times d \div e = f \neq g < h > i \le j \ge k \pm l \%",
        r"(a) [b] \{c\} |d| \sqrt{x} \sqrt[3]{y} \sqrt[n]{z} \frac{a}{b} x^2 x_1 x_1^2 x^{a+b}",
        r"\int_a^b f(x) dx = \oint g \quad \frac{d}{dx} f'(x) \quad \frac{\partial f}{\partial y} \nabla f",
        r"\sum_{i=1}^{n} i^2 \quad \prod_{k=1}^{m} k \quad \lim_{x \to \infty} \frac{1}{x} = 0",
        r"\alpha \beta \gamma \delta \epsilon \zeta \eta \theta \iota \kappa \lambda \mu \nu \xi \pi \rho \sigma \tau \upsilon \phi \chi \psi \omega",
        r"\Gamma \Delta \Theta \Lambda \Xi \Pi \Sigma \Phi \Psi \Omega \approx \equiv \in \notin \subset \cup \cap \emptyset \forall \exists \Rightarrow \Leftrightarrow",
        r"\left(\frac{a}{b}\right)^2 \vec{v} \bar{x} \hat{y} 30\degree \therefore \perp \parallel \angle"])
    esc, av = M.generar(src, {"tipografia": IAN, "fondo": "cuadros", "semilla": 2})
    assert not av["faltan"], av["faltan"]
    vistos = {x.ch for x in recorridos(esc)}
    for ch in "+×÷=≠<>≤≥±%()[]{}|∫∮∂∇∑∏→∞≈≡∈∉⊂∪∩∅∀∃⇒⇔αβγδεζηθικλμνξπρστυφχψωΓΔΘΛΞΠΣΦΨΩ°∴⊥∥∠":
        assert ch in vistos, ch


def test_exponentes_y_limites_en_su_lugar():
    esc, _ = M.generar(r"x^2 + x_2", {"tipografia": IAN, "fondo": "blanca", "semilla": 2})
    dos, equis = _caja_ch(esc, "2"), _caja_ch(esc, "x")
    assert dos[0][3] < equis[0][3] - 8 and dos[1][1] > equis[1][1] + 8
    esc, _ = M.generar(r"\sum_{i=1}^{n} k", {"tipografia": IAN, "fondo": "blanca", "semilla": 2})
    s, n, uno = _caja_ch(esc, "∑")[0], _caja_ch(esc, "n")[0], _caja_ch(esc, "1")[0]
    assert n[3] < s[1] + 4 and uno[1] > s[3] - 4 and s[0] - 20 < n[0] < s[2] + 20


def test_formatos_de_resultado():
    src = "1) x = 2 + 3\n = 5\n\n2) y = 4 \\cdot 2\n = 8"
    def marcas(mate):
        esc, _ = M.generar(src, {"tipografia": JORGE, "fondo": "blanca", "semilla": 3, "mate": mate})
        return esc, [x for x in recorridos(esc) if x.clase == "marca"]
    assert not marcas({"formato": "normal"})[1]
    esc, m = marcas({"formato": "subrayada"})
    ocho = _caja_ch(esc, "8")[0]
    c = E.caja_letra(m[0], 0)
    assert len(m) == 1 and c[1] > ocho[3] and c[0] < ocho[0] and c[2] > ocho[2]
    esc, m = marcas({"formato": "recuadro", "aplicar": "cada"})
    assert len(m) == 2 and all(len(x.trazos) == 4 for x in m)
    for ch, x in zip("58", m):
        c, d = E.caja_letra(x, 0), _caja_ch(esc, ch)[-1]
        assert c[0] < d[0] and c[1] < d[1] and c[2] > d[2] and c[3] > d[3], (ch, c, d)
    # dibujado por la persona: un óvalo alrededor del ejemplo
    a = np.linspace(0, 6.4, 60)
    ovalo = np.column_stack([0.5 + 0.75 * np.cos(a), 0.5 + 0.95 * np.sin(a), np.full(60, -1), np.arange(60) * 16]).ravel().round(3).tolist()
    esc, m = marcas({"formato": "recuadro", "recuadro": {"trazos": [ovalo], "ref": [2.0, 1.8], "grosor": 1.8, "tamano": 1.2, "dx": 0, "dy": 0}})
    c, d = E.caja_letra(m[0], 0), _caja_ch(esc, "8")[0]
    assert len(m[0].trazos) == 1 and c[0] < d[0] and c[3] > d[3] and abs(m[0].trazos[0][0, 3] - 1.8) < 0.01
    # si la persona marca cuál es la respuesta, se respeta
    esc, _ = M.generar(r"\resultado{a} = b", {"tipografia": JORGE, "fondo": "blanca", "semilla": 3, "mate": {"formato": "subrayada"}})
    m = next(x for x in recorridos(esc) if x.clase == "marca")
    assert E.caja_letra(m, 0)[2] < _caja_ch(esc, "b")[0][0]


def test_calculo_largo_continua_sin_encoger():
    esc, _ = M.generar("y = " + " + ".join(f"x^{{{i}}}" for i in range(2, 40)), {"tipografia": IAN, "fondo": "rayas", "semilla": 2})
    r = esc.paginas[0].renglones
    assert len(r) > 1 and all(E.caja_renglon(x)[2] < esc.ancho for x in r)


# ------------------------------------------------------------------ editor
def _abrir(texto=TEXTO, modo="texto", **k):
    r = json.loads(A.generar(modo, texto, conf(**k), str(TMP / "edit")))
    return r, json.loads(A.editor_abrir(r["escena"]))


def _pix(z):
    return np.frombuffer(A.editor_pixeles(0, *z), np.uint8).reshape(z[3] - z[1], z[2] - z[0], 4)[..., :3].copy()


def test_editor_por_niveles_y_parches_exactos():
    for tip in (JORGE, propia(_cursiva("cur_e", inclinacion=0.1))):
        r, s = _abrir("La casa es azul.\nOtra frase corta para probar.", tipografia=tip, tinta="grafito:B")
        todo = [0, 0, s["ancho"], s["alto"]]
        lienzo = _pix(todo)
        inicio = lienzo.copy()
        n = 0
        def op(js):
            nonlocal n
            d = json.loads(js)
            z = d["zona"]
            assert z, d
            lienzo[z[1]:z[3], z[0]:z[2]] = _pix(z)
            assert np.array_equal(lienzo, _pix(todo)), "la zona repintada no coincide con la hoja completa"
            n += 1
            return d["estado"]
        e = op(A.editor_color(0, "palabra", 0, 1, 0, "tinta:rojo"))
        assert {l["t"] for l in e["renglones"][0]["p"][1]["l"]} == {"tinta:rojo"} and e["renglones"][0]["p"][0]["l"][0]["t"] == ""
        e = op(A.editor_reemplazar(0, "palabra", 0, 3, 0, "blanca."))
        assert e["renglones"][0]["t"] == "La casa es blanca."
        letra = e["renglones"][0]["p"][1]["l"][2]
        e = op(A.editor_reemplazar(0, "letra", 0, 1, letra["i"], "p"))
        assert e["renglones"][0]["t"] == "La capa es blanca."
        assert {l["t"] for l in e["renglones"][0]["p"][1]["l"]} == {"tinta:rojo"}, "la letra corregida perdió el color de su palabra"
        e = op(A.editor_color(0, "letra", 0, 0, e["renglones"][0]["p"][0]["l"][0]["i"], "tinta:azul"))
        assert [l["t"] for l in e["renglones"][0]["p"][0]["l"]] == ["tinta:azul", ""]
        e = op(A.editor_eliminar(0, "letra", 0, 1, e["renglones"][0]["p"][1]["l"][0]["i"]))
        assert e["renglones"][0]["t"] == "La apa es blanca."
        e = op(A.editor_reemplazar(0, "renglon", 1, 0, 0, "Otra frase muy corta para probar."))
        assert e["renglones"][1]["t"] == "Otra frase muy corta para probar."
        e = op(A.editor_insertar_en(0, 1, 2, "nueva"))
        assert e["renglones"][1]["t"] == "Otra frase nueva muy corta para probar."
        e = op(A.editor_mover(0, "renglon", 1, 0, 0, 40, 62))
        e = op(A.editor_mover(0, "palabra", 0, 2, 0, 12, -6))
        e = op(A.editor_mover(0, "letra", 0, 3, e["renglones"][0]["p"][3]["l"][1]["i"], 3, 5))
        e = op(A.editor_escalar(0, "palabra", 0, 3, 0, 1.5))
        e = op(A.editor_eliminar(0, "palabra", 0, 0, 0))
        d = json.loads(A.editor_insertar(0, 400, 900, "Texto nuevo"))
        assert d["estado"]["renglones"][d["nuevo"]]["t"] == "Texto nuevo"
        op(json.dumps(d))
        e = op(A.editor_eliminar(0, "renglon", 0, 0, 0))
        for _ in range(n):
            e = op(A.editor_deshacer(0))
        n = 0
        assert np.array_equal(lienzo, inicio), "deshacer todo no regresó a la hoja original"
        A.editor_cerrar()


def test_editor_texto_nuevo_respeta_el_documento():
    r, s = _abrir("Uno dos tres.", tipografia=JORGE, tinta="grafito:4B", tamano=0.8)
    alto = lambda e, i: np.median([x["q"][5] - x["q"][1] for x in e["renglones"][i]["p"][0]["l"]])
    d = json.loads(A.editor_insertar(0, 300, 700, "Uno dos tres."))
    e, i = d["estado"], d["nuevo"]
    assert 0.8 < alto(e, i) / alto(e, 0) < 1.25
    m = A._m()
    assert m.escena.config["tipografia"] == JORGE and m.escritor().g.perfil["nombre"] == "Jorge"
    g = m.escena.config["geometria"]
    base = m.renglones(0)[i].base
    assert abs((base - g["primera"]) / g["interlineado"] - round((base - g["primera"]) / g["interlineado"])) < 1e-6
    z = [250, 640, 1200, 760]
    assert 45 < _pix(z).min() + 20 and all(not x["t"] for x in e["renglones"][i]["p"][0]["l"])
    A.editor_cerrar()


def test_editor_guardar_y_reabrir_igual():
    r, s = _abrir(tipografia=JORGE, tinta="tinta:azul")
    A.editor_reemplazar(0, "palabra", 0, 1, 0, "¿quién")
    A.editor_color(0, "palabra", 0, 1, 0, "grafito:2B")
    antes = _pix([0, 0, s["ancho"], s["alto"]])
    g = json.loads(A.editor_guardar())
    assert "¿quién" in g["texto"] and g["config"]["tipografia"] == JORGE
    A.editor_cerrar()
    s2 = json.loads(A.editor_abrir(r["escena"]))
    assert np.array_equal(antes, _pix([0, 0, s2["ancho"], s2["alto"]])), "el documento reabierto no se ve igual"
    # el archivo de la página también quedó al día
    assert np.abs(pagina(g) - antes.astype(np.int16)).mean() < 1.2
    A.editor_cerrar()


def test_documento_sobrevive_a_su_tipografia():
    """El trabajo lleva copia de su letra: se puede mover de carpeta y borrar el perfil original."""
    import shutil
    a = TMP / "autonomo"
    shutil.copytree(S.molde(TMP / "original", S.Mano(9, ancho=1.2)), a / "tipografia")
    r = json.loads(A.generar("texto", "Una tarea de ayer", conf(tipografia=propia(a / "tipografia")), str(a)))
    s = json.loads(A.editor_abrir(r["escena"]))
    antes = _pix([0, 0, s["ancho"], s["alto"]])
    A.editor_cerrar()
    b = TMP / "mudado"
    shutil.move(str(a), str(b))
    shutil.rmtree(TMP / "original")
    s = json.loads(A.editor_abrir(str(b / "escena.npz")))
    assert np.array_equal(antes, _pix([0, 0, s["ancho"], s["alto"]]))
    d = json.loads(A.editor_insertar_en(0, 0, 4, "hermosa"))
    assert d["estado"]["renglones"][0]["t"] == "Una tarea de ayer hermosa"
    m = A._m()
    assert not m.escritor().g.prestados and str(m.escritor().g.carpeta) == str(b / "tipografia")
    A.editor_guardar()
    A.editor_cerrar()


def test_editor_calculo():
    r, s = _abrir(r"x = \frac{1}{2} + 3", "calculo", tipografia=IAN)
    p = s["renglones"][0]["p"]
    assert [x["t"] for x in p] == ["x", "=", "12", "+", "3"], [x["t"] for x in p]
    d = json.loads(A.editor_reemplazar(0, "letra", 0, 4, p[4]["l"][0]["i"], "7"))
    assert d["estado"]["renglones"][0]["p"][4]["t"] == "3" or d["estado"]["renglones"][0]["p"][4]["l"][0]["c"] == "7"
    d = json.loads(A.editor_reemplazar(0, "renglon", 0, 0, 0, r"x = \sqrt{16} = 4"))
    assert any(l["c"] == "√" for w in d["estado"]["renglones"][0]["p"] for l in w["l"])
    d = json.loads(A.editor_insertar(0, 300, 800, r"\frac{a}{b}", True))
    assert d["nuevo"] >= 0 and not d["faltan"]
    A.editor_cerrar()


def test_editor_avanzado_empujones_y_encimados():
    r, s = _abrir("Primer renglón de la hoja\nSegundo renglón de la hoja\nTercero")
    m = A._m()
    for i in range(3):
        m.mover(0, ("renglon", 1, 0, 0), 0, -4, accion="empujar", ahora=10 + i * 0.1)
    assert len(m._deshacer) == 1                      # flechas seguidas: un solo paso
    e = json.loads(A.editor_mover(0, "renglon", 1, 0, 0, 0, -48))["estado"]
    assert e["renglones"][0]["e"] and e["renglones"][1]["e"] and not e["renglones"][2]["e"]
    y = [x["y"] for x in e["renglones"]]
    e = json.loads(A.editor_mover(0, "renglon", 1, 0, 0, 0, 20, True))["estado"]
    assert [b["y"] - a for a, b in zip(y, e["renglones"])] == [0, 20, 20]
    e = json.loads(A.editor_restablecer(0))["estado"]
    assert not e["movidos"] and not any(x["e"] for x in e["renglones"])
    e = json.loads(A.editor_mover(0, "renglon", 0, 0, 0, -9000, -9000))["estado"]
    q = e["renglones"][0]["q"]
    assert q[2] > 20 and q[5] > 5                      # nada se pierde fuera de la hoja
    A.editor_cerrar()


# ------------------------------------------------------------------ fondos
def test_catalogo_de_fondos():
    c = {d["id"] for d in F.catalogo()}
    assert {"blanca", "crema", "rayas", "cuadros", "milimetrico", "universitario", "margenes", "envejecido", "espiral"} <= c
    vistos = set()
    for d in F.catalogo():
        b = A.miniatura_fondo(json.dumps(d["fondo"]), 200)
        assert b[:2] == b"\xff\xd8"
        vistos.add(hash(b))
        esc, _ = W.generar("Prueba de fondo", {"tipografia": IAN, "fondo": d["fondo"], "semilla": 2})
        g = F.geometria(d["fondo"])
        q = E.caja_renglon(esc.paginas[0].renglones[0])
        assert q[0] > g["izq"] - 12 and q[3] < g["primera"] + 0.5 * g["interlineado"], d["id"]
    assert len(vistos) == len(c)
    # un diseño modificado por la persona
    f = dict(F.completar("rayas"), papel=[220, 240, 220], separacion=80, linea=[200, 60, 60])
    a = F.hoja_digital(f, 3)
    assert np.abs(np.median(a[900:1100, 800:1000], axis=(0, 1)) - [220, 240, 220]).max() < 8


def test_fondo_real_antiguo_retirado():
    assert not (ROOT / "app/src/main/python/fondos_reales").exists()
    try:
        F.completar({"tipo": "digital", "diseno": "real"})
    except ValueError:
        return
    raise AssertionError("El fondo real antiguo sigue disponible")


def test_fondo_fotografico_con_perspectiva():
    foto = TMP / "libreta.jpg"
    area, reales = foto_sintetica.fabricar(foto)
    f = {"tipo": "foto", "imagen": str(foto), "area": area}
    d = json.loads(A.detectar_renglones_json(json.dumps(f)))
    assert d["encontrado"] and abs(d["renglones"] - reales) < 0.25, (d, reales)
    f.update(renglones=d["renglones"], fase=d["fase"])
    r = json.loads(A.generar("texto", "La letra cae dentro del área marcada y sigue la hoja.\n" * 60, conf(fondo=f, tinta="grafito:2B"), str(TMP / "foto_doc")))
    a, base = pagina(r), np.asarray(Image.open(foto).convert("RGB"), np.int16)
    assert a.shape == base.shape and len(r["paginas"]) > 1
    cambio = np.abs(a - base).max(axis=2) > 40
    ys, xs = np.nonzero(cambio)
    m = F.homografia((np.array(area) * [a.shape[1], a.shape[0]]).tolist(), [(0, 0), (1, 0), (1, 1), (0, 1)])
    q = np.column_stack([xs, ys, np.ones(len(xs))]) @ m.T
    u = q[:, :2] / q[:, 2:3]
    assert len(xs) > 5000 and u.min() > -0.01 and u.max() < 1.01, (u.min(axis=0), u.max(axis=0))
    # los renglones escritos quedan paralelos a los de la hoja inclinada, no horizontales
    s = json.loads(A.editor_abrir(r["escena"]))
    q = s["renglones"][0]["q"]
    assert q[3] < q[1] - 15
    A.editor_cerrar()
    # una foto lisa no inventa renglones
    Image.new("RGB", (900, 1200), (225, 222, 214)).save(TMP / "lisa.jpg")
    assert not json.loads(A.detectar_renglones_json(json.dumps({"tipo": "foto", "imagen": str(TMP / "lisa.jpg")})))["encontrado"]


def test_margenes_elegidos_por_la_persona():
    esc, _ = W.generar("palabra " * 80, {"tipografia": IAN, "fondo": "rayas", "semilla": 2, "margenes": {"izq": 400, "der": 300, "primera": 520}})
    c = [E.caja_renglon(r) for r in esc.paginas[0].renglones]
    assert min(x[0] for x in c) > 390 and max(x[2] for x in c) < 1700 - 285 and c[0][1] > 440


# ------------------------------------------------------------------ Free Notes
def nota_antigua(carpeta, fondo="puntos"):
    """Una nota como las que hacía la versión anterior: trazos libres y una palabra escrita por el motor."""
    r = json.loads(A.generar("texto", "Notas de la junta", conf(fondo=fondo, tinta="grafito:HB"), str(carpeta)))
    esc = E.cargar_escena(r["escena"])
    rng = np.random.default_rng(5)
    for k, (util, y) in enumerate((("grafito:4B", 900), ("tinta:rojo", 1200))):
        x = np.linspace(300, 900, 80)
        t = T.fijar(T.presion_natural(T.trazo(np.column_stack([x, y + 60 * np.sin(x / 60)])), rng, W.PASO, I.presion_base(util)))
        esc.paginas[0].renglones.append(E.Renglon("", [E.Palabra("", [E.Letra("", [t], 77 + k, util, "libre")])], base=y, x=300, clase="libre"))
    esc.paginas.append(E.Pagina([], 99))
    E.guardar_escena(esc, r["escena"])
    return r["escena"]


def test_convertir_una_nota_anterior():
    """Lo escrito en la versión anterior se ve igual en Free Notes: mismos trazos, misma punta, mismo papel."""
    ruta = nota_antigua(TMP / "nota_vieja")
    A.nota_convertir(ruta, str(TMP / "nota_vieja/imagenes"), str(TMP / "convertida.json"))
    o = json.loads((TMP / "convertida.json").read_text(encoding="utf-8"))
    assert len(o["hojas"]) == 2 and not o["hojas"][1]["rasgos"]
    h = o["hojas"][0]
    utiles = [r["util"] for r in h["rasgos"]]
    assert utiles.count("grafito:4B") == 1 and utiles.count("tinta:rojo") == 1 and utiles.count("grafito:HB") > 10
    assert all((r["grupo"] != 0) == (r["util"] == "grafito:HB") for r in h["rasgos"]), "la palabra se mueve junta; los trazos sueltos, no"
    papel = np.asarray(Image.open(TMP / "nota_vieja/imagenes" / h["imagen"]).convert("RGB"), np.float32).copy(order="C")
    assert papel.shape[:2] == (h["h"], h["w"])
    for r in h["rasgos"]:
        t = np.asarray(r["p"], np.float32).reshape(-1, 4) / np.array([16, 16, 200, 100], np.float32)
        t[:, 3] *= r["grosor"]
        I.aplicar(papel, [(r["util"], [t], [r["sem"]])], (0, 0), h["grano"], 1.0)
    antes = pintor.pintar(E.cargar_escena(ruta), 0).astype(np.float32)
    d = np.abs(papel - antes)
    assert d.mean() < 1.2 and np.percentile(d, 99.5) < 26, (d.mean(), np.percentile(d, 99.5))


def test_letrero_manuscrito():
    o = json.loads(A.letrero_json(json.dumps(JORGE), "Un texto que ocupa varios renglones dentro de la nota", "tinta:azul", 500))
    assert 300 < o["ancho"] <= 520 and o["alto"] > 150 and not o["faltan"] and len(o["rasgos"]) > 40
    p = np.concatenate([np.asarray(r["p"]).reshape(-1, 4) for r in o["rasgos"]])
    assert p[:, 0].min() >= -40 and p[:, 0].max() / 16 <= o["ancho"] + 4 and p[:, 1].max() / 16 <= o["alto"] + 4
    doble = json.loads(A.letrero_json(json.dumps(JORGE), "Un texto que ocupa varios renglones dentro de la nota", "tinta:azul", 1000, 2.0))
    assert abs(doble["alto"] / o["alto"] - 2) < 0.12, "a doble tamaño y doble ancho, los mismos renglones"
    # en una hoja rayada los renglones caen en las rayas
    r = json.loads(A.letrero_json(json.dumps(JORGE), "uno\ndos\ntres", "tinta:azul", 500, 1.0, False, 80))
    y = sorted(np.asarray(t["p"]).reshape(-1, 4)[:, 1].max() / 16 - r["base"] for t in r["rasgos"])
    assert 150 < y[-1] < 190 and 20 < r["base"] < 70, (y[-1], r["base"])
    m = json.loads(A.letrero_json(json.dumps(IAN), r"\frac{1}{2} + x^2", "grafito:HB", 600, 1.0, True))
    assert m["rasgos"] and m["ancho"] < 600


def test_papel_como_imagen():
    A.papel_imagen(json.dumps({"tipo": "digital", "diseno": "cuadros"}), str(TMP / "papel.jpg"))
    assert Image.open(TMP / "papel.jpg").size == (1700, 2200)


# ------------------------------------------------------------------ salida
def _exportada(ruta, p, k=1.0, papel=True):
    b = A.pagina_pixeles(ruta, p, k, papel)
    w, h = np.frombuffer(b[:8], "<i4")
    return np.frombuffer(b[8:], np.uint8).reshape(h, w, 4)


def test_exportar_en_alta_definicion_y_sin_papel():
    r = json.loads(A.generar("texto", TEXTO, conf(tipografia=JORGE), str(TMP / "exp")))
    a, b = _exportada(r["escena"], 0), _exportada(r["escena"], 0, 1.5)
    assert a.shape == (2200, 1700, 4) and b.shape == (3300, 2550, 4) and b[..., 3].min() == 255
    gris = lambda x: np.asarray(Image.fromarray(x[..., :3]).convert("L").resize((850, 1100), Image.Resampling.BOX), np.float32).ravel()
    assert np.corrcoef(gris(a), gris(b))[0, 1] > 0.8
    # sin papel queda transparente donde no se escribió, y sobre blanco se lee lo mismo
    s = _exportada(r["escena"], 0, 1.0, False)
    assert s[..., 3].max() > 150 and (s[..., 3] == 0).mean() > 0.9 and (s[..., :3] <= s[..., 3:]).all(), "color multiplicado por su opacidad"
    escrito = np.abs(a[..., :3].astype(int) - pagina({"paginas": [r["paginas"][0]]})).max(axis=2) < 40
    assert escrito.mean() > 0.99
    # las palabras y su lugar, para que el PDF se pueda buscar
    d = json.loads(A.pagina_datos(r["escena"], 0))
    t = [x[0] for x in d["palabras"]]
    assert (d["ancho"], d["alto"]) == (1700, 2200) and "Hola," in t and "piñas" in t, t
    x0, y0, x1, y1 = next(x[1:] for x in d["palabras"] if x[0] == "piñas")
    assert s[int(y0):int(y1), int(x0):int(x1), 3].max() > 150 and x1 > x0 + 40


def test_pintar_por_partes_no_se_nota():
    """La hoja se pinta en pasadas para caber en teléfonos con poca memoria: no debe verse ni una costura."""
    foto = TMP / "partes.jpg"
    area, _ = foto_sintetica.fabricar(foto)
    for fondo, tinta, k in (("cuadros", "grafito:4B", 1.0), ("amarillo", "tinta:rojo", 1.5), ({"tipo": "foto", "imagen": str(foto), "area": area}, "grafito:2B", 1.0)):
        esc, _ = W.generar("Renglón con áéí, gjpqy y 0123.\n" * 40, {"tipografia": JORGE, "fondo": fondo, "tinta": tinta, "semilla": 4})
        por_partes = pintor.pintar(esc, 0, k)
        H_, W_ = por_partes.shape[:2]
        assert H_ > pintor.FRANJA * 2 and np.array_equal(por_partes, pintor.pintar(esc, 0, k, (0, 0, W_, H_))), (fondo, tinta, k)


def test_varias_paginas_y_vistas_previas():
    avances = []
    class Av:
        def alAvanzar(self, i, n):
            avances.append((i, n))
    r = json.loads(A.generar("texto", "Un renglón cualquiera.\n" * 80, conf(), str(TMP / "pags"), Av()))
    assert len(r["paginas"]) == 3 and avances[-1] == (3, 3) and Path(r["miniatura"]).is_file()
    assert A.muestra_tipografia(json.dumps(JORGE), "Hola, soy tu letra")[:4] == b"\x89PNG"
    assert A.vista_calculo(r"\frac{1}{2}", conf())[:4] == b"\x89PNG"
    assert A.vista_calculo("", conf()) == b""
    c = json.loads(A.catalogos_json())
    assert [g["id"] for g in c["grafitos"]] == ["grafito:" + k for k in ("2H", "H", "HB", "B", "2B", "3B", "4B", "5B", "6B", "mecanico")]
    assert [t["id"] for t in c["tintas"]][:3] == ["tinta:negro", "tinta:azul", "tinta:rojo"] and len(c["tintas"]) >= 10
    assert all(len(x["perfil"]) == 15 for x in c["grafitos"] + c["tintas"])
    guias = json.loads(A.guias_json("molde"))
    assert all(ch in guias for ch in string.ascii_letters + string.digits)
    assert len(json.loads(A.guia_texto_json("cómo estás"))["trazos"]) >= 2


def test_exponentes_aprendidos_a_la_medida_de_la_persona():
    """Quien dibuja sus exponentes chicos y altos los obtiene chicos y altos; las funciones salen de un solo dibujo."""
    def carpeta(nombre, alto, pie):
        ruta = S.matematicas(TMP / nombre, S.Mano(5, 0.0, 1.0, 1.0, 0.01), signos=["lim", "subindice"])
        modelo = [q / 0.6 for q in G.modelo("molde", "2")]
        ts = [[round(float(v), 3) for x, y in q * alto * 0.6 for v in (x + 1, y - pie, -1, 0)] for q in modelo]
        (ruta / "muestras/exponente.json").write_text(json.dumps({"clave": "exponente", "muestras": [{"id": str(i), "trazos": ts} for i in range(5)]}))
        return ruta
    medidas = {}
    for nombre, alto, pie in (("exp_chico", 0.42, 1.1), ("exp_grande", 0.80, 0.5)):
        c = {"tipografia": IAN, "fondo": "blanca", "semilla": 2, "mate": {"simbolos": str(carpeta(nombre, alto, pie))}}
        esc, _ = M.generar(r"x^2 + \lim_{x \to 0} x_2", c)
        q = _caja_ch(esc, "2")[0]
        medidas[nombre] = (q[3] - q[1], esc.paginas[0].renglones[0].base - q[3])
        assert any(x.ch == "lim" for x in esc.paginas[0].renglones[0].letras()), "la función no usó su dibujo"
    assert medidas["exp_chico"][0] < 0.75 * medidas["exp_grande"][0], medidas
    assert medidas["exp_chico"][1] > medidas["exp_grande"][1] + 8, medidas


def test_editor_arrastre_y_descartar():
    """Mientras se arrastra se ven la silueta y el hueco; descartar devuelve la hoja a como se abrió."""
    r, s = _abrir(tipografia=JORGE)
    todo = [0, 0, s["ancho"], s["alto"]]
    antes = _pix(todo)
    z = json.loads(A.editor_zona_json(0, "palabra", 0, 1, 0))["zona"]
    hueco = np.frombuffer(A.editor_hueco(0, "palabra", 0, 1, 0), np.uint8).reshape(z[3] - z[1], z[2] - z[0], 4)[..., :3]
    silueta = Image.open(io.BytesIO(A.editor_silueta(0, "palabra", 0, 1, 0)))
    assert silueta.size == (z[2] - z[0], z[3] - z[1]) and silueta.mode == "RGBA"
    con = antes[z[1]:z[3], z[0]:z[2]]
    a = np.asarray(silueta)[..., 3] > 120
    assert a.sum() > 200 and hueco[a].mean() > con[a].mean() + 30, "la palabra sigue en su lugar"
    A.editor_mover(0, "palabra", 0, 1, 0, 60, 30)
    g = json.loads(A.editor_guardar())
    st = json.loads(A.editor_estado(0))
    assert g["texto"] and st["deshacer"] and not st["cambios"], "guardar no debe borrar el historial"
    A.editor_reemplazar(0, "palabra", 0, 0, 0, "Otra")
    assert json.loads(A.editor_estado(0))["cambios"]
    A.editor_descartar()
    assert np.array_equal(antes, _pix(todo))
    A.editor_cerrar()
    A.editor_abrir(r["escena"])
    assert np.array_equal(antes, _pix(todo)), "lo descartado siguió en el archivo"
    A.editor_cerrar()


def test_vistas_para_la_pantalla():
    """Las imágenes que la app pinta en vivo: tira sobre papel, garabato de cada punta y muestra del estilo."""
    b = Image.open(io.BytesIO(A.tira_escrita(json.dumps(JORGE), "Hola, qué tal", "grafito:2B", 640, 1)))
    a = np.asarray(b)[..., 3]
    filas = np.flatnonzero(a.max(axis=1) > 100)
    assert b.size == (640, 84) and 50 < np.percentile(filas, 80) < 66, "la letra no se apoya en la raya"
    tonos = {}
    for k in list(I.GRAFITOS) + list(I.TINTAS):
        ident = ("grafito:" if k in I.GRAFITOS else "tinta:") + k
        q = np.asarray(Image.open(io.BytesIO(A.muestra_tinta(ident)))).astype(float)
        m = q[..., 3] > 40
        tonos[k] = q[m][:, :3].mean()
        assert m.sum() > 1500, k
    assert tonos["4B"] < tonos["2B"] < tonos["HB"], tonos
    for modo, texto in (("texto", "Una línea"), ("calculo", r"x = \frac{1}{2}")):
        v = Image.open(io.BytesIO(A.vista_estilo(modo, texto, json.dumps({"tipografia": IAN, "fondo": "cuadros", "semilla": 8}), 720, 300)))
        assert v.size == (720, 300) and np.asarray(v.convert("L")).min() < 140


def test_de_cerca_es_la_misma_hoja_y_mas_nitida():
    """Un pedazo pintado a otra medida: a tamaño natural es idéntico a la página, y de cerca tiene más detalle que ampliar la imagen."""
    for fondo, tinta in (("rayas", "grafito:2B"), ("cuadros", "tinta:azul")):
        r = json.loads(A.generar("texto", TEXTO, json.dumps({"tipografia": JORGE, "fondo": fondo, "tinta": tinta, "semilla": 9}), str(TMP / f"cerca_{fondo}")))
        e = E.cargar_escena(r["escena"])
        base = pintor.pintar(e, 0)
        H0, W0 = base.shape[:2]
        assert np.array_equal(pintor.de_cerca(e, 0, (0, 0, 1, 1), W0), base)
        z = (0.12, 0.05, 0.42, 0.13)
        a = np.asarray(Image.open(io.BytesIO(A.pagina_de_cerca(r["escena"], 0, *z, 1200))).convert("L"), np.float32)
        assert abs(a.shape[1] - 1200) <= 3
        b = base[int(z[1] * H0):int(np.ceil(z[3] * H0)), int(z[0] * W0):int(np.ceil(z[2] * W0))]
        b = np.asarray(Image.fromarray(b).resize((a.shape[1], a.shape[0]), Image.Resampling.BICUBIC).convert("L"), np.float32)
        assert np.abs(a - b).mean() < 4, "es otra hoja"
        filo = lambda q: float(np.abs(np.diff(q, axis=1)).max(axis=1).mean())
        assert filo(a) > 1.1 * filo(b), (filo(a), filo(b))


def test_presentacion_trazo_por_trazo():
    """El camino de la punta pasa por toda la tinta de la frase, y por nada más."""
    for tip, texto, tinta, calculo in ((JORGE, "Esta es mi letra", "grafito:2B", False), (IAN, "x^2 + 3x = 10", "tinta:azul", True)):
        o = json.loads(A.ejemplo_animado(json.dumps(tip), texto, tinta, calculo))
        im = np.asarray(Image.open(io.BytesIO(base64.b64decode(o["png"]))))
        assert im.shape == (o["h"], o["w"], 4) and 0 < o["base"] <= o["h"]
        m = Image.new("L", (o["w"], o["h"]))
        d = ImageDraw.Draw(m)
        for t in o["camino"]:
            p = [(t[i], t[i + 1]) for i in range(0, len(t), 2)]
            d.line(p, fill=255, width=int(round(o["pluma"] * 2.1 + 3)), joint="curve")
            for q in (p[0], p[-1]):
                r = o["pluma"] * 1.05 + 1.5
                d.ellipse([q[0] - r, q[1] - r, q[0] + r, q[1] + r], fill=255)
        tinta_fuera = (im[..., 3] > 90) & (np.asarray(m) < 128)
        assert tinta_fuera.sum() < 0.01 * (im[..., 3] > 90).sum(), (texto, int(tinta_fuera.sum()))


def test_sin_internet():
    """El motor no importa nada que pueda abrir una conexión."""
    for f in (ROOT / "app/src/main/python").glob("*.py"):
        t = f.read_text(encoding="utf-8")
        for malo in ("import urllib", "import socket", "import http", "import requests", "import ssl"):
            assert malo not in t, (f.name, malo)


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
