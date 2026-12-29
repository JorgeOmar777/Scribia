"""De una mancha de tinta a los trazos que la escribieron: línea central, grosor y sentido.

Lo usan la app, con las letras que salen de una fotografía (letras.py), y tools/vectorizar_tipografias.py, con las muestras
de las tipografías incluidas.
"""
from __future__ import annotations

import math

import numpy as np

import letras as L

VECINOS = [(-1, 0), (0, 1), (1, 0), (0, -1), (-1, 1), (1, 1), (1, -1), (-1, -1)]
PASO = 1.6                       # separación de los puntos finales, con la pluma midiendo unos 2.6 de radio
RADIO = 9.0                      # a cuántos puntos de radio se amplía la pluma antes de buscar su línea central


def suavizar1d(v, sigma, circular=False):
    """Promedio gaussiano a lo largo de una lista de valores o de puntos. En las orillas se repite el último."""
    v = np.asarray(v, float)
    if v.ndim == 1:
        return suavizar1d(v[:, None], sigma, circular)[:, 0]
    r = max(1, int(4 * sigma + 0.5))
    k = np.exp(-0.5 * (np.arange(-r, r + 1) / max(sigma, 1e-6)) ** 2)
    k /= k.sum()
    n, i = len(v), np.arange(-r, len(v) + r)
    q = v[i % n] if circular else v[np.clip(i, 0, n - 1)]
    return np.stack([np.convolve(q[:, j], k, mode="valid") for j in range(v.shape[1])], 1)


def _ampliar(m, k):
    """Imagen de 0 a 255 ampliada k veces, sin escalones en las orillas."""
    h, w = m.shape
    H, W = int(round(h * k)), int(round(w * k))
    y, x = np.clip((np.arange(H) + 0.5) / k - 0.5, 0, h - 1), np.clip((np.arange(W) + 0.5) / k - 0.5, 0, w - 1)
    y0, x0 = np.minimum(y.astype(int), h - 2), np.minimum(x.astype(int), w - 2)
    fy, fx = (y - y0)[:, None].astype(np.float32), (x - x0)[None].astype(np.float32)
    a = m.astype(np.float32)
    f = a[:, x0] * (1 - fx) + a[:, x0 + 1] * fx
    return f[y0] * (1 - fy) + f[y0 + 1] * fy


def _borroso(g, sigma):
    return suavizar1d(suavizar1d(g, sigma).T, sigma).T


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


def _contorno(z):
    """Vuelta completa por la orilla de una mancha, punto por punto (y, x)."""
    z = np.pad(z, 1)
    ys, xs = np.nonzero(z)
    ini = (int(ys[0]), int(xs[ys == ys[0]].min()))
    giro = [(0, -1), (-1, -1), (-1, 0), (-1, 1), (0, 1), (1, 1), (1, 0), (1, -1)]
    c, p, d = [ini], ini, 0
    for _ in range(4 * len(ys) + 8):
        for k in range(8):
            e = (d + k) % 8
            q = (p[0] + giro[e][0], p[1] + giro[e][1])
            if z[q]:
                break
        else:
            break
        p, d = q, (e + 5) % 8                 # la siguiente búsqueda empieza por fuera, junto a donde se venía
        if p == ini:
            break
        c.append(p)
    return np.array(c, float) - 1


def _ojos_tapados(zona, dist, tipico):
    """Con plumón grueso el ojo de una «a» o una «e» queda relleno. Donde la tinta es mucho más ancha
    que el trazo, la punta recorrió el contorno que está a un radio del borde: ese es el lazo."""
    nucleo = dist > 1.62 * tipico
    if not nucleo.any():
        return []
    et, cajas = L.piezas(dist >= 1.12 * tipico)
    lazos = []
    for i in range(len(cajas)):
        z = et == i + 1
        if not (z & nucleo).any():
            continue
        # sin las colas que siguen al trazo normal
        dentro = L.distancia(z) > 2.4
        if not dentro.any():
            continue
        z = L.distancia(np.pad(~dentro, 4, constant_values=True))[4:-4, 4:-4] <= 2.4
        c = _contorno(z)
        c = np.vstack([c, c[:1]])
        if _largo(c) > 3.6 * tipico:
            lazos.append((z, c))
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


def _huecos(b, chico):
    """Rellena los poros de la tinta y dice si a la mancha le quedan huecos de verdad."""
    et, cajas = L.piezas(~np.pad(b, 1))
    fondo, hay = et[0, 0], False
    for i, c in enumerate(cajas):
        if i + 1 == fondo:
            continue
        if c[4] < chico:
            b |= (et == i + 1)[1:-1, 1:-1]
        else:
            hay = True
    return hay


def vectorizar(m, tipico, con_ojo=False):
    """Imagen de 0 a 255 (la tinta clara) -> lista de trazos (n, 3): x, y y radio, en puntos de esa imagen.
    `tipico`: radio habitual de la pluma que escribió la hoja, en los mismos puntos."""
    k = float(np.clip(RADIO / max(tipico, 0.5), 0.8, 6.0))
    pad = max(6, int(math.ceil(6 / k)))
    b = _borroso(_ampliar(np.pad(m, pad), k), 1.4) > 127
    _huecos(b, 14)
    et, cajas = L.piezas(b)
    salida, tip, paso = [], tipico * k, PASO / 2.6 * tipico * k
    for i, (x0, y0, x1, y1, area) in enumerate(cajas):
        if area < 0.35 * tip * tip:
            continue
        zona = np.pad(et[y0:y1, x0:x1] == i + 1, 2)
        dist = L.distancia(zona)
        esq = L.esqueleto(zona)
        rmax = float(dist.max())
        centros, aristas, lazos, _ = _grafo(esq)
        centros, aristas = _simplificar(centros, aristas, dist, min(tip, rmax))
        trazos, radio = _trazos(centros, aristas, dist)
        trazos += [(l, [], True) for l in lazos]
        largo = sum(_largo(t[0]) for t in trazos)
        nuevos_trazos = []
        if largo < 1.3 * rmax:                # un punto
            y, x = np.unravel_index(int(np.argmax(dist)), dist.shape)
            ys, xs = np.nonzero(zona)
            dx, dy = max(1.0, (xs.max() - xs.min()) / 2 - rmax * 0.8), max(0.5, (ys.max() - ys.min()) / 2 - rmax * 0.8)
            salida.append((np.array([[y - dy, x - dx], [y, x], [y + dy, x + dx]], float) + [y0 - 2, x0 - 2], np.full(3, rmax * 0.92)))
            continue
        ojos = _ojos_tapados(zona, dist, tip) if con_ojo and largo > 3.0 * rmax and not _huecos(zona.copy(), 0) else []
        for z, _ in ojos:
            nuevos_trazos = []
            for pts, cruces, cerrado in trazos:
                partes = _recortar(pts, z)
                if len(partes) == 1 and len(partes[0]) == len(pts):
                    nuevos_trazos.append((pts, cruces, cerrado))
                else:
                    nuevos_trazos += [(q, [], False) for q in partes]
            trazos = nuevos_trazos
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
            pts, rad = _remuestrear(pts, dist[yy, xx].astype(float), 1.0, cerrado)
            sig = 0.55 * float(np.median(rad))
            if len(pts) > 5:
                q = pts[:-1] if cerrado else pts
                ini, fin = pts[0].copy(), pts[-1].copy()
                q = suavizar1d(q, sig, cerrado)
                pts = np.vstack([q, q[:1]]) if cerrado else q
                if not cerrado:               # los extremos no se encogen
                    pts[0], pts[-1] = ini, fin
            rad = suavizar1d(rad, max(2.0, 1.2 * sig))
            # la distancia del esqueleto crece en los cruces: se limita al grosor típico del trazo
            rad = np.minimum(rad, min(np.median(rad) * 1.25, 1.35 * tip))
            pts, rad = _remuestrear(pts, rad, paso, cerrado)
            salida.append((pts + [y0 - 2, x0 - 2], rad))
    res = [np.column_stack([(p[:, 1] + 0.5) / k - pad, (p[:, 0] + 0.5) / k - pad, r / k]) for p, r in salida]
    # orden: de izquierda a derecha, los puntitos y rayas al final
    u = 14 / 2.6 * tipico
    res.sort(key=lambda t: (len(t) <= 3, round(float(t[:, 0].min()) / u), float(t[0, 1])))
    return res
