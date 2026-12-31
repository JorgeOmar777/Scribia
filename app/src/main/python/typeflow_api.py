"""Puente entre la app (Kotlin, vía Chaquopy) y el motor. Todo entra y sale como JSON, bytes o rutas.

Aquí no hay lógica de escritura: solo se traducen peticiones, se guardan archivos y se mantiene abierta
una sesión de edición a la vez. Nada de lo que hay en este módulo usa internet.
"""
from __future__ import annotations

import io
import json
import shutil
import threading
import time
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

import calculadora as Calc
import cursiva as C
import edicion as Ed
import escena as E
import escribir as W
import fondos as F
import guias as G
import layout as L
import matematicas as M
import perfiles as P
import pintor
import tinta as I
import trazos as T

VERSION_MOTOR = "2.0"
CALIDAD = 95                 # JPEG de las páginas guardadas; los PNG se pintan de nuevo desde la escena
_CANDADO = threading.RLock()


def _js(o) -> str:
    return json.dumps(o, ensure_ascii=False, separators=(",", ":"))


# ------------------------------------------------------------------ catálogos
def catalogos_json() -> str:
    """Tipografías incluidas, lápices, tintas y diseños de hoja."""
    return _js({
        "motor": VERSION_MOTOR,
        "tipografias": P.listar_incluidas(),
        "grafitos": [{"id": "grafito:" + k, "nombre": v["nombre"], "tono": list(v["tono"]), "ancho": v["ancho"]} for k, v in I.GRAFITOS.items()],
        "tintas": [{"id": "tinta:" + k, "nombre": v["nombre"], "color": list(v["color"])} for k, v in I.TINTAS.items()],
        "fondos": F.catalogo(),
    })


def diagnostico_json() -> str:
    import PIL
    return _js({"motor": VERSION_MOTOR, "numpy": np.__version__, "pillow": PIL.__version__, "tipografias": P.listar_incluidas()})


def calentar() -> str:
    """Prepara lo que se usa siempre (papel, tipografía inicial) para que la primera hoja no tarde."""
    t = time.monotonic()
    I._papel()
    T._vetas()
    return _js({"ms": int((time.monotonic() - t) * 1000)})


# ------------------------------------------------------------------ guías de práctica
def guias_json(estilo: str) -> str:
    """Todos los modelos de un estilo: {"a": [[x, y, x, y, ...], ...]} en unidades de guía."""
    tabla = {"molde": G.MOLDE, "cursiva": G.CURSIVA, "mate": list(G.MATE) + list(G.COLOCADOS) + list(G.PALABRAS)}[estilo]
    plano = lambda ts: [[round(float(v), 3) for v in q.ravel()] for q in ts]
    d = {ch: plano(G.modelo(estilo, ch, 0.05)) for ch in tabla}
    if estilo == "mate":                 # la letra junto a la que se escribe el exponente o el subíndice
        d.update({"ref:" + k: plano(G.modelo("molde", v[0], 0.05)) for k, v in G.COLOCADOS.items()})
    return _js(d)


def claves_json() -> str:
    """Nombre de archivo de cada signo practicable."""
    signos = set(G.MOLDE) | set(G.CURSIVA) | set(G.MATE)
    return _js({ch: "rule" if ch == "raya" else L.slug("-" if ch == "−" else ch) for ch in sorted(signos)})


def guia_texto_json(texto: str) -> str:
    """Palabra o frase en cursiva modelo, para verla detrás del lienzo."""
    ts, ancho = C.recorrido_modelo(texto)
    return _js({"ancho": round(float(ancho), 3), "trazos": [[round(float(v), 3) for v in q.ravel()] for q in ts]})


def analizar_cursiva_json(ruta: str) -> str:
    """Qué aprendió el motor de las uniones, palabras y frases de un perfil."""
    with _CANDADO:
        g = P.abrir({"tipo": "propia", "ruta": ruta})
        c = W._cursiva_de(g)
        d = dict(c.informe, inclinacion=round(c.inclinacion, 1), espacio=round(c.espacio / C.XH, 2) if c.espacio else None)
        d["pares"] = sorted({a + b for a, b in c.uniones})
        return _js(d)


# ------------------------------------------------------------------ documentos que se pueden mover de lugar
def _rutas(o, de: str, a: str):
    """Copia de una configuración cambiando el comienzo de las rutas que apuntan dentro del documento."""
    if isinstance(o, dict):
        return {k: _rutas(v, de, a) for k, v in o.items()}
    if isinstance(o, list):
        return [_rutas(v, de, a) for v in o]
    return a + o[len(de):] if isinstance(o, str) and o.startswith(de) else o


def _guardar_escena(esc, ruta: Path):
    """Guarda la escena con sus rutas internas como «@/...»: la carpeta puede copiarse o cambiar de sitio."""
    fondo, conf, aqui = esc.fondo, esc.config, str(ruta.parent) + "/"
    esc.fondo, esc.config = _rutas(fondo, aqui, "@/"), _rutas(conf, aqui, "@/")
    try:
        E.guardar_escena(esc, ruta)
    finally:
        esc.fondo, esc.config = fondo, conf


def _cargar_escena(ruta):
    esc, aqui = E.cargar_escena(ruta), str(Path(ruta).parent) + "/"
    esc.fondo, esc.config = _rutas(esc.fondo, "@/", aqui), _rutas(esc.config, "@/", aqui)
    return esc


# ------------------------------------------------------------------ generar documentos
def _limpiar(carpeta: Path):
    carpeta.mkdir(parents=True, exist_ok=True)
    for p in list(carpeta.glob("pagina_*.jpg")) + list(carpeta.glob("miniatura.jpg")):
        p.unlink(missing_ok=True)


def _guardar_pagina(esc, p, carpeta: Path) -> str:
    im = pintor.imagen(esc, p)
    ruta = carpeta / f"pagina_{p + 1}.jpg"
    tmp = carpeta / f"_pagina_{p + 1}.tmp"
    im.save(tmp, "JPEG", quality=CALIDAD, subsampling=0, dpi=(200, 200))
    tmp.replace(ruta)
    if p == 0:
        mini = im.resize((420, max(1, round(420 * im.height / im.width))), Image.Resampling.LANCZOS)
        mini.save(carpeta / "miniatura.jpg", "JPEG", quality=88)
    return str(ruta)


def _resultado(esc, carpeta: Path, paginas, avisos=None) -> str:
    return _js({"paginas": paginas, "escena": str(carpeta / "escena.npz"), "miniatura": str(carpeta / "miniatura.jpg"),
                "avisos": avisos or {}, "config": esc.config, "modo": esc.modo, "tinta": esc.tinta})


def generar(modo: str, texto: str, config_json: str, carpeta: str, avance=None) -> str:
    """Genera un documento completo en `carpeta`: escena editable, páginas y miniatura.

    avance: objeto con alAvanzar(página, total); la app lo usa para mostrar el progreso.
    """
    texto = (texto or "").replace("\r", "")
    if not texto.strip():
        raise ValueError("Escribe algo antes de generar.")
    with _CANDADO:
        conf = json.loads(config_json or "{}")
        esc, avisos = (M.generar if modo == "calculo" else W.generar)(texto, conf)
        destino = Path(carpeta)
        _limpiar(destino)
        _guardar_escena(esc, destino / "escena.npz")
        rutas = []
        for i in range(len(esc.paginas)):
            rutas.append(_guardar_pagina(esc, i, destino))
            if avance is not None:
                avance.alAvanzar(i + 1, len(esc.paginas))
        return _resultado(esc, destino, rutas, avisos)


def exportar_png(escena: str, pagina: int, destino: str, escala: float = 1.0) -> str:
    """Pinta una página sin pérdida; escala 1.5 equivale a 300 puntos por pulgada."""
    with _CANDADO:
        esc = _cargar_escena(escena)
        ppp = int(round(200 * float(escala)))
        pintor.imagen(esc, int(pagina), float(escala)).save(destino, "PNG", dpi=(ppp, ppp), compress_level=3)
        return destino


def resumen_escena_json(escena: str) -> str:
    """Datos con los que se hizo un documento guardado."""
    esc = _cargar_escena(escena)
    return _js({"modo": esc.modo, "tinta": esc.tinta, "fondo": esc.fondo, "config": esc.config, "paginas": len(esc.paginas),
                "texto": "\n".join(r.texto for p in esc.paginas for r in p.renglones)})


# ------------------------------------------------------------------ vistas previas (sin papel)
def _png_transparente(trs, sems, lados, ident, forma, origen=(0, 0)) -> bytes:
    """Escritura suelta sobre transparente, para tarjetas y vistas en vivo."""
    perfil = I.datos(ident)
    graf = ident.startswith("grafito:")
    P_ = T.rasterizar(trs, forma, origen, I.radio_px(ident), borde=perfil["borde"], veta=perfil.get("veta", 0), bisel=perfil.get("bisel", 0),
                      semillas=sems, lados=lados)
    cob, color = (I.deposito_grafito if graf else I.deposito_tinta)(P_, perfil, origen, 5)
    out = np.empty(forma + (4,), np.uint8)
    out[..., :3] = np.clip(color, 0, 255)
    out[..., 3] = np.clip(cob * 255, 0, 255)
    b = io.BytesIO()
    Image.fromarray(out).save(b, "PNG", compress_level=1)
    return b.getvalue()


def _trazos_de(renglones):
    trs, sems, lados = [], [], []
    for r in renglones:
        for x in r.letras():
            for k, t in enumerate(x.trazos):
                trs.append(t); sems.append(x.sem + 101 * k); lados.append(k % 2)
    return trs, sems, lados


def muestra_tipografia(tipografia_json: str, texto: str, tinta: str = "tinta:negro", ancho: int = 900) -> bytes:
    """PNG transparente con una frase escrita con esa tipografía (b"" si todavía no tiene letras)."""
    with _CANDADO:
        tip = json.loads(tipografia_json)
        conf = W.preparar({"tipografia": tip, "tinta": tinta, "fondo": "blanca", "semilla": 9})
        conf["geometria"].update(izq=6, der=6, ancho=int(ancho), alto=4000, primera=60)
        e = W.escritor_de(conf)
        if e.g.propia and not any(k.startswith(("lower_", "upper_")) for k in e.g.m):
            return b""
        pags = e.renderizar(texto)
        trs, sems, lados = _trazos_de(pags[0])
        c = T.caja(trs, 4)
        if c is None:
            return b""
        o = (int(c[0]) - 4, int(c[1]) - 4)
        return _png_transparente(trs, sems, lados, conf["tinta"], (int(c[3]) - o[1] + 8, int(c[2]) - o[0] + 8), o)


def tira_escrita(tipografia_json: str, texto: str, tinta: str, ancho: int, renglones: int = 1) -> bytes:
    """PNG transparente para poner sobre papel rayado: cada renglón mide 62 px y la letra se apoya en la raya.

    b"" si la tipografía todavía no tiene letras. Lo que no cabe en `renglones` no se dibuja.
    """
    with _CANDADO:
        conf = W.preparar({"tipografia": json.loads(tipografia_json), "tinta": tinta, "fondo": "blanca", "semilla": 12})
        conf["geometria"].update(izq=4, der=4, ancho=int(ancho), alto=4000, primera=58, interlineado=62)
        e = W.escritor_de(conf)
        if e.g.propia and not any(k.startswith(("lower_", "upper_")) for k in e.g.m):
            return b""
        r = e.renderizar(texto)[0][:int(renglones)]
        return _png_transparente(*_trazos_de(r), conf["tinta"], (62 * int(renglones) + 22, int(ancho)))


def vista_estilo(modo: str, texto: str, config_json: str, ancho: int = 900, alto: int = 420) -> bytes:
    """JPEG de la parte de arriba de una hoja escrita con esa configuración: hoja, márgenes, letra y tinta reales."""
    with _CANDADO:
        esc, _ = (M.generar if modo == "calculo" else W.generar)(texto, json.loads(config_json or "{}"))
        W0, H0 = F.proyeccion(esc.fondo).tamano
        k = float(ancho) / W0
        return _jpeg(Image.fromarray(pintor.pintar(esc, 0, k, (0, 0, int(ancho), int(min(alto, H0 * k))))), 90)


def vista_calculo(texto: str, config_json: str) -> bytes:
    """PNG transparente del cálculo tal como se escribirá; se usa mientras la persona teclea."""
    if not (texto or "").strip():
        return b""
    with _CANDADO:
        conf = json.loads(config_json or "{}")
        conf["fondo"] = "blanca"
        conf.setdefault("semilla", 5)
        c = W.preparar(conf)
        r = M.MathRenderer(c)
        pags = r.render_page(texto.replace("\r", ""))
        trs, sems, lados = _trazos_de(pags[0])
        q = T.caja(trs, 4)
        if q is None:
            return b""
        o = (int(q[0]) - 6, int(q[1]) - 6)
        return _png_transparente(trs, sems, lados, c["tinta"], (int(q[3]) - o[1] + 12, int(q[2]) - o[0] + 12), o)


def _ejemplo(texto, config_json):
    conf = json.loads(config_json or "{}")
    conf["fondo"] = "blanca"
    conf.setdefault("semilla", 5)
    r = M.MathRenderer(W.preparar(conf))
    return r, r.render_line(texto)


def ejemplo_respuesta_json(texto: str, config_json: str) -> str:
    """Medidas (px) del ejemplo alrededor del que se dibuja el subrayado o el recuadro."""
    with _CANDADO:
        r, c = _ejemplo(texto, config_json)
        return _js({"ancho": round(c.w, 1), "alto": round(c.h, 1), "xh": round(r.xh, 2), "margen": 14})


def ejemplo_respuesta(texto: str, config_json: str) -> bytes:
    """PNG transparente del ejemplo con 14 px libres por lado: su caja coincide con la que usa el motor."""
    with _CANDADO:
        r, c = _ejemplo(texto, config_json)
        return _png_transparente(*_trazos_de([r.a_renglon(c, 0, c.base)]), r.config["tinta"], (int(c.h) + 28, int(c.w) + 28), (-14, -14))


def muestra_tinta(ident: str, ancho: int = 300, alto: int = 130) -> bytes:
    """PNG transparente de un garabato que va de apoyar poco a apoyar mucho: así se distingue un lápiz de otro."""
    ident = I.normalizar_id(ident)
    w, h = int(ancho), int(alto)
    n, vueltas = 520, 11
    u = np.linspace(0, 1, n)
    # zigzag inclinado, como cuando se prueba una punta en la orilla del cuaderno
    fase = u * vueltas * 2
    sierra = 2 * np.abs(fase % 2 - 1) - 1
    x = w * (0.09 + 0.80 * u) - sierra * w * 0.045 + 1.6 * np.sin(u * 31)
    y = h * (0.50 + 0.33 * sierra * (1 + 0.10 * np.sin(u * 23))) + 1.2 * np.sin(u * 17)
    presion = np.clip(0.30 + 0.62 * u + 0.05 * np.sin(fase * np.pi), 0.1, 1.0)
    t = np.column_stack([x, y, presion, np.full(n, 1.25)]).astype(np.float32)
    return _png_transparente([T.suavizar(T.remuestrear(t, 2.0), 2.0)], [77], [0], ident, (h, w))


# ------------------------------------------------------------------ fondos
def _jpeg(im: Image.Image, calidad=88) -> bytes:
    b = io.BytesIO()
    im.convert("RGB").save(b, "JPEG", quality=calidad)
    return b.getvalue()


def miniatura_fondo(fondo_json: str, ancho: int = 360) -> bytes:
    with _CANDADO:
        return _jpeg(F.miniatura(fondo_json, int(ancho)))


def detectar_renglones_json(fondo_json: str) -> str:
    with _CANDADO:
        return _js(F.detectar_renglones(json.loads(fondo_json)))


def muestra_fondo(fondo_json: str, texto: str, ancho: int = 720) -> bytes:
    """El fondo con unas líneas escritas: enseña cómo cae la letra en el área elegida."""
    with _CANDADO:
        esc, _ = W.generar(texto, {"tipografia": {"tipo": "incluida", "nombre": P.PREDETERMINADA}, "fondo": json.loads(fondo_json),
                                   "tinta": "grafito:2B", "semilla": 8})
        im = pintor.imagen(esc, 0)
        return _jpeg(im.resize((int(ancho), max(1, round(ancho * im.height / im.width))), Image.Resampling.LANCZOS))


def geometria_json(fondo_json: str) -> str:
    return _js(F.geometria(json.loads(fondo_json)))


# ------------------------------------------------------------------ sesión de edición (documentos y notas)
PENDIENTE = "pendiente"          # marca de que las imágenes de las páginas están atrasadas respecto a la escena


class _Sesion:
    modelo: Ed.ModeloEdicion | None = None
    ruta: Path | None = None
    numero = 0


def _m() -> Ed.ModeloEdicion:
    if _Sesion.modelo is None:
        raise RuntimeError("No hay ninguna hoja abierta en el editor.")
    return _Sesion.modelo


def _sel(nivel, r, w, l):
    return (str(nivel), int(r), int(w), int(l))


def _cambio(p, zona, **extra) -> str:
    return _js(dict(extra, zona=zona, estado=_m().estado(int(p))))


def editor_abrir(escena: str) -> str:
    with _CANDADO:
        ruta = Path(escena)
        if not ruta.is_file():
            raise FileNotFoundError("No se encontró el documento editable de esta hoja.")
        _Sesion.modelo, _Sesion.ruta = Ed.ModeloEdicion(_cargar_escena(ruta)), ruta
        _Sesion.numero += 1
        # la última vez se guardó lo escrito, pero la app se cerró antes de volver a pintar las páginas
        atrasada = (ruta.parent / PENDIENTE).exists()
        if atrasada:
            _m().tocadas, _m().guardada = set(range(_m().n_paginas)), True
        return _js(dict(_m().estado(0), sesion=_Sesion.numero, atrasada=atrasada))


def editor_estado(p: int) -> str:
    with _CANDADO:
        return _js(_m().estado(int(p)))


def editor_pixeles(p: int, x0: int, y0: int, x1: int, y1: int) -> bytes:
    """RGBA de una zona de la página, tal como quedará al guardar."""
    with _CANDADO:
        return pintor.rgba(pintor.pintar(_m().escena, int(p), 1.0, (int(x0), int(y0), int(x1), int(y1))))


def editor_silueta(p: int, nivel: str, r: int, w: int, l: int) -> bytes:
    """PNG transparente de la selección, para verla moverse bajo el dedo."""
    with _CANDADO:
        m = _m()
        sel = _sel(nivel, r, w, l)
        z = m.zona(m.caja(int(p), sel))
        base = pintor.grupos(m.escena.paginas[int(p)], m.escena.tinta, m.proy, (0, 0, 1, 1))[1]
        out = np.zeros((z[3] - z[1], z[2] - z[0], 4), np.float32)
        por: dict = {}
        for _, x in m.letras_de(int(p), sel):
            g = por.setdefault(I.normalizar_id(x.tinta or m.escena.tinta), ([], [], []))
            for k, t in enumerate(x.trazos):
                g[0].append(m.proy.trazo(t, base)); g[1].append(x.sem + 101 * k); g[2].append(k % 2)
        for ident, (trs, sems, lados) in por.items():
            perfil = I.datos(ident)
            P_ = T.rasterizar(trs, out.shape[:2], (z[0], z[1]), I.radio_px(ident, base), borde=perfil["borde"], semillas=sems, lados=lados)
            f = I.deposito_grafito if ident.startswith("grafito:") else I.deposito_tinta
            cob, color = f(P_, perfil, (z[0], z[1]), m.escena.paginas[int(p)].semilla, base)
            out[..., :3] = out[..., :3] * (1 - cob[..., None]) + color * cob[..., None]
            out[..., 3] = np.maximum(out[..., 3], cob * 255)
        a = np.maximum(out[..., 3:4] / 255.0, 1e-3)
        out[..., :3] = np.clip(out[..., :3] / a, 0, 255)
        b = io.BytesIO()
        Image.fromarray(np.clip(out, 0, 255).astype(np.uint8)).save(b, "PNG", compress_level=1)
        return b.getvalue()


def editor_zona_json(p: int, nivel: str, r: int, w: int, l: int) -> str:
    """Rectángulo de la imagen que ocupa la selección: el mismo de editor_silueta y editor_hueco."""
    with _CANDADO:
        m = _m()
        return _js({"zona": m.zona(m.caja(int(p), _sel(nivel, r, w, l)))})


def editor_hueco(p: int, nivel: str, r: int, w: int, l: int) -> bytes:
    """RGBA de esa zona sin lo seleccionado: la hoja que queda debajo mientras se arrastra."""
    with _CANDADO:
        m = _m()
        sel = _sel(nivel, r, w, l)
        fuera = {id(x) for _, x in m.letras_de(int(p), sel)}
        return pintor.rgba(pintor.pintar(m.escena, int(p), 1.0, m.zona(m.caja(int(p), sel)), fuera))


def editor_mover(p, nivel, r, w, l, dx, dy, siguientes=False, empujon=False) -> str:
    with _CANDADO:
        z = _m().mover(int(p), _sel(nivel, r, w, l), float(dx), float(dy), bool(siguientes), "empujar" if empujon else "mover")
        return _cambio(p, z)


def editor_reemplazar(p, nivel, r, w, l, texto: str) -> str:
    with _CANDADO:
        z = _m().reemplazar(int(p), _sel(nivel, r, w, l), texto)
        return _cambio(p, z, desborda=_m().desborda(int(p), int(r)), faltan=_faltan())


def _faltan():
    m = _m()
    e = m._escritor
    f = set(e.faltan) if e else set()
    if m._mate:
        f |= m._mate.missing
        m._mate.missing = set()
    if e:
        e.faltan = set()
    return sorted(f)


def editor_eliminar(p, nivel, r, w, l) -> str:
    with _CANDADO:
        return _cambio(p, _m().eliminar(int(p), _sel(nivel, r, w, l)))


def editor_color(p, nivel, r, w, l, tinta: str) -> str:
    with _CANDADO:
        return _cambio(p, _m().colorear(int(p), _sel(nivel, r, w, l), tinta))


def editor_escalar(p, nivel, r, w, l, k) -> str:
    with _CANDADO:
        return _cambio(p, _m().escalar(int(p), _sel(nivel, r, w, l), float(k)))


def editor_insertar(p, x, y, texto: str, calculo=False, tinta="") -> str:
    with _CANDADO:
        z, i = _m().insertar_libre(int(p), float(x), float(y), texto, bool(calculo), tinta or None)
        return _cambio(p, z, nuevo=i, faltan=_faltan())


def editor_insertar_en(p, r, pos, texto: str) -> str:
    with _CANDADO:
        z = _m().insertar_en_renglon(int(p), int(r), int(pos), texto)
        return _cambio(p, z, desborda=_m().desborda(int(p), int(r)), faltan=_faltan())


def _historial(p, res) -> str:
    q, z = res if res else (int(p), None)
    return _js({"zona": z, "pagina": q, "estado": _m().estado(q)})


def editor_deshacer(p) -> str:
    with _CANDADO:
        return _historial(p, _m().deshacer())


def editor_rehacer(p) -> str:
    with _CANDADO:
        return _historial(p, _m().rehacer())


def editor_restablecer(p) -> str:
    with _CANDADO:
        return _cambio(p, _m().restablecer(int(p)))


def editor_guardar() -> str:
    """Guarda la escena y vuelve a pintar solo las páginas que cambiaron. La sesión sigue abierta."""
    with _CANDADO:
        m, ruta = _m(), _Sesion.ruta
        _guardar_escena(m.escena, ruta)
        carpeta = ruta.parent
        for q in sorted(m.tocadas):
            if q < len(m.escena.paginas):
                _guardar_pagina(m.escena, q, carpeta)
        rutas = []
        for i in range(len(m.escena.paginas)):
            r = carpeta / f"pagina_{i + 1}.jpg"
            rutas.append(str(r) if r.is_file() else _guardar_pagina(m.escena, i, carpeta))
        m.tocadas.clear()
        m.guardada = True
        (carpeta / PENDIENTE).unlink(missing_ok=True)
        (carpeta / "escena.autosave-base.npz").unlink(missing_ok=True)
        texto = "\n".join(r.texto for q in m.escena.paginas for r in q.renglones)
        d = json.loads(_resultado(m.escena, carpeta, rutas))
        return _js(dict(d, texto=texto))


def editor_guardar_rapido() -> None:
    """Guarda lo escrito sin volver a pintar las páginas: tarda milisegundos y puede hacerse a cada pausa."""
    with _CANDADO:
        m, ruta = _m(), _Sesion.ruta
        if m.tocadas:
            respaldo = ruta.parent / "escena.autosave-base.npz"
            if not respaldo.exists() and ruta.is_file():
                shutil.copy2(ruta, respaldo)
            (ruta.parent / PENDIENTE).touch()
            _guardar_escena(m.escena, ruta)


def editor_descartar() -> str:
    """Revierte cambios y, si existió autoguardado, recupera la escena anterior al primer punto de recuperación."""
    with _CANDADO:
        m, ruta = _m(), _Sesion.ruta
        respaldo = ruta.parent / "escena.autosave-base.npz"
        if respaldo.is_file():
            _Sesion.modelo = Ed.ModeloEdicion(_cargar_escena(respaldo))
        else:
            m.descartar()
        return editor_guardar()


def editor_cerrar(sesion: int = 0) -> None:
    """Suelta la hoja abierta. Con número de sesión, no cierra una que se abrió después."""
    with _CANDADO:
        if not sesion or int(sesion) == _Sesion.numero:
            _Sesion.modelo = _Sesion.ruta = None


# ------------------------------------------------------------------ Free Notes
def nota_crear(carpeta: str, config_json: str) -> str:
    """Cuaderno nuevo: una hoja vacía con el fondo elegido, en el mismo formato que los documentos."""
    with _CANDADO:
        c = W.preparar(json.loads(config_json or "{}"))
        geo = c["geometria"]
        esc = E.Escena(int(geo["ancho"]), int(geo["alto"]), c["fondo"], c["tinta"], c["semilla"], "nota", c,
                       [E.Pagina([], W.semilla_de_pagina(c["semilla"], 1))])
        destino = Path(carpeta)
        destino.mkdir(parents=True, exist_ok=True)
        _guardar_escena(esc, destino / "escena.npz")
        return _resultado(esc, destino, [_guardar_pagina(esc, 0, destino)])


def nota_pagina_nueva() -> str:
    """Agrega una hoja al final del cuaderno abierto y pasa a ella."""
    with _CANDADO:
        m = _m()
        n = len(m.escena.paginas) + 1
        m.escena.paginas.append(E.Pagina([], W.semilla_de_pagina(m.escena.semilla, n)))
        m.inicial.append(E.Pagina())
        m.tocadas.add(n - 1)
        m.guardada = True                # una hoja nueva es un cambio aunque todavía esté vacía
        return _js(m.estado(n - 1))


def nota_borrar_pagina(p) -> str:
    with _CANDADO:
        m, p = _m(), int(p)
        if len(m.escena.paginas) <= 1:
            m._registrar(0)
            m.escena.paginas[0].renglones.clear()
            return _js(m.estado(0))
        del m.escena.paginas[p]
        del m.inicial[p]
        # el historial de otras páginas ya no apunta a la hoja correcta
        m._deshacer.clear()
        m._rehacer.clear()
        for f in _Sesion.ruta.parent.glob("pagina_*.jpg"):
            f.unlink(missing_ok=True)
        m.tocadas = set(range(len(m.escena.paginas)))
        return _js(m.estado(min(p, len(m.escena.paginas) - 1)))


def nota_trazo(p, puntos_json: str, tinta: str, grosor: float = 1.0) -> str:
    """Agrega un trazo hecho a mano. puntos: [x, y, presión, ms, ...] en píxeles de la imagen."""
    with _CANDADO:
        m, p = _m(), int(p)
        a = np.asarray(json.loads(puntos_json), np.float32).reshape(-1, 4)
        if len(a) == 0:
            return _cambio(p, None)
        ident = I.normalizar_id(tinta)
        t = np.empty((len(a), 4), np.float32)
        t[:, :2] = m.proy.a_hoja(a[:, :2]) if not m.proy.identidad else a[:, :2] / m.proy.escala
        medida = np.all(a[:, 2] >= 0) and float(a[:, 2].std()) > 0.01
        t[:, 2] = np.clip(a[:, 2], 0.02, 1.0) if medida else np.nan
        t[:, 3] = float(np.clip(grosor, 0.4, 6.0))
        if T.largo(t) < 1.5:
            c = t[:, :2].mean(axis=0)
            t = T.trazo([[c[0] - 0.8, c[1] - 0.5], [c[0] + 0.8, c[1] + 0.5]], grosor=1.4 * float(grosor))
        t = T.suavizar(T.remuestrear(t, W.PASO), 1.6)
        rng = np.random.default_rng([m.escena.semilla, len(m.renglones(p)), len(a)])
        t = T.fijar(T.presion_natural(t, rng, W.PASO, I.presion_base(ident)))
        m._registrar(p)
        letra = E.Letra("", [t], int(rng.integers(1, W.SEMILLA_MAX)), None if ident == m.escena.tinta else ident, "libre")
        r = E.Renglon("", [E.Palabra("", [letra])], base=float(t[:, 1].max()), x=float(t[:, 0].min()), clase="libre")
        m.escena.paginas[p].renglones.append(r)
        return _js({"zona": m.zona(E.caja_letra(letra, 3)), "deshacer": True, "rehacer": False})


def nota_borrador(p, puntos_json: str, radio: float) -> str:
    """Borra los trazos que toca el borrador. puntos: [x, y, ...] en píxeles de la imagen."""
    with _CANDADO:
        m, p = _m(), int(p)
        q = m.proy.a_hoja(np.asarray(json.loads(puntos_json), np.float64).reshape(-1, 2))
        r = float(radio) / max(float(np.median(m.proy.escala_en(q))), 1e-3)
        q = T.remuestrear(T.trazo(q), max(1.0, r / 2))[:, :2] if len(q) > 1 else q      # un gesto rápido no deja huecos
        pag = m.escena.paginas[p]
        fuera, cajas = [], []
        for i, ren in enumerate(pag.renglones):
            if ren.clase not in ("libre", "resultado"):
                continue
            c = E.caja_renglon(ren)
            if c is None or c[2] < q[:, 0].min() - r or c[0] > q[:, 0].max() + r or c[3] < q[:, 1].min() - r or c[1] > q[:, 1].max() + r:
                continue
            pts = np.concatenate([t[:, :2] for x in ren.letras() for t in x.trazos])
            d = np.hypot(pts[:, None, 0] - q[None, :, 0], pts[:, None, 1] - q[None, :, 1])
            if float(d.min()) < r:
                fuera.append(i)
                cajas.append(c)
        if not fuera:
            return _js({"zona": None, "deshacer": bool(m._deshacer), "rehacer": bool(m._rehacer)})
        m._registrar(p)
        for i in reversed(fuera):
            del pag.renglones[i]
        return _js({"zona": m.zona(*cajas), "deshacer": True, "rehacer": False})



def _nota_marco_seleccion(m, p, indices):
    cajas = [E.caja_renglon(m.renglones(p)[i]) for i in indices if 0 <= i < len(m.renglones(p))]
    c = E.unir_cajas(cajas)
    if c is None:
        return None
    q = m.proy.a_imagen([(c[0], c[1]), (c[2], c[3])])
    return [round(float(q[:, 0].min()), 1), round(float(q[:, 1].min()), 1),
            round(float(q[:, 0].max()), 1), round(float(q[:, 1].max()), 1)]


def nota_seleccionar(p, puntos_json: str) -> str:
    """Selecciona trazos y bloques de texto encerrados por un lazo; admite varios objetos."""
    with _CANDADO:
        m, p = _m(), int(p)
        puntos = np.asarray(json.loads(puntos_json or "[]"), np.float64).reshape(-1, 2)
        if len(puntos):
            puntos = m.proy.a_hoja(puntos)
        def dentro(x, y):
            if len(puntos) < 3:
                return False
            dentro_ = False
            j = len(puntos) - 1
            for i in range(len(puntos)):
                xi, yi = puntos[i]
                xj, yj = puntos[j]
                if ((yi > y) != (yj > y)) and x < (xj - xi) * (y - yi) / ((yj - yi) or 1e-9) + xi:
                    dentro_ = not dentro_
                j = i
            return dentro_
        indices, distancias = [], []
        for i, ren in enumerate(m.renglones(p)):
            ts = [t for letra in ren.letras() for t in letra.trazos if len(t)]
            if not ts:
                continue
            pts = np.concatenate([t[:, :2] for t in ts])
            caja = E.caja_renglon(ren)
            if len(puntos) >= 3:
                centro = ((caja[0] + caja[2]) / 2, (caja[1] + caja[3]) / 2)
                if dentro(*centro) or any(dentro(float(x), float(y)) for x, y in pts[::max(1, len(pts)//80)]):
                    indices.append(i)
            elif len(puntos):
                d = np.hypot(pts[:, 0] - puntos[0, 0], pts[:, 1] - puntos[0, 1])
                distancias.append((float(d.min()), i))
        if len(puntos) < 3 and distancias:
            cerca, indice = min(distancias)
            if cerca <= 34:
                indices = [indice]
        return _js({"seleccion": indices, "marco": _nota_marco_seleccion(m, p, indices)})


def nota_mover_seleccion(p, indices_json: str, dx: float, dy: float) -> str:
    """Mueve como un solo conjunto los objetos manuscritos o bloques de texto seleccionados."""
    with _CANDADO:
        m, p = _m(), int(p)
        indices = sorted({int(i) for i in json.loads(indices_json or "[]")
                          if 0 <= int(i) < len(m.renglones(int(p)))})
        if not indices:
            return _js({"zona": None, "marco": None})
        origen = [E.caja_renglon(m.renglones(p)[i]) for i in indices]
        a = m.proy.a_hoja([(0.0, 0.0), (float(dx), float(dy))])
        mx, my = float(a[1, 0] - a[0, 0]), float(a[1, 1] - a[0, 1])
        m._registrar(p, accion="mover_nota", sel=tuple(indices))
        for i in indices:
            ren = m.renglones(p)[i]
            for letra in ren.letras():
                E.mover_letra(letra, mx, my)
            ren.x += mx
            ren.base += my
        destino = [E.caja_renglon(m.renglones(p)[i]) for i in indices]
        return _js({"zona": m.zona(*(origen + destino)), "marco": _nota_marco_seleccion(m, p, indices),
                    "seleccion": indices, "deshacer": True, "rehacer": False})

def nota_insertar_normal(p, x, y, texto: str, tamano: float, tinta: str = "", fuente: str = "Roboto") -> str:
    """Inserta texto digital con una fuente Android normal, convertido a trazos editables."""
    with _CANDADO:
        m, p = _m(), int(p)
        geo = (m.escena.config or {}).get("geometria") or F.geometria(m.escena.fondo)
        sep, y0 = float(geo["interlineado"]), float(geo["primera"])
        x, y = (float(v) for v in m.proy.a_hoja([[float(x), float(y)]])[0])
        if m.escena.fondo.get("tipo") == "foto" or F._tiene_lineas(m.escena.fondo):
            y = y0 + round((y + 0.18 * sep - y0) / sep) * sep
        else:
            y += 0.3 * sep

        # Android incluye Roboto en /system/fonts. El tamaño doble conserva bordes más suaves
        # al convertir el contorno tipográfico en pequeñas pasadas editables.
        rutas = {
            "Roboto": "/system/fonts/Roboto-Regular.ttf",
            "Roboto Medium": "/system/fonts/Roboto-Medium.ttf",
        }
        ruta = rutas.get(fuente, rutas["Roboto"])
        escala = 2
        px = max(16, int(sep * max(0.2, min(1.4, float(tamano))) * escala))
        try:
            font = ImageFont.truetype(ruta, px)
        except OSError:
            font = ImageFont.load_default()
        pagina = m.escena.paginas[p]
        cursor, letras = x, []
        linea = str(texto).replace(chr(13), "").replace(chr(10), " ").strip()
        for ch in linea:
            if ch == " ":
                cursor += float(font.getlength(" ")) / escala
                continue
            izquierda, arriba, derecha, abajo = font.getbbox(ch)
            ancho, alto = max(1, derecha - izquierda), max(1, abajo - arriba)
            mascara = Image.new("L", (ancho, alto), 0)
            ImageDraw.Draw(mascara).text((-izquierda, -arriba), ch, font=font, fill=255)
            pix = np.asarray(mascara)
            trazos = []
            for fila in range(0, alto, 1):
                activos = np.flatnonzero(pix[fila] >= 96)
                if not len(activos):
                    continue
                cortes = np.where(np.diff(activos) > 1)[0] + 1
                for grupo in np.split(activos, cortes):
                    if len(grupo) < 1:
                        continue
                    yy = y + (arriba + fila) / escala
                    x0 = cursor + (izquierda + int(grupo[0])) / escala
                    x1 = cursor + (izquierda + int(grupo[-1]) + 1) / escala
                    trazos.append(np.array([[x0, yy, 0.72, 1.15], [x1, yy, 0.72, 1.15]], dtype=np.float64))
            if trazos:
                letra = E.Letra(ch, trazos, int(np.random.randint(1, 2**31 - 1)),
                                I.normalizar_id(tinta) if tinta else None, "letra")
                letras.append(letra)
            cursor += float(font.getlength(ch)) / escala
        if not letras:
            return _js({"zona": None, "pagina": p, "estado": m.estado(p)})
        m._registrar(p)
        palabras = [E.Palabra(linea, letras)]
        ren = E.Renglon(linea, palabras, base=y, x=x, cuerpo=1.0, clase="texto")
        indice = next((k for k, q in enumerate(pagina.renglones) if q.base > ren.base), len(pagina.renglones))
        pagina.renglones.insert(indice, ren)
        caja = E.caja_renglon(ren)
        return _cambio(p, m.zona(caja), nuevo=indice, faltan=[])


def nota_configurar_estilo(tipografia_json: str, tamano: float) -> str:
    """Configura la tipografía y el tamaño usados por el lápiz inteligente al insertar texto."""
    with _CANDADO:
        m = _m()
        tipografia = json.loads(tipografia_json or "{}")
        if tipografia.get("tipo") not in ("propia", "incluida"):
            raise ValueError("La tipografía seleccionada no es válida.")
        m.escena.config["tipografia"] = tipografia
        m.escena.config["tamano"] = max(0.2, min(2.0, float(tamano)))
        m._escritor = m._mate = None
        return _js({"ok": True})


def nota_fondo(fondo_json: str) -> str:
    """Cambia la hoja de todo el cuaderno sin tocar lo escrito."""
    with _CANDADO:
        m = _m()
        f = F.completar(json.loads(fondo_json))
        geo = F.geometria(f)
        m.escena.fondo = f
        m.escena.config["fondo"] = f
        m.escena.config["geometria"] = {k: round(float(v), 2) for k, v in geo.items()}
        m.escena.ancho, m.escena.alto = int(geo["ancho"]), int(geo["alto"])
        m.proy = F.proyeccion(f)
        m._escritor = m._mate = None
        m.tocadas = set(range(len(m.escena.paginas)))
        return _js(m.estado(0))


# ------------------------------------------------------------------ Free Notes: tamaño, giro y borrado de la selección
def _indices_validos(m, p, indices_json):
    return sorted({int(i) for i in json.loads(indices_json or "[]") if 0 <= int(i) < len(m.renglones(p))})


def _transformar_seleccion(p, indices_json, escala=1.0, angulo=0.0) -> str:
    with _CANDADO:
        m, p = _m(), int(p)
        indices = _indices_validos(m, p, indices_json)
        if not indices:
            return _js({"zona": None, "marco": None, "seleccion": []})
        antes = E.unir_cajas(E.caja_renglon(m.renglones(p)[i]) for i in indices)
        centro = ((antes[0] + antes[2]) / 2, (antes[1] + antes[3]) / 2)
        m._registrar(p)
        for i in indices:
            ren = m.renglones(p)[i]
            for letra in ren.letras():
                letra.trazos = [T.fijar(t) for t in T.transformar(letra.trazos, escala, angulo, centro=centro)]
                letra.esc *= escala
            caja = E.caja_renglon(ren)
            ren.x, ren.base, ren.cuerpo = float(caja[0]), float(caja[3]), ren.cuerpo * escala
        despues = E.unir_cajas(E.caja_renglon(m.renglones(p)[i]) for i in indices)
        return _js({"zona": m.zona(antes, despues), "marco": _nota_marco_seleccion(m, p, indices),
                    "seleccion": indices, "deshacer": True, "rehacer": False})


def nota_escalar_seleccion(p, indices_json: str, k: float) -> str:
    return _transformar_seleccion(p, indices_json, escala=float(np.clip(float(k), 0.5, 2.0)))


def nota_girar_seleccion(p, indices_json: str, grados: float) -> str:
    return _transformar_seleccion(p, indices_json, angulo=float(grados))


def nota_eliminar_seleccion(p, indices_json: str) -> str:
    with _CANDADO:
        m, p = _m(), int(p)
        indices = _indices_validos(m, p, indices_json)
        if not indices:
            return _js({"zona": None})
        cajas = [E.caja_renglon(m.renglones(p)[i]) for i in indices]
        m._registrar(p)
        for i in reversed(indices):
            del m.renglones(p)[i]
        return _js({"zona": m.zona(*cajas), "deshacer": True, "rehacer": False})


# ------------------------------------------------------------------ Free Notes: calculadora
def _tinta_de(ren):
    """Puntos de todos los trazos de un renglón, como una matriz por trazo."""
    return [t for letra in ren.letras() for t in letra.trazos if len(t)]


def _referencia(trazos) -> float:
    """Altura típica de las cifras de una operación."""
    cajas = [Calc._caja(t) for t in trazos]
    altos = [c[3] - c[1] for c in cajas if not Calc._plano(c)]
    if altos:
        return float(np.percentile(altos, 70))
    return max(24.0, max(c[2] - c[0] for c in cajas)) if cajas else 40.0


def _lectura(trazos, igual) -> dict:
    """Lo que la app necesita para reconocer una operación manuscrita."""
    est = Calc.estructura(trazos)
    hojas = []
    for ids in est["hojas"]:
        c = E.unir_cajas(Calc._caja(trazos[i]) for i in ids)
        hojas.append({"ancho": round(float(c[2] - c[0]), 1) + 1, "alto": round(float(c[3] - c[1]), 1) + 1,
                      "trazos": [[round(float(v), 1) for v in trazos[i][:, :2].ravel()] for i in ids]})
    caja = E.unir_cajas(Calc._caja(t) for t in trazos)
    return {"hay": True, "plantilla": est["plantilla"], "hojas": hojas,
            "lugar": {"caja": [float(v) for v in caja], "igual": [float(v) for v in igual] if igual else None,
                      "alto": _referencia(trazos)}}


def _ya_resuelta(m, p, igual) -> bool:
    x0, y0, x1, y1 = igual
    alto = max(x1 - x0, 20.0) * 2
    for r in m.renglones(p):
        c = E.caja_renglon(r) if r.clase == "resultado" else None
        if c and c[0] < x1 + 2 * alto and c[2] > x1 and c[1] < y1 + alto and c[3] > y0 - alto:
            return True
    return False


def nota_calc_igual(p) -> str:
    """Si los dos últimos trazos forman un «=», devuelve la operación que tienen a la izquierda."""
    with _CANDADO:
        m, p = _m(), int(p)
        rr = m.renglones(p)
        nada = _js({"hay": False})
        if len(rr) < 3 or rr[-1].clase != "libre" or rr[-2].clase != "libre":
            return nada
        a, b = _tinta_de(rr[-1]), _tinta_de(rr[-2])
        if len(a) != 1 or len(b) != 1 or not Calc.es_igual(a[0], b[0]):
            return nada
        igual = E.unir_cajas([Calc._caja(a[0]), Calc._caja(b[0])])
        if _ya_resuelta(m, p, igual):
            return nada
        libres = {i: np.concatenate(_tinta_de(r)) for i, r in enumerate(rr[:-2]) if r.clase == "libre" and _tinta_de(r)}
        ids = Calc.renglon_del_igual(libres, igual)
        trazos = [t for i in ids for t in _tinta_de(rr[i])]
        if not trazos:
            return nada
        return _js(_lectura(trazos, igual))


def nota_calc_seleccion(p, indices_json: str) -> str:
    """La operación encerrada con el lazo: texto escrito con teclado o tinta por reconocer."""
    with _CANDADO:
        m, p = _m(), int(p)
        rr = [m.renglones(p)[i] for i in _indices_validos(m, p, indices_json)]
        manos = [t for r in rr if r.clase == "libre" for t in _tinta_de(r)]
        escritos = [r for r in rr if r.clase in ("texto", "calculo")]
        if escritos and not manos:
            r = escritos[0]
            if len(escritos) > 1:
                raise ValueError("Encierra una sola operación a la vez.")
            c = E.caja_renglon(r)
            return _js({"hay": True, "texto": r.texto,
                        "lugar": {"caja": [float(v) for v in c], "igual": None, "alto": float(c[3] - c[1]) * 0.75,
                                  "conIgual": r.texto.rstrip().endswith("=")}})
        if not manos:
            raise ValueError("Encierra primero una operación escrita.")
        if escritos:
            raise ValueError("La selección mezcla texto y trazos a mano; encierra solo la operación.")
        igual, fuera = None, set()
        for i in range(len(manos)):
            for j in range(i + 1, len(manos)):
                if Calc.es_igual(manos[i], manos[j]):
                    c = E.unir_cajas([Calc._caja(manos[i]), Calc._caja(manos[j])])
                    if igual is None or c[0] > igual[0]:
                        igual, fuera = c, {i, j}
        # el igual solo cuenta como final de la operación si no hay nada a su derecha
        if igual and any(Calc._caja(t)[0] > igual[2] for k, t in enumerate(manos) if k not in fuera):
            raise ValueError("Hay algo escrito después del signo igual; encierra solo la operación.")
        trazos = [t for k, t in enumerate(manos) if k not in fuera]
        if not trazos:
            raise ValueError("Falta la operación antes del signo igual.")
        return _js(_lectura(trazos, igual))


def nota_calc_resolver(plantilla: str, candidatos_json: str) -> str:
    """Arma lo reconocido y lo resuelve. Nunca adivina: si no se entiende, lo dice."""
    lectura = Calc.armar_lectura(plantilla, json.loads(candidatos_json))
    return _resolver_texto(lectura["texto"], lectura["seguro"])


def nota_calc_texto(texto: str) -> str:
    return _resolver_texto(texto, True)


def _resolver_texto(texto, seguro) -> str:
    try:
        d = Calc.resolver(texto)
    except ValueError as e:
        return _js({"ok": False, "leido": texto, "seguro": False, "error": str(e)})
    return _js(dict(d, ok=True, leido=texto, seguro=seguro))


def _letras_digitales(texto, x, base, alto, tinta):
    """Cifras con la tipografía del teléfono, rellenas con pasadas finas para poder editarlas."""
    try:
        font = ImageFont.truetype("/system/fonts/Roboto-Regular.ttf", max(16, int(alto * 2.8)))
    except OSError:
        font = ImageFont.load_default(max(16, int(alto * 2.8)))
    escala, cursor, letras = 2, x, []
    arriba_cifra, abajo_cifra = font.getbbox("0")[1], font.getbbox("0")[3]
    for ch in texto:
        izq, arr, der, aba = font.getbbox(ch)
        if ch != " " and der > izq and aba > arr:
            mascara = Image.new("L", (der - izq, aba - arr), 0)
            ImageDraw.Draw(mascara).text((-izq, -arr), ch, font=font, fill=255)
            pix, trazos = np.asarray(mascara), []
            for fila in range(pix.shape[0]):
                activos = np.flatnonzero(pix[fila] >= 96)
                if not len(activos):
                    continue
                for g in np.split(activos, np.where(np.diff(activos) > 1)[0] + 1):
                    yy = base + (arr + fila - abajo_cifra) / escala
                    trazos.append(T.fijar(np.array([[cursor + (izq + int(g[0])) / escala, yy, 0.72, 1.15],
                                                    [cursor + (izq + int(g[-1]) + 1) / escala, yy, 0.72, 1.15]], np.float32)))
            if trazos:
                letras.append(E.Letra(ch, trazos, len(letras) + 1, tinta, "letra"))
        cursor += float(font.getlength(ch)) / escala
    return letras


def nota_calc_insertar(p, texto: str, lugar_json: str, tinta: str, tipografia_json: str) -> str:
    """Escribe el resultado junto a la operación, como un objeto aparte. La operación no se toca."""
    with _CANDADO:
        m, p = _m(), int(p)
        d = Calc.resolver(texto)
        lugar = json.loads(lugar_json)
        tipografia = json.loads(tipografia_json or "{}")
        ident = I.normalizar_id(tinta) if tinta else m.escena.tinta
        x0, y0, x1, y1 = lugar["caja"]
        igual = lugar.get("igual")
        alto = float(np.clip(lugar.get("alto") or 40.0, 22.0, 180.0))
        valor = d["resultado"]
        signo = "≈" if d["aproximado"] else ""
        if not igual and not lugar.get("conIgual"):
            signo = signo or "="
        if igual:
            x, centro = igual[2] + 0.35 * alto, (igual[1] + igual[3]) / 2
        else:
            x, centro = x1 + 0.35 * alto, (y0 + y1) / 2

        faltan = []
        if tipografia.get("tipo") in ("propia", "incluida"):
            conf = W.preparar({"fondo": m.escena.fondo, "tinta": ident, "tipografia": tipografia,
                               "semilla": int(time.time() * 1000) % (2 ** 31 - 1) + 1})
            conf["tamano_mate"] = 1.35 * alto / M.CAP     # las cifras de la letra miden menos que la mayúscula
            mate = M.MathRenderer(conf)
            caja = mate.render_line(signo + Calc.latex(valor))
            ren = mate.a_renglon(caja, 0.0, 0.0)
            faltan = sorted(mate.missing)
            letras = ren.letras()
        else:
            letras = _letras_digitales(signo + valor, 0.0, 0.0, alto, None)
            ren = E.Renglon("", [E.Palabra(valor, letras)])
        if not letras:
            raise ValueError("Esa letra no tiene los signos para escribir el resultado.")
        for letra in letras:
            letra.tinta = None if ident == m.escena.tinta else ident
        c = E.caja_renglon(ren)
        ancho, altura = c[2] - c[0], c[3] - c[1]
        dx, dy = x - c[0], centro - (c[1] + c[3]) / 2
        if x + ancho > m.escena.ancho - 8:                  # no cabe a la derecha: va debajo
            dx = max(8.0, min(x1 - ancho, m.escena.ancho - ancho - 8)) - c[0]
            dy = y1 + 0.35 * alto - c[1]
        dy = min(dy, m.escena.alto - 8 - altura - c[1])
        for letra in letras:
            E.mover_letra(letra, dx, dy)
        ren.texto = f"{d['expresion']} = {valor}"
        ren.clase = "resultado"
        ren.base, ren.x = float(c[3] + dy), float(c[0] + dx)
        m._registrar(p)
        m.renglones(p).append(ren)
        indice = len(m.renglones(p)) - 1
        return _cambio(p, m.zona(E.caja_renglon(ren)), nuevo=indice, faltan=faltan)


def nota_calc_info(p, indice: int) -> str:
    """Procedimiento de un resultado ya puesto en la hoja (también después de reabrir la nota)."""
    with _CANDADO:
        m, p = _m(), int(p)
        rr = m.renglones(p)
        i = int(indice)
        if not 0 <= i < len(rr) or rr[i].clase != "resultado":
            return _js({"ok": False})
        return _resolver_texto(rr[i].texto.rsplit("=", 1)[0], True)
