"""Puente entre la app (Kotlin, vía Chaquopy) y el motor. Todo entra y sale como JSON, bytes o rutas.

Aquí no hay lógica de escritura: solo se traducen peticiones, se guardan archivos y se mantiene abierta
una sesión de edición a la vez. Nada de lo que hay en este módulo usa internet.
"""
from __future__ import annotations

import io
import base64
import json
import threading
import time
from pathlib import Path

import numpy as np
from PIL import Image

import cursiva as C
import edicion as Ed
import escena as E
import escribir as W
import fondos as F
import guias as G
import layout as L
import matematicas as M
import nativo as N
import perfiles as P
import pintor
import teclado as Te
import tinta as I
import trazos as T

VERSION_MOTOR = "2.0"
CALIDAD = 95                 # JPEG de las páginas guardadas; los PNG se pintan de nuevo desde la escena
_CANDADO = threading.RLock()


def _js(o) -> str:
    return json.dumps(o, ensure_ascii=False, separators=(",", ":"))


def conectar(direcciones) -> None:
    """La app entrega aquí las funciones del núcleo nativo que ya tiene cargadas."""
    N.conectar(direcciones)


# ------------------------------------------------------------------ catálogos
def catalogos_json() -> str:
    """Tipografías incluidas, lápices, tintas y diseños de hoja."""
    return _js({
        "motor": VERSION_MOTOR,
        "tipografias": P.listar_incluidas(),
        # «perfil»: la punta tal como la recibe el núcleo nativo, para los lienzos que pintan sin pasar por aquí
        "grafitos": [{"id": "grafito:" + k, "nombre": v["nombre"], "color": list(v["tono"]), "perfil": _perfil("grafito:" + k)} for k, v in I.GRAFITOS.items()],
        "tintas": [{"id": "tinta:" + k, "nombre": v["nombre"], "color": list(v["color"]), "perfil": _perfil("tinta:" + k)} for k, v in I.TINTAS.items()],
        "fondos": F.catalogo(),
    })


def _perfil(ident: str) -> list:
    return [round(float(v), 5) for v in I.perfil_nativo(ident)]


def diagnostico_json() -> str:
    import PIL
    return _js({"motor": VERSION_MOTOR, "numpy": np.__version__, "pillow": PIL.__version__, "tipografias": P.listar_incluidas()})


def calentar() -> str:
    """Prepara lo que se usa siempre (papel, tipografía inicial) para que la primera hoja no tarde."""
    t = time.monotonic()
    I._papel()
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


def _guardar_escena(esc, ruta: Path, listas=None):
    """Guarda la escena con sus rutas internas como «@/...»: la carpeta puede copiarse o cambiar de sitio."""
    fondo, conf, aqui = esc.fondo, esc.config, str(ruta.parent) + "/"
    esc.fondo, esc.config = _rutas(fondo, aqui, "@/"), _rutas(conf, aqui, "@/")
    try:
        return E.guardar_escena(esc, ruta, listas)
    finally:
        esc.fondo, esc.config = fondo, conf


def _guardar_modelo(m, ruta: Path):
    """El documento abierto en el editor: solo se vuelven a preparar las páginas que cambiaron."""
    m.listas = _guardar_escena(m.escena, ruta, m.paginas_listas())
    m.tocadas.por_escribir.clear()


def _abrir_modelo(ruta: Path):
    listas: dict = {}
    m = Ed.ModeloEdicion(_cargar_escena(ruta, listas))
    m.listas = listas
    return m


def _cargar_escena(ruta, listas=None):
    esc, aqui = E.cargar_escena(ruta, listas), str(Path(ruta).parent) + "/"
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


def pagina_datos(escena: str, pagina: int) -> str:
    """Tamaño de una página a 200 puntos por pulgada y dónde está cada palabra, para que en el PDF se pueda buscar."""
    with _CANDADO:
        esc = _cargar_escena(escena)
        proy = F.proyeccion(esc.fondo)
        W, H = proy.tamano
        palabras = []
        for r in esc.paginas[int(pagina)].renglones:
            c = [(p.texto, E.caja_palabra(p)) for p in r.palabras]
            # en matemáticas las palabras no siempre llevan su texto: entonces vale el del renglón completo
            if r.texto.strip() and not any(t.strip() for t, _ in c):
                c = [(r.texto, E.caja_renglon(r))]
            for t, k in c:
                if t.strip() and k is not None:
                    e = proy.a_imagen([[k[0], k[1]], [k[2], k[1]], [k[2], k[3]], [k[0], k[3]]]) if not proy.identidad else np.asarray([[k[0], k[1]], [k[2], k[3]]]) * proy.escala
                    palabras.append([t, *np.round([e[:, 0].min(), e[:, 1].min(), e[:, 0].max(), e[:, 1].max()], 1).tolist()])
        return _js({"ancho": W, "alto": H, "palabras": palabras, "texto": "\n".join(r.texto for r in esc.paginas[int(pagina)].renglones)})


def pagina_pixeles(escena: str, pagina: int, escala: float = 1.0, papel: bool = True) -> bytes:
    """Una página pintada desde la escena, en RGBA y con el ancho y el alto delante. Sin papel, solo lo escrito."""
    with _CANDADO:
        esc = _cargar_escena(escena)
        a = pintor.pintar(esc, int(pagina), float(escala)) if papel else pintor.sin_papel(esc, int(pagina), float(escala))
        b = pintor.rgba(a) if papel else a.tobytes()
        return np.asarray(a.shape[1::-1], "<i4").tobytes() + b


_Vista: dict = {}


def pagina_de_cerca(escena: str, p: int, x0: float, y0: float, x1: float, y1: float, ancho: int) -> bytes:
    """JPEG de un pedazo de una página ya guardada (en fracciones de su tamaño), a la medida de la pantalla: al acercarse no se ve borrosa."""
    with _CANDADO:
        ruta = Path(escena)
        clave = (str(ruta), ruta.stat().st_mtime_ns)
        if _Vista.get("clave") != clave:
            _Vista.update(clave=clave, escena=_cargar_escena(ruta))
        return _jpeg(Image.fromarray(pintor.de_cerca(_Vista["escena"], int(p), (x0, y0, x1, y1), int(ancho))), 94)


def editor_de_cerca(p: int, x0: float, y0: float, x1: float, y1: float, ancho: int) -> bytes:
    """Lo mismo, de la hoja abierta en el editor."""
    with _CANDADO:
        return _jpeg(Image.fromarray(pintor.de_cerca(_m().escena, int(p), (x0, y0, x1, y1), int(ancho))), 94)


def resumen_escena_json(escena: str) -> str:
    """Datos con los que se hizo un documento guardado."""
    esc = _cargar_escena(escena)
    return _js({"modo": esc.modo, "tinta": esc.tinta, "fondo": esc.fondo, "config": esc.config, "paginas": len(esc.paginas),
                "texto": "\n".join(r.texto for p in esc.paginas for r in p.renglones)})


# ------------------------------------------------------------------ vistas previas (sin papel)
def _png_transparente(trs, sems, lados, ident, forma, origen=(0, 0), k=1.0) -> bytes:
    """Escritura suelta sobre transparente, para tarjetas y vistas en vivo. k: puntos de la pantalla por punto de la hoja; se traza
    a esa medida, no se estira."""
    k = float(np.clip(k, 0.5, 5.0))
    if k != 1.0:
        trs = [np.concatenate([t[:, :2] * k, t[:, 2:]], axis=1).astype(np.float32) for t in trs]
        forma, origen = tuple(max(1, int(round(v * k))) for v in forma), tuple(int(round(v * k)) for v in origen)
    cob, color = I.material(trs, sems, lados, ident, forma, origen, 5, k)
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


def tira_escrita(tipografia_json: str, texto: str, tinta: str, ancho: int, renglones: int = 1, k: float = 1.0) -> bytes:
    """PNG transparente para poner sobre papel rayado: cada renglón mide 62 px (por k) y la letra se apoya en la raya.

    b"" si la tipografía todavía no tiene letras. Lo que no cabe en `renglones` no se dibuja.
    """
    with _CANDADO:
        conf = W.preparar({"tipografia": json.loads(tipografia_json), "tinta": tinta, "fondo": "blanca", "semilla": 12})
        conf["geometria"].update(izq=4, der=4, ancho=int(ancho), alto=4000, primera=58, interlineado=62)
        e = W.escritor_de(conf)
        if e.g.propia and not any(k.startswith(("lower_", "upper_")) for k in e.g.m):
            return b""
        r = e.renderizar(texto)[0][:int(renglones)]
        return _png_transparente(*_trazos_de(r), conf["tinta"], (62 * int(renglones) + 22, int(ancho)), k=k)


def ejemplo_animado(tipografia_json: str, texto: str, tinta: str, calculo: bool = False, k: float = 1.0) -> str:
    """Una frase para la presentación: su imagen terminada y el camino que siguió la punta al escribirla.

    Las medidas (w, h, base y el camino, un arreglo por trazo) van en puntos de la hoja; la imagen tiene k por cada uno.
    `base` es la altura de la raya donde se apoya la letra.
    """
    with _CANDADO:
        conf = W.preparar({"tipografia": json.loads(tipografia_json), "tinta": tinta, "fondo": "blanca", "semilla": 12})
        conf["geometria"].update(izq=4, der=4, ancho=2400, alto=4000, primera=70, interlineado=62)
        if calculo:
            renglones = M.MathRenderer(conf).render_page(texto)[0]
        else:
            e = W.escritor_de(conf)
            if e.g.propia and not any(k.startswith(("lower_", "upper_")) for k in e.g.m):
                return "{}"
            renglones = e.renderizar(texto)[0]
        trs, sems, lados = _trazos_de(renglones[:1])
        c = T.caja(trs, 6)
        if c is None:
            return "{}"
        x0, y0, w, h = int(c[0]) - 4, int(c[1]) - 4, int(c[2] - c[0]) + 9, int(c[3] - c[1]) + 9
        png = _png_transparente(trs, sems, lados, conf["tinta"], (h, w), (x0, y0), k)
        camino = []
        for t in trs:
            if len(t):
                q = t[:, :2] - [x0, y0]
                paso = np.r_[True, np.cumsum(np.hypot(*np.diff(q, axis=0).T)) // 3 != 0] if len(q) > 1 else np.array([True])
                if len(q) > 2:
                    d = np.r_[0, np.cumsum(np.hypot(*np.diff(q, axis=0).T))]
                    paso = np.r_[True, np.diff(d // 3) > 0]
                    paso[-1] = True
                camino.append(np.round(q[paso], 1).ravel().tolist())
        return _js({"png": base64.b64encode(png).decode("ascii"), "w": w, "h": h, "base": round(float(renglones[0].base) - y0, 1), "pluma": round(float(I.radio_px(conf["tinta"], 1.0)) * 2, 2), "camino": camino})


def exportar_fuente(tipografia_json: str, nombre: str, ruta: str, avance=None) -> str:
    """Convierte una tipografía en un archivo de fuente (.ttf) que se puede usar fuera de la app. Devuelve qué lleva.

    avance: objeto con alAvanzar(signos hechos, total); si lanza un error, se detiene y no queda ningún archivo.
    """
    import fuente

    with _CANDADO:
        datos, resumen = fuente.construir(json.loads(tipografia_json), nombre, avance.alAvanzar if avance is not None else None)
        parcial = Path(str(ruta) + ".parcial")
        parcial.write_bytes(datos)
        parcial.replace(ruta)
        return _js(dict(resumen, bytes=len(datos)))


def vista_estilo(modo: str, texto: str, config_json: str, ancho: int = 900, alto: int = 420) -> bytes:
    """JPEG de la parte de arriba de una hoja escrita con esa configuración: hoja, márgenes, letra y tinta reales."""
    with _CANDADO:
        esc, _ = (M.generar if modo == "calculo" else W.generar)(texto, json.loads(config_json or "{}"))
        W0, H0 = F.proyeccion(esc.fondo).tamano
        k = float(ancho) / W0
        return _jpeg(Image.fromarray(pintor.pintar(esc, 0, k, (0, 0, int(ancho), int(min(alto, H0 * k))))), 90)


def vista_calculo(texto: str, config_json: str, k: float = 1.0) -> bytes:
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
        return _png_transparente(trs, sems, lados, c["tinta"], (int(q[3]) - o[1] + 12, int(q[2]) - o[0] + 12), o, k)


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


def ejemplo_respuesta(texto: str, config_json: str, k: float = 1.0) -> bytes:
    """PNG transparente del ejemplo con 14 px libres por lado: su caja coincide con la que usa el motor."""
    with _CANDADO:
        r, c = _ejemplo(texto, config_json)
        return _png_transparente(*_trazos_de([r.a_renglon(c, 0, c.base)]), r.config["tinta"], (int(c.h) + 28, int(c.w) + 28), (-14, -14), k)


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


def papel_imagen(fondo_json: str, ruta: str) -> str:
    """Una hoja de «Mis fondos» pintada en limpio, para usarla como papel en Free Notes."""
    with _CANDADO:
        Image.fromarray(F.imagen_base(F.completar(json.loads(fondo_json)), 7, 1.0)[0]).save(ruta, "JPEG", quality=94, subsampling=0)
        return ruta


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
    teclado = None                     # teclado.Teclado sobre el mismo modelo, si se ha escrito en esta sesión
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
        _Sesion.modelo, _Sesion.ruta, _Sesion.teclado = _abrir_modelo(ruta), ruta, None
        _Sesion.numero += 1
        # la última vez se guardó lo escrito, pero la app se cerró antes de volver a pintar las páginas
        atrasadas = _atrasadas(ruta.parent, _m().n_paginas)
        if atrasadas:
            set.update(_m().tocadas, atrasadas)             # el archivo sí está al día; las imágenes no
            _m().guardada = True
        return _js(dict(_m().estado(0), sesion=_Sesion.numero, atrasadas=atrasadas))


def _atrasadas(carpeta: Path, total: int) -> list:
    """Las páginas cuya imagen se quedó atrás de lo escrito."""
    try:
        return sorted(q for q in json.loads((carpeta / PENDIENTE).read_text() or "[]") if q < total) or list(range(total))
    except FileNotFoundError:
        return []
    except ValueError:                 # marca de una versión anterior, sin lista
        return list(range(total))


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
            cob, color = I.material(trs, sems, lados, ident, out.shape[:2], (z[0], z[1]), m.escena.paginas[int(p)].semilla, base)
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


def editor_regenerar(p, nivel, r, w, l) -> str:
    """Vuelve a escribir un renglón, una palabra o una letra con otras versiones; el texto y el estilo no cambian."""
    with _CANDADO:
        m = _m()
        p, r, w, l = int(p), int(r), int(w), int(l)
        ren = m.escena.paginas[p].renglones[r]
        if ren.clase == "calculo":
            return _cambio(p, m.reemplazar(p, r, None, None, ren.texto))
        if _Sesion.teclado is None or _Sesion.teclado.m is not m:
            _Sesion.teclado = Te.Teclado(m)
        t = _Sesion.teclado
        if nivel == "renglon":
            t.ancla, t.cursor = [p, r, 0, 0], [p, r, len(ren.palabras) - 1, len(ren.palabras[-1].texto)]
        else:
            pal = ren.palabras[w]
            a, b = 0, len(pal.texto)
            if nivel == "letra":
                a = sum(1 for x in pal.letras[:l] if x.clase != "union")
                b = a + 1
            t.ancla, t.cursor = [p, r, w, a], [p, r, w, b]
        z = next((c for q, *c in t.regenerar() if q == p), None)
        t.ancla = None
        return _cambio(p, z)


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
    return _js({"zona": z, "pagina": q, "estado": _m().estado(q), "otras": _m().otras if res else []})


def editor_deshacer(p) -> str:
    with _CANDADO:
        return _historial(p, _m().deshacer())


def editor_rehacer(p) -> str:
    with _CANDADO:
        return _historial(p, _m().rehacer())


def editor_restablecer(p) -> str:
    with _CANDADO:
        return _cambio(p, _m().restablecer(int(p)))


def _texto_de(m) -> str:
    """Lo que dice el documento. Los renglones de un mismo párrafo van seguidos: así se puede volver a usar en otro."""
    if m.escena.modo != "texto":
        return "\n".join(r.texto for q in m.escena.paginas for r in q.renglones)
    return _Sesion.teclado.texto() if _Sesion.teclado is not None and _Sesion.teclado.m is m else Te.Teclado(m).texto()


def _guardar_documento(m, ruta: Path) -> str:
    _guardar_modelo(m, ruta)
    carpeta = ruta.parent
    for q in sorted(m.tocadas):
        if q < len(m.escena.paginas):
            _guardar_pagina(m.escena, q, carpeta)
    rutas = []
    for i in range(len(m.escena.paginas)):
        r = carpeta / f"pagina_{i + 1}.jpg"
        rutas.append(str(r) if r.is_file() else _guardar_pagina(m.escena, i, carpeta))
    for r in carpeta.glob("pagina_*.jpg"):                     # hojas que ya no existen
        if str(r) not in rutas:
            r.unlink(missing_ok=True)
    m.tocadas.clear()
    m.guardada = True
    (carpeta / PENDIENTE).unlink(missing_ok=True)
    return _js(dict(json.loads(_resultado(m.escena, carpeta, rutas)), texto=_texto_de(m)))


def editor_guardar() -> str:
    """Guarda la escena y vuelve a pintar solo las páginas que cambiaron. La sesión sigue abierta."""
    with _CANDADO:
        return _guardar_documento(_m(), _Sesion.ruta)


def editor_guardar_rapido() -> str:
    """Guarda lo escrito sin volver a pintar las páginas: tarda milisegundos y puede hacerse a cada pausa."""
    with _CANDADO:
        m, ruta = _m(), _Sesion.ruta
        if m.tocadas:
            (ruta.parent / PENDIENTE).write_text(json.dumps(sorted(m.tocadas | set(_atrasadas(ruta.parent, m.n_paginas)))))
            _guardar_modelo(m, ruta)
        return _texto_de(m)


def repintar(escena: str) -> str:
    """Pone al día las imágenes de un documento que se guardó mientras la app se cerraba. Vacío si no hacía falta."""
    with _CANDADO:
        ruta = Path(escena)
        if not (ruta.parent / PENDIENTE).exists() or _Sesion.ruta == ruta:
            return "{}"
        m = _abrir_modelo(ruta)
        set.update(m.tocadas, _atrasadas(ruta.parent, m.n_paginas))
        return _guardar_documento(m, ruta)


def editor_descartar() -> str:
    """Regresa a como estaba al abrir. Si ya se había guardado algo, lo vuelve a escribir en el archivo."""
    with _CANDADO:
        m = _m()
        m.descartar()
        _Sesion.teclado = None
        return editor_guardar() if m.guardada else _js({})


def editor_cerrar(sesion: int = 0) -> None:
    """Suelta la hoja abierta. Con número de sesión, no cierra una que se abrió después."""
    with _CANDADO:
        if not sesion or int(sesion) == _Sesion.numero:
            _Sesion.modelo = _Sesion.ruta = _Sesion.teclado = None


# ------------------------------------------------------------------ teclado integrado
def documento_nuevo(config_json: str, carpeta: str) -> str:
    """Un documento con una hoja en blanco, para escribirlo con el teclado."""
    with _CANDADO:
        esc = W.en_blanco(json.loads(config_json or "{}"))
        destino = Path(carpeta)
        _limpiar(destino)
        _guardar_escena(esc, destino / "escena.npz")
        # la imagen de la hoja se pinta al guardar: abrirla no tiene que esperar por ella
        return _resultado(esc, destino, [str(destino / "pagina_1.jpg")])


def teclado_abrir(p: int = 0, x: float = -1.0, y: float = -1.0) -> str:
    """Pone el cursor donde se tocó o, sin punto, después de lo último que se escribió."""
    with _CANDADO:
        m = _m()
        if _Sesion.teclado is None or _Sesion.teclado.m is not m:
            _Sesion.teclado = Te.Teclado(m)
        t = _Sesion.teclado
        return _js(t.hacer([["final"]] if float(x) < 0 else [["tocar", int(p), float(x), float(y)]]))


def teclado_hacer(ordenes: str) -> str:
    """ordenes: [[nombre, argumento...], ...]; ver Teclado.hacer."""
    with _CANDADO:
        return _js(_Sesion.teclado.hacer(json.loads(ordenes)))


def teclado_hoja() -> str:
    """La hoja, los márgenes y el aire entre palabras del documento que se está escribiendo; ver Teclado.hoja."""
    with _CANDADO:
        return _js(_Sesion.teclado.hoja())


def teclado_copiar() -> str:
    with _CANDADO:
        return _Sesion.teclado.seleccionado()


def teclado_cerrar() -> str:
    """Se guarda el teclado: se van los renglones donde solo estuvo el cursor."""
    with _CANDADO:
        t = _Sesion.teclado
        if t is None:
            return _js({"vacio": False})
        t.limpiar_vacios()
        t.cursor = t.ancla = None
        return _js({"vacio": not any(r.letras() for q in t.escena.paginas for r in q.renglones)})


def _teclas(g, signos: str) -> str:
    antes_, g.prestados = g.prestados, set()
    a, sale = W.random.Random(3), {}
    for ch in signos:
        antes = len(g.prestados)
        m = g.caracter(ch, a)
        if m is None:
            continue
        k = 100.0 / g.cap
        ts = [T.remuestrear(t, 5.0 / k)[:, :2] for t in m.trazos if len(t)]
        x0 = min(float(t[:, 0].min()) for t in ts)
        pts = [np.column_stack([(t[:, 0] - x0) * k, (t[:, 1] - m.base) * k]) for t in ts]
        c = np.concatenate(pts)
        sale[ch] = {"w": round(float(c[:, 0].max()), 1), "y0": round(float(c[:, 1].min()), 1), "y1": round(float(c[:, 1].max()), 1), "p": int(len(g.prestados) > antes),
                    "t": [[round(float(v), 1) for v in t.ravel()] for t in pts]}
    g.prestados = antes_
    return _js(sale)


def teclas_json(tipografia_json: str, signos: str) -> str:
    """Cómo se ve cada tecla con esa letra: {signo: {w, y0, y1, p: 1 si es prestado, t: [[x, y, ...], ...]}}, con la altura de una
    mayúscula = 100 y la línea base en 0. Lo que esa tipografía no puede escribir no aparece."""
    with _CANDADO:
        return _teclas(P.abrir(json.loads(tipografia_json)), signos)


def teclado_teclas(signos: str) -> str:
    """Lo mismo, con la letra con la que se está escribiendo."""
    with _CANDADO:
        t = _Sesion.teclado
        return _teclas(t.escritor(t.tip).g, signos)


# ------------------------------------------------------------------ Free Notes
def _enteros(t, k=1.0, dx=0.0, dy=0.0) -> list:
    """Puntos (x, y, presión, grosor) como los guarda Free Notes: dieciseisavos de píxel, 1/200 y 1/100."""
    q = np.empty_like(t, np.float64)
    q[:, 0], q[:, 1] = (t[:, 0] + dx) * k * 16, (t[:, 1] + dy) * k * 16
    q[:, 2], q[:, 3] = np.clip(t[:, 2] * 200, 0, 280), np.clip(t[:, 3] * 100, 1, 1200)
    return np.rint(q).astype(int).ravel().tolist()


def nota_convertir(escena: str, imagenes: str, destino: str) -> None:
    """Pasa una nota de versiones anteriores al formato de Free Notes: el papel de cada hoja como imagen y los trazos tal cual."""
    with _CANDADO:
        esc = _cargar_escena(escena)
        proy = F.proyeccion(esc.fondo, 1.0)
        Path(imagenes).mkdir(parents=True, exist_ok=True)
        hojas, grupo = [], 0
        for i, pag in enumerate(esc.paginas):
            fondo, _ = F.imagen_base(esc.fondo, pag.semilla, 1.0)
            nombre = f"papel_{pag.semilla & 0xFFFFFFFF:08x}_{i}.jpg"
            Image.fromarray(fondo).save(Path(imagenes) / nombre, "JPEG", quality=93, subsampling=0)
            base = pintor.grupos(E.Pagina([], pag.semilla), esc.tinta, proy)[1]
            rasgos = []
            for r in pag.renglones:
                for p in r.palabras:
                    grupo += 1
                    for x in p.letras:
                        for k, t in enumerate(x.trazos):
                            if len(t):
                                rasgos.append({"util": I.normalizar_id(x.tinta or esc.tinta), "grosor": round(base, 4), "sem": int(x.sem + 101 * k), "grupo": 0 if r.clase == "libre" else grupo,
                                               "p": _enteros(proy.trazo(t, base))})
            hojas.append({"w": fondo.shape[1], "h": fondo.shape[0], "imagen": nombre, "grano": int(pag.semilla) & 0x7FFFFFFF, "rasgos": rasgos})
        Path(destino).write_text(_js({"hojas": hojas}), encoding="utf-8")


def letrero_json(tipografia_json: str, texto: str, util: str, ancho: float, k: float = 1.0, calculo: bool = False, renglon: float = 0.0) -> str:
    """
    Un texto escrito a mano para ponerlo en una nota: sus trazos, medidos desde la esquina de arriba a la izquierda, y a
    qué altura queda su primer renglón. Con [renglon], esa es la separación entre uno y otro: la de las rayas de la hoja.
    """
    with _CANDADO:
        k = float(np.clip(k, 0.2, 12))
        conf = W.preparar({"tipografia": json.loads(tipografia_json), "tinta": util, "fondo": "blanca", "semilla": 1 + sum(map(ord, texto)) % 9973})
        conf["geometria"].update(izq=2, der=2, ancho=max(120, float(ancho) / k), alto=60000, primera=70, inf=0, interlineado=float(renglon) / k if renglon > 0 else 62)
        if calculo:
            r = M.MathRenderer(conf)
            renglones, faltan = [x for p in r.render_page(texto.replace("\r", "")) for x in p], sorted(r.missing)
        else:
            e = W.escritor_de(conf)
            renglones, faltan = [x for p in e.renderizar(texto.replace("\r", "")) for x in p], sorted(e.faltan)
        trs, sems, _ = _trazos_de(renglones)
        c = T.caja(trs, 4)
        if c is None:
            raise ValueError("Esa letra no tiene ninguno de esos signos.")
        dx, dy = -min(0.0, float(c[0])) if not calculo else -float(c[0]), -float(c[1])
        return _js({"ancho": round((float(c[2]) + dx) * k, 1), "alto": round((float(c[3]) + dy) * k, 1), "base": round((float(renglones[0].base) + dy) * k, 1), "faltan": faltan,
                    "rasgos": [{"sem": int(s), "p": _enteros(t, k, dx, dy)} for t, s in zip(trs, sems) if len(t)]})


def editor_pagina_nueva() -> str:
    """Agrega una hoja al final del documento abierto y pasa a ella."""
    with _CANDADO:
        m = _m()
        n = len(m.escena.paginas) + 1
        m.escena.paginas.append(E.Pagina([], W.semilla_de_pagina(m.escena.semilla, n)))
        m.inicial.append(E.Pagina())
        m.tocadas.add(n - 1)
        m.guardada = True                # una hoja nueva es un cambio aunque todavía esté vacía
        return _js(m.estado(n - 1))


# ------------------------------------------------------------------ letras de una fotografía
_LEIDAS: dict = {}


def letras_leer(ruta: str, texto: str = "") -> str:
    """Busca las letras de una foto ya recortada. texto: lo que dice, si la persona lo escribió."""
    import letras as Le
    r = Le.Resumen(Le.leer_foto(ruta, texto))
    k = max(_LEIDAS, default=0) + 1
    _LEIDAS[k] = r
    return _js({"foto": k, "ancho": r.ancho, "alto": r.alto, "coincide": round(r.coincide, 2),
                "signos": [{"c": s.ch, "s": round(s.seguro, 3), "o": "".join(s.otros), "b": list(s.caja), "r": s.renglon} for s in r.signos]})


def letras_cuadros(foto: int, lado: int) -> bytes:
    return _LEIDAS[int(foto)].cuadros(int(lado)).tobytes()


def letras_trazos(foto: int, elegidas_json: str) -> str:
    """elegidas: [[número, signo], ...] -> por cada una, {signo: [trazo plano, ...]}."""
    r = _LEIDAS[int(foto)]
    return _js([{c: [[round(float(v), 3) for v in t.ravel()] for t in ts] for c, ts in r.trazos(int(k), ch).items()} for k, ch in json.loads(elegidas_json)])


def letras_soltar(foto: int) -> None:
    _LEIDAS.pop(int(foto), None)


# ------------------------------------------------------------------ comparar tipografías
def revisar_json(tipografia_json: str, pide: int = 0) -> str:
    """Legibilidad, medidas y signos por corregir de una tipografía."""
    import revision
    return _js(revision.revisar(P.abrir(json.loads(tipografia_json)), int(pide)))


def variantes_json(tipografia_json: str, signo: str) -> str:
    """Todas las muestras de un signo: [[trazo plano, ...], ...] en unidades de guía."""
    import revision
    return _js([[[round(float(v), 3) for v in t.ravel()] for t in m] for m in revision.variantes(P.abrir(json.loads(tipografia_json)), signo)])
