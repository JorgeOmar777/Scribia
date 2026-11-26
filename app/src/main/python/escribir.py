"""
Escribe un texto con TU letra sobre una hoja de libreta (o una foto de tu hoja).

    python escribir.py --texto "Hola, esta es mi letra." --salida hoja.png
    python escribir.py --archivo apunte.txt --fondo cuadros --tinta azul
    python escribir.py --archivo apunte.txt --fondo mi_hoja.jpg --interlineado 70 --primera-linea 250 --margen-izq 200

Fondos:  rayas (default) | cuadros | blanca | ruta a una foto (jpg/png)
Tintas:  negro (default) | azul | lapiz
Etapa 1: texto, números y símbolos sueltos. Fracciones, raíces y exponentes son la etapa 2 (ver NOTAS_PROYECTO.md).
"""
import argparse
import string
import json
import math
import random
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

import layout as L
import escena as E



def _binary_erosion_cross(mask):
    """SciPy ndimage.binary_erosion default cross structure, with zero-valued borders."""
    b = np.asarray(mask, dtype=bool)
    padded = np.pad(b, 1, mode="constant", constant_values=False)
    return (padded[1:-1, 1:-1] & padded[:-2, 1:-1] & padded[2:, 1:-1]
            & padded[1:-1, :-2] & padded[1:-1, 2:])


def _edt_1d(values):
    """Exact squared Euclidean distance transform for one dimension (Felzenszwalb-Huttenlocher)."""
    f = np.asarray(values, dtype=np.float64)
    n = f.size
    finite = np.flatnonzero(np.isfinite(f))
    out = np.full(n, np.inf, dtype=np.float64)
    if finite.size == 0:
        return out
    v = np.empty(finite.size, dtype=np.int64)
    z = np.empty(finite.size + 1, dtype=np.float64)
    k = 0
    v[0] = finite[0]
    z[0] = -np.inf
    z[1] = np.inf
    for q in finite[1:]:
        q = int(q)
        while True:
            vk = int(v[k])
            cross = ((f[q] + q*q) - (f[vk] + vk*vk)) / (2.0*q - 2.0*vk)
            if cross > z[k] or k == 0:
                break
            k -= 1
        if cross <= z[k] and k == 0:
            # The new site dominates the first site for every coordinate.
            v[0] = q
            z[1] = np.inf
            continue
        k += 1
        v[k] = q
        z[k] = cross
        z[k+1] = np.inf
    k = 0
    for q in range(n):
        while z[k+1] < q:
            k += 1
        delta = q - int(v[k])
        out[q] = delta*delta + f[int(v[k])]
    return out


def _distance_transform_to_ink(ink_mask):
    """Euclidean distance (in pixels) from each background pixel to the nearest ink pixel."""
    ink = np.asarray(ink_mask, dtype=bool)
    h, w = ink.shape
    costs = np.where(ink, 0.0, np.inf)
    horizontal = np.empty((h, w), dtype=np.float64)
    for y in range(h):
        horizontal[y, :] = _edt_1d(costs[y, :])
    squared = np.empty((h, w), dtype=np.float64)
    for x in range(w):
        squared[:, x] = _edt_1d(horizontal[:, x])
    return np.sqrt(squared)


# --- caracteres que se arman con otros -------------------------------------------------
ACENTOS = {
    "á": ("a", "acute"), "é": ("e", "acute"), "í": ("i", "acute"), "ó": ("o", "acute"), "ú": ("u", "acute"),
    "Á": ("A", "acute"), "É": ("E", "acute"), "Í": ("I", "acute"), "Ó": ("O", "acute"), "Ú": ("U", "acute"),
    "ñ": ("n", "tilde"), "Ñ": ("N", "tilde"), "ü": ("u", "dots"), "Ü": ("U", "dots"),
}
SUSTITUCIONES = {"—": "-", "–": "-", "−": "-", "“": '"', "”": '"', "’": "'", "‘": "'", "`": "'",
                 "·": "*", "∗": "*", "≈": "=", "\t": "    "}

MAX_PAGINAS = 40   # tope de hojas por generación (para no saturar la memoria)


class _LimitePaginas(Exception):
    pass


TINTAS = {  # negro/azul usan color fijo; lápiz usa la textura por píxel de _textura_grafito.
    "negro": ((26, 26, 30), 0.96, 0.0),
    "azul": ((24, 44, 150), 0.93, 0.0),
    "lapiz": ((66, 66, 64), 1.0, 0.0),  # tono medio de referencia; la textura real se genera aparte
}

REAL_DIR = Path(__file__).resolve().parent / "fondos_reales"
REAL_CONFIG = REAL_DIR / "fondos.json"


def fondos_reales():
    """Devuelve las fotos de hoja y sus cuadriláteros ya calibrados."""
    if not REAL_CONFIG.exists():
        raise FileNotFoundError(f"No se encontró la calibración de fondos reales: {REAL_CONFIG}")
    data = json.loads(REAL_CONFIG.read_text(encoding="utf-8"))
    templates = []
    for item in data.get("templates", []):
        image_path = REAL_DIR / item["image"]
        if not image_path.exists():
            continue
        quad = np.asarray(item["quad"], dtype=np.float64)
        if quad.shape != (4, 2):
            continue
        templates.append((image_path, quad))
    if not templates:
        raise FileNotFoundError("No hay fotografías reales calibradas en la carpeta fondos_reales.")
    return templates


def secuencia_fondos_reales(semilla, cantidad):
    """Alterna ángulos sin repetir una misma foto hasta recorrer los disponibles."""
    total = len(fondos_reales())
    rng = random.Random(semilla)
    resultado = []
    anterior = None
    while len(resultado) < cantidad:
        bloque = list(range(total))
        rng.shuffle(bloque)
        if len(bloque) > 1 and bloque[0] == anterior:
            bloque[0], bloque[1] = bloque[1], bloque[0]
        resultado.extend(bloque)
        anterior = bloque[-1]
    return resultado[:cantidad]


def _homografia(origen, destino):
    """Coeficientes (a..h) de la perspectiva que lleva cada punto de `origen` a su punto de `destino`."""
    rows, values = [], []
    for (x, y), (u, v) in zip(origen, destino):
        rows.append([x, y, 1, 0, 0, 0, -u * x, -u * y])
        values.append(u)
        rows.append([0, 0, 0, x, y, 1, -v * x, -v * y])
        values.append(v)
    coeffs = np.linalg.solve(np.asarray(rows, dtype=np.float64), np.asarray(values, dtype=np.float64))
    return tuple(float(v) for v in coeffs)


def _esquinas_lienzo(canvas_size):
    w, h = canvas_size
    return [(0, 0), (w - 1, 0), (w - 1, h - 1), (0, h - 1)]


def _perspective_coefficients(photo_quad, canvas_size):
    """Mapa inverso: coordenadas de la foto -> coordenadas del lienzo manuscrito."""
    return _homografia(photo_quad, _esquinas_lienzo(canvas_size))


def _mascara_suavizada(ink, radius=0.68):
    """Normaliza la máscara manuscrita y suaviza apenas sus bordes."""
    if isinstance(ink, Image.Image):
        mask_image = ink.convert("L")
    else:
        arr = np.asarray(ink)
        if arr.dtype == np.uint8:
            mask_image = Image.fromarray(arr, mode="L")
        else:
            mask_image = Image.fromarray((np.clip(arr, 0, 1) * 255).astype(np.uint8), mode="L")
    return mask_image.filter(ImageFilter.GaussianBlur(radius=radius))


def _noise_field(width, height, cell, rng):
    """Ruido suave ampliado desde una cuadrícula pequeña, igual que la muestra de grafito."""
    grid_h = max(2, math.ceil(height / cell))
    grid_w = max(2, math.ceil(width / cell))
    tiny = rng.normal(127.5, 34.0, (grid_h, grid_w)).clip(0, 255).astype(np.uint8)
    enlarged = Image.fromarray(tiny, mode="L").resize(
        (width, height), Image.Resampling.BICUBIC
    )
    return (np.asarray(enlarged, dtype=np.float32) - 127.5) / 34.0


def _textura_grafito(width, height, rng):
    """Genera el color y el depósito granular exactos del programa de referencia."""
    coarse = _noise_field(width, height, 58, rng)
    medium = _noise_field(width, height, 13, rng)

    # Ruido alargado horizontalmente: pequeñas pasadas de grafito.
    streak_h = max(2, math.ceil(height / 8))
    streak_w = max(2, math.ceil(width / 10))
    streak_seed = rng.normal(127.5, 34.0, (streak_h, streak_w)).clip(0, 255).astype(np.uint8)
    streak_image = Image.fromarray(streak_seed, mode="L").resize(
        (width, height), Image.Resampling.BICUBIC
    )
    streak = (np.asarray(streak_image, dtype=np.float32) - 127.5) / 34.0

    fine = rng.normal(0.0, 1.0, (height, width)).astype(np.float32)
    micro = rng.normal(0.0, 4.0, (height, width)).astype(np.float32)

    # Partículas y rayitas irregulares, recortadas por la máscara de escritura.
    grit_image = Image.new("L", (width, height), 128)
    grit_draw = ImageDraw.Draw(grit_image)
    mark_count = max(1, int(width * height * 0.012))  # mantiene la misma densidad al generar solo el recorte escrito
    for _ in range(mark_count):
        x = int(rng.integers(0, width))
        y = int(rng.integers(0, height))
        contrast = int(rng.integers(45, 112))
        shade = 128 + contrast if rng.random() < 0.48 else 128 - contrast
        length = int(rng.integers(1, 11))
        dy = int(rng.integers(-2, 3))
        grit_draw.line(
            (x, y, min(width - 1, x + length), max(0, min(height - 1, y + dy))),
            fill=max(0, min(255, shade)), width=1
        )
        if rng.random() < 0.22:
            radius = int(rng.integers(1, 3))
            grit_draw.ellipse(
                (x - radius, y - radius, x + radius, y + radius),
                fill=max(0, min(255, shade))
            )
    grit = np.asarray(grit_image, dtype=np.float32) - 128.0

    particles = rng.random((height, width), dtype=np.float32)
    flecks = np.zeros((height, width), dtype=np.float32)
    flecks[particles < 0.010] = 28.0
    flecks[particles > 0.990] = -25.0

    tonal_variation = (
        coarse * 14.0 + medium * 10.0 + streak * 11.0 + fine * 12.0
        + micro + grit * 0.24 + flecks
    )
    tone = 66.0 + tonal_variation

    graphite = np.empty((height, width, 3), dtype=np.uint8)
    graphite[:, :, 0] = np.clip(tone + 1.2 + coarse * 0.35, 0, 255).astype(np.uint8)
    graphite[:, :, 1] = np.clip(tone + 0.1, 0, 255).astype(np.uint8)
    graphite[:, :, 2] = np.clip(tone - 2.4 - coarse * 0.25, 0, 255).astype(np.uint8)

    deposit = np.clip(
        0.925 + fine * 0.045 + streak * 0.040 + medium * 0.018,
        0.60, 1.0,
    )
    return graphite, deposit


def _zona_activa(mask_image, padding=2):
    """Recorta la región escrita para generar el grano solo donde hace falta."""
    bbox = mask_image.getbbox()
    if not bbox:
        return None
    x0, y0, x1, y1 = bbox
    return (
        max(0, x0 - padding), max(0, y0 - padding),
        min(mask_image.width, x1 + padding), min(mask_image.height, y1 + padding),
    )


def _componer_grafito(fondo, ink, rng):
    """Pinta con el grafito texturizado de referencia sobre un fondo digital."""
    mask_image = _mascara_suavizada(ink)
    box = _zona_activa(mask_image)
    if box is None:
        return Image.fromarray(np.asarray(fondo, dtype=np.uint8).copy(), mode="RGB")

    x0, y0, x1, y1 = box
    mask = np.asarray(mask_image.crop(box), dtype=np.float32) / 255.0
    graphite, deposit = _textura_grafito(x1 - x0, y1 - y0, rng)
    alpha = np.clip(mask * deposit, 0.0, 1.0)[:, :, None]

    background = np.asarray(fondo, dtype=np.float32).copy()
    region = background[y0:y1, x0:x1]
    background[y0:y1, x0:x1] = region * (1.0 - alpha) + graphite.astype(np.float32) * alpha
    return Image.fromarray(np.clip(background, 0, 255).astype(np.uint8), mode="RGB")


def _alpha_tinta(ink, tinta, rng):
    """Convierte la máscara en presión de tinta; el lápiz usa su compositor granular propio."""
    if isinstance(ink, Image.Image):
        mask = np.asarray(ink.convert("L"), dtype=np.uint8)
    else:
        arr = np.asarray(ink)
        if arr.dtype == np.uint8:
            mask = arr
        else:
            mask = (np.clip(arr, 0, 1) * 255).astype(np.uint8)
    softened = Image.fromarray(mask).filter(ImageFilter.GaussianBlur(radius=0.7))
    alpha = np.asarray(softened, dtype=np.float32) / 255.0
    color, opacity, grain = TINTAS[tinta]
    alpha *= opacity

    if grain:
        alpha *= (1 - grain) + grain * rng.random(alpha.shape).astype(np.float32)
    else:
        h, w = alpha.shape
        low = rng.normal(0, 1, (max(2, h // 120), max(2, w // 120))).astype(np.float32)
        low = np.asarray(Image.fromarray(low, "F").resize((w, h), Image.Resampling.BICUBIC))
        alpha *= np.clip(1 + 0.05 * low, 0.85, 1.0)
    return np.clip(alpha, 0, 1), color


def componer_tinta(fondo, ink, tinta, rng):
    """Compone la máscara manuscrita sobre un fondo RGB ya preparado."""
    if tinta == "lapiz":
        return _componer_grafito(fondo, ink, rng)
    fondo_arr = np.asarray(fondo, dtype=np.float32)
    alpha, color = _alpha_tinta(ink, tinta, rng)
    out = fondo_arr * (1 - alpha[..., None]) + np.asarray(color, np.float32) * alpha[..., None]
    return Image.fromarray(np.clip(out, 0, 255).astype(np.uint8))


def componer_fondo_real(ink, indice, tinta="lapiz", semilla=0):
    """Proyecta la escritura sobre la cuadrícula real conservando su perspectiva."""
    templates = fondos_reales()
    image_path, quad = templates[indice % len(templates)]
    photo = Image.open(image_path).convert("RGB")
    ink_image = ink if isinstance(ink, Image.Image) else Image.fromarray(np.asarray(ink, dtype=np.uint8))
    canvas_size = ink_image.size
    rng = np.random.default_rng(int(semilla) + 104729 * int(indice + 1))
    coeffs = _perspective_coefficients(quad, canvas_size)

    if tinta == "lapiz":
        # Creamos el color y el depósito de grafito en las coordenadas del lienzo,
        # y proyectamos ambas capas con la misma homografía que la máscara.
        mask_image = _mascara_suavizada(ink_image)
        box = _zona_activa(mask_image)
        if box is None:
            return photo
        x0, y0, x1, y1 = box
        mask = np.asarray(mask_image.crop(box), dtype=np.float32) / 255.0
        graphite, deposit = _textura_grafito(x1 - x0, y1 - y0, rng)
        alpha = np.clip(mask * deposit, 0.0, 1.0)
        alpha_image = Image.fromarray(np.clip(alpha * 255, 0, 255).astype(np.uint8), "L")
        graphite_image = Image.fromarray(graphite, mode="RGB")

        # La transformación inversa ahora apunta al recorte local de la máscara.
        a, b, c, d, e, f, g, h = coeffs
        crop_coeffs = (a, b, c - x0, d, e, f - y0, g, h)
        warped_alpha = alpha_image.transform(
            photo.size, Image.Transform.PERSPECTIVE, crop_coeffs,
            resample=Image.Resampling.BICUBIC, fillcolor=0
        )
        warped_graphite = graphite_image.transform(
            photo.size, Image.Transform.PERSPECTIVE, crop_coeffs,
            resample=Image.Resampling.BICUBIC, fillcolor=(66, 66, 64)
        )
        opacity = np.asarray(warped_alpha, dtype=np.float32) / 255.0
        base = np.asarray(photo, dtype=np.float32)
        graphite_arr = np.asarray(warped_graphite, dtype=np.float32)
        out = base * (1.0 - opacity[..., None]) + graphite_arr * opacity[..., None]
    else:
        alpha, color = _alpha_tinta(ink_image, tinta, rng)
        alpha_image = Image.fromarray(np.clip(alpha * 255, 0, 255).astype(np.uint8), "L")
        warped = alpha_image.transform(
            photo.size, Image.Transform.PERSPECTIVE, coeffs,
            resample=Image.Resampling.BICUBIC, fillcolor=0
        )
        opacity = np.asarray(warped, dtype=np.float32) / 255.0
        base = np.asarray(photo, dtype=np.float32)
        out = base * (1 - opacity[..., None]) + np.asarray(color, np.float32) * opacity[..., None]
    return Image.fromarray(np.clip(out, 0, 255).astype(np.uint8))


def semilla_de_pagina(semilla, numero):
    """Semilla propia de cada hoja (fondo + grano de tinta), para poder recomponerla igual después de editar."""
    return int(np.random.default_rng([int(semilla), int(numero)]).integers(1, 2**31 - 1))


def componer_pagina_escena(escena, p):
    """Hoja final (imagen RGB) de la página `p` de una Escena, con sus capas ya movidas (dx, dy).
    La usan la primera generación y el botón Editar, así que el resultado es consistente."""
    pag = escena.paginas[p]
    ink = E.tinta_de_capas(pag.capas, escena.ancho, escena.alto)
    if escena.fondo == "real":
        return componer_fondo_real(ink, pag.indice_real, escena.tinta, escena.semilla)
    rng = np.random.default_rng(pag.semilla)
    fondo = hacer_fondo(escena.fondo, escena.ancho, escena.alto, escena.interlineado,
                        escena.primera_linea, escena.margen_izq, rng)
    return componer_tinta(fondo, ink, escena.tinta, rng)


def fondo_para_editor(escena, p):
    """Solo el papel de la página `p` (sin escritura), en las coordenadas planas de la hoja.
    En «Fondo real» desdobla la foto de la libreta para que se vea la cuadrícula recta."""
    pag = escena.paginas[p]
    W, H = escena.ancho, escena.alto
    if escena.fondo == "real":
        image_path, quad = fondos_reales()[pag.indice_real % len(fondos_reales())]
        photo = Image.open(image_path).convert("RGB")
        coefs = _homografia(_esquinas_lienzo((W, H)), quad)   # lienzo -> foto
        return photo.transform((W, H), Image.Transform.PERSPECTIVE, coefs,
                               resample=Image.Resampling.BICUBIC, fillcolor=(232, 232, 232))
    rng = np.random.default_rng(pag.semilla)
    fondo = hacer_fondo(escena.fondo, W, H, escena.interlineado, escena.primera_linea, escena.margen_izq, rng)
    return Image.fromarray(np.clip(fondo, 0, 255).astype(np.uint8))


class Glifos:
    def __init__(self, carpeta="glyphs"):
        carpeta = Path(carpeta)
        ruta = carpeta / "index.json"
        if not ruta.exists():
            sys.exit(f"No encuentro {ruta}. Primero corre extraer_letras.py con tu plantilla llena.")
        idx = json.loads(ruta.read_text(encoding="utf-8"))
        self.m = {s: [np.array(Image.open(carpeta / f).convert("L")) for f in fs]
                  for s, fs in idx["glifos"].items() if fs}
        self.bolsas, self.ultimo = {}, {}
        self.grosores = {}   # slug -> (grosor antes, grosor meta) de las letras que se engrosaron
        self.factores = {}   # slug -> factor de escala aplicado por la normalización (para revisar)
        self._normalizar_tamanos()
        self._normalizar_grosor()

        def med(slugs, dim=0):
            v = [m.shape[dim] for s in slugs for m in self.m.get(s, [])]
            return float(np.median(v)) if v else None
        self.xh = med(["lower_" + c for c in "acemnorsuvwxz"]) or 40.0
        self.cap = med(["upper_" + c for c in "ABCDEFGHKLMNOPRSTUVWXYZ"]) or self.xh * 1.6
        d = [m.shape[0] - self.xh for s in ("lower_g", "lower_p", "lower_q", "lower_y") for m in self.m.get(s, [])]
        self.desc = max(float(np.median(d)), 0.2 * self.xh) if d else 0.4 * self.xh

    # --- igualar tamaños -------------------------------------------------------------------
    # Cada letra se recorta al borde de su tinta, así que su tamaño depende de qué tan grande la
    # dibujó la persona en su cuadro (una "d" chiquita queda chiquita). Aquí se corrige: cada
    # carácter tiene una altura esperada según su clase (letra de altura-x, ascendente, mayúscula,
    # número...) y, si la altura mediana de sus muestras se sale de la banda, se reescalan todas
    # sus variantes juntas (mismo factor, para no perder la variación natural entre ellas).
    BANDA_CHICA = 0.90   # por debajo de 90 % del objetivo se agranda
    BANDA_GRANDE = 1.10  # por encima de 110 % del objetivo se reduce
    CRECE_MAX = 1.8      # tope al agrandar una letra minúscula
    CRECE_MAX_REDONDAS = 1.3   # tope para mayúsculas y números (si no, una O chica sale ancha y gorda)

    def _alto_mediano(self, s):
        v = [m.shape[0] for m in self.m.get(s, [])]
        return float(np.median(v)) if v else None

    def _mediana_de(self, slugs):
        v = [self._alto_mediano(s) for s in slugs if self._alto_mediano(s)]
        return float(np.median(v)) if v else None

    def objetivos_de_tamano(self):
        """Altura esperada (en px del recorte) de cada carácter según su clase. {} si faltan referencias."""
        bajas = lambda letras: ["lower_" + c for c in letras]
        xh = self._mediana_de(bajas("aouvwx"))           # letras "de renglón" que casi nunca salen mal
        asc = self._mediana_de(bajas("bhkl"))            # letras con palito hacia arriba (d y f se corrigen contra ellas)
        cap = self._mediana_de(["upper_" + c for c in string.ascii_uppercase])
        if not (xh and asc and cap):
            return {}
        desc = max((self._mediana_de(bajas("gpqy")) or xh) - xh, 0.25 * xh)
        num = self._mediana_de(["digit_" + c for c in string.digits]) or cap
        obj = {}
        for c in "acemnorsuvwxz":
            obj["lower_" + c] = xh
        for c in "bdfhkl":
            obj["lower_" + c] = asc
        obj["lower_t"] = 0.9 * asc                       # la t es un poco más baja que la b
        obj["lower_i"] = 1.3 * xh                        # cuerpo + puntito
        obj["lower_j"] = 0.95 * asc + desc               # puntito + cuerpo + colita
        for c in "gpqy":
            obj["lower_" + c] = xh + desc
        for c in string.ascii_uppercase:
            obj["upper_" + c] = cap
        for c in string.digits:
            obj["digit_" + c] = num
        return obj

    def _normalizar_tamanos(self):
        for s, objetivo in self.objetivos_de_tamano().items():
            alto = self._alto_mediano(s)
            if not alto:
                continue
            razon = alto / objetivo
            if self.BANDA_CHICA <= razon <= self.BANDA_GRANDE:
                continue
            k = 1.0 / razon
            k = min(k, self.CRECE_MAX if s.startswith("lower_") else self.CRECE_MAX_REDONDAS)
            self.m[s] = [self._escalar(m, k) for m in self.m[s]]
            self.factores[s] = k

    # --- igualar el grosor del trazo --------------------------------------------------------
    # Si una persona usó otro grosor de pluma en una hoja de la plantilla, esas letras se ven más
    # finas que las demás. Las que quedan por debajo del 80 % del grosor típico se engruesan
    # (dilatación suave con borde antialiasado) hasta ~90 % del grosor típico. No se adelgaza nada.
    GROSOR_MINIMO = 0.80
    GROSOR_META = 0.90

    @staticmethod
    def _grosor_de(m):
        """Grosor aproximado del trazo en px: 2 * área / perímetro de la tinta."""
        b = m > 127
        if b.sum() < 20:
            return None
        borde = b & ~_binary_erosion_cross(b)
        return 2.0 * b.sum() / max(int(borde.sum()), 1)

    def _grosor_mediano(self, s):
        v = [g for g in (self._grosor_de(m) for m in self.m.get(s, [])) if g]
        return float(np.median(v)) if v else None

    @staticmethod
    def _engrosar(m, extra):
        """Engruesa el trazo `extra` px en total (extra/2 por lado) y recorta al borde de la tinta."""
        r = extra / 2.0
        pad = int(math.ceil(r)) + 2
        a = np.pad(m.astype(np.float32) / 255.0, pad)
        dist = _distance_transform_to_ink(a >= 0.5)               # distancia a la tinta
        grande = np.clip(r + 0.5 - dist, 0.0, 1.0)              # borde suave a r px de la tinta
        out = np.maximum(a, grande)
        ys, xs = np.nonzero(out > 0.05)
        out = out[ys.min():ys.max() + 1, xs.min():xs.max() + 1]
        return (out * 255).astype(np.uint8)

    def _normalizar_grosor(self):
        slugs = [s for s in self.m if s.startswith(("lower_", "upper_", "digit_"))]
        gruesos = {s: self._grosor_mediano(s) for s in slugs}
        gruesos = {s: g for s, g in gruesos.items() if g}
        if len(gruesos) < 10:
            return
        tipico = float(np.median(list(gruesos.values())))
        self.grosores = {}
        for s, g in gruesos.items():
            if g >= self.GROSOR_MINIMO * tipico:
                continue
            extra = self.GROSOR_META * tipico - g
            self.m[s] = [self._engrosar(m, extra) for m in self.m[s]]
            self.grosores[s] = (round(g, 1), round(self.GROSOR_META * tipico, 1))

    # --- dónde cae la línea base de cada carácter, medida desde la parte de arriba de su recorte
    def base_desde_arriba(self, s, h):
        xh, cap, eje = self.xh, self.cap, 0.5 * self.xh
        if s in ("lower_g", "lower_p", "lower_q", "lower_y"):
            return min(xh, h - 1)
        if s == "lower_j":
            return h - self.desc
        if s == "upper_Q":
            return min(cap, h)
        if s == "comma":
            return 0.4 * h
        if s == "semicolon":
            return 0.72 * h
        if s in ("apostrophe", "quote", "acute", "asterisk"):
            return cap
        if s in ("plus", "minus", "equals", "noteq", "times", "divide", "lt", "gt", "infinity", "tilde", "rule"):
            return h / 2 + eje
        if s in ("lparen", "rparen", "lbracket", "rbracket", "lbrace", "rbrace", "pipe", "integral", "slash"):
            return h / 2 + 0.4 * cap
        if s in ("iquestion", "iexclam"):
            return 0.75 * h
        return float(h)

    def elegir(self, s, rng):
        bolsa = self.bolsas.get(s)
        if not bolsa:
            bolsa = list(range(len(self.m[s])))
            rng.shuffle(bolsa)
            if len(bolsa) > 1 and self.ultimo.get(s) == bolsa[-1]:
                bolsa[0], bolsa[-1] = bolsa[-1], bolsa[0]
            self.bolsas[s] = bolsa
        i = bolsa.pop()
        self.ultimo[s] = i
        return i

    def simple(self, s, rng):
        m = self.m[s][self.elegir(s, rng)]
        return m, self.base_desde_arriba(s, m.shape[0])

    @staticmethod
    def _sin_punto(m):
        """Quita el puntito de una 'i' (para ponerle acento encima)."""
        filas = m.max(axis=1) > 25
        i, n = 0, len(filas)
        while i < n and not filas[i]:
            i += 1
        while i < n and filas[i]:
            i += 1
        j = i
        while j < n and not filas[j]:
            j += 1
        return m[j:] if j < n and (n - j) > 0.4 * n else m

    def compuesto(self, base, marca, rng):
        sb = L.slug(base)
        mb, bl_b = self.simple(sb, rng)
        if sb == "lower_i":
            mb = self._sin_punto(mb)
            bl_b = float(mb.shape[0])
        if marca == "acute":
            sm = "acute" if "acute" in self.m else "apostrophe"
            ma, _ = self.simple(sm, rng)
            k = 0.8 if sm == "apostrophe" else 1.0
            ma = self._escalar(ma, k)
            cx = 0.62
        elif marca == "tilde":
            sm = "tilde" if "tilde" in self.m else "minus"
            ma, _ = self.simple(sm, rng)
            k = min(0.95 * mb.shape[1] / ma.shape[1], 1.0)
            ma = self._escalar(ma, k)
            cx = 0.5
        else:  # dots (diéresis)
            p1, _ = self.simple("period", rng)
            p2, _ = self.simple("period", rng)
            p1, p2 = self._escalar(p1, 0.8), self._escalar(p2, 0.8)
            sep = int(0.25 * mb.shape[1])
            h = max(p1.shape[0], p2.shape[0])
            ma = np.zeros((h, p1.shape[1] + sep + p2.shape[1]), np.uint8)
            ma[:p1.shape[0], :p1.shape[1]] = p1
            ma[:p2.shape[0], p1.shape[1] + sep:] = p2
            cx = 0.5
        gap = int(0.16 * self.cap)
        W = max(mb.shape[1], ma.shape[1])
        H = ma.shape[0] + gap + mb.shape[0]
        lienzo = np.zeros((H, W), np.uint8)
        xb = (W - mb.shape[1]) // 2
        lienzo[ma.shape[0] + gap:, xb:xb + mb.shape[1]] = mb
        xa = int(np.clip(xb + cx * mb.shape[1] - ma.shape[1] / 2, 0, W - ma.shape[1]))
        lienzo[:ma.shape[0], xa:xa + ma.shape[1]] = np.maximum(lienzo[:ma.shape[0], xa:xa + ma.shape[1]], ma)
        return lienzo, ma.shape[0] + gap + bl_b

    @staticmethod
    def _escalar(m, k):
        if abs(k - 1) < 0.02:
            return m
        im = Image.fromarray(m).resize((max(1, int(m.shape[1] * k)), max(1, int(m.shape[0] * k))), Image.LANCZOS)
        return np.array(im)


# --- fondos ---------------------------------------------------------------------------------
def hacer_fondo(tipo, W, H, interl, primera, margen_izq, rng):
    if tipo not in ("rayas", "cuadros", "blanca"):
        im = Image.open(tipo).convert("RGB")
        k = max(W / im.width, H / im.height)
        im = im.resize((int(im.width * k) + 1, int(im.height * k) + 1), Image.LANCZOS)
        x0, y0 = (im.width - W) // 2, (im.height - H) // 2
        return np.asarray(im.crop((x0, y0, x0 + W, y0 + H)), dtype=np.float32).copy()

    img = np.ones((H, W, 3), np.float32) * np.array([250, 248, 241], np.float32)
    lf = rng.normal(size=(H // 220 + 2, W // 220 + 2)).astype(np.float32)
    lf = np.asarray(Image.fromarray(lf, "F").resize((W, H), Image.BICUBIC))
    img *= (1 + 0.012 * lf)[..., None]
    img += rng.normal(0, 1.5, (H, W)).astype(np.float32)[..., None]

    def linea_h(y, col, alfa, grosor=2):
        if 0 <= y < H - grosor:
            img[y:y + grosor] = img[y:y + grosor] * (1 - alfa) + np.array(col, np.float32) * alfa

    def linea_v(x, col, alfa, grosor=2):
        if 0 <= x < W - grosor:
            img[:, x:x + grosor] = img[:, x:x + grosor] * (1 - alfa) + np.array(col, np.float32) * alfa

    if tipo in ("rayas", "cuadros"):
        col = (140, 175, 215) if tipo == "rayas" else (170, 195, 225)
        y = primera + 4 - interl * ((primera + 4 - 80) // interl)
        while y < H - 40:
            linea_h(int(y), col, 0.55 + 0.15 * rng.random())
            y += interl
        if tipo == "cuadros":
            x = margen_izq - 35 - interl * ((margen_izq - 35) // interl)
            while x < W:
                linea_v(int(x), col, 0.5 + 0.15 * rng.random())
                x += interl
        if tipo == "rayas":
            linea_v(margen_izq - 38, (225, 120, 120), 0.65)
    return img


# --- el escritor -------------------------------------------------------------------------
class Escritor:
    def __init__(self, glifos, a):
        self.g = glifos
        self.a = a
        self.rng = random.Random(a.semilla)
        self.nrng = np.random.default_rng(a.semilla)
        self.escala = (a.tamano * a.interlineado) / glifos.cap
        self.faltan = set()

    def _spec(self, ch):
        if ch in ACENTOS:
            return ("comp",) + ACENTOS[ch]
        ch = SUSTITUCIONES.get(ch, ch)
        try:
            s = L.slug(ch)
        except ValueError:
            self.faltan.add(ch)
            return None
        if s not in self.g.m:
            self.faltan.add(ch)
            return None
        return ("simple", s)

    def item(self, ch):
        """Un carácter ya escalado, rotado y con su ancho de avance."""
        sp = self._spec(ch)
        if sp is None:
            return None
        if sp[0] == "comp":
            m, bl = self.g.compuesto(sp[1], sp[2], self.rng)
        else:
            m, bl = self.g.simple(sp[1], self.rng)
        k = self.escala * (1 + self.rng.uniform(-0.04, 0.04))
        h, w = m.shape
        im = Image.fromarray(m).resize((max(1, round(w * k)), max(1, round(h * k))), Image.LANCZOS)
        bl *= k
        ang = max(-3.0, min(3.0, self.rng.gauss(0, 1.3)))
        adv = im.width
        centro_dy = bl - im.height / 2
        im = im.rotate(ang, resample=Image.BICUBIC, expand=True)
        arr = np.asarray(im, dtype=np.float32) / 255.0
        return {"m": arr, "adv": adv, "bl": arr.shape[0] / 2 + centro_dy, "ch": ch}

    def palabra(self, txt):
        cap = self.g.cap * self.escala
        items, adv = [], 0.0
        for ch in txt:
            it = self.item(ch)
            if it is None:
                continue
            gap = 0.12 * cap * self.a.espaciado * (1 + self.rng.uniform(-0.35, 0.35))
            it["gap"] = gap
            items.append(it)
            adv += it["adv"] + gap
        return items, adv

    @staticmethod
    def _capa_de_puestos(puestos, texto):
        """Junta las letras ya colocadas de UN renglón en una sola capa (máscara + posición)."""
        x0 = min(px for px, py, arr in puestos)
        y0 = min(py for px, py, arr in puestos)
        x1 = max(px + arr.shape[1] for px, py, arr in puestos)
        y1 = max(py + arr.shape[0] for px, py, arr in puestos)
        buf = np.zeros((y1 - y0, x1 - x0), np.float32)
        for px, py, arr in puestos:
            reg = buf[py - y0:py - y0 + arr.shape[0], px - x0:px - x0 + arr.shape[1]]
            np.maximum(reg, arr, out=reg)
        return E.capa_desde_mascara((np.clip(buf, 0, 1) * 255).astype(np.uint8), x0, y0, texto)

    def renderizar(self, texto):
        """Devuelve una lista de páginas; cada página es una lista de capas (un renglón por capa)."""
        a = self.a
        W, H = a.ancho, a.alto
        cap = self.g.cap * self.escala
        util = W - a.margen_izq - a.margen_der
        espacio = 0.5 * cap * a.espaciado_palabras

        paginas, capas, y = [], None, None
        self.truncado = False

        def cerrar():
            """Guarda la hoja terminada. Si ya hay MAX_PAGINAS, se detiene."""
            if len(paginas) >= MAX_PAGINAS:
                raise _LimitePaginas()
            paginas.append(capas)

        def nueva():
            return [], float(a.primera_linea)

        capas, y = nueva()

        def dibujar_linea(items, y):
            x = a.margen_izq + self.rng.uniform(0, 5)
            amp = 0.05 * cap
            lam = self.rng.uniform(500, 900)
            fase = self.rng.uniform(0, 6.28)
            tilt = self.rng.uniform(-0.003, 0.003)
            x0 = x
            puestos, letras = [], []
            for it in items:
                if it == "esp":
                    x += espacio * (1 + self.rng.uniform(-0.2, 0.2))
                    letras.append(" ")
                    continue
                by = y + amp * math.sin(2 * math.pi * x / lam + fase) + tilt * (x - x0)
                by += max(-0.08 * cap, min(0.08 * cap, self.rng.gauss(0, 0.035 * cap)))
                arr = it["m"]
                cx = x + it["adv"] / 2
                px, py = int(round(cx - arr.shape[1] / 2)), int(round(by - it["bl"]))
                puestos.append((px, py, arr))
                letras.append(it.get("ch", ""))
                x += it["adv"] + it["gap"]
            if puestos:
                capa = self._capa_de_puestos(puestos, "".join(letras).strip())
                if capa is not None:
                    capas.append(capa)

        try:
            for parrafo in texto.split("\n"):
                linea, ancho = [], 0.0
                palabras = parrafo.split(" ")
                for pal in palabras:
                    if pal == "":
                        if linea:
                            linea.append("esp"); ancho += espacio
                        continue
                    items, adv = self.palabra(pal)
                    if not items:
                        continue
                    # palabra más larga que la línea: se parte
                    while adv > util and len(items) > 1:
                        corte, acum = 0, 0.0
                        for i, it in enumerate(items):
                            acum += it["adv"] + it["gap"]
                            if acum > util:
                                break
                            corte = i + 1
                        corte = max(corte, 1)
                        if linea:
                            dibujar_linea(linea, y); y += a.interlineado; linea, ancho = [], 0.0
                            if y > H - a.margen_inf:
                                cerrar(); capas, y = nueva()
                        dibujar_linea(items[:corte], y); y += a.interlineado
                        if y > H - a.margen_inf:
                            cerrar(); capas, y = nueva()
                        items = items[corte:]
                        adv = sum(i["adv"] + i["gap"] for i in items)
                    extra = espacio if linea else 0.0
                    if linea and ancho + extra + adv > util:
                        dibujar_linea(linea, y); y += a.interlineado; linea, ancho = [], 0.0
                        if y > H - a.margen_inf:
                            cerrar(); capas, y = nueva()
                        extra = 0.0
                    if linea:
                        linea.append("esp"); ancho += espacio
                    linea.extend(items); ancho += adv
                if linea:
                    while linea and linea[-1] == "esp":
                        linea.pop()
                    dibujar_linea(linea, y)
                y += a.interlineado
                if y > H - a.margen_inf:
                    cerrar(); capas, y = nueva()
        except _LimitePaginas:
            self.truncado = True
            return paginas
        if capas or not paginas:
            cerrar()
        return paginas

    def componer(self, ink, fondo):
        return componer_tinta(fondo, ink, self.a.tinta, self.nrng)


def main():
    ap = argparse.ArgumentParser(description="Escribe un texto con tu letra sobre una hoja de libreta.")
    ap.add_argument("--texto", help="texto a escribir (usa \\n para salto de línea)")
    ap.add_argument("--archivo", help="archivo .txt con el texto")
    ap.add_argument("--glifos", default="tipografias/Ian/glyphs", help="carpeta glyphs de la tipografía a usar")
    ap.add_argument("--salida", default="hoja.png")
    ap.add_argument("--fondo", default="rayas")
    ap.add_argument("--tinta", default="negro", choices=list(TINTAS))
    ap.add_argument("--ancho", type=int, default=1700)
    ap.add_argument("--alto", type=int, default=2200)
    ap.add_argument("--interlineado", type=int, default=62, help="separación entre renglones en px")
    ap.add_argument("--tamano", type=float, default=0.62, help="altura de las mayúsculas como fracción del interlineado")
    ap.add_argument("--primera-linea", type=int, default=200, dest="primera_linea", help="y del primer renglón (línea base)")
    ap.add_argument("--margen-izq", type=int, default=160, dest="margen_izq")
    ap.add_argument("--margen-der", type=int, default=90, dest="margen_der")
    ap.add_argument("--margen-inf", type=int, default=110, dest="margen_inf")
    ap.add_argument("--espaciado", type=float, default=1.0, help="separación entre letras (1 = normal)")
    ap.add_argument("--espaciado-palabras", type=float, default=1.0, dest="espaciado_palabras")
    ap.add_argument("--semilla", type=int, default=7, help="cambia el número para obtener otra variación")
    ap.add_argument("--escena", default=None,
                    help="si se indica, guarda aquí (.npz) los renglones como capas para poder moverlos con «Editar»")
    a = ap.parse_args()

    if a.archivo:
        texto = Path(a.archivo).read_text(encoding="utf-8")
    elif a.texto:
        texto = a.texto.replace("\\n", "\n")
    else:
        sys.exit("Dame un --texto o un --archivo.")
    texto = texto.replace("\r", "")

    # En la foto real el lienzo completo se proyecta sobre la cuadrícula física.
    # Aumentamos la escala base para que las letras mantengan una altura manuscrita
    # natural en la fotografía, sin reducir el interlineado ni cambiar el modo digital.
    if a.fondo == "real":
        if abs(a.tamano - 0.62) < 1e-6:
            a.tamano = 0.95
        if a.interlineado == 62:
            a.interlineado = 90
    g = Glifos(a.glifos)
    e = Escritor(g, a)
    paginas = e.renderizar(texto)
    real_order = secuencia_fondos_reales(a.semilla, len(paginas)) if a.fondo == "real" else []
    escena = E.Escena(ancho=a.ancho, alto=a.alto, fondo=a.fondo, tinta=a.tinta,
                      interlineado=a.interlineado, primera_linea=a.primera_linea,
                      margen_izq=a.margen_izq, semilla=a.semilla, modo="texto")
    for i, capas in enumerate(paginas, 1):
        escena.paginas.append(E.PaginaEscena(
            capas=capas, semilla=semilla_de_pagina(a.semilla, i),
            indice_real=real_order[i - 1] if real_order else 0))
    salida = Path(a.salida)
    for i in range(1, len(paginas) + 1):
        im = componer_pagina_escena(escena, i - 1)
        ruta = salida if len(paginas) == 1 else salida.with_name(f"{salida.stem}_{i}{salida.suffix}")
        im.save(ruta, dpi=(200, 200), compress_level=1)   # PNG sin pérdida, guarda ~4 veces más rápido
        print("Guardado:", ruta)
    if a.escena:
        E.guardar_escena(escena, a.escena)
    if e.truncado:
        print(f"Aviso: el texto era demasiado largo; se guardaron las primeras {MAX_PAGINAS} páginas (máximo permitido).")
    if e.faltan:
        print("Sin plantilla para:", " ".join(sorted(e.faltan)),
              "-> llena la hoja extra (plantilla_extra.pdf) y corre extraer_letras.py con --orden orden_extra.txt")


if __name__ == "__main__":
    main()
