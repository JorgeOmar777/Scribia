"""Small bridge used by Kotlin/Chaquopy. Keeps the v19 rendering engines intact."""
from __future__ import annotations
import json
import random
from pathlib import Path
from types import SimpleNamespace

import escribir
import escena as E
import matematicas

BASE = Path(__file__).resolve().parent
FONTS = BASE / "tipografias"


def _glyph_dir(name: str) -> Path:
    safe = (name or "Ian").strip()
    candidate = FONTS / safe / "glyphs"
    if not (candidate / "index.json").is_file():
        raise ValueError(f"No existe la tipografía '{safe}' en los recursos incluidos.")
    return candidate


def get_typefaces_json() -> str:
    names = sorted(p.name for p in FONTS.iterdir() if (p / "glyphs" / "index.json").is_file())
    if "Ian" in names:
        names.remove("Ian")
        names.insert(0, "Ian")
    return json.dumps(names, ensure_ascii=False)


def _clean_output(out_dir: Path):
    out_dir.mkdir(parents=True, exist_ok=True)
    for p in out_dir.glob("scribia_result*.png"):
        p.unlink(missing_ok=True)
    (out_dir / "scribia_scene.npz").unlink(missing_ok=True)


def _result(out_dir: Path, pages: int, missing=None, truncated=False):
    files = []
    for i in range(1, pages + 1):
        name = "scribia_result.png" if i == 1 else f"scribia_result_{i}.png"
        path = out_dir / name
        if path.exists():
            files.append(str(path))
    return json.dumps({
        "files": files,
        "pages": len(files),
        "missing": list(missing or []),
        "truncated": bool(truncated),
        "scene": str(out_dir / "scribia_scene.npz"),
    }, ensure_ascii=False)


def generate_text(text: str, typeface: str, paper: str, background: str, ink: str,
                  seed: int, output_dir: str) -> str:
    text = (text or "").replace("\r", "")
    if not text.strip():
        raise ValueError("Escribe algo antes de generar.")
    glyph_dir = _glyph_dir(typeface)
    out_dir = Path(output_dir)
    _clean_output(out_dir)
    fondo = "real" if background == "real" else paper
    a = SimpleNamespace(
        semilla=int(seed), tamano=0.62, interlineado=62,
        espaciado=1.0, espaciado_palabras=1.0,
        ancho=1700, alto=2200, margen_izq=160, margen_der=90,
        margen_inf=110, primera_linea=200, tinta=ink,
    )
    # Match the exact adjustments in the v19 command-line entry point for real paper.
    if fondo == "real":
        a.tamano = 0.95
        a.interlineado = 90
    g = escribir.Glifos(str(glyph_dir))
    engine = escribir.Escritor(g, a)
    page_layers = engine.renderizar(text)
    real_order = escribir.secuencia_fondos_reales(a.semilla, len(page_layers)) if fondo == "real" else []
    scene = E.Escena(ancho=a.ancho, alto=a.alto, fondo=fondo, tinta=ink,
                     interlineado=a.interlineado, primera_linea=a.primera_linea,
                     margen_izq=a.margen_izq, semilla=a.semilla, modo="texto")
    for i, layers in enumerate(page_layers, 1):
        scene.paginas.append(E.PaginaEscena(
            capas=layers,
            semilla=escribir.semilla_de_pagina(a.semilla, i),
            indice_real=real_order[i - 1] if real_order else 0,
        ))
    for i in range(len(page_layers)):
        dest = out_dir / ("scribia_result.png" if i == 0 else f"scribia_result_{i+1}.png")
        escribir.componer_pagina_escena(scene, i).save(dest, dpi=(200, 200), compress_level=1)
    E.guardar_escena(scene, out_dir / "scribia_scene.npz")
    return _result(out_dir, len(page_layers), sorted(engine.faltan), engine.truncado)


def generate_math(source: str, typeface: str, paper: str, background: str, ink: str,
                  seed: int, output_dir: str) -> str:
    source = (source or "").replace("\r", "")
    if not source.strip():
        raise ValueError("Escribe una expresión antes de generar.")
    glyph_dir = _glyph_dir(typeface)
    out_dir = Path(output_dir)
    _clean_output(out_dir)
    fondo = "real" if background == "real" else paper
    missing = matematicas.render_to_file(
        source,
        out_dir / "scribia_result.png",
        fondo=fondo,
        tinta=ink,
        seed=int(seed),
        glyph_dir=str(glyph_dir),
        escena_ruta=str(out_dir / "scribia_scene.npz"),
    )
    # The existing renderer numbers additional pages with _2, _3, ...
    matches = [out_dir / "scribia_result.png"]
    i = 2
    while (out_dir / f"scribia_result_{i}.png").exists():
        matches.append(out_dir / f"scribia_result_{i}.png")
        i += 1
    return _result(out_dir, len(matches), sorted(missing), False)


def diagnostics_json() -> str:
    import numpy
    from PIL import __version__ as pillow_version
    return json.dumps({
        "engine": "Scribia v19 Python core",
        "numpy": numpy.__version__,
        "pillow": pillow_version,
        "typefaces": json.loads(get_typefaces_json()),
        "real_paper_photos": len(escribir.fondos_reales()),
    }, ensure_ascii=False)
