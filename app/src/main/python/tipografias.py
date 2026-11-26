"""Manejo de tipografías (una por persona). Cada una vive en tipografias/<Nombre>/glyphs/.
Para agregar otra: python agregar_tipografia.py Nombre plantilla_llena.pdf [plantilla_extra_llena.pdf]"""
from pathlib import Path

RAIZ = Path(__file__).resolve().parent / "tipografias"
PREDETERMINADA = "Ian"


def listar():
    """Nombres de las tipografías que tienen glyphs/index.json (Ian primero, el resto en orden alfabético)."""
    if not RAIZ.exists():
        return []
    nombres = sorted(p.name for p in RAIZ.iterdir() if (p / "glyphs" / "index.json").exists())
    if PREDETERMINADA in nombres:
        nombres.remove(PREDETERMINADA)
        nombres.insert(0, PREDETERMINADA)
    return nombres


def carpeta_glifos(nombre=PREDETERMINADA):
    """Ruta absoluta de la carpeta glyphs de esa tipografía."""
    return RAIZ / nombre / "glyphs"
