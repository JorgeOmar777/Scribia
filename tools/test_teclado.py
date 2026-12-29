"""Pruebas del teclado integrado: lo que se teclea en la hoja, comparado letra por letra con un editor de texto de referencia.

    python tools/test_teclado.py [filtro]        # con TYPEFLOW_LARGO=si hace muchas más rondas
"""
from __future__ import annotations

import json
import os
import random
import re
import shutil
import sys
import tempfile
import time
import traceback
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "app/src/main/python"))
sys.dont_write_bytecode = True

import edicion as Ed  # noqa: E402
import escena as E  # noqa: E402
import escribir as W  # noqa: E402
import matematicas as M  # noqa: E402
import teclado as K  # noqa: E402
import typeflow_api as A  # noqa: E402

LARGO = os.environ.get("TYPEFLOW_LARGO") == "si"
JORGE, IAN, MOLDE, CURSIVA = {"tipo": "incluida", "nombre": "Jorge"}, {"tipo": "incluida", "nombre": "Ian"}, {"tipo": "modelo", "nombre": "molde"}, {"tipo": "modelo", "nombre": "cursiva"}
LETRAS = "aeiosnrlt" * 3 + "bcdmpAELTM.,ñá1" + "      "


def nuevo(texto="", tip=JORGE, **k):
    e, _ = W.generar(texto or " ", dict({"tipografia": tip, "fondo": "rayas", "tinta": "tinta:negro", "semilla": 5}, **k))
    return K.Teclado(Ed.ModeloEdicion(e))


def coherente(t, donde):
    """Las letras de cada palabra son las de su texto, nada se encima, nada se sale y los renglones caen en la hoja."""
    for p, pag in enumerate(t.escena.paginas):
        for r, ren in enumerate(pag.renglones):
            if ren.clase == "calculo":
                continue
            x = -1e9
            for w, q in enumerate(ren.palabras):
                assert bool(q.texto) >= bool(q.letras), (donde, "palabra vacía con letras", q)
                ch = [a.ch for a in q.letras if a.clase != "union"]
                assert len(ch) <= len(q.texto) and all(c in q.texto for c in ch), (donde, q.texto, ch)
                if not t.escritor(q.tip).faltan & set(q.texto):
                    assert "".join(ch) == q.texto, (donde, q.texto, "".join(ch))
                c = E.caja_palabra(q)
                if c:
                    assert c[0] > x - 3, (donde, "se enciman", p, r, w, q.texto)
                    x = c[2]
            if len([q for q in ren.palabras if q.letras]) > 1:
                assert x <= t.der + 3, (donde, "se sale del margen", ren.texto)
            assert ren.base <= t.primera + (t.F - 1) * t.sep + 2, (donde, "fuera de la hoja", ren.base)
        b = [r.base for r in pag.renglones]
        assert all(y - x > 0.6 * t.sep for x, y in zip(b, b[1:])), (donde, "renglones encimados", b)
    p, r, w, i = t.cursor
    q = t._renglones(p)[r]
    assert (not q.palabras and w == 0 and i == 0) or i <= len(q.palabras[w].texto), (donde, t.cursor)


def _doblez(t, marca, pos):
    """1 si el salto cae justo donde el renglón ya se doblaba: ese espacio se vuelve el salto."""
    if marca is not None and marca != pos:
        return 0
    _, _, w, i = t.cursor
    ren = t._ren()
    sig = t._siguiente(ren)
    return int(sig is not None and sig.sigue == 1 and (not ren.palabras or (w == len(ren.palabras) - 1 and i == len(ren.palabras[w].texto))))


PEGADOS = ["pegar esto ", "una frase algo más larga que cruza renglones ", "x", "dos\nrenglones ", "  ",
           "varios párrafos de una vez\n\n que se pegan enteros\ny que ocupan bastante más de un renglón para ver qué pasa con lo que seguía\n", "supercalifragilisticoespialidosoinconmensurable"]


def azar(sem, tip, pasos, **k):
    """Una persona impredecible: teclea, borra, pega, salta de lugar, selecciona, deshace. Se compara con una cadena de texto."""
    a = random.Random(sem)
    t = nuevo("", tip, **k)
    t.al_final()
    ref, pos, marca, tiempos = t.texto(), 0, None, []
    largo = K.LARGO
    try:
        for n in range(pasos):
            K.LARGO = a.choice([1, 2, 8, 24, 1000])          # las dos maneras de poner texto deben dar lo mismo
            op, t0 = a.random(), time.perf_counter()
            x, y = (min(marca, pos), max(marca, pos)) if marca is not None else (pos, pos)
            if op < 0.66:
                ch = a.choice(LETRAS)
                que = f"escribe {ch!r}"
                t.escribir(ch)
                ref, pos, marca = ref[:x] + ch + ref[y:], x + 1, None
            elif op < 0.685:
                que, d = "salto", _doblez(t, marca, pos) if K.LARGO > 1 else 0
                t.escribir("\n")
                ref, pos, marca = ref[:x] + "\n" + ref[y + d:], x + 1, None
            elif op < 0.82:
                adelante = op >= 0.80
                que = "suprimir" if adelante else "retroceso"
                t.borrar(adelante=adelante)
                if x != y:
                    ref, pos = ref[:x] + ref[y:], x
                elif adelante:
                    ref = ref[:pos] + ref[pos + 1:]
                elif pos > 0:
                    ref, pos = ref[:pos - 1] + ref[pos:], pos - 1
                marca = None
            elif op < 0.86:
                que = a.choice(["izquierda", "derecha"])
                pos = (x if que == "izquierda" else y) if x != y else max(0, pos - 1) if que == "izquierda" else min(len(ref), pos + 1)
                t.mover(que)
                marca = None
                if abs(t._lugar(t.cursor) - pos) <= 1:       # en el doblez de un renglón hay dos lugares para el mismo punto
                    pos = t._lugar(t.cursor)
            elif op < 0.91:
                pos, marca = a.randrange(len(ref) + 1), None
                que = f"cursor a {pos}"
                t.poner(t._de_lugar(pos))
            elif op < 0.94:
                pal = a.choice(PEGADOS)
                que = "pega " + pal[:12]
                t.escribir(pal)
                d = int("\n" in pal and t.texto() != ref[:x] + pal + ref[y:] and ref[y:y + 1] == " ")
                ref, pos, marca = ref[:x] + pal + ref[y + d:], x + len(pal), None
            elif op < 0.965 and t.m._deshacer:
                que, b, h = "deshacer y rehacer", t.texto(), 0
                for _ in range(1 + a.randrange(4)):
                    h += t.saltar(True) is not None
                for _ in range(h):
                    t.saltar(False)
                assert t.texto() == b, (sem, n, que)
                marca = None
                t.poner(t._de_lugar(pos))
            else:
                m = min(len(ref), max(0, pos + a.randint(-60, 60)))
                que = f"elige hasta {m}"
                if m != pos:
                    marca = pos if marca is None else marca
                    t.poner(t._de_lugar(m), True)
                    pos = m
                    assert t.seleccionado() == ref[min(marca, pos):max(marca, pos)], (sem, n, que, t.seleccionado())
            tiempos.append(time.perf_counter() - t0)
            assert t.texto() == ref, (sem, n, que, t.texto(), ref)
            assert t._lugar(t.cursor) == pos, (sem, n, que, t._lugar(t.cursor), pos)
            coherente(t, (sem, n, que))
            t.estado()
            if len(ref) > 1500:
                t.elegir("todo")
                t.borrar()
                ref, pos, marca = "", 0, None
                assert t.texto() == "", (sem, n, "borrar todo")
        if len(t.m._deshacer) < Ed.MAX_DESHACER:
            while t.saltar(True) is not None:
                pass
            assert t.texto() == "", (sem, "deshacer todo", t.texto())
    finally:
        K.LARGO = largo
    return tiempos


def test_igual_que_un_editor_de_texto():
    for s in range(24 if LARGO else 4):
        azar(s, [JORGE, IAN, MOLDE][s % 3], 600 if LARGO else 260, **({"margenes": {"izq": 130, "der": 1150}} if s % 2 else {}))


def test_igual_con_letra_unida():
    for s in range(8 if LARGO else 2):
        azar(100 + s, CURSIVA, 400 if LARGO else 170, **({"margenes": {"izq": 130, "der": 1150}} if s % 2 else {}))


def test_letras_grandes_y_chicas():
    for s in range(6 if LARGO else 2):
        azar(200 + s, JORGE, 400 if LARGO else 160, tamano=[0.42, 1.1][s % 2])


def test_estilos_mezclados_y_guardar():
    """Cambiar letra, tamaño y tinta de una parte no toca el texto; lo guardado se abre igual."""
    norm = lambda x: re.sub(r"\n+", "\n", x)
    ini = ("Título del trabajo\n\nEsto es un párrafo con varias palabras que ocupa más de un renglón para que haya algo que mover de lugar cuando cambie el tamaño."
           "\n\n\n\nOtro bloque más abajo, separado.\nY una línea que lo sigue.")
    carpeta = Path(tempfile.mkdtemp())
    for sem in range(12 if LARGO else 3):
        a = random.Random(sem)
        t = nuevo(ini, [JORGE, IAN, CURSIVA][sem % 3], **({"margenes": {"izq": 130, "der": 900}} if sem % 2 else {}))
        t.al_final()
        t.registrar_letra("otra", IAN)
        t.registrar_letra("cur", CURSIVA)
        assert t.texto() == ini
        for n in range(200 if LARGO else 90):
            antes, op, ref, que = t.texto(), a.random(), None, ""
            if op < 0.45:
                c = t._lugar(t.cursor)
                x = sorted((c, t._lugar(t.ancla))) if t.ancla else None
                if op < 0.35:
                    ch = a.choice("aeiosnrlt  M")
                    x = x or (c, c)
                    t.escribir(ch)
                    ref, que = antes[:x[0]] + ch + antes[x[1]:], "escribe"
                else:
                    x = x or (max(0, c - 1), c)
                    t.borrar()
                    ref, que = antes[:x[0]] + antes[x[1]:], "borra"
            elif op < 0.75:
                que = "elige" if op >= 0.6 else "cursor"
                t.poner(t._de_lugar(a.randrange(len(antes) + 1)), op >= 0.6)
                t.ancla = None if t.ancla == t.cursor else t.ancla
            elif op < 0.95:
                k = a.choice([dict(tam=a.choice([0.6, 1.0, 1.5, 2.0, 3.0])), dict(tinta=a.choice(["tinta:rojo", "tinta:azul", None])), dict(tip=a.choice([None, "otra", "cur"])),
                              dict(tip=a.choice([None, "otra"]), tam=a.choice([1.0, 1.7]))])
                s1, que = t.seleccionado(), f"aplica {k}"
                t.aplicar(todo=a.random() < 0.2, **k)
                assert norm(s1) == norm(t.seleccionado()), (sem, n, que)
            elif op < 0.97:
                que, c = "guardar y abrir", t._lugar(t.cursor)
                E.guardar_escena(t.escena, carpeta / "x.npz")
                t = K.Teclado(Ed.ModeloEdicion(E.cargar_escena(carpeta / "x.npz")))
                assert t.texto() == antes, (sem, n, que)
                t.poner(t._de_lugar(c))
            else:
                que = "tocar"
                t.tocar(a.randrange(len(t.escena.paginas)), a.randrange(100, 1600), a.randrange(150, 2000))
                ref = t.texto()
            ref = antes if ref is None else ref
            assert norm(t.texto()).strip("\n") == norm(ref).strip("\n"), (sem, n, que, t.texto(), ref)
            coherente(t, (sem, n, que))
            t.estado()
    shutil.rmtree(carpeta)


def test_entre_calculos():
    """Escribir entre dos cálculos: lo de abajo hace lugar y ningún renglón se encima."""
    conf = {"tipografia": JORGE, "fondo": "rayas", "tinta": "tinta:negro", "semilla": 5}
    e, _ = M.generar("x = \\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}\n\\frac{1}{2} + \\frac{3}{4} = \\frac{5}{4}\n2x + 3 = 7", conf)
    t = K.Teclado(Ed.ModeloEdicion(e))
    lugares = lambda: [round(r.base) for r in e.paginas[0].renglones if r.texto]
    antes = lugares()
    t.al_final()
    for c in "La respuesta sale de despejar.":
        t.escribir(c)
    r = e.paginas[0].renglones[0]
    t.tocar(0, 300, int(r.base + 2.2 * t.sep))
    for c in "Escribo entre dos cálculos y como no quepo en un renglón, lo de abajo tiene que hacerme lugar sin encimarse conmigo ni con nada más.":
        t.escribir(c)
    cajas = []
    for ren in e.paginas[0].renglones:
        c = [E.caja_palabra(q) for q in ren.palabras if q.letras]
        cajas.append((min(q[1] for q in c), max(q[3] for q in c), ren.clase)) if c else None
    for (_, b, x), (y, _, z) in zip(cajas, cajas[1:]):
        if "calculo" in (x, z):
            assert y > b - 6, ("un cálculo quedó encimado", cajas)
    while t.saltar() is not None:
        pass
    assert lugares() == antes


def test_regenerar_solo_lo_elegido():
    """Regenerar cambia los trazos de lo elegido y deja lo demás exactamente donde estaba."""
    t = nuevo("Uno dos tres cuatro cinco\nsegundo renglón", JORGE)
    firma = lambda q: [np.round(np.concatenate([s.ravel() for s in a.trazos])[:12], 3).tolist() for a in q.letras if a.trazos]
    ren = t.escena.paginas[0].renglones[0]
    antes = [firma(q) for q in ren.palabras]
    segundo = [firma(q) for q in t.escena.paginas[0].renglones[1].palabras]
    t.poner([0, 0, 2, 0])
    t.poner([0, 0, 2, 4], True)
    t.regenerar()
    ahora = [firma(q) for q in t.escena.paginas[0].renglones[0].palabras]
    assert t.texto() == "Uno dos tres cuatro cinco\nsegundo renglón"
    assert ahora[2] != antes[2] and ahora[:2] == antes[:2], "se tocó lo que no se eligió"
    assert [firma(q) for q in t.escena.paginas[0].renglones[1].palabras] == segundo
    t.saltar()
    assert [firma(q) for q in t.escena.paginas[0].renglones[0].palabras] == antes


def test_guardado_rapido_y_recuperacion():
    """Lo que se guarda mientras se escribe no espera a pintar; si la app se cierra, la imagen se pone al día al volver."""
    c = Path(tempfile.mkdtemp())
    r = json.loads(A.documento_nuevo(json.dumps({"tipografia": JORGE, "fondo": "rayas", "tinta": "tinta:negro"}), str(c)))
    hacer = lambda *o: json.loads(A.teclado_hacer(json.dumps(o)))
    json.loads(A.editor_abrir(r["escena"]))
    A.teclado_abrir()
    hacer(["escribir", "Hola mundo. "], ["escribir", "Ayer llovió mucho."])
    assert "Ayer llovió mucho." in A.editor_guardar_rapido() and (c / "pendiente").is_file()
    A.editor_cerrar()                                        # aquí se cierra la app
    q = json.loads(A.repintar(r["escena"]))
    assert not (c / "pendiente").exists() and len(q["paginas"]) == 1 and Path(q["paginas"][0]).is_file()
    json.loads(A.editor_abrir(r["escena"]))
    A.teclado_abrir()
    hacer(["elegir", "todo"])
    assert A.teclado_copiar().strip() == "Hola mundo. Ayer llovió mucho."
    A.editor_cerrar()
    shutil.rmtree(c)


def test_guardar_solo_lo_que_cambio():
    """Al guardar mientras se escribe solo se prepara la página que cambió: lo que queda en el archivo es siempre lo que hay en la hoja."""
    c = Path(tempfile.mkdtemp())
    for sem in range(6 if LARGO else 2):
        a = random.Random(300 + sem)
        t = nuevo(("Un párrafo que ocupa varios renglones para que el documento tenga más de una hoja y se pueda ver qué pasa. " * 7 + "\n") * 5, [JORGE, IAN][sem % 2])
        t.al_final()
        preparadas = []
        for n in range(220 if LARGO else 120):
            op, L = a.random(), len(t.texto())
            if op < 0.5:
                t.escribir(a.choice(LETRAS))
            elif op < 0.6:
                t.escribir(a.choice(PEGADOS))
            elif op < 0.7:
                t.borrar()
            elif op < 0.8:
                t.poner(t._de_lugar(a.randrange(L + 1)), a.random() < 0.5)
                t.ancla = None if t.ancla == t.cursor else t.ancla
            elif op < 0.86:
                t.aplicar(todo=a.random() < 0.2, tinta=a.choice(["tinta:rojo", None]))
            elif op < 0.9:
                t.saltar(True)
            elif op < 0.93:
                t.saltar(False)
            elif op < 0.95 and L:
                t.elegir("pagina")
                t.borrar()
            else:
                m, ruta = t.m, c / "x.npz"
                listas = m.paginas_listas()
                preparadas.append(m.n_paginas - len(listas))
                m.listas = E.guardar_escena(t.escena, ruta, listas)
                m.tocadas.por_escribir.clear()
                otra = E.cargar_escena(ruta)
                assert len(otra.paginas) == len(t.escena.paginas)
                for x, y in zip(otra.paginas, t.escena.paginas):
                    assert E.hoja_a_bytes(x) == E.hoja_a_bytes(y), (sem, n, "el archivo no dice lo mismo que la hoja")
        assert min(preparadas[1:], default=0) <= 1
    shutil.rmtree(c)


def test_abre_lo_que_guardaron_las_versiones_anteriores():
    c = Path(tempfile.mkdtemp())
    e, _ = W.generar("Un documento de antes\ncon dos renglones", {"tipografia": IAN, "fondo": "cuadros", "tinta": "grafito:2B", "semilla": 3})
    # todas las páginas juntas en un .npz, como se hacía
    pts, cuentas, paginas = [], [], []
    for pag in e.paginas:
        rr = []
        for r in pag.renglones:
            pp = []
            for p in r.palabras:
                ll = []
                for x in p.letras:
                    ts = [q for q in x.trazos if len(q)]
                    pts += ts
                    cuentas += [len(q) for q in ts]
                    ll.append({"c": x.ch, "n": len(ts), "s": int(x.sem), **({"t": x.tinta} if x.tinta else {}), **({"k": x.clase} if x.clase != "letra" else {}), **({"e": round(x.esc, 4)} if x.esc != 1.0 else {})})
                pp.append({"t": p.texto, "l": ll, "s": int(p.sem)})
            rr.append({"t": r.texto, "b": round(r.base, 2), "x": round(r.x, 2), "z": round(r.cuerpo, 4), "k": r.clase, "dx": 0, "dy": 0, "p": pp})
        paginas.append({"semilla": int(pag.semilla), "renglones": rr})
    meta = {"version": E.VERSION, "ancho": e.ancho, "alto": e.alto, "fondo": e.fondo, "tinta": e.tinta, "semilla": int(e.semilla), "modo": e.modo, "config": e.config, "paginas": paginas}
    xy, pg = E.T.empacar(np.concatenate(pts))
    np.savez_compressed(c / "escena.npz", meta=np.frombuffer(json.dumps(meta).encode(), np.uint8), xy=xy, pg=pg, n=np.asarray(cuentas, np.int32))
    v = E.cargar_escena(c / "escena.npz")
    E.guardar_escena(v, c / "nueva.npz")
    w = E.cargar_escena(c / "nueva.npz")
    for a, b in zip(v.paginas, w.paginas):
        assert E.hoja_a_bytes(a) == E.hoja_a_bytes(b)
        for x, y in zip(a.renglones[0].letras(), b.renglones[0].letras()):
            assert all(np.array_equal(p, q) for p, q in zip(x.trazos, y.trazos))
    assert K.Teclado(Ed.ModeloEdicion(v)).texto().startswith("Un documento de antes")
    shutil.rmtree(c)


def test_regenerar_desde_el_editor():
    c = Path(tempfile.mkdtemp())
    r = json.loads(A.generar("texto", "Hola mundo de prueba\nsegundo renglón", json.dumps({"tipografia": JORGE, "fondo": "rayas", "tinta": "tinta:negro"}), str(c)))
    json.loads(A.editor_abrir(r["escena"]))
    for nivel in ("renglon", "palabra", "letra"):
        q = json.loads(A.editor_regenerar(0, nivel, 0, 1, 2))
        assert q["estado"]["renglones"][0]["t"] == "Hola mundo de prueba" and q["estado"]["deshacer"], nivel
    assert json.loads(A.editor_deshacer(0))["estado"]["rehacer"]
    A.editor_cerrar()
    shutil.rmtree(c)


def test_rapidez():
    """Con varias hojas escritas, una tecla no debe tardar más de lo que se nota."""
    txt = "Hoy fuimos al mercado con mi abuela y compramos fruta para toda la semana. ¿Quién dijo que las mandarinas no se pelan solas? "
    for tip in (JORGE, CURSIVA):
        t = nuevo((txt * 3 + "\n") * 5, tip)
        for lugar in (None, 200):
            t.al_final() if lugar is None else t.poner(t._de_lugar(lugar))
            for c in "calienta ":
                t.escribir(c)
                t.estado()
            tt = []
            for c in txt[:90]:
                a = time.perf_counter()
                t.escribir(c)
                t.estado()
                tt.append(time.perf_counter() - a)
            media = 1000 * float(np.mean(tt))
            print(f"      {tip['nombre']:8s} {'al final' if lugar is None else 'en medio'}: {media:.1f} ms por tecla")
            assert media < 25, (tip, lugar, media)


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
