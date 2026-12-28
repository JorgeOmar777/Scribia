"""Grafito y tintas: convierte el mapa de presión de la punta en material sobre el papel.

Grafito. El papel no es liso: tiene crestas y valles del tamaño de uno o dos píxeles. Con poca
presión la mina solo roza las crestas y quedan huecos blancos; al apretar, el grafito baja a los
valles y el trazo se cierra. Por eso el grano no es una textura pegada encima de una línea gris: sale
de comparar, píxel por píxel, la presión con la altura del papel. Encima van los grumos del
depósito, el polvo que se corre alrededor y un brillo muy leve donde el material quedó pulido.

Tintas (negro, azul, rojo). Son otro material: cubren parejo, con borde firme y pequeñas
variaciones de carga. No comparten parámetros con el grafito.

Los identificadores son «grafito:HB», «grafito:B», «grafito:2B», «grafito:4B», «grafito:mecanico»,
«tinta:negro», «tinta:azul» y «tinta:rojo».
"""
from __future__ import annotations

import numpy as np
from PIL import Image, ImageFilter

import trazos as T

PX_POR_MM = 1700 / 215.9      # la hoja mide 1700 px de ancho y representa una carta (215.9 mm)
LADO = 1024                    # tamaño de la loseta de papel

# ancho: mm de la huella.  tono: color del grafito puro.  carga: cuánto cubre el depósito.
# cierre: con cuánta presión se llenan los valles.  suave: paso gradual entre cresta y valle.
# borde: forma de la punta.  veta/bisel: ver trazos.rasterizar.  polvo: grafito corrido alrededor.
# grumo: irregularidad del depósito.  brillo: reflejo donde se pulió.  presion: fuerza media de la mano.
GRAFITOS = {
    "HB": dict(nombre="HB", ancho=0.58, tono=(80, 81, 85), carga=1.90, cierre=1.98, suave=1.00, borde=2.3,
               veta=0.12, bisel=0.14, polvo=0.022, grumo=0.15, brillo=0.55, presion=0.72),
    "B": dict(nombre="B", ancho=0.63, tono=(67, 68, 72), carga=2.10, cierre=2.02, suave=0.98, borde=2.2,
              veta=0.13, bisel=0.15, polvo=0.030, grumo=0.17, brillo=0.65, presion=0.72),
    "2B": dict(nombre="2B", ancho=0.70, tono=(54, 55, 59), carga=2.35, cierre=2.06, suave=0.96, borde=2.1,
               veta=0.14, bisel=0.17, polvo=0.042, grumo=0.19, brillo=0.80, presion=0.72),
    "4B": dict(nombre="4B", ancho=0.86, tono=(40, 41, 44), carga=2.75, cierre=2.08, suave=0.92, borde=1.9,
               veta=0.16, bisel=0.20, polvo=0.062, grumo=0.23, brillo=1.00, presion=0.72),
    "mecanico": dict(nombre="Lápiz mecánico", ancho=0.47, tono=(74, 75, 79), carga=2.15, cierre=2.15, suave=0.92,
                     borde=3.4, veta=0.06, bisel=0.04, polvo=0.010, grumo=0.10, brillo=0.45, presion=0.74),
}

# color: tinta plena.  cubre: opacidad.  borde: qué tan marcado es el canto.  carga: variación a lo largo.
TINTAS = {
    "negro": dict(nombre="Negro", ancho=0.52, color=(27, 27, 31), cubre=0.95, borde=5.0, carga=0.07),
    "azul": dict(nombre="Azul", ancho=0.52, color=(29, 52, 152), cubre=0.92, borde=5.0, carga=0.10),
    "rojo": dict(nombre="Rojo", ancho=0.52, color=(193, 32, 40), cubre=0.91, borde=5.0, carga=0.10),
}
PREDETERMINADA = "grafito:HB"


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
    if clase == "tinta" and nombre in TINTAS:
        return v
    raise ValueError(f"Tinta desconocida: {ident!r}")


def es_grafito(ident: str) -> bool:
    return normalizar_id(ident).startswith("grafito:")


def datos(ident: str) -> dict:
    clase, nombre = normalizar_id(ident).split(":")
    return GRAFITOS[nombre] if clase == "grafito" else TINTAS[nombre]


def presion_base(ident: str) -> float:
    return float(datos(ident).get("presion", 0.80))


def radio_px(ident: str, escala: float = 1.0) -> float:
    """Medio ancho de la huella en píxeles de la hoja."""
    return 0.5 * datos(ident)["ancho"] * PX_POR_MM * 1.18 * escala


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


def _papel():
    """Capas de la loseta: diente (altura 0..1 repartida parejo), fino, medio y amplio."""
    if not _PAPEL:
        rng = np.random.default_rng(20261228)
        alto = (0.80 * _filtrado(rng, 0.45) + 0.62 * _filtrado(rng, 0.85) + 0.30 * _filtrado(rng, 1.7)
                + 0.16 * _filtrado(rng, 3.0, 0.7) + 0.14 * _filtrado(rng, 0.7, 2.8))
        orden = np.empty(LADO * LADO, np.float32)
        orden[np.argsort(alto, axis=None)] = np.linspace(0, 1, LADO * LADO, dtype=np.float32)
        _PAPEL["diente"] = orden.reshape(LADO, LADO)
        _PAPEL["fino"] = _filtrado(rng, 0.55)
        _PAPEL["medio"] = _filtrado(rng, 4.5)
        _PAPEL["amplio"] = _filtrado(rng, 26.0)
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


def _desenfocar(m: np.ndarray, sigma: float) -> np.ndarray:
    im = Image.fromarray(np.clip(m * 200, 0, 255).astype(np.uint8))
    return np.asarray(im.filter(ImageFilter.GaussianBlur(float(sigma))), np.float32) / 200.0


def _correr(a: np.ndarray, dx: int, dy: int) -> np.ndarray:
    """Desplaza una imagen sin que un borde aparezca en el contrario."""
    b = np.pad(a, ((max(dy, 0), max(-dy, 0)), (max(dx, 0), max(-dx, 0))), mode="edge")
    return b[max(-dy, 0):max(-dy, 0) + a.shape[0], max(-dx, 0):max(-dx, 0) + a.shape[1]]


def _optica(d: np.ndarray) -> np.ndarray:
    """Un lente nunca separa del todo dos píxeles vecinos: mezcla leve de cada punto con los de al lado."""
    a, b = 0.82, 0.09
    v = a * d
    v[1:] += b * d[:-1]
    v[:-1] += b * d[1:]
    h = a * v
    h[:, 1:] += b * v[:, :-1]
    h[:, :-1] += b * v[:, 1:]
    return h


# ------------------------------------------------------------------ materiales
def deposito_grafito(P: np.ndarray, perfil: dict, origen, semilla: int, escala: float = 1.0):
    """(cobertura 0..1, color por píxel en 0..255) del grafito que deja el mapa de presión P."""
    forma = P.shape
    diente = zona_papel("diente", forma, origen, semilla)
    fino = zona_papel("fino", forma, origen, semilla + 1)
    medio = zona_papel("medio", forma, origen, semilla + 2)
    amplio = zona_papel("amplio", forma, origen, semilla + 3)

    p = P * (1.0 + 0.055 * amplio + 0.050 * medio)
    # cuánto del relieve alcanza a tocar la mina: poca presión = solo crestas
    alcance = perfil["cierre"] * np.power(np.clip(p, 0, 1.4), 0.92)
    toca = np.clip((diente - (1.0 - alcance)) / perfil["suave"], 0.0, 1.0)
    d = toca * (0.34 + 0.76 * np.clip(p, 0, 1.25)) * np.clip(1.0 + perfil["grumo"] * fino, 0.35, 1.7)
    d *= P > 0.004
    d = _optica(d)

    if perfil["polvo"] > 0:
        # grafito corrido por la mano: un velo casi invisible, algo más hacia la derecha y abajo
        halo = _desenfocar(P, 2.6 * escala)
        halo2 = _desenfocar(P, 7.0 * escala)
        halo2 = _correr(halo2, int(round(2 * escala)), int(round(escala)))
        velo = perfil["polvo"] * (0.85 * halo + 1.1 * halo2) * (0.45 + 0.85 * diente) * np.clip(1 + 0.45 * medio, 0.2, 2)
        d = np.maximum(d, velo) + 0.35 * np.minimum(d, velo)

    cobertura = 1.0 - np.exp(-perfil["carga"] * d)
    # el depósito pulido refleja un poco; la luz entra por arriba a la izquierda
    pulido = np.clip((d - 0.66) / 0.42, 0.0, 1.0)
    relieve = diente - zona_papel("diente", forma, (origen[0] - 1, origen[1] - 1), semilla)
    claro = perfil["brillo"] * pulido * (8.0 + 9.0 * np.clip(medio * 0.6 + 0.4 * amplio, -0.8, 1.6) + 6.0 * np.clip(fino, 0, 2.5))
    luz = claro + 11.0 * relieve * cobertura + 5.5 * fino - 4.0 * medio
    tono = np.asarray(perfil["tono"], np.float32)
    color = tono[None, None, :] + luz[..., None] * np.array([1.0, 1.0, 1.03], np.float32)
    return cobertura, color


def deposito_tinta(P: np.ndarray, perfil: dict, origen, semilla: int, escala: float = 1.0):
    """(cobertura, color) de una tinta de bolígrafo: canto firme, carga que varía poco."""
    forma = P.shape
    diente = zona_papel("diente", forma, origen, semilla)
    medio = zona_papel("medio", forma, origen, semilla + 2)
    amplio = zona_papel("amplio", forma, origen, semilla + 3)
    nucleo = np.clip((P - 0.10 - 0.05 * (diente - 0.5)) / 0.22, 0.0, 1.0)
    nucleo = nucleo * nucleo * (3 - 2 * nucleo)
    carga = 1.0 - perfil["carga"] * np.clip(0.75 - P, 0, 0.6) - 0.030 * medio - 0.025 * amplio
    cobertura = np.clip(nucleo * perfil["cubre"] * carga, 0.0, 1.0)
    acumulada = np.clip((P - 0.86) / 0.3, 0, 1)          # donde la punta se apoya, un poco más oscura
    color = np.asarray(perfil["color"], np.float32)[None, None, :] * (1.0 - 0.16 * acumulada[..., None])
    return cobertura, color + 2.0 * medio[..., None]


def aplicar(base: np.ndarray, grupos, origen=(0, 0), semilla: int = 1, escala: float = 1.0, luz=None) -> np.ndarray:
    """Escribe sobre `base` (float32, alto x ancho x 3, 0..255) y la devuelve.

    grupos: lista de (identificador de tinta, trazos, semillas, lados). `luz`: iluminación relativa de
    una fotografía (1 = plena); la escritura se oscurece igual que el papel que tiene debajo.
    """
    H, W = base.shape[:2]
    for ident, trs, sems, *resto in grupos:
        if not trs:
            continue
        ident = normalizar_id(ident)
        perfil = datos(ident)
        grafito = ident.startswith("grafito:")
        r = radio_px(ident, escala)
        P = T.rasterizar(trs, (H, W), origen, r, borde=perfil["borde"], veta=perfil.get("veta", 0.0),
                         bisel=perfil.get("bisel", 0.0), semillas=sems, lados=resto[0] if resto else None)
        ys = np.flatnonzero(P.any(axis=1))
        if len(ys) == 0:
            continue
        xs = np.flatnonzero(P.any(axis=0))
        m = int(24 * escala) if grafito else 1
        y0, y1 = max(0, ys[0] - m), min(H, ys[-1] + 1 + m)
        x0, x1 = max(0, xs[0] - m), min(W, xs[-1] + 1 + m)
        f = deposito_grafito if grafito else deposito_tinta
        cob, color = f(P[y0:y1, x0:x1], perfil, (origen[0] + x0, origen[1] + y0), semilla, escala)
        if luz is not None:
            color = color * luz[y0:y1, x0:x1, None]
        zona = base[y0:y1, x0:x1]
        base[y0:y1, x0:x1] = zona + (color - zona) * cob[..., None]
    return base
