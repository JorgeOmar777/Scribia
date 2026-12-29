"""
Geometría compartida de las plantillas y lista de caracteres.
La usan hacer_plantilla.py (dibuja la hoja) y extraer_letras.py (recorta tus letras).
Si cambias algo aquí, hay que regenerar la plantilla.
Todas las medidas están en puntos PDF (1 pt = 1/72 pulgada), hoja carta.
"""
import string
from pathlib import Path

PAGE_W, PAGE_H = 612, 792
M = 40            # margen
LABEL_W = 62      # ancho de la columna con el nombre del carácter
COLS = 5          # versiones por fila
BOX_H = 58        # alto de cada cuadro
BOX_W = (PAGE_W - 2 * M - LABEL_W) / COLS
TOP = PAGE_H - M - 52          # y (origen abajo) donde empieza la primera fila
ROWS_PER_PAGE = 11

# Centros de los 4 cuadros negros de las esquinas, en puntos con origen ARRIBA-izquierda
CORNER_SIZE = 14
CORNERS = {
    "tl": (25, 25), "tr": (PAGE_W - 25, 25),
    "bl": (25, PAGE_H - 25), "br": (PAGE_W - 25, PAGE_H - 25),
}

# Nombre de carpeta para cada carácter especial (evita problemas de mayúsculas/minúsculas en Windows)
NAMES = {
    "+": "plus", "-": "minus", "=": "equals", "≠": "noteq",
    "(": "lparen", ")": "rparen", "[": "lbracket", "]": "rbracket",
    "{": "lbrace", "}": "rbrace", ".": "period", ",": "comma", ":": "colon",
    ";": "semicolon", "'": "apostrophe", "|": "pipe", "<": "lt", ">": "gt",
    "×": "times", "÷": "divide", "π": "pi", "∫": "integral", "∞": "infinity",
    "raya": "rule", "palomita": "check",
    # hoja extra
    "?": "question", "!": "exclam", "¿": "iquestion", "¡": "iexclam",
    "/": "slash", "*": "asterisk", "%": "percent", '"': "quote",
    "´": "acute", "~": "tilde",
}
# Símbolos matemáticos que se pueden practicar aparte (no están en las plantillas de Ian y Jorge)
MATE = {
    "√": "root", "≤": "le", "≥": "ge", "±": "pm", "∓": "mp", "·": "cdot", "≈": "approx", "≡": "equiv",
    "∮": "oint", "∂": "partial", "∇": "nabla", "′": "prime", "∑": "sum", "∏": "prod",
    "→": "to", "←": "from", "↔": "tofrom", "⇒": "implies", "⇔": "iff", "∈": "in", "∉": "notin", "⊂": "subset",
    "⊆": "subseteq", "∪": "cup", "∩": "cap", "∅": "empty", "∀": "forall", "∃": "exists", "∴": "therefore",
    "∝": "propto", "⊥": "perp", "∥": "parallel", "∠": "angle", "°": "degree", "…": "dots",
    "α": "alpha", "β": "beta", "γ": "gamma", "δ": "delta", "ε": "epsilon", "ζ": "zeta", "η": "eta", "θ": "theta",
    "ι": "iota", "κ": "kappa", "λ": "lambda", "μ": "mu", "ν": "nu", "ξ": "xi", "ρ": "rho", "σ": "sigma",
    "τ": "tau", "υ": "upsilon", "φ": "phi", "χ": "chi", "ψ": "psi", "ω": "omega",
    "Γ": "uGamma", "Δ": "uDelta", "Θ": "uTheta", "Λ": "uLambda", "Ξ": "uXi", "Π": "uPi", "Σ": "uSigma",
    "Φ": "uPhi", "Ψ": "uPsi", "Ω": "uOmega",
}
NAMES.update(MATE)
# Letras con acento dibujadas completas (sin muestra propia se arman con la letra y su marca) y otros signos de teclado
NAMES.update({
    "á": "acento_a", "é": "acento_e", "í": "acento_i", "ó": "acento_o", "ú": "acento_u",
    "Á": "acento_may_a", "É": "acento_may_e", "Í": "acento_may_i", "Ó": "acento_may_o", "Ú": "acento_may_u",
    "ñ": "virgulilla_n", "Ñ": "virgulilla_may_n", "ü": "dieresis_u", "Ü": "dieresis_may_u",
    "@": "at", "$": "dollar", "€": "euro", "&": "ampersand", "#": "hash", "_": "underscore",
})
NAME_TO_CHAR = {v: k for k, v in NAMES.items()}


def tiene_slug(ch: str) -> bool:
    return ch in NAMES or (len(ch) == 1 and ch.isascii() and ch.isalnum())


def slug(ch: str) -> str:
    """Carácter (o 'raya'/'palomita') -> nombre de carpeta."""
    if ch in NAMES:
        return NAMES[ch]
    if len(ch) == 1 and ch in string.ascii_lowercase:
        return "lower_" + ch
    if len(ch) == 1 and ch in string.ascii_uppercase:
        return "upper_" + ch
    if len(ch) == 1 and ch in string.digits:
        return "digit_" + ch
    raise ValueError(f"Carácter sin nombre: {ch!r}")


def slug_to_char(s: str) -> str:
    if s in NAME_TO_CHAR:
        return NAME_TO_CHAR[s]
    return s.split("_", 1)[1]


def leer_orden(ruta) -> list:
    """Lee un archivo de orden: un carácter (o 'raya'/'palomita') por línea."""
    out = []
    for linea in Path(ruta).read_text(encoding="utf-8").split("\n"):
        linea = linea.rstrip("\r")
        if linea != "":
            out.append(linea)
    return out


def celda_pt(fila: int, col: int):
    """Rectángulo (x0, y0, x1, y1) de un cuadro, en puntos, origen arriba-izquierda."""
    x0 = M + LABEL_W + col * BOX_W
    y0 = (PAGE_H - TOP) + fila * BOX_H
    return x0, y0, x0 + BOX_W, y0 + BOX_H
