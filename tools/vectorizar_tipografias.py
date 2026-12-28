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
from scipy.ndimage import distance_transform_edt, gaussian_filter1d, label
from skimage.morphology import skeletonize

ORIGEN = Path(__file__).resolve().parent / "muestras_originales"          # no se empaquetan en la app
RAIZ = Path(__file__).resolve().parents[1] / "app/src/main/python/tipografias"
K = 4          # ampliación previa al esqueleto
PASO = 1.6     # separación de los puntos finales (px de la muestra original)
CON_OJO = {"lower_" + c for c in "abdegopq"} | {"digit_0", "digit_6", "digit_9", "upper_D", "upper_O", "upper_Q"}
VECINOS = [(-1, 0), (0, 1), (1, 0), (0, -1), (-1, 1), (1, 1), (1, -1), (-1, -1)]


# ------------------------------------------------------------------ esqueleto -> grafo
def _vecinos(p, pix):
    y, x = p
    orto = [(y + dy, x + dx) for dy, dx in VECINOS[:4] if (y + dy, x + dx) in pix]
    res = list(orto)
    for dy, dx in VECINOS[4:]:
        q = (y + dy, x + dx)
        if q in pix and (y + dy, x) not in pix and (y, x + dx) not in pix:
            res.append(q)
    return res


def _grafo(esq):
    """Nodos (extremos y cruces) y aristas (listas de píxeles) del esqueleto."""
    ys, xs = np.nonzero(esq)
    pix = set(zip(ys.tolist(), xs.tolist()))
    vec = {p: _vecinos(p, pix) for p in pix}
    especiales = {p for p in pix if len(vec[p]) != 2}
    # agrupar cruces contiguos
    grupo, n = {}, 0
    for p in especiales:
        if p in grupo:
            continue
        pila = [p]
        grupo[p] = n
        while pila:
            a = pila.pop()
            for b in vec[a]:
                if b in especiales and b not in grupo and len(vec[a]) > 2 and len(vec[b]) > 2:
                    grupo[b] = n
                    pila.append(b)
        n += 1
    nodos = {}
    for p, g in grupo.items():
        nodos.setdefault(g, []).append(p)
    aristas, vistos = [], set()
    for p in especiales:
        for q in vec[p]:
            if q in especiales and grupo[q] == grupo[p]:
                continue
            if (p, q) in vistos:
                continue
            camino = [p, q]
            vistos.add((p, q))
            while camino[-1] not in especiales:
                sig = [r for r in vec[camino[-1]] if r != camino[-2]]
                if not sig:
                    break
                camino.append(sig[0])
            vistos.add((camino[-1], camino[-2]))
            a, b = grupo[p], grupo.get(camino[-1])
            if b is None:
                b = n
                nodos[b] = [camino[-1]]
                grupo[camino[-1]] = b
                n += 1
            aristas.append([a, b, np.array(camino, float)])
    # lazos sin nodos (una "o" cerrada)
    usados = {tuple(int(v) for v in pt) for _, _, c in aristas for pt in c} | especiales
    resto = pix - usados
    lazos = []
    while resto:
        p = resto.pop()
        camino = [p]
        while True:
            sig = [r for r in vec[camino[-1]] if r in resto]
            if not sig:
                break
            camino.append(sig[0])
            resto.discard(sig[0])
        if len(camino) > 6:
            lazos.append(np.array(camino, float))
    centros = {g: np.mean(np.array(ps, float), axis=0) for g, ps in nodos.items()}
    aislados = [g for g in nodos if not any(g in (a, b) for a, b, _ in aristas)]
    return centros, aristas, lazos, aislados


def _largo(c):
    return float(np.hypot(*np.diff(c, axis=0).T).sum()) if len(c) > 1 else 0.0


def _simplificar(centros, aristas, dist, tipico):
    """Quita espolones, contrae puentes diminutos entre cruces y une aristas que continúan."""
    def radio(n):
        y, x = centros[n]
        return float(dist[int(round(y)), int(round(x))])

    def sobresale(c, desde, n):
        """Cuánto sale la punta del disco de tinta del cruce: si casi nada, es un artefacto del borde."""
        punta = c[-1] if desde == 0 else c[0]
        rp = float(dist[int(round(punta[0])), int(round(punta[1]))])
        return float(np.hypot(*(punta - centros[n]))) + rp - radio(n)

    cambio = True
    while cambio:
        cambio = False
        grado = {}
        for a, b, _ in aristas:
            grado[a] = grado.get(a, 0) + 1
            grado[b] = grado.get(b, 0) + 1
        for i, (a, b, c) in enumerate(aristas):
            la = _largo(c)
            if a == b:
                if la < 2.2 * radio(a):
                    aristas.pop(i); cambio = True; break
                continue
            libre = a if grado[a] == 1 else b if grado[b] == 1 else None
            if libre is not None:
                otro = b if libre == a else a
                if grado[otro] >= 3 and sobresale(c, 0 if otro == a else 1, otro) < 0.40 * tipico:
                    aristas.pop(i); cambio = True; break
            elif grado[a] >= 3 and grado[b] >= 3 and la < 1.5 * max(radio(a), radio(b)):
                nuevo = (centros[a] + centros[b]) / 2
                centros[a] = nuevo
                aristas.pop(i)
                for e in aristas:
                    if e[0] == b: e[0] = a
                    if e[1] == b: e[1] = a
                cambio = True; break
        if cambio:
            continue
        # nodos de grado 2: una sola arista
        for n in list(grado):
            if grado[n] != 2:
                continue
            idx = [i for i, e in enumerate(aristas) if n in (e[0], e[1])]
            if len(idx) != 2:
                continue
            i, j = idx
            a1, b1, c1 = aristas[i]
            a2, b2, c2 = aristas[j]
            if b1 != n:
                a1, b1, c1 = b1, a1, c1[::-1]
            if a2 != n:
                a2, b2, c2 = b2, a2, c2[::-1]
            unido = [a1, b2, np.vstack([c1, c2])]
            for k in sorted(idx, reverse=True):
                aristas.pop(k)
            aristas.append(unido)
            cambio = True
            break
    return centros, aristas


# ------------------------------------------------------------------ grafo -> trazos
def _direccion(c, desde_inicio, alcance):
    q = c if desde_inicio else c[::-1]
    acum = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(q, axis=0).T))])
    i = min(int(np.searchsorted(acum, alcance)), len(q) - 1)
    j = min(int(np.searchsorted(acum, alcance * 0.35)), i)
    v = q[i] - q[j] if i > j else q[-1] - q[0]
    n = np.hypot(*v)
    return v / n if n > 0 else np.array([0.0, 1.0])


def _trazos(centros, aristas, dist):
    """Recorre el grafo uniendo en cada cruce las aristas que siguen derecho."""
    def radio(n):
        y, x = centros[n]
        return max(2.0, float(dist[int(round(y)), int(round(x))]))

    extremos = {}
    for i, (a, b, _) in enumerate(aristas):
        extremos.setdefault(a, []).append((i, 0))
        extremos.setdefault(b, []).append((i, 1))
    pareja = {}
    for n, lista in extremos.items():
        if len(lista) < 2:
            continue
        r = radio(n)
        dirs = [_direccion(aristas[i][2], lado == 0, 3.2 * r) for i, lado in lista]
        cand = []
        for p in range(len(lista)):
            for q in range(p + 1, len(lista)):
                giro = math.degrees(math.acos(float(np.clip(np.dot(dirs[p], -dirs[q]), -1, 1))))
                cand.append((giro, p, q))
        usados = set()
        for giro, p, q in sorted(cand):
            if giro > 62 or p in usados or q in usados:
                continue
            usados |= {p, q}
            pareja[lista[p]] = lista[q]
            pareja[lista[q]] = lista[p]

    trazos, hechas = [], set()

    def caminar(i, lado):
        """Sale de la arista i entrando por `lado`; devuelve puntos y las posiciones de los cruces."""
        puntos, cruces, total = [], [], 0
        while i not in hechas:
            hechas.add(i)
            a, b, c = aristas[i]
            c = c if lado == 0 else c[::-1]
            fin = b if lado == 0 else a
            puntos.append(c)
            total += len(c)
            sig = pareja.get((i, 1 - lado))
            if sig is None:
                return puntos, cruces, fin
            cruces.append((total, fin))
            i, lado = sig
        return puntos, cruces, None

    def tocar(pts, n_ini, n_fin):
        """Un trazo que muere en un cruce llega hasta el centro del otro; así no quedan huecos."""
        for n, delante in ((n_ini, True), (n_fin, False)):
            if n is None or len(extremos.get(n, [])) < 2:
                continue
            borde = pts[0] if delante else pts[-1]
            if 0.5 < np.hypot(*(centros[n] - borde)) < 2.5 * radio(n):
                pts = np.vstack([centros[n][None], pts]) if delante else np.vstack([pts, centros[n][None]])
        return pts

    inicios = [(i, l) for i in range(len(aristas)) for l in (0, 1) if (i, l) not in pareja]
    # primero los extremos libres más altos y a la izquierda
    def clave(e):
        i, l = e
        n = aristas[i][l]
        y, x = centros[n]
        return (len(extremos[n]) > 1, round(y / 12), x)
    for i, l in sorted(inicios, key=clave):
        if i in hechas:
            continue
        pts, cruces, fin = caminar(i, l)
        trazos.append((tocar(np.vstack(pts), aristas[i][l], fin), cruces, False))
    for i in range(len(aristas)):
        if i not in hechas:
            pts, cruces, _ = caminar(i, 0)
            trazos.append((np.vstack(pts), cruces, True))
    return trazos, radio


def _limpiar_cruces(pts, cruces, centros, radio):
    """Cerca de un cruce el esqueleto se desvía: se sustituye por una transición suave."""
    pts = pts.copy()
    for pos, n in cruces:
        r = radio(n) * 1.15
        c = centros[n]
        i = j = min(max(pos, 1), len(pts) - 2)
        while i > 0 and np.hypot(*(pts[i] - c)) < r:
            i -= 1
        while j < len(pts) - 1 and np.hypot(*(pts[j] - c)) < r:
            j += 1
        if j - i < 3:
            continue
        ia, jb = max(0, i - int(r)), min(len(pts) - 1, j + int(r))
        ta, tb = pts[i] - pts[ia], pts[jb] - pts[j]
        na, nb = np.hypot(*ta), np.hypot(*tb)
        cuerda = np.hypot(*(pts[j] - pts[i]))
        if na < 1e-6 or nb < 1e-6 or cuerda < 1e-6:
            continue
        ta, tb = ta / na * cuerda, tb / nb * cuerda
        t = np.linspace(0, 1, j - i + 1)[:, None]
        h00, h10 = 2 * t**3 - 3 * t**2 + 1, t**3 - 2 * t**2 + t
        h01, h11 = -2 * t**3 + 3 * t**2, t**3 - t**2
        pts[i:j + 1] = h00 * pts[i] + h10 * ta + h01 * pts[j] + h11 * tb
    return pts


def _remuestrear(pts, rad, paso, cerrado):
    d = np.hypot(*np.diff(pts, axis=0).T)
    ok = np.concatenate([[True], d > 1e-6])
    pts, rad = pts[ok], rad[ok]
    if len(pts) < 2:
        return pts, rad
    s = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(pts, axis=0).T))])
    n = max(3, int(round(s[-1] / paso)) + 1)
    u = np.linspace(0, s[-1], n)
    return np.stack([np.interp(u, s, pts[:, 0]), np.interp(u, s, pts[:, 1])], 1), np.interp(u, s, rad)


def _orientar(p, cerrado):
    """Sentido de escritura habitual: hacia abajo o hacia la derecha; las redondas, en contra del reloj."""
    y, x = p[:, 0], p[:, 1]
    if cerrado or np.hypot(*(p[0] - p[-1])) < 0.12 * _largo(p):
        area = 0.5 * np.sum(x[:-1] * y[1:] - x[1:] * y[:-1])
        if area > 0:          # con y hacia abajo, área positiva = a favor del reloj
            p = p[::-1]
        if cerrado:
            arriba = p[:-1, 0] - 0.35 * p[:-1, 1]
            i = int(np.argmin(arriba))
            p = np.vstack([p[i:-1], p[:i + 1]])
        return p
    dy, dx = p[-1] - p[0]
    if dy + 0.6 * dx < 0:
        p = p[::-1]
    return p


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


def _recortar(pts, z):
    """Partes del trazo que quedan fuera de la zona del lazo (tocando su borde)."""
    yy = np.clip(np.round(pts[:, 0]).astype(int), 0, z.shape[0] - 1)
    xx = np.clip(np.round(pts[:, 1]).astype(int), 0, z.shape[1] - 1)
    fuera = ~z[yy, xx]
    partes, i = [], 0
    while i < len(pts):
        if not fuera[i]:
            i += 1
            continue
        j = i
        while j < len(pts) and fuera[j]:
            j += 1
        partes.append(pts[max(0, i - 1):min(len(pts), j + 1)])
        i = j
    return [q for q in partes if _largo(q) > 3]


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
        for f in archivos:
            m = np.array(Image.open(base / f).convert("L"))
            t = vectorizar(m, tipico, slug in CON_OJO)
            if not t:
                print("  sin trazos:", nombre, f)
                continue
            if slug.startswith(("lower_", "upper_", "digit_")):
                radios += [float(np.median(q[:, 2])) for q in t if len(q) > 3]
            muestras.append({"w": m.shape[1], "h": m.shape[0],
                             "t": [np.round(q * 10).astype(int).ravel().tolist() for q in t]})
        glifos[slug] = muestras
    datos = {"version": 1, "unidad": 0.1, "radio": round(float(np.median(radios)), 2), "glifos": glifos}
    (base / "trazos.json").write_text(json.dumps(datos, separators=(",", ":")), encoding="utf-8")
    total = sum(len(v) for v in glifos.values())
    print(f"{nombre}: {len(glifos)} signos, {total} muestras, radio típico {datos['radio']} px, "
          f"{(base / 'trazos.json').stat().st_size / 1024:.0f} KB")


if __name__ == "__main__":
    for nombre in sys.argv[1:] or ["Ian", "Jorge"]:
        convertir(nombre)
