"""Fondos: hojas digitales dibujadas por el programa y plantillas hechas con fotos de la persona.

Un fondo es un diccionario (se guarda como JSON):

  digital  {"tipo": "digital", "diseno": "rayas", "papel": [r, g, b], "linea": [r, g, b], ..., "medidas": [ancho, alto]}
  foto     {"tipo": "foto", "imagen": "/ruta/foto.jpg", "area": [[x, y] x 4], "ancho": .., "alto": ..}

En los digitales la hoja y la imagen son lo mismo; sin `medidas` son tamaño carta. En los de foto la escritura se hace sobre una hoja
plana que se proyecta, con su perspectiva, en el cuadrilátero `area` (fracciones 0..1 de la foto).

Todos los diseños se generan aquí con numpy: no hay imágenes de terceros.
"""
from __future__ import annotations

import json
import math
from collections import OrderedDict
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter, ImageOps

import tinta as I

ANCHO, ALTO = 1700, 2200
MM = I.PX_POR_MM
LADO_FOTO = 2200          # lado largo máximo con el que se trabaja una foto

AZUL, ROSA, GRIS = [138, 174, 214], [224, 118, 120], [186, 190, 198]

# separacion: distancia entre renglones (px).  cuadro: lado del cuadro (px).  salto: cada cuántas
# líneas se escribe.  margen: x de la línea vertical (0 = no hay).  fuerza: intensidad de la impresión.
DISENOS = OrderedDict([
    ("rayas", dict(nombre="Rayado", papel=[250, 248, 241], linea=AZUL, separacion=62, margen=122, color_margen=ROSA, fuerza=0.62)),
    ("universitario", dict(nombre="Universitario", papel=[251, 250, 246], linea=[126, 160, 206], separacion=56, primera=262,
                           margen=226, color_margen=[222, 104, 110], fuerza=0.60, encabezado=True, orificios="tres", izq=262)),
    ("cuadros", dict(nombre="Cuadrícula matemática", papel=[250, 248, 241], linea=[165, 190, 222], cuadro=62, separacion=62, fuerza=0.58)),
    ("cuadros_chico", dict(nombre="Cuadro chico 5 mm", papel=[251, 250, 245], linea=[160, 188, 218], cuadro=39.4, separacion=78.8, salto=2, fuerza=0.50)),
    ("milimetrico", dict(nombre="Milimétrico", papel=[252, 251, 246], linea=[226, 146, 112], cuadro=MM, mayor=10, medio=5, separacion=78.74,
                         fuerza=0.42, izq=126, primera=236.2)),
    ("blanca", dict(nombre="Papel blanco", papel=[252, 252, 251], separacion=62)),
    ("crema", dict(nombre="Papel crema", papel=[248, 240, 220], separacion=62)),
    ("margenes", dict(nombre="Hoja con márgenes", papel=[252, 251, 247], linea=[150, 158, 172], separacion=62, marco=True, fuerza=0.7, izq=196, der=140, primera=236)),
    ("puntos", dict(nombre="Punteado", papel=[251, 250, 246], linea=[150, 158, 170], puntos=39.4, separacion=78.8, fuerza=0.85)),
    ("espiral", dict(nombre="Libreta de espiral", papel=[250, 249, 244], linea=[140, 172, 212], separacion=60, margen=236, color_margen=ROSA,
                     fuerza=0.60, orificios="espiral", izq=266, primera=236)),
    ("amarillo", dict(nombre="Bloc amarillo", papel=[250, 236, 158], linea=[116, 156, 196], separacion=62, margen=236, doble=True,
                      color_margen=[214, 104, 100], fuerza=0.62, banda=True, izq=268, primera=318)),
    ("cornell", dict(nombre="Cornell", papel=[251, 250, 246], linea=[152, 178, 212], separacion=60, cornell=True, color_margen=[202, 96, 100],
                     fuerza=0.58, izq=528, inf=430, primera=296)),
    ("doble_raya", dict(nombre="Doble raya", papel=[251, 250, 245], linea=[132, 168, 214], separacion=94, doble_raya=0.40, margen=122,
                        color_margen=ROSA, fuerza=0.60, primera=236)),
    ("envejecido", dict(nombre="Papel envejecido", papel=[241, 227, 196], separacion=62, edad=0.55)),
    ("envejecido_rayas", dict(nombre="Cuaderno antiguo", papel=[238, 224, 194], linea=[142, 150, 160], separacion=64, margen=150,
                              color_margen=[186, 112, 96], fuerza=0.46, edad=0.75)),
])

COMUN = dict(papel=[250, 248, 241], linea=AZUL, color_margen=ROSA, separacion=62, cuadro=0, puntos=0, margen=0, fuerza=0.6,
             edad=0.0, textura=1.0, orificios="", encabezado=False, marco=False, banda=False, doble=False, cornell=False,
             doble_raya=0.0, mayor=0, medio=0, salto=1, izq=160, der=90, inf=110, primera=200)


def catalogo() -> list:
    """Diseños incluidos, listos para mostrarse o duplicarse."""
    return [dict(id=k, nombre=v["nombre"], fondo=completar({"tipo": "digital", "diseno": k})) for k, v in DISENOS.items()]


def completar(fondo) -> dict:
    """Rellena lo que falte con los valores del diseño. Acepta también un nombre suelto («rayas»)."""
    if isinstance(fondo, str):
        fondo = json.loads(fondo) if fondo.lstrip().startswith("{") else {"tipo": "digital", "diseno": fondo}
    f = dict(fondo or {})
    if f.get("tipo", "digital") == "foto":
        f.setdefault("tipo", "foto")
        f.setdefault("area", [[0.08, 0.08], [0.92, 0.08], [0.92, 0.94], [0.08, 0.94]])
        f["renglones"] = float(np.clip(float(f.get("renglones") or 26), 3, 80))
        # `fase`: a qué altura del área (0..1) está el primer renglón impreso
        f.setdefault("fase", round(1.0 / f["renglones"], 5))
        for k, v in dict(izq=0.02, der=0.02, sup=0.0, inf=0.0).items():
            f.setdefault(k, v)
        return f
    diseno = f.get("diseno") or "rayas"
    if diseno not in DISENOS:
        raise ValueError(f"No existe el diseño de hoja «{diseno}».")
    base = dict(COMUN)
    base.update({k: v for k, v in DISENOS[diseno].items() if k != "nombre"})
    base.update({k: v for k, v in f.items() if v is not None})
    base["tipo"], base["diseno"] = "digital", diseno
    if base.get("medidas"):
        W, H = (int(np.clip(round(float(v)), 600, 3600)) for v in base["medidas"])
        base["medidas"] = [W, H]
        if (W, H) == (ANCHO, ALTO):
            del base["medidas"]
    return base


def _angosta(f) -> float:
    """En una hoja más angosta que una carta, los márgenes del diseño se angostan con ella. Los renglones no cambian: son los del cuaderno."""
    W = (f.get("medidas") or (ANCHO,))[0]
    return 1.0 if W > 0.94 * ANCHO else W / ANCHO


def _izquierda(f) -> float:
    """Dónde empieza a escribirse: con línea de margen, siempre a la misma distancia de ella."""
    linea = 490.0 if f["cornell"] else float(f["margen"] or 0)
    return linea * _angosta(f) + (float(f["izq"]) - linea) * (1.0 if linea and f["izq"] >= linea else _angosta(f))


# ------------------------------------------------------------------ geometría para escribir
def tamano_hoja(fondo) -> tuple:
    f = completar(fondo)
    if f["tipo"] == "digital":
        return tuple(f.get("medidas") or (ANCHO, ALTO))
    ancho, alto = tamano_foto(f)
    q = np.asarray(f["area"], float) * [ancho, alto]
    w = (np.hypot(*(q[1] - q[0])) + np.hypot(*(q[2] - q[3]))) / 2
    h = (np.hypot(*(q[3] - q[0])) + np.hypot(*(q[2] - q[1]))) / 2
    prop = float(f.get("proporcion") or 0) or h / max(w, 1.0)
    return ANCHO, int(np.clip(round(ANCHO * prop), 500, 4200))


def geometria(fondo, margenes=None, interlineado=None) -> dict:
    """Dónde va la escritura en la hoja plana: márgenes, primer renglón y separación."""
    f = completar(fondo)
    W, H = tamano_hoja(f)
    if f["tipo"] == "foto":
        sep = H / f["renglones"]
        y = float(f["fase"]) * H - 0.06 * sep           # la letra se apoya apenas arriba de la raya
        while y < float(f["sup"]) * H + 0.70 * sep:
            y += sep
        g = dict(izq=f["izq"] * W, der=f["der"] * W, inf=f["inf"] * H + 0.05 * sep, primera=y)
    else:
        sep = float(f["separacion"])
        g = dict(izq=_izquierda(f), der=float(f["der"]) * _angosta(f), inf=float(f["inf"]), primera=_primera(f))
    g["interlineado"] = float(interlineado or sep)
    for k in ("izq", "der", "inf", "primera"):
        if margenes and margenes.get(k) is not None:
            g[k] = float(margenes[k])
    if f["tipo"] == "digital" and (margenes or {}).get("primera") is not None and not interlineado and _tiene_lineas(f):
        # con hoja rayada, el primer renglón siempre cae sobre una línea
        y0 = _primera(f)
        g["primera"] = y0 + round((g["primera"] - y0) / sep) * sep
    g.update(ancho=W, alto=H)
    return g


def _tiene_lineas(f):
    return f["diseno"] in ("rayas", "universitario", "espiral", "amarillo", "cornell", "doble_raya", "envejecido_rayas") or f["cuadro"] or f["puntos"]


def _primera(f):
    return float(f["primera"])


def _lineas_h(f, H):
    """Posiciones de los renglones impresos: la escritura se apoya 4 px arriba de cada uno."""
    sep, y = float(f["separacion"]), _primera(f) + 4
    if f["diseno"] in ("rayas", "envejecido_rayas"):
        while y - sep > 80:
            y -= sep
    res = []
    while y < H - 40:
        res.append(y)
        y += sep
    return res


# ------------------------------------------------------------------ hoja digital
class _Hoja:
    def __init__(self, W, H, papel, semilla, textura, escala):
        self.W, self.H, self.e = W, H, escala
        self.rng = np.random.default_rng([int(semilla), 77])
        nube = self.rng.normal(size=(H // 260 + 3, W // 260 + 3)).astype(np.float32)
        self.nube = np.asarray(Image.fromarray(nube).resize((W, H), Image.Resampling.BICUBIC))
        self.img = np.empty((H, W, 3), np.float32)
        self.trama = np.empty((H, W), np.float32)         # la tinta impresa tampoco cubre parejo
        papel = np.asarray(papel, np.float32)
        for z in self.franjas():
            forma = (z.stop - z.start, W)
            diente = I.zona_papel("diente", forma, (0, z.start), semilla)
            medio = I.zona_papel("medio", forma, (0, z.start), semilla + 2)
            self.trama[z] = 1.0 + 0.42 * (diente - 0.5)
            luz = 1.0 + 0.0065 * self.nube[z] + textura * (0.018 * (diente - 0.5) + 0.0035 * medio)
            self.img[z] = papel * luz[..., None]

    def franjas(self):
        """La hoja se trabaja por partes para no ocupar de golpe la memoria del teléfono."""
        return [slice(y, min(self.H, y + 512)) for y in range(0, self.H, 512)]

    def terminada(self) -> np.ndarray:
        out = np.empty((self.H, self.W, 3), np.uint8)
        for z in self.franjas():
            out[z] = np.clip(self.img[z] + 0.5, 0, 255).astype(np.uint8)
        return out

    def _mezcla(self, zona, color, alfa):
        zona += (np.asarray(color, np.float32) - zona) * alfa

    def _perfil(self, c, grosor, limite):
        """Cobertura suave de una línea centrada en `c` (admite posiciones fraccionarias)."""
        a, b = int(math.floor(c - grosor / 2 - 1)), int(math.ceil(c + grosor / 2 + 1))
        a, b = max(a, 0), min(b, limite)
        if b <= a:
            return a, b, None
        x = np.arange(a, b) + 0.5
        return a, b, np.clip(grosor / 2 + 0.5 - np.abs(x - c), 0, 1).astype(np.float32)

    def _tinta_impresa(self, n):
        """La impresión no es pareja: a lo largo de una línea varía un poco la carga."""
        v = self.rng.normal(0, 1, n // 90 + 3)
        return np.clip(1 + 0.10 * np.interp(np.arange(n) / 90.0, np.arange(len(v)), v), 0.7, 1.25).astype(np.float32)

    def h(self, y, color, alfa, grosor=1.9, x0=0, x1=None):
        x1 = self.W if x1 is None else int(x1)
        x0 = int(x0)
        a, b, p = self._perfil(y, grosor * self.e, self.H)
        if p is not None and x1 > x0:
            t = self._tinta_impresa(x1 - x0)
            self._mezcla(self.img[a:b, x0:x1], color, np.clip(alfa * p[:, None] * t[None] * self.trama[a:b, x0:x1], 0, 1)[..., None])

    def v(self, x, color, alfa, grosor=1.9, y0=0, y1=None):
        y1 = self.H if y1 is None else int(y1)
        y0 = int(y0)
        a, b, p = self._perfil(x, grosor * self.e, self.W)
        if p is not None and y1 > y0:
            t = self._tinta_impresa(y1 - y0)
            self._mezcla(self.img[y0:y1, a:b], color, np.clip(alfa * p[None] * t[:, None] * self.trama[y0:y1, a:b], 0, 1)[..., None])

    def disco(self, cx, cy, r, color, alfa=1.0, suave=1.0):
        m = r + suave + 1
        x0, x1 = max(0, int(cx - m)), min(self.W, int(cx + m) + 1)
        y0, y1 = max(0, int(cy - m)), min(self.H, int(cy + m) + 1)
        if x1 <= x0 or y1 <= y0:
            return
        yy, xx = np.mgrid[y0:y1, x0:x1] + 0.5
        d = np.hypot(xx - cx, yy - cy)
        a = np.clip((r + suave / 2 - d) / suave, 0, 1) * alfa
        self._mezcla(self.img[y0:y1, x0:x1], color, a[..., None].astype(np.float32))


def _envejecer(hoja, edad, semilla):
    """Bordes tostados, manchas de humedad y puntitos: un papel guardado muchos años, no quemado."""
    H, W = hoja.H, hoja.W
    r = np.random.default_rng([int(semilla), 991])
    y = np.linspace(-1, 1, H, dtype=np.float32)[:, None]
    x = np.linspace(-1, 1, W, dtype=np.float32)[None]
    borde = np.clip(np.maximum(np.abs(x) ** 9, np.abs(y) ** 11) + 0.10 * np.maximum(np.abs(x), np.abs(y)) ** 3, 0, 1)
    borde = borde * (1 + 0.35 * hoja.nube)
    mancha = r.normal(size=(9, 7)).astype(np.float32)
    mancha = np.asarray(Image.fromarray(mancha).resize((W, H), Image.Resampling.BICUBIC))
    calor = np.clip(0.55 * borde + 0.13 * np.clip(mancha, 0, 2.2), 0, 0.9) * edad
    for z in hoja.franjas():
        hoja.img[z] += (np.array([196, 156, 98], np.float32) - hoja.img[z]) * calor[z][..., None] * 0.62
    for _ in range(int(46 * edad)):
        hoja.disco(r.uniform(0, W), r.uniform(0, H), r.uniform(0.8, 3.4) * hoja.e, [168, 124, 76], r.uniform(0.10, 0.34), 2.5)
    for _ in range(int(3 * edad) + 1):
        cx, cy, rad = r.uniform(0.1, 0.9) * W, r.uniform(0.1, 0.9) * H, r.uniform(70, 190) * hoja.e
        x0, x1 = max(0, int(cx - rad)), min(W, int(cx + rad))
        y0, y1 = max(0, int(cy - rad)), min(H, int(cy + rad))
        yy, xx = np.mgrid[y0:y1, x0:x1].astype(np.float32)
        d = np.hypot(xx - cx, (yy - cy) * 1.15) / rad * (1 + 0.10 * hoja.nube[y0:y1, x0:x1])
        aro = np.exp(-((d - 0.86) / 0.035) ** 2) * 0.10 + np.clip(0.9 - d, 0, 1) * 0.05
        hoja._mezcla(hoja.img[y0:y1, x0:x1], [176, 130, 80], (aro * edad)[..., None])


def _orificios(hoja, tipo):
    e, H = hoja.e, hoja.H
    sombra, hueco = [150, 148, 142], [104, 106, 112]
    if tipo == "tres":
        for cy in (0.115 * H, 0.5 * H, 0.885 * H):
            hoja.disco(92 * e, cy, 27 * e, sombra, 0.55, 5 * e)
            hoja.disco(92 * e, cy + 1.5 * e, 24.5 * e, hueco, 1.0, 1.6 * e)
            hoja.disco(95 * e, cy + 5 * e, 20 * e, [122, 124, 130], 0.85, 8 * e)
    elif tipo == "espiral":
        paso, y = 66 * e, 58 * e
        while y < H - 40 * e:
            cx = 64 * e
            hoja.disco(cx, y, 15 * e, sombra, 0.45, 5 * e)
            hoja.disco(cx, y + 1 * e, 12.5 * e, hueco, 1.0, 1.5 * e)
            # aro de alambre que entra por el orificio y sale por el borde de la hoja
            xs = np.linspace(0, cx, 40)
            for x in xs:
                t = x / cx
                yy = y - 11 * e * math.sin(math.pi * (0.12 + 0.80 * t))
                hoja.disco(x, yy + 3.2 * e, 4.4 * e, [120, 120, 124], 0.10, 3 * e)
            for x in xs:
                t = x / cx
                yy = y - 11 * e * math.sin(math.pi * (0.12 + 0.80 * t))
                hoja.disco(x, yy, 4.0 * e, [118, 122, 130], 0.9, 1.2 * e)
                hoja.disco(x, yy - 1.2 * e, 1.7 * e, [214, 218, 224], 0.75, 1.4 * e)
            y += paso


_CACHE: OrderedDict = OrderedDict()


def hoja_digital(fondo, semilla: int = 1, escala: float = 1.0) -> np.ndarray:
    """Imagen uint8 (alto, ancho, 3) de una hoja sin escribir."""
    f = completar(fondo)
    clave = (json.dumps(f, sort_keys=True), int(semilla), round(float(escala), 4))
    if clave in _CACHE:
        _CACHE.move_to_end(clave)
        return _CACHE[clave]
    e, k, izq = float(escala), _angosta(f), _izquierda(f)
    ancho, alto = tamano_hoja(f)
    W, H = int(round(ancho * e)), int(round(alto * e))
    hoja = _Hoja(W, H, f["papel"], semilla, float(f["textura"]), e)
    fuerza, col, sep = float(f["fuerza"]), f["linea"], float(f["separacion"])
    x_ini = 0

    if f["edad"]:
        _envejecer(hoja, float(f["edad"]), semilla)
    if f["cuadro"]:
        c = float(f["cuadro"])
        y0 = _primera(f) + (0 if f["mayor"] else 4)
        x0 = izq - 35 if not f["mayor"] else izq
        for eje, inicio, tope in (("h", y0, alto), ("v", x0, ancho)):
            n = -int(inicio // c)
            while inicio + n * c < tope:
                p = (inicio + n * c) * e
                if p > 0.5:
                    if f["mayor"]:
                        g, a = (2.2, 1.55) if n % f["mayor"] == 0 else (1.5, 1.05) if f["medio"] and n % f["medio"] == 0 else (0.95, 0.72)
                    else:
                        g, a = 1.8, 1.0
                    getattr(hoja, eje)(p, col, fuerza * a, g)
                n += 1
    elif f["puntos"]:
        c = float(f["puntos"])
        y = (_primera(f) + 4) % c
        while y < alto - 20:
            x = izq % c
            while x < ancho - 10:
                if x > 14 and y > 14:
                    hoja.disco(x * e, y * e, 1.9 * e, col, fuerza, 1.4 * e)
                x += c
            y += c
    elif f["diseno"] in ("rayas", "universitario", "espiral", "amarillo", "cornell", "doble_raya", "envejecido_rayas"):
        lineas = _lineas_h(f, alto)
        tope = alto - 380 if f["cornell"] else alto
        for y in lineas:
            if y > tope:
                break
            hoja.h(y * e, col, fuerza, x0=x_ini)
            if f["doble_raya"]:
                hoja.h((y - sep * float(f["doble_raya"])) * e, col, fuerza * 0.62, 1.4)

    if f["encabezado"]:
        hoja.h(150 * e, col, fuerza * 1.15, 2.4)
    if f["banda"]:
        b = int(150 * e)
        hoja._mezcla(hoja.img[:b], [122, 64, 48], 0.93)
        hoja.img[:b] *= (1 + 0.04 * hoja.nube[:b])[..., None]
        for i in range(int(16 * e)):
            hoja.img[b + i] *= 0.80 + 0.20 * (i / (16 * e))
    if f["marco"]:
        for x in (150 * k, ancho - 100 * k):
            hoja.v(x * e, f["linea"], fuerza, 2.2, 90 * e, (alto - 90) * e)
        for y in (150, alto - 110):
            hoja.h(y * e, f["linea"], fuerza, 2.2, 90 * k * e, (ancho - 60 * k) * e)
    if f["margen"]:
        hoja.v(float(f["margen"]) * k * e, f["color_margen"], min(1.0, fuerza * 1.08))
        if f["doble"]:
            hoja.v((float(f["margen"]) * k + 11) * e, f["color_margen"], min(1.0, fuerza * 1.08))
    if f["cornell"]:
        hoja.h(214 * e, f["color_margen"], 0.72, 2.4)
        hoja.v(490 * k * e, f["color_margen"], 0.72, 2.4, 214 * e, (alto - 380) * e)
        hoja.h((alto - 380) * e, f["color_margen"], 0.72, 2.4)
    if f["orificios"]:
        _orificios(hoja, f["orificios"])

    _CACHE[clave] = out = hoja.terminada()
    while len(_CACHE) > 3:
        _CACHE.popitem(last=False)
    return out


# ------------------------------------------------------------------ fondos con fotografía
_FOTOS: OrderedDict = OrderedDict()


def tamano_foto(f) -> tuple:
    im = _abrir(f["imagen"])
    return im.shape[1], im.shape[0]


def _abrir(ruta) -> np.ndarray:
    ruta = str(ruta)
    p = Path(ruta)
    if not p.is_file():
        raise FileNotFoundError("No se encontró la fotografía de este fondo.")
    clave = (ruta, p.stat().st_mtime_ns)
    if clave in _FOTOS:
        _FOTOS.move_to_end(clave)
        return _FOTOS[clave]
    with Image.open(p) as im:
        im = ImageOps.exif_transpose(im).convert("RGB")
        k = LADO_FOTO / max(im.size)
        if k < 1:
            im = im.resize((round(im.width * k), round(im.height * k)), Image.Resampling.LANCZOS)
        a = np.asarray(im, np.uint8)
    _FOTOS[clave] = a
    while len(_FOTOS) > 2:
        _FOTOS.popitem(last=False)
    return a


def homografia(origen, destino) -> np.ndarray:
    """Matriz 3x3 que lleva cada punto de `origen` a su punto de `destino` (cuatro parejas)."""
    A, b = [], []
    for (x, y), (u, v) in zip(origen, destino):
        A.append([x, y, 1, 0, 0, 0, -u * x, -u * y]); b.append(u)
        A.append([0, 0, 0, x, y, 1, -v * x, -v * y]); b.append(v)
    try:
        c = np.linalg.solve(np.asarray(A, float), np.asarray(b, float))
    except np.linalg.LinAlgError as err:
        raise ValueError("El área marcada en la foto no forma un cuadrilátero válido.") from err
    return np.append(c, 1.0).reshape(3, 3)


class Proyeccion:
    """Pasa de la hoja plana a la imagen final y de regreso. En hojas digitales no cambia nada."""

    def __init__(self, matriz=None, tamano=(ANCHO, ALTO), escala=1.0):
        self.identidad = matriz is None
        self.tamano = tamano                       # (ancho, alto) de la imagen final
        self.escala = float(escala)
        m = np.eye(3) if matriz is None else np.asarray(matriz, float)
        self.m = np.diag([self.escala, self.escala, 1.0]) @ m
        self.inv = np.linalg.inv(self.m)

    @staticmethod
    def _aplica(m, pts):
        p = np.asarray(pts, np.float64).reshape(-1, 2)
        q = np.column_stack([p, np.ones(len(p))]) @ m.T
        return q[:, :2] / q[:, 2:3]

    def a_imagen(self, pts):
        return self._aplica(self.m, pts)

    def a_hoja(self, pts):
        return self._aplica(self.inv, pts)

    def escala_en(self, pts):
        """Cuánto se agranda o achica la escritura en cada punto."""
        p = np.asarray(pts, np.float64).reshape(-1, 2)
        if self.identidad:
            return np.full(len(p), self.escala)
        a, d = self.a_imagen(p), 1.0
        ux = self.a_imagen(p + [d, 0]) - a
        uy = self.a_imagen(p + [0, d]) - a
        return np.sqrt(np.abs(ux[:, 0] * uy[:, 1] - ux[:, 1] * uy[:, 0]))

    def trazo(self, t, escala_base):
        """Trazo de la hoja llevado a la imagen; el grosor sigue a la perspectiva."""
        q = t.copy()
        if self.identidad:
            q[:, :2] *= self.escala
            return q
        q[:, :2] = self.a_imagen(t[:, :2])
        q[:, 3] = t[:, 3] * (self.escala_en(t[:, :2]) / escala_base)
        return q


def proyeccion(fondo, escala: float = 1.0) -> Proyeccion:
    f = completar(fondo)
    if f["tipo"] == "digital":
        return Proyeccion(None, tuple(int(round(v * escala)) for v in tamano_hoja(f)), escala)
    w, h = tamano_foto(f)
    W, H = tamano_hoja(f)
    area = np.asarray(f["area"], float) * [w, h]
    m = homografia([(0, 0), (W, 0), (W, H), (0, H)], area)
    return Proyeccion(m, (int(round(w * escala)), int(round(h * escala))), escala)


def imagen_base(fondo, semilla: int, escala: float = 1.0):
    """(uint8 alto x ancho x 3, iluminación o None): la hoja o la foto antes de escribir."""
    f = completar(fondo)
    if f["tipo"] == "digital":
        return hoja_digital(f, semilla, escala), None
    foto = _abrir(f["imagen"])
    if abs(escala - 1) > 1e-3:
        im = Image.fromarray(foto).resize((int(round(foto.shape[1] * escala)), int(round(foto.shape[0] * escala))), Image.Resampling.LANCZOS)
        foto = np.asarray(im)
    return foto, iluminacion(foto)


def iluminacion(foto: np.ndarray) -> np.ndarray:
    """Qué tan iluminada está cada zona del papel (1 = la más clara), sin los renglones impresos."""
    gris = Image.fromarray(foto).convert("L")
    chico = gris.resize((max(8, gris.width // 16), max(8, gris.height // 16)), Image.Resampling.BOX)
    chico = chico.filter(ImageFilter.MaxFilter(5)).filter(ImageFilter.GaussianBlur(3))
    a = np.asarray(chico, np.float32)
    ref = max(60.0, float(np.percentile(a, 92)))
    a = np.clip(a / ref, 0.30, 1.12)
    return np.asarray(Image.fromarray(a).resize(gris.size, Image.Resampling.BICUBIC), np.float32)


def miniatura(fondo, ancho: int = 360, semilla: int = 3) -> Image.Image:
    f = completar(fondo)
    if f["tipo"] == "digital":
        # se dibuja a tamaño real y se reduce: así los renglones finos no desaparecen
        im = Image.fromarray(hoja_digital(f, semilla, 0.6))
    else:
        im = Image.fromarray(_abrir(f["imagen"]))
    return im.resize((ancho, max(1, round(ancho * im.height / im.width))), Image.Resampling.LANCZOS)


# ------------------------------------------------------------------ ayuda al crear una plantilla
def detectar_renglones(fondo) -> dict:
    """Busca los renglones impresos dentro del área marcada. Devuelve cuántos caben y a qué altura está el
    primero (fase), o {"encontrado": false} si la hoja no tiene rayas claras. Todo se calcula en el teléfono."""
    f = completar(fondo)
    if f["tipo"] != "foto":
        return {"encontrado": False}
    foto = _abrir(f["imagen"])
    h, w = foto.shape[:2]
    alto = 1100
    W, H = tamano_hoja(f)
    ancho = max(120, int(round(alto * W / H)))
    area = np.asarray(f["area"], float) * [w, h]
    m = homografia([(0, 0), (ancho, 0), (ancho, alto), (0, alto)], area).ravel()
    plano = Image.fromarray(foto).convert("L").transform((ancho, alto), Image.Transform.PERSPECTIVE, tuple(m[:8]),
                                                        resample=Image.Resampling.BILINEAR)
    a = np.asarray(plano, np.float32)
    suave = np.asarray(plano.filter(ImageFilter.GaussianBlur(9)), np.float32)
    detalle = np.clip(suave - a, -40, 40)
    # perfil por franjas: una foto algo curva no desalinea toda la suma
    franjas = np.array_split(detalle[:, int(0.08 * ancho):int(0.92 * ancho)], 6, axis=1)
    mejor = None
    acum = np.zeros(alto)
    for fr in franjas:
        p = np.median(fr, axis=1)
        p = p - np.convolve(p, np.ones(41) / 41, mode="same")
        c = np.correlate(p, p, mode="full")[alto - 1:]
        acum += c / (c[0] + 1e-6)
    lo, hi = 14, 130
    ac = acum / len(franjas)
    zona = ac[lo:hi]
    i = int(np.argmax(zona)) + lo
    if zona.max() < 0.16 or i in (lo, hi - 1):
        return {"encontrado": False}
    for div in (2, 3):                       # el doble del periodo también da pico
        j = i / div
        if j >= lo and ac[int(round(j)) - 1:int(round(j)) + 2].max() > 0.72 * ac[i]:
            i = int(round(j))
            break
    # periodo con precisión de fracción de píxel, usando un múltiplo lejano
    k = max(1, min(8, int(0.55 * alto / i)))
    v = ac[int(i * k - k):int(i * k + k) + 1]
    periodo = (int(i * k - k) + int(np.argmax(v))) / k if len(v) else float(i)
    p = np.median(detalle[:, int(0.15 * ancho):int(0.85 * ancho)], axis=1)
    fases = np.arange(0, periodo, 0.5)
    y = np.arange(int(alto / periodo))
    puntos = [np.interp(fa + y * periodo, np.arange(alto), p).mean() for fa in fases]
    fase = float(fases[int(np.argmax(puntos))])
    return {"encontrado": True, "renglones": round(alto / periodo, 3), "fase": round(fase / alto, 5),
            "confianza": round(float(zona.max()), 3)}
