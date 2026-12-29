"""Convierte las muestras PNG de Ian y Jorge en trazos vectoriales (línea central + grosor).

Los PNG originales (tools/muestras_originales) no se tocan. El resultado (glyphs/trazos.json) permite que el motor dibuje
esas letras con presión, dirección y grosor de lápiz, igual que las tipografías que crea la persona.

Solo se usa en el equipo de desarrollo (necesita scikit-image, scipy y opencv):

    python tools/vectorizar_tipografias.py            # las dos tipografías incluidas
    python tools/vectorizar_tipografias.py Jorge      # solo una
"""
from __future__ import annotations

import json
import math
import sys
from pathlib import Path

import cv2
import numpy as np
from PIL import Image
from scipy.interpolate import CubicSpline
from scipy.ndimage import distance_transform_edt, gaussian_filter1d, label
from skimage.morphology import skeletonize

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "app/src/main/python"))
from vectorizar import _grafo, _largo, _limpiar_cruces, _orientar, _recortar, _remuestrear, _simplificar, _trazos  # noqa: E402  (los mismos que usa la app)

ORIGEN = Path(__file__).resolve().parent / "muestras_originales"          # no se empaquetan en la app
RAIZ = Path(__file__).resolve().parents[1] / "app/src/main/python/tipografias"
K = 4          # ampliación previa al esqueleto
PASO = 1.6     # separación de los puntos finales (px de la muestra original)
CON_OJO = {"lower_" + c for c in "abdegopq"} | {"digit_0", "digit_6", "digit_9", "upper_D", "upper_O", "upper_Q"}


def _ojos_tapados(zona, dist, tipico):
    """Con plumón grueso el ojo de una «a» o una «e» queda relleno. Donde la tinta es mucho más ancha
    que el trazo, la punta recorrió el contorno que está a un radio del borde: ese es el lazo."""
    nucleo = dist > 1.62 * tipico
    if not nucleo.any():
        return []
    ancho = dist >= 1.12 * tipico
    comp, n = label(ancho, structure=np.ones((3, 3)))
    lazos = []
    for i in range(1, n + 1):
        z = comp == i
        if not (z & nucleo).any():
            continue
        # sin las colas que siguen al trazo normal
        z = cv2.morphologyEx(z.astype(np.uint8), cv2.MORPH_OPEN, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (5, 5))) > 0
        cs, _ = cv2.findContours(z.astype(np.uint8), cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_NONE)
        for c in cs:
            c = c[:, 0, ::-1].astype(float)
            if _largo(np.vstack([c, c[:1]])) > 3.6 * tipico:
                lazos.append((z, np.vstack([c, c[:1]])))
    return lazos


def _tiene_hueco(zona):
    _, n = label(~np.pad(zona, 1))
    return n > 1


def vectorizar(m: np.ndarray, tipico: float, con_ojo: bool = False):
    """uint8 (alto, ancho) -> lista de trazos [(x, y, radio)] en px de la muestra original.
    `tipico`: radio habitual del plumón de esa tipografía (px de la muestra)."""
    pad = 6
    a = np.pad(m, pad)
    g = cv2.resize(a, None, fx=K, fy=K, interpolation=cv2.INTER_CUBIC)
    g = cv2.GaussianBlur(g, (0, 0), 1.4)
    b = g > 127
    # poros de un par de píxeles no son huecos de la letra
    huecos, n = label(~b)
    for i in range(1, n + 1):
        zona = huecos == i
        if zona.sum() < 14:
            b[zona] = True
    comp, n = label(b, structure=np.ones((3, 3)))
    salida = []
    tip = tipico * K
    for i in range(1, n + 1):
        zona = comp == i
        if zona.sum() < 30:
            continue
        dist = distance_transform_edt(zona)
        esq = skeletonize(zona)
        rmax = float(dist.max())
        centros, aristas, lazos, aislados = _grafo(esq)
        centros, aristas = _simplificar(centros, aristas, dist, min(tip, rmax))
        trazos, radio = _trazos(centros, aristas, dist)
        trazos += [(l, [], True) for l in lazos]
        largo = sum(_largo(t[0]) for t in trazos)
        if largo < 1.3 * rmax:        # un punto
            y, x = np.unravel_index(int(np.argmax(dist)), dist.shape)
            ys, xs = np.nonzero(zona)
            dx = max(1.0, (xs.max() - xs.min()) / 2 - rmax * 0.8)
            dy = max(0.5, (ys.max() - ys.min()) / 2 - rmax * 0.8)
            salida.append((np.array([[y - dy, x - dx], [y, x], [y + dy, x + dx]], float), np.full(3, rmax * 0.92)))
            continue
        ojos = (_ojos_tapados(zona, dist, tip)
                if con_ojo and tipico > 3 and largo > 3.0 * rmax and not _tiene_hueco(zona) else [])
        for z, contorno in ojos:
            nuevos = []
            for pts, cruces, cerrado in trazos:
                partes = _recortar(pts, z)
                if len(partes) == 1 and len(partes[0]) == len(pts):
                    nuevos.append((pts, cruces, cerrado))
                else:
                    nuevos += [(q, [], False) for q in partes]
            trazos = nuevos
        trazos += [(c, [], True) for _, c in ojos]
        for pts, cruces, cerrado in trazos:
            if len(pts) < 3:
                continue
            pts = _limpiar_cruces(pts, cruces, centros, radio)
            if cerrado and np.hypot(*(pts[0] - pts[-1])) > 0.5:
                pts = np.vstack([pts, pts[:1]])
            pts = _orientar(pts, cerrado)
            yy = np.clip(np.round(pts[:, 0]).astype(int), 0, dist.shape[0] - 1)
            xx = np.clip(np.round(pts[:, 1]).astype(int), 0, dist.shape[1] - 1)
            rad = dist[yy, xx].astype(float)
            pts, rad = _remuestrear(pts, rad, 1.0, cerrado)
            modo = "wrap" if cerrado else "nearest"
            sig = 0.55 * float(np.median(rad))
            if len(pts) > 5:
                q = pts[:-1] if cerrado else pts
                ini, fin = pts[0].copy(), pts[-1].copy()
                q = np.stack([gaussian_filter1d(q[:, k], sig, mode=modo) for k in (0, 1)], 1)
                pts = np.vstack([q, q[:1]]) if cerrado else q
                if not cerrado:       # los extremos no se encogen
                    pts[0], pts[-1] = ini, fin
            rad = gaussian_filter1d(rad, max(2.0, 1.2 * sig), mode="nearest")
            # la distancia del esqueleto crece en los cruces: se limita al grosor típico del trazo
            rad = np.minimum(rad, min(np.median(rad) * 1.25, 1.35 * tip))
            pts, rad = _remuestrear(pts, rad, PASO * K, cerrado)
            salida.append((pts, rad))
    res = []
    for pts, rad in salida:
        res.append(np.column_stack([pts[:, 1] / K - pad + (1 - K) / (2 * K) + 0.5,
                                    pts[:, 0] / K - pad + (1 - K) / (2 * K) + 0.5, rad / K]))
    # orden: de izquierda a derecha, los puntitos y rayas al final
    res.sort(key=lambda t: (len(t) <= 3, round(float(t[:, 0].min()) / 14), float(t[0, 1])))
    return res


# ------------------------------------------------------------------ retoques
# Muestras donde el plumón grueso tapó el ojo o un rasgo entero, y la línea central sola ya no se lee.
# Se vuelven a trazar sobre el original (px de la muestra): (signo, número) -> recorridos.
RETOQUES = {
    "Ian": {
        ("lower_r", 4): [[(7.9, 17.1), (7.4, 34.5), (7.4, 51.2), (8.8, 60.7)], [(8.4, 36.5), (12.0, 26.8), (16.2, 18.2), (22.0, 10.6)]],
        ("lower_e", 3): [[(20.5, 18.2), (31.5, 17.6), (40.0, 12.6), (40.4, 6.6), (34.5, 3.4), (25.4, 4.8), (16.1, 11.4), (9.5, 20.4), (8.9, 28.8),
                          (13.2, 35.2), (22.7, 37.3), (32.2, 35.2), (39.8, 29.9), (46.0, 26.5)]],
        ("lower_e", 4): [[(24.0, 19.6), (36.2, 18.8), (44.6, 13.4), (44.9, 7.2), (38.1, 3.8), (27.9, 6.6), (16.7, 15.8), (8.9, 26.9), (8.5, 36.2),
                          (16.7, 41.4), (31.6, 41.6), (39.9, 38.1), (44.0, 31.0)]],
        ("lower_g", 2): [[(40.0, 8.0), (28.0, 5.6), (16.4, 9.8), (10.2, 17.2), (15.6, 22.4), (26.6, 20.6), (35.4, 15.4), (40.4, 8.6), (45.4, 15.6),
                          (48.6, 30.0), (45.0, 43.0), (32.0, 48.2), (18.0, 45.4), (8.0, 38.6)]],
        ("lower_g", 3): [[(37.6, 7.2), (23.4, 8.8), (12.8, 14.6), (11.2, 21.0), (19.0, 23.4), (30.4, 19.4), (38.4, 9.6), (45.2, 20.8), (47.0, 33.1),
                          (42.4, 45.5), (31.0, 51.8), (18.6, 48.7), (10.4, 41.4), (6.2, 33.1)]],
        ("lower_g", 5): [[(36.8, 6.4), (25.2, 4.6), (14.4, 7.4), (12.2, 14.8), (18.8, 19.4), (30.0, 16.8), (37.2, 8.6), (43.0, 21.6), (43.6, 34.2),
                          (38.0, 43.6), (26.6, 46.9), (14.2, 42.7), (7.2, 35.5)]],
        ("digit_3", 3): [[(11.4, 10.0), (26.2, 8.6), (39.5, 6.2), (33.0, 14.6), (21.0, 21.6), (35.0, 22.4), (44.0, 30.9), (47.1, 44.0), (42.8, 55.9),
                          (28.6, 61.9), (13.1, 58.3), (8.8, 51.2), (10.2, 44.7)]],
        ("lower_s", 2): [[(29.4, 8.4), (21.0, 9.6), (12.4, 13.6), (11.8, 17.6), (17.9, 19.2), (24.4, 25.0), (27.1, 35.1), (24.8, 47.3), (16.8, 53.0), (9.7, 49.6), (8.2, 41.4)]],
        ("lower_s", 3): [[(34.6, 7.1), (25.3, 7.4), (16.0, 8.8), (15.4, 13.2), (23.6, 14.4), (30.1, 20.0), (33.1, 29.1), (29.6, 37.2), (19.9, 40.9), (11.8, 38.0), (7.3, 29.4)]],
        ("lower_s", 4): [[(38.8, 6.6), (25.9, 8.4), (14.8, 11.0), (14.4, 15.4), (23.3, 16.4), (29.7, 22.0), (31.7, 29.3), (28.4, 37.6), (19.3, 41.6), (12.1, 38.8), (7.8, 33.4)]],
        ("gt", 5): [[(14.7, 10.2), (20.1, 7.6), (39.8, 6.6), (42.6, 8.2), (40.4, 11.4), (28.0, 25.9), (17.8, 34.4)]],
    },
    "Jorge": {
        ("comma", 3): [[(24.0, 9.4), (16.0, 14.0), (8.0, 11.4), (9.0, 5.6), (17.0, 4.4), (24.6, 8.4), (22.0, 17.0), (15.0, 27.0), (4.6, 38.8)]],
        ("comma", 5): [[(25.0, 10.8), (16.0, 15.0), (7.6, 12.2), (9.0, 6.2), (18.0, 5.0), (25.8, 9.6), (22.0, 19.0), (14.5, 29.0), (4.6, 39.2)]],
    },
}
# Esta «a» salió tan aplastada que parece una virgulilla: se le devuelve la altura de las otras cuatro.
ESTIRAR = {"Ian": {("lower_a", 4): 1.55}}
# El punto de esta «i» quedó tan tenue que no llegó al esqueleto.
PUNTOS = {"Jorge": {("lower_i", 5): (8.2, 1.6)}}
# Jorge cierra el 6 con un rizo tan chico que, al tamaño de una tarea, el número parece una C: se abre
# hasta esta parte de su altura sin cambiar el resto del trazo.
LAZO_DEL_SEIS = {"Jorge": (0.33, 0.35, 0.36, 0.39, 0.37)}


def _curva(puntos, radio):
    p = np.array(puntos, float)
    s = np.concatenate([[0], np.cumsum(np.sqrt(np.hypot(*np.diff(p, axis=0).T)))])       # centrípeta: sin rizos en los giros
    c = CubicSpline(s, p, bc_type="natural")(np.linspace(0, s[-1], 240))
    q, _ = _remuestrear(c, np.zeros(len(c)), PASO, False)
    return np.column_stack([q, np.full(len(q), radio)])


def _abrir_lazo(t, parte, alto):
    """Agranda el rizo final alrededor del punto donde toca al trazo, hasta que mida `parte` de la altura."""
    t = [q for q in t if len(q) > 3]
    if len(t) > 1:                    # el rizo salió como un anillo aparte: se sigue de corrido
        cuerpo, anillo = t[0], t[1][:-1]
        i = int(np.argmin(np.hypot(*(anillo[:, :2] - cuerpo[-1, :2]).T)))
        anillo = np.vstack([anillo[i:], anillo[:i + 1]])
        if anillo[len(anillo) // 4, 1] < anillo[-len(anillo) // 4, 1]:      # por abajo primero, como lo escribe
            anillo = anillo[::-1]
        a, desde = np.vstack([cuerpo, anillo]), len(cuerpo)
    else:
        a = t[0]
        desde = int(np.argmin(np.hypot(*(a[:-25, :2] - a[-1, :2]).T)))
    centro, lazo = a[desde, :2].copy(), a[desde:, :2]
    k = parte * alto / float(np.ptp(lazo[:, 1]))
    if k > 1:
        a[desde:, :2] = centro + (lazo - centro) * k
        suave = np.stack([gaussian_filter1d(a[:, j], 1.6, mode="nearest") for j in (0, 1)], 1)
        suave[0], suave[-1] = a[0, :2], a[-1, :2]
        q, r = _remuestrear(suave, np.minimum(a[:, 2], np.median(a[:, 2]) * 1.1), PASO, False)
        a = np.column_stack([q, r])
    return [a]


def _encajar(t, w, h):
    """Vuelve a poner el origen en la esquina y mide la caja, por si el retoque la hizo crecer."""
    x0 = min(0.0, min(float((q[:, 0] - q[:, 2]).min()) for q in t))
    y0 = min(0.0, min(float((q[:, 1] - q[:, 2]).min()) for q in t))
    x1 = max(float(w), max(float((q[:, 0] + q[:, 2]).max()) for q in t))
    y1 = max(float(h), max(float((q[:, 1] + q[:, 2]).max()) for q in t))
    return [q - [x0, y0, 0] for q in t], int(round(x1 - x0)), int(round(y1 - y0))


def retocar(nombre, slug, i, t, w, h):
    recorridos = RETOQUES.get(nombre, {}).get((slug, i))
    if recorridos:
        radio = float(np.median([np.median(q[:, 2]) for q in t]))
        return _encajar([_curva(r, radio) for r in recorridos], w, h)
    if (slug, i) in ESTIRAR.get(nombre, {}):
        k = ESTIRAR[nombre][(slug, i)]
        return _encajar([q * [1, k, 1] for q in t], w, h * k)
    if (slug, i) in PUNTOS.get(nombre, {}):
        x, y = PUNTOS[nombre][(slug, i)]
        radio = float(np.median(t[0][:, 2])) * 1.2
        return _encajar(t + [np.array([[x - 0.5, y - 0.4, radio], [x, y, radio], [x + 0.5, y + 0.4, radio]])], w, h)
    if slug == "digit_6" and nombre in LAZO_DEL_SEIS:
        return _encajar(_abrir_lazo(t, LAZO_DEL_SEIS[nombre][i - 1], h), w, h)
    return t, w, h


def convertir(nombre: str):
    base = ORIGEN / nombre / "glyphs"
    idx = json.loads((base / "index.json").read_text(encoding="utf-8"))["glifos"]
    glifos, radios = {}, []
    por_signo = {}
    for slug, archivos in idx.items():
        v = []
        for f in archivos:
            b = np.pad(np.array(Image.open(base / f).convert("L")), 2) > 127
            d = distance_transform_edt(b)
            v.append(float(np.median(d[skeletonize(b)])))
        por_signo[slug] = float(np.median(v))
    letras = [v for s, v in por_signo.items() if s.startswith(("lower_", "upper_", "digit_"))]
    general = float(np.median(letras))
    for slug, archivos in idx.items():
        muestras = []
        # Jorge usó dos plumas distintas: cada signo se mide contra su propio grosor
        tipico = min(por_signo[slug], 1.15 * general) if slug.startswith(("lower_", "upper_", "digit_")) else por_signo[slug]
        for i, f in enumerate(archivos, 1):
            m = np.array(Image.open(base / f).convert("L"))
            t = vectorizar(m, tipico, slug in CON_OJO)
            if not t:
                print("  sin trazos:", nombre, f)
                continue
            t, w, h = retocar(nombre, slug, i, t, m.shape[1], m.shape[0])
            if slug.startswith(("lower_", "upper_", "digit_")):
                radios += [float(np.median(q[:, 2])) for q in t if len(q) > 3]
            muestras.append({"w": w, "h": h,
                             "t": [np.round(q * 10).astype(int).ravel().tolist() for q in t]})
        glifos[slug] = muestras
    datos = {"version": 1, "unidad": 0.1, "radio": round(float(np.median(radios)), 2), "glifos": glifos}
    salida = RAIZ / nombre / "glyphs" / "trazos.json"
    salida.write_text(json.dumps(datos, separators=(",", ":")), encoding="utf-8")
    total = sum(len(v) for v in glifos.values())
    print(f"{nombre}: {len(glifos)} signos, {total} muestras, radio típico {datos['radio']} px, "
          f"{salida.stat().st_size / 1024:.0f} KB")


if __name__ == "__main__":
    for nombre in sys.argv[1:] or ["Ian", "Jorge"]:
        convertir(nombre)
