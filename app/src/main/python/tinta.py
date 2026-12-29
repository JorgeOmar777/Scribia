"""Grafito y tintas: qué puntas hay y cómo escribe cada una sobre el papel.

Grafito («Real»). El papel no es liso: tiene crestas y valles del tamaño de uno o dos píxeles. Con poca
presión la mina solo roza las crestas y quedan huecos blancos; al apretar, el grafito baja a los
valles y el trazo se cierra. Por eso el grano no es una textura pegada encima de una línea gris: sale
de comparar, píxel por píxel, la presión con la altura del papel. Encima van los grumos del
depósito, el polvo que se corre alrededor y un brillo muy leve donde el material quedó pulido. Los
grados van de 2H a 6B: cada uno es más ancho, oscuro y blando que el anterior.

Tinta («Digital»). Es otro material: cubre parejo, con borde firme y pequeñas variaciones de carga. No
comparte parámetros con el grafito y acepta cualquier color.

Identificadores: «grafito:2H» … «grafito:6B», «grafito:mecanico», «tinta:negro», «tinta:azul»… y
«tinta:#1D8F6E» para un color elegido por la persona.

Quien pinta es el núcleo nativo (cpp/tinta.c); aquí se le describe la punta y se le entregan los trazos.
"""
from __future__ import annotations

import re

import numpy as np

import nativo as N

PX_POR_MM = 1700 / 215.9      # la hoja mide 1700 px de ancho y representa una carta (215.9 mm)
LADO = 1024                    # tamaño de la loseta de papel

# ancho: mm de la huella.  tono: color del grafito puro.  carga: cuánto cubre el depósito.
# cierre: con cuánta presión se llenan los valles.  suave: paso gradual entre cresta y valle.
# borde: forma de la punta.  veta/bisel: rayitas y punta inclinada.  polvo: grafito corrido alrededor.
# grumo: irregularidad del depósito.  brillo: reflejo donde se pulió.  presion: fuerza media de la mano.
_COLUMNAS = ("ancho", "tono", "carga", "cierre", "suave", "borde", "veta", "bisel", "polvo", "grumo", "brillo")
_GRADOS = {
    "2H": (0.47, (116, 117, 121), 1.18, 1.70, 1.07, 2.6, 0.09, 0.09, 0.006, 0.11, 0.25),
    "H":  (0.52, (98, 99, 103), 1.52, 1.86, 1.03, 2.45, 0.105, 0.115, 0.013, 0.13, 0.40),
    "HB": (0.58, (80, 81, 85), 1.90, 1.98, 1.00, 2.3, 0.12, 0.14, 0.022, 0.15, 0.55),
    "B":  (0.63, (67, 68, 72), 2.10, 2.02, 0.98, 2.2, 0.13, 0.15, 0.030, 0.17, 0.65),
    "2B": (0.70, (54, 55, 59), 2.35, 2.06, 0.96, 2.1, 0.14, 0.17, 0.042, 0.19, 0.80),
    "3B": (0.78, (47, 48, 51), 2.55, 2.07, 0.94, 2.0, 0.15, 0.185, 0.052, 0.21, 0.90),
    "4B": (0.86, (40, 41, 44), 2.75, 2.08, 0.92, 1.9, 0.16, 0.20, 0.062, 0.23, 1.00),
    "5B": (0.97, (34, 35, 38), 2.95, 2.10, 0.89, 1.8, 0.175, 0.215, 0.074, 0.25, 1.06),
    "6B": (1.10, (28, 29, 32), 3.20, 2.12, 0.86, 1.7, 0.19, 0.23, 0.088, 0.275, 1.12),
}
GRAFITOS = {k: dict(zip(_COLUMNAS, v), nombre=k, presion=0.72) for k, v in _GRADOS.items()}
GRAFITOS["mecanico"] = dict(nombre="Lápiz mecánico", ancho=0.47, tono=(74, 75, 79), carga=2.15, cierre=2.15, suave=0.92,
                            borde=3.4, veta=0.06, bisel=0.04, polvo=0.010, grumo=0.10, brillo=0.45, presion=0.74)

# color: tinta plena.  cubre: opacidad.  borde: qué tan marcado es el canto.  carga: variación a lo largo.
_TINTA = dict(ancho=0.52, cubre=0.92, borde=5.0, carga=0.09)
TINTAS = {
    "negro": dict(_TINTA, nombre="Negro", color=(27, 27, 31), cubre=0.95, carga=0.07),
    "azul": dict(_TINTA, nombre="Azul", color=(29, 52, 152), carga=0.10),
    "rojo": dict(_TINTA, nombre="Rojo", color=(193, 32, 40), cubre=0.91, carga=0.10),
    "verde": dict(_TINTA, nombre="Verde", color=(24, 116, 74)),
    "turquesa": dict(_TINTA, nombre="Turquesa", color=(0, 124, 140)),
    "celeste": dict(_TINTA, nombre="Celeste", color=(38, 132, 204)),
    "morado": dict(_TINTA, nombre="Morado", color=(104, 58, 160)),
    "rosa": dict(_TINTA, nombre="Rosa", color=(206, 52, 122)),
    "naranja": dict(_TINTA, nombre="Naranja", color=(222, 104, 22)),
    "cafe": dict(_TINTA, nombre="Café", color=(112, 70, 44)),
    "gris": dict(_TINTA, nombre="Gris", color=(98, 104, 114)),
}
PREDETERMINADA = "grafito:HB"
_HEX = re.compile(r"#[0-9A-F]{6}")


def normalizar_id(ident) -> str:
    """Acepta los identificadores nuevos y los nombres de versiones anteriores («negro», «lapiz»)."""
    v = str(ident or "").strip()
    if v in ("lapiz", "lápiz", "grafito"):
        return PREDETERMINADA
    if v in TINTAS:
        return "tinta:" + v
    clase, _, nombre = v.partition(":")
    if clase == "grafito" and nombre in GRAFITOS:
        return v
    if clase == "tinta":
        if nombre in TINTAS:
            return v
        if _HEX.fullmatch(nombre.upper()):
            return "tinta:" + nombre.upper()
    raise ValueError(f"Tinta desconocida: {ident!r}")


def es_grafito(ident: str) -> bool:
    return normalizar_id(ident).startswith("grafito:")


def datos(ident: str) -> dict:
    clase, nombre = normalizar_id(ident).split(":")
    if clase == "grafito":
        return GRAFITOS[nombre]
    if nombre[0] == "#":
        return dict(_TINTA, nombre=nombre, color=tuple(int(nombre[i:i + 2], 16) for i in (1, 3, 5)))
    return TINTAS[nombre]


def presion_base(ident: str) -> float:
    return float(datos(ident).get("presion", 0.80))


def radio_px(ident: str, escala: float = 1.0) -> float:
    """Medio ancho de la huella en píxeles de la hoja."""
    return 0.5 * datos(ident)["ancho"] * PX_POR_MM * 1.18 * escala


def perfil_nativo(ident: str, escala: float = 1.0) -> np.ndarray:
    """La punta descrita con números, en el orden que espera cpp/tinta.h."""
    f, g = datos(ident), es_grafito(ident)
    return np.array([1.0 if g else 0.0, radio_px(ident, escala), *f["tono" if g else "color"], f["carga"], f["borde"], f.get("cubre", 1.0),
                     f.get("cierre", 1.0), f.get("suave", 1.0), f.get("veta", 0.0), f.get("bisel", 0.0), f.get("polvo", 0.0), f.get("grumo", 0.0),
                     f.get("brillo", 0.0)], np.float32)


# ------------------------------------------------------------------ el papel
_PAPEL: dict = {}


def _filtrado(rng, sx, sy=None):
    """Ruido gaussiano que se repite sin costura, con mancha de sx por sy píxeles (media 0, desv. 1)."""
    sy = sx if sy is None else sy
    f = np.fft.rfft2(rng.normal(0, 1, (LADO, LADO)).astype(np.float32))
    ky = np.fft.fftfreq(LADO)[:, None]
    kx = np.fft.rfftfreq(LADO)[None]
    f *= np.exp(-2 * (np.pi ** 2) * ((kx * sx) ** 2 + (ky * sy) ** 2))
    v = np.fft.irfft2(f, s=(LADO, LADO)).astype(np.float32)
    v -= v.mean()
    return v / (v.std() + 1e-9)


_VETAS = None


def _vetas():
    """Ruido alargado: rayitas que dejan las asperezas de la punta a lo largo del recorrido."""
    global _VETAS
    if _VETAS is None:
        rng = np.random.default_rng(90210)
        v = rng.normal(0, 1, (256, 64))
        v = np.repeat(v, 1, axis=0)
        # se interpola a lo largo del recorrido (eje 1) para que cada rayita dure varios píxeles
        x = np.arange(256) / 4.0
        i = x.astype(int)
        f = (x - i)
        f = f * f * (3 - 2 * f)
        w = v[:, i % 64] * (1 - f) + v[:, (i + 1) % 64] * f
        _VETAS = np.clip(w, -2.2, 2.2).astype(np.float32)
    return _VETAS


def _papel():
    """Capas de la loseta: diente (altura 0..1 repartida parejo), fino, medio y amplio. Al crearlas se le dan al núcleo."""
    if not _PAPEL:
        rng = np.random.default_rng(20261228)
        alto = (0.80 * _filtrado(rng, 0.45) + 0.62 * _filtrado(rng, 0.85) + 0.30 * _filtrado(rng, 1.7)
                + 0.16 * _filtrado(rng, 3.0, 0.7) + 0.14 * _filtrado(rng, 0.7, 2.8))
        orden = np.empty(LADO * LADO, np.float32)
        orden[np.argsort(alto, axis=None)] = np.linspace(0, 1, LADO * LADO, dtype=np.float32)
        capas = {"diente": orden.reshape(LADO, LADO), "fino": _filtrado(rng, 0.55), "medio": _filtrado(rng, 4.5), "amplio": _filtrado(rng, 26.0)}
        capas = {k: np.ascontiguousarray(v, np.float32) for k, v in capas.items()}
        if not N.funcion("tf_papel")(*(N.flotantes(capas[k]) for k in ("diente", "fino", "medio", "amplio")), N.flotantes(np.ascontiguousarray(_vetas(), np.float32))):
            raise MemoryError("No hay memoria para preparar el papel.")
        _PAPEL.update(capas)
    return _PAPEL


def zona_papel(capa: str, forma, origen, semilla: int) -> np.ndarray:
    """Recorte de la loseta para una región de la hoja. La misma semilla da siempre el mismo papel."""
    v = _papel()[capa]
    h = (int(semilla) * 2654435761) & 0xFFFFFFFF
    oy, ox = h % LADO, (h >> 12) % LADO
    filas = (np.arange(forma[0]) + origen[1] + oy) % LADO
    cols = (np.arange(forma[1]) + origen[0] + ox) % LADO
    if h & 1:
        filas = LADO - 1 - filas
    if h & 2:
        cols = LADO - 1 - cols
    return v[np.ix_(filas, cols)]


# ------------------------------------------------------------------ escribir
def material(trazos, semillas, lados, ident: str, forma, origen=(0, 0), semilla: int = 1, escala: float = 1.0):
    """(cobertura 0..1, color 0..255 por píxel) de unos trazos sueltos, sin papel debajo."""
    _papel()
    H, W = int(forma[0]), int(forma[1])
    cob, color = np.zeros((H, W), np.float32), np.zeros((H, W, 3), np.float32)
    if trazos:
        pts, n, s, l = N.juntar(trazos, semillas, lados)
        f = perfil_nativo(ident, escala)
        if not N.funcion("tf_material")(N.flotantes(pts), n.ctypes.data_as(N._I), s.ctypes.data_as(N._I), l.ctypes.data_as(N._B), len(n), N.flotantes(f), W, H,
                                        int(origen[0]), int(origen[1]), int(semilla) & 0xFFFFFFFF, float(escala), N.flotantes(cob), N.flotantes(color)):
            raise MemoryError("No hay memoria para pintar la hoja.")
    return cob, color


def aplicar(base: np.ndarray, grupos, origen=(0, 0), semilla: int = 1, escala: float = 1.0, luz=None) -> np.ndarray:
    """Escribe sobre `base` (float32, alto x ancho x 3, 0..255) y la devuelve.

    grupos: lista de (identificador de tinta, trazos, semillas, lados). `luz`: iluminación relativa de
    una fotografía (1 = plena); la escritura se oscurece igual que el papel que tiene debajo.
    """
    _papel()
    H, W = base.shape[:2]
    assert base.dtype == np.float32 and base.flags.c_contiguous
    if luz is not None:
        luz = np.ascontiguousarray(luz, np.float32)
    for ident, trs, sems, *resto in grupos:
        if not trs:
            continue
        pts, n, s, l = N.juntar(trs, sems, resto[0] if resto else None)
        f = perfil_nativo(ident, escala)
        if not N.funcion("tf_aplicar_f32")(N.flotantes(base), W, H, int(origen[0]), int(origen[1]), N.flotantes(pts), n.ctypes.data_as(N._I), s.ctypes.data_as(N._I),
                                           l.ctypes.data_as(N._B), len(n), N.flotantes(f), int(semilla) & 0xFFFFFFFF, float(escala),
                                           None if luz is None else N.flotantes(luz)):
            raise MemoryError("No hay memoria para pintar la hoja.")
    return base
