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
    for p in out_dir.glob("typeflow_result*.png"):
        p.unlink(missing_ok=True)
    (out_dir / "typeflow_scene.npz").unlink(missing_ok=True)


def _result(out_dir: Path, pages: int, missing=None, truncated=False):
    files = []
    for i in range(1, pages + 1):
        name = "typeflow_result.png" if i == 1 else f"typeflow_result_{i}.png"
        path = out_dir / name
        if path.exists():
            files.append(str(path))
    return json.dumps({
        "files": files,
        "pages": len(files),
        "missing": list(missing or []),
        "truncated": bool(truncated),
        "scene": str(out_dir / "typeflow_scene.npz"),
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
        dest = out_dir / ("typeflow_result.png" if i == 0 else f"typeflow_result_{i+1}.png")
        escribir.componer_pagina_escena(scene, i).save(dest, dpi=(200, 200), compress_level=1)
    E.guardar_escena(scene, out_dir / "typeflow_scene.npz")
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
        out_dir / "typeflow_result.png",
        fondo=fondo,
        tinta=ink,
        seed=int(seed),
        glyph_dir=str(glyph_dir),
        escena_ruta=str(out_dir / "typeflow_scene.npz"),
    )
    # The existing renderer numbers additional pages with _2, _3, ...
    matches = [out_dir / "typeflow_result.png"]
    i = 2
    while (out_dir / f"typeflow_result_{i}.png").exists():
        matches.append(out_dir / f"typeflow_result_{i}.png")
        i += 1
    return _result(out_dir, len(matches), sorted(missing), False)


def diagnostics_json() -> str:
    import numpy
    from PIL import __version__ as pillow_version
    return json.dumps({
        "engine": "Typeflow v19 Python core",
        "numpy": numpy.__version__,
        "pillow": pillow_version,
        "typefaces": json.loads(get_typefaces_json()),
        "real_paper_photos": len(escribir.fondos_reales()),
    }, ensure_ascii=False)

# ---------------------------------------------------------------------------
# Editor de renglones Android: reutiliza el mismo ModeloEdicion de v19.
import edicion as _edicion

_EDITOR_SCENE = None
_EDITOR_MODEL = None
_EDITOR_SCENE_PATH = None
_EDITOR_SELECTED = None


def _editor_required():
    if _EDITOR_SCENE is None or _EDITOR_MODEL is None:
        raise RuntimeError("No hay una hoja abierta en el editor.")
    return _EDITOR_SCENE, _EDITOR_MODEL


def _editor_state(page: int) -> str:
    scene, model = _editor_required()
    p = max(0, min(int(page), model.n_paginas - 1))
    overlaps = model.encimadas(p)
    layers = []
    for i, capa in enumerate(model.capas(p)):
        x, y = model.posicion(p, i)
        layers.append({
            "index": i, "label": model.etiqueta(p, i), "text": capa.texto,
            "x": int(x), "y": int(y), "w": int(capa.ancho), "h": int(capa.alto),
            "dx": int(model.desp[p][i][0]), "dy": int(model.desp[p][i][1]),
            "overlap": i in overlaps,
        })
    return json.dumps({
        "page": p, "pages": model.n_paginas, "width": scene.ancho, "height": scene.alto,
        "selected": _EDITOR_SELECTED if _EDITOR_SELECTED is not None and _EDITOR_SELECTED < len(layers) else -1,
        "layers": layers, "overlaps": sorted(int(i) for i in overlaps),
        "can_undo": model.puede_deshacer(), "can_redo": model.puede_rehacer(),
        "can_reset": any(tuple(d) != (0, 0) for d in model.desp[p]),
        "has_changes": model.hay_cambios(),
    }, ensure_ascii=False)


def editor_open(scene_path: str) -> str:
    global _EDITOR_SCENE, _EDITOR_MODEL, _EDITOR_SCENE_PATH, _EDITOR_SELECTED
    path = Path(scene_path)
    if not path.is_file():
        raise FileNotFoundError("No se encontró la escena editable de esta hoja.")
    _EDITOR_SCENE = E.cargar_escena(path)
    if not _EDITOR_SCENE.paginas:
        raise ValueError("La escena no contiene páginas que se puedan editar.")
    _EDITOR_MODEL = _edicion.ModeloEdicion(_EDITOR_SCENE)
    _EDITOR_SCENE_PATH = path
    _EDITOR_SELECTED = None
    return _editor_state(0)


def editor_state(page: int) -> str:
    return _editor_state(page)


def editor_set_page(page: int) -> str:
    global _EDITOR_SELECTED
    _editor_required()
    _EDITOR_SELECTED = None
    return _editor_state(page)


def editor_select_index(page: int, index: int) -> str:
    global _EDITOR_SELECTED
    _, model = _editor_required()
    p = int(page)
    if 0 <= int(index) < len(model.capas(p)):
        _EDITOR_SELECTED = int(index)
    else:
        _EDITOR_SELECTED = None
    return _editor_state(p)


def editor_select_at(page: int, x: float, y: float, radio: int = 4) -> str:
    global _EDITOR_SELECTED
    _, model = _editor_required()
    p = int(page)
    candidates = model.candidatos(p, float(x), float(y), radio=max(2, int(radio)))
    _EDITOR_SELECTED = model.siguiente_candidato(candidates, _EDITOR_SELECTED)
    return _editor_state(p)


def editor_move(page: int, index: int, dx: int, dy: int, following: bool = False) -> str:
    global _EDITOR_SELECTED
    _, model = _editor_required()
    p, i = int(page), int(index)
    if not (0 <= i < len(model.capas(p))):
        raise IndexError("Selecciona primero un renglón válido.")
    _EDITOR_SELECTED = i
    model.empujar(p, i, int(dx), int(dy), bool(following))
    return _editor_state(p)


def editor_drag_move(page: int, index: int, dx: int, dy: int, following: bool = False) -> str:
    """Arrastre táctil: un solo paso de deshacer por gesto."""
    global _EDITOR_SELECTED
    _, model = _editor_required()
    p, i = int(page), int(index)
    if not (0 <= i < len(model.capas(p))):
        raise IndexError("No se encontró el renglón que intentaste mover.")
    before = model.comenzar_cambio(p)
    model.mover_desde(p, i, before, int(dx), int(dy), bool(following))
    model.terminar_cambio(p, before)
    _EDITOR_SELECTED = i
    return _editor_state(p)


def editor_undo(page: int) -> str:
    _, model = _editor_required()
    model.deshacer()
    return _editor_state(int(page))


def editor_redo(page: int) -> str:
    _, model = _editor_required()
    model.rehacer()
    return _editor_state(int(page))


def editor_reset(page: int) -> str:
    _, model = _editor_required()
    model.restablecer(int(page))
    return _editor_state(int(page))


def editor_render_preview(page: int, output_path: str) -> str:
    """Compone la página con los movimientos provisionales, sin cerrar el editor."""
    scene, model = _editor_required()
    p = int(page)
    original = [(c.dx, c.dy) for c in scene.paginas[p].capas]
    try:
        for capa, displacement in zip(scene.paginas[p].capas, model.desp[p]):
            capa.dx, capa.dy = int(displacement[0]), int(displacement[1])
        image = escribir.componer_pagina_escena(scene, p)
        dest = Path(output_path)
        dest.parent.mkdir(parents=True, exist_ok=True)
        image.save(dest, dpi=(200, 200), compress_level=1)
        return str(dest)
    finally:
        for capa, (dx, dy) in zip(scene.paginas[p].capas, original):
            capa.dx, capa.dy = dx, dy


def editor_render_highlight(page: int, index: int, output_path: str) -> str:
    """PNG transparente con el renglón seleccionado teñido de naranja, como en v19."""
    import numpy as np
    from PIL import Image

    scene, model = _editor_required()
    p, i = int(page), int(index)
    layers = model.capas(p)
    if not 0 <= i < len(layers):
        raise IndexError("El renglón seleccionado ya no existe.")
    capa = layers[i]
    x, y = model.posicion(p, i)
    h, w = capa.mascara.shape
    xa, ya = max(0, x), max(0, y)
    xb, yb = min(scene.ancho, x + w), min(scene.alto, y + h)
    rgba = np.zeros((scene.alto, scene.ancho, 4), dtype=np.uint8)
    if xb > xa and yb > ya:
        alpha = capa.mascara[ya - y:yb - y, xa - x:xb - x]
        target = rgba[ya:yb, xa:xb]
        target[..., 0] = 240
        target[..., 1] = 140
        target[..., 2] = 0
        target[..., 3] = alpha
    dest = Path(output_path)
    dest.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(rgba, "RGBA").save(dest, compress_level=1)
    return str(dest)


def editor_apply() -> str:
    global _EDITOR_SCENE, _EDITOR_MODEL, _EDITOR_SCENE_PATH, _EDITOR_SELECTED
    scene, model = _editor_required()
    changed = model.aplicar_a_escena()
    out_dir = _EDITOR_SCENE_PATH.parent
    for p in changed:
        image = escribir.componer_pagina_escena(scene, p)
        name = "typeflow_result.png" if p == 0 else f"typeflow_result_{p + 1}.png"
        image.save(out_dir / name, dpi=(200, 200), compress_level=1)
    E.guardar_escena(scene, _EDITOR_SCENE_PATH)
    result = _result(out_dir, len(scene.paginas))
    _EDITOR_SCENE = None
    _EDITOR_MODEL = None
    _EDITOR_SCENE_PATH = None
    _EDITOR_SELECTED = None
    return result


def editor_cancel() -> None:
    global _EDITOR_SCENE, _EDITOR_MODEL, _EDITOR_SCENE_PATH, _EDITOR_SELECTED
    _EDITOR_SCENE = None
    _EDITOR_MODEL = None
    _EDITOR_SCENE_PATH = None
    _EDITOR_SELECTED = None
