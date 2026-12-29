"""Arma los cuadros con los que aprende la red de letras sueltas (ver entrenar.py). Baja las fuentes de internet.

Fuentes, todas de uso libre:
  UJI Pen Characters 2   trazos de 60 personas, con ñ, acentos y signos del español (UCI, CC BY 4.0)
  EMNIST ByClass         letras y números de miles de personas (NIST, dominio público)
  Google Fonts           tipografías manuscritas con licencia SIL OFL, sobre todo para los signos raros
  muestras_originales    las letras de las dos tipografías incluidas en TypeFlow
Cada ejemplo pasa por el mismo recorte nativo que usa el teléfono.
"""
from __future__ import annotations

import gzip
import json
import struct
import subprocess
import sys
import urllib.request
import zipfile
from multiprocessing import Pool
from pathlib import Path

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont

AQUI = Path(__file__).resolve().parent
RAIZ = AQUI.parents[1]
sys.path.insert(0, str(RAIZ / "app/src/main/python"))
import layout  # noqa: E402
import letras as L  # noqa: E402

T = RAIZ / "build/letras"
FUENTES = """caveat caveatbrush patrickhand indieflower kalam handlee architectsdaughter nanumpenscript gloriahallelujah reeniebeanie coveredbyyourgrace
shadowsintolight shadowsintolighttwo schoolbell comingsoon annieuseyourtelescope gaegu justanotherhand sueellenfrancisco waitingforthesunrise overtherainbow
crafterygirls walterturncoat rocksalt permanentmarker neucha gochihand delius deliusswashcaps itim mali sriracha pangolin amaticsc nothingyoucoulddo
zeyada kristi loveyalikeasister hihmelody hachimarupop yomogi klee one singleday gamjaflower himelody dekko swankyandmoomoo thegirlnextdoor sunshiney
cedarvillecursive laBelleaurora dawningofanewday homemadeapple licorice vibur bilboswashcaps edunswactfoundation edusabeginner eduvicwantbeginner eduqldbeginner edutasbeginner
playpensans shantellsans gaMaamli delicioushandrawn patrickhandsc fuzzybubbles ruge finlandica""".lower().split()
IGUALES = {"º": "°", "ª": None}


def bajar(urls, a: Path):
    if a.is_file():
        return a
    a.parent.mkdir(parents=True, exist_ok=True)
    for u in urls:
        try:
            print("baja", u, flush=True)
            with urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": "TypeFlow"}), timeout=300) as r, open(a.with_suffix(".p"), "wb") as f:
                while b := r.read(1 << 20):
                    f.write(b)
            a.with_suffix(".p").replace(a)
            return a
        except Exception as e:  # noqa: BLE001
            print("  no se pudo:", e)
    raise SystemExit(f"No se pudo bajar {a.name}")


# ------------------------------------------------------------------ UJI
def uji():
    """[(signo, persona, es de prueba, [trazos (n, 2)])]"""
    z = bajar(["https://archive.ics.uci.edu/static/public/177/uji+pen+characters+version+2.zip"], T / "uji.zip")
    with zipfile.ZipFile(z) as f:
        n = next(x for x in f.namelist() if x.endswith("ujipenchars2.txt"))
        texto = f.read(n).decode("utf-8")
    sale, ch, quien, ts = [], None, None, []
    for l in texto.split("\n"):
        l = l.strip()
        if l.startswith("WORD"):
            if ch is not None:
                sale.append((ch, quien, quien.startswith("tst"), ts))
            _, ch, ses = l.split()[:3]
            quien, ts = ses.rsplit("-", 1)[0], []
        elif l.startswith("POINTS"):
            ts.append(np.array(l.split("#")[1].split(), float).reshape(-1, 2))
    sale.append((ch, quien, quien.startswith("tst"), ts))
    return [(IGUALES.get(c, c), q, p, t) for c, q, p, t in sale if IGUALES.get(c, c) in L.CLASES]


def medidas_uji(datos):
    """Línea base y altura de la «a» de cada persona, y dónde cae cada signo respecto a ellas."""
    med = {}
    for q in sorted({d[1] for d in datos}):
        b = [np.concatenate(t)[:, 1] for c, w, _, t in datos if w == q and c in "acemnorsuvwxz" and len(c) == 1]
        base, alto = float(np.median([y.max() for y in b])), float(np.median([y.max() - y.min() for y in b]))
        med[q] = (base, max(alto, 1.0))
    cajas = {}
    for c, q, _, t in datos:
        p = np.concatenate(t)
        b, a = med[q]
        cajas.setdefault(c, []).append([(b - p[:, 1].min()) / a, (b - p[:, 1].max()) / a, (p[:, 0].max() - p[:, 0].min()) / a])
    res = {c: [[round(float(v), 3) for v in np.median(np.array(x), axis=0)], [round(float(v), 3) for v in 1.48 * np.median(np.abs(np.array(x) - np.median(np.array(x), axis=0)), axis=0)]] for c, x in cajas.items()}
    return med, res


# ------------------------------------------------------------------ dibujar y deformar
def _azar(semilla):
    return np.random.default_rng(semilla)


def _matriz(r, fuerte=1.0):
    a, sx, sy, sh = np.deg2rad(r.normal(0, 5 * fuerte)), np.exp(r.normal(0, 0.13 * fuerte)), np.exp(r.normal(0, 0.10 * fuerte)), r.normal(0, 0.16 * fuerte)
    R = np.array([[np.cos(a), -np.sin(a)], [np.sin(a), np.cos(a)]])
    return R @ np.array([[sx, sh], [0, sy]])


def cuadro(g, r, ensuciar=True):
    """Imagen gris (0 = papel, 255 = tinta) -> cuadro de la red, por el mismo camino que una foto."""
    g = np.pad(g, 6).astype(np.float32)
    if ensuciar:
        g = cv2.GaussianBlur(g, (0, 0), float(r.uniform(0.4, 1.7)))
        fuerza = r.uniform(0.45, 1.0)
        g = g * fuerza + r.normal(0, r.uniform(0, 10), g.shape)
        if r.random() < 0.10:                               # un resto de raya del cuaderno
            y = int(r.integers(0, g.shape[0]))
            g[y:y + int(r.integers(1, 3))] += r.uniform(20, 70)
        if r.random() < 0.10:                               # un hueco donde la pluma no pintó
            y, x = int(r.integers(0, g.shape[0])), int(r.integers(0, g.shape[1]))
            cv2.circle(g, (x, y), int(r.integers(1, 4)), 0, -1)
    g = np.clip(g, 0, 255).astype(np.uint8)
    tope = float(np.percentile(g[g > 60], 70)) if (g > 60).any() else 0
    if tope < 60:
        return None
    m = np.zeros(g.shape, np.uint8)
    N = L.N.funcion("tf_marcar")
    o = np.ascontiguousarray(g)
    N(L._p8(o), o.shape[1], o.shape[0], int(0.55 * tope), int(0.32 * tope), L._p8(m))
    et, c = L.piezas(m)
    mayor = c[:, 4].max() if len(c) else 0
    vale = [i for i in range(len(c)) if c[i, 4] >= max(3, 0.004 * mayor)]
    if not vale:
        return None
    b = c[vale]
    caja = [[b[:, 0].min(), b[:, 1].min(), b[:, 2].max(), b[:, 3].max()]]
    return L.recortes(o, et, caja, [[i + 1 for i in vale]], tope)[0]


def dibujar(ts, xh, r, alto=None):
    """Trazos -> imagen gris, con una pluma de grosor al azar."""
    px = alto or r.uniform(26, 60)                          # altura de la «a» en puntos
    M = _matriz(r) * (px / xh)
    if r.random() < 0.5:                                    # la mano no repite: cada punto se corre un poco
        onda = r.normal(0, 0.035 * xh, (4, 2))
    else:
        onda = np.zeros((4, 2))
    q = []
    for t in ts:
        u = np.linspace(0, 1, len(t))[:, None]
        q.append((t + onda[0] * np.sin(u * 5) + onda[1] * np.cos(u * 7) + onda[2] * np.sin(u * 11) + onda[3] * u) @ M.T)
    g = max(1.3, float(px * np.exp(r.uniform(np.log(0.045), np.log(0.30)))))
    p = np.concatenate(q)
    o = p.min(axis=0) - g - 3
    w, h = (p.max(axis=0) - o + g + 3).astype(int) + 1
    if w > 420 or h > 420:
        return None
    im = np.zeros((h, w), np.uint8)
    for t in q:
        v = np.round((t - o) * 16).astype(np.int32)
        if len(v) == 1 or np.ptp(v, axis=0).max() < 12:
            cv2.circle(im, tuple(int(x) for x in v[0]), int(g * 0.62 * 16), 255, -1, cv2.LINE_AA, 4)
        else:
            cv2.polylines(im, [v[:, None]], False, 255, max(1, int(round(g))), cv2.LINE_AA, 4)
    return im


def deformar(g, r, fuerte=1.0):
    h, w = g.shape
    M = _matriz(r, fuerte)
    e = np.array([[0, 0], [w, 0], [w, h], [0, h]], float) @ M.T
    o = e.min(axis=0)
    W, H = (np.ptp(e, axis=0) + 2).astype(int)
    return cv2.warpAffine(g, np.hstack([M, -o[:, None] + 1]), (int(W), int(H)), flags=cv2.INTER_LINEAR)


def _grueso(g, r):
    k = int(r.integers(-3, 4))
    if k == 0:
        return g
    e = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (abs(k) + 1, abs(k) + 1))
    s = cv2.dilate(g, e) if k > 0 else cv2.erode(g, e)
    return s if (s > 127).sum() > 0.35 * (g > 127).sum() else g


# ------------------------------------------------------------------ cada fuente
def _uji_lote(a):
    datos, med, veces, semilla = a
    r, X, Y = _azar(semilla), [], []
    for c, q, _, ts in datos:
        for _ in range(veces):
            im = dibujar(ts, med[q][1], r)
            x = None if im is None else cuadro(im, r)
            if x is not None:
                X.append(x); Y.append(L.CLASES.index(c))
    return X, Y


def _basura_lote(a):
    """Lo que no es una letra: dos pegadas, garabatos, rayas y manchas."""
    datos, med, n, semilla = a
    r, X = _azar(semilla), []
    letras = [d for d in datos if d[0].isalnum()]
    while len(X) < n:
        k = r.random()
        if k < 0.55:
            i, j = r.integers(0, len(letras), 2)
            if (letras[i][0], letras[j][0]) in {("c", "l"), ("r", "n"), ("v", "v"), ("n", "n"), ("l", "o"), ("I", "o"), ("1", "3"), ("c", "i"), ("o", "l"), ("u", "u"), ("I", "3"), ("l", "3"), ("I", "K"), ("1", "o"), ("1", "0")}:
                continue
            a_, b_ = [np.concatenate(letras[z][3]) for z in (i, j)]
            xa, xb = med[letras[i][1]][1], med[letras[j][1]][1]
            corre = np.array([a_[:, 0].max() / xa - b_[:, 0].min() / xb + r.uniform(-0.12, 0.25), 0])
            ba, bb = med[letras[i][1]][0] / xa, med[letras[j][1]][0] / xb
            ts = [t / xa - [0, ba] for t in letras[i][3]] + [t / xb - [0, bb] + corre for t in letras[j][3]]
            im = dibujar(ts, 1.0, r, r.uniform(20, 40))
        elif k < 0.8:
            m = int(r.integers(4, 12))
            p = np.cumsum(r.normal(0, 0.8, (m, 2)), axis=0)
            u = np.linspace(0, m - 1, 40)
            im = dibujar([np.stack([np.interp(u, np.arange(m), p[:, z]) for z in (0, 1)], 1)], 1.0, r, r.uniform(15, 40))
        else:
            im = np.zeros((60, 60), np.uint8)
            for _ in range(int(r.integers(1, 5))):
                cv2.ellipse(im, tuple(int(v) for v in r.integers(5, 55, 2)), tuple(int(v) for v in r.integers(1, 14, 2)), float(r.uniform(0, 180)), 0, 360, 255, -1, cv2.LINE_AA)
        x = None if im is None else cuadro(im, r)
        if x is not None:
            X.append(x)
    return X, [len(L.CLASES) - 1] * len(X)


def _idx(ruta):
    b = gzip.open(ruta).read()
    d = b[3]
    f = struct.unpack(">" + "I" * d, b[4:4 + 4 * d])
    return np.frombuffer(b, np.uint8, offset=4 + 4 * d).reshape(f)


EMN = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"


def emnist(parte, tope):
    z = bajar(["https://biometrics.nist.gov/cs_links/EMNIST/gzip.zip", "https://rds.westernsydney.edu.au/Institutes/MARCS/BENS/EMNIST/emnist-gzip.zip"], T / "emnist.zip")
    c = T / "emnist"
    if not c.is_dir():
        with zipfile.ZipFile(z) as f:
            for n in f.namelist():
                if "byclass" in n:
                    c.mkdir(exist_ok=True)
                    (c / Path(n).name).write_bytes(f.read(n))
    x = _idx(next(c.glob(f"*byclass-{parte}-images*"))).transpose(0, 2, 1)
    y = _idx(next(c.glob(f"*byclass-{parte}-labels*")))
    r = _azar(5)
    sale = []
    for k in range(62):
        i = np.flatnonzero(y == k)
        r.shuffle(i)
        sale.append(i[:tope])
    i = np.concatenate(sale)
    r.shuffle(i)
    return x[i], y[i]


def _emnist_lote(a):
    x, y, semilla, veces = a
    r, X, Y = _azar(semilla), [], []
    for g, k in zip(x, y):
        for _ in range(veces):
            im = cv2.resize(g, None, fx=3, fy=3, interpolation=cv2.INTER_CUBIC)
            im = deformar(_grueso(im, r), r, 0.7)
            q = cuadro(im, r)
            if q is not None:
                X.append(q); Y.append(L.CLASES.index(EMN[k]))
    return X, Y


def fuentes():
    c = T / "fuentes"
    if not c.is_dir():
        subprocess.run(["git", "clone", "-q", "--depth", "1", "--filter=blob:none", "--sparse", "https://github.com/google/fonts", str(c)], check=True)
        subprocess.run(["git", "-C", str(c), "sparse-checkout", "set", "--no-cone"] + [f"/{l}/{f}/" for f in FUENTES for l in ("ofl", "apache")], check=True)
    v = sorted(list(c.glob("ofl/*/*.ttf")) + list(c.glob("apache/*/*.ttf")))
    # de cada familia bastan dos pesos
    por = {}
    for f in v:
        por.setdefault(f.parent, []).append(f)
    return [f for l in por.values() for f in l[:2]]


def _fuente_lote(a):
    ruta, veces, semilla = a
    r, X, Y = _azar(semilla), [], []
    try:
        from fontTools.ttLib import TTFont
        tiene = set(TTFont(ruta, lazy=True).getBestCmap())
    except Exception:  # noqa: BLE001
        return X, Y
    for k, c in enumerate(L.CLASES[:-1]):
        if ord(c) not in tiene:
            continue
        # las letras ya vienen de personas; de aquí salen sobre todo los signos
        n = veces if not c.isalnum() else max(1, veces // 4) if c.isascii() else max(1, veces // 2)
        for _ in range(n):
            f = ImageFont.truetype(str(ruta), int(r.integers(60, 110)))
            s = int(r.choice([0, 0, 1, 1, 2, 3, 4]))
            x0, y0, x1, y1 = f.getbbox(c, stroke_width=s)
            if x1 - x0 < 2 or y1 - y0 < 2:
                continue
            im = Image.new("L", (x1 - x0 + 8, y1 - y0 + 8))
            ImageDraw.Draw(im).text((4 - x0, 4 - y0), c, 255, font=f, stroke_width=s)
            q = cuadro(deformar(np.array(im), r), r)
            if q is not None:
                X.append(q); Y.append(k)
    return X, Y


def _plantilla_lote(a):
    archivos, veces, semilla = a
    r, X, Y = _azar(semilla), [], []
    for ruta, c in archivos:
        g = np.array(Image.open(ruta).convert("L"))
        k = 90 / max(g.shape)
        if k > 1:
            g = cv2.resize(g, None, fx=k, fy=k, interpolation=cv2.INTER_CUBIC)
        for v in range(veces):
            q = cuadro(deformar(g, r) if v else g, r, bool(v))
            if q is not None:
                X.append(q); Y.append(L.CLASES.index(c))
    return X, Y


def plantillas(nombre):
    base = RAIZ / "tools/muestras_originales" / nombre / "glyphs"
    idx = json.loads((base / "index.json").read_text(encoding="utf-8"))["glifos"]
    sale = []
    for slug, fs in idx.items():
        c = layout.slug_to_char(slug)
        if c in L.CLASES:
            sale += [(str(base / f), c) for f in fs]
    return sale


def partir(l, n):
    return [l[i::n] for i in range(n) if l[i::n]]


def armar():
    T.mkdir(parents=True, exist_ok=True)
    u = uji()
    med, geo = medidas_uji(u)
    (T / "geometria.json").write_text(json.dumps(geo, ensure_ascii=False), encoding="utf-8")
    aprende, prueba = [d for d in u if not d[2]], [d for d in u if d[2]]
    print(f"UJI: {len(aprende)} para aprender y {len(prueba)} de otras personas para probar", flush=True)
    P = Pool()

    def junta(f, lotes):
        X, Y = [], []
        for a, b in P.imap_unordered(f, lotes, 1):
            X += a; Y += b
        return np.array(X, np.uint8).reshape(-1, L.LADO, L.LADO), np.array(Y, np.int64)

    todo = {}
    raros = [d for d in aprende if not (d[0].isascii() and d[0].isalnum())]
    comunes = [d for d in aprende if d[0].isascii() and d[0].isalnum()]
    todo["uji"] = junta(_uji_lote, [(l, med, 14, 100 + i) for i, l in enumerate(partir(comunes, 64))] + [(l, med, 30, 900 + i) for i, l in enumerate(partir(raros, 64))])
    todo["basura"] = junta(_basura_lote, [(aprende, med, 400, 2000 + i) for i in range(48)])
    x, y = emnist("train", 3200)
    todo["emnist"] = junta(_emnist_lote, [(x[i::200], y[i::200], 3000 + i, 1) for i in range(200)])
    todo["fuentes"] = junta(_fuente_lote, [(f, 16, 4000 + i) for i, f in enumerate(fuentes())])
    todo["plantillas"] = junta(_plantilla_lote, [(l, 24, 5000 + i) for i, l in enumerate(partir(plantillas("Ian") + plantillas("Jorge"), 32))])
    for k, (a, b) in todo.items():
        print(f"  {k}: {len(b)}", flush=True)
    np.savez(T / "aprende.npz", **{f"x_{k}": a for k, (a, _) in todo.items()}, **{f"y_{k}": b for k, (_, b) in todo.items()})
    x, y = emnist("test", 300)
    pr = {"uji": junta(_uji_lote, [(l, med, 2, 7000 + i) for i, l in enumerate(partir(prueba, 32))]), "emnist": junta(_emnist_lote, [(x[i::32], y[i::32], 7100 + i, 1) for i in range(32)]),
          "ian": junta(_plantilla_lote, [(plantillas("Ian"), 1, 1)]), "jorge": junta(_plantilla_lote, [(plantillas("Jorge"), 1, 1)])}
    np.savez(T / "prueba.npz", **{f"x_{k}": a for k, (a, _) in pr.items()}, **{f"y_{k}": b for k, (_, b) in pr.items()})


if __name__ == "__main__":
    armar()
