from pathlib import Path
import json, tempfile, sys
ROOT = Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "python"
sys.path.insert(0, str(ROOT))
import typeflow_api

with tempfile.TemporaryDirectory() as tmp:
    result = json.loads(typeflow_api.generate_text(
        "Prueba Typeflow: áéíóú, ñ, números 123.", "Ian", "cuadros", "digital", "lapiz", 20261126, tmp
    ))
    assert result["pages"] >= 1 and Path(result["files"][0]).is_file(), result
    result2 = json.loads(typeflow_api.generate_math(
        r"\frac{1}{2} + x^{2}", "Jorge", "rayas", "digital", "azul", 20261126, tmp
    ))
    assert result2["pages"] >= 1 and Path(result2["files"][0]).is_file(), result2
print("OK: texto y cálculo generaron PNG con Ian y Jorge.")

# Editor bridge regression: the v19 line-movement model remains connected to generated scenes.
with tempfile.TemporaryDirectory() as tmp:
    generated = json.loads(typeflow_api.generate_text(
        "Renglón uno para editar.\\nRenglón dos para probar.", "Ian", "rayas", "digital", "negro", 20261127, tmp
    ))
    assert generated["scene"] and Path(generated["scene"]).is_file(), generated
    state = json.loads(typeflow_api.editor_open(generated["scene"]))
    assert state["pages"] >= 1 and state["layers"], state

    # Hit-testing receives full-resolution scene coordinates, and selected ink is returned in orange.
    import numpy as np
    from PIL import Image
    first_layer = typeflow_api._EDITOR_MODEL.capas(0)[0]
    ys, xs = np.where(first_layer.mascara > 96)
    assert len(xs) > 0, "La primera capa no contiene tinta."
    layer_x, layer_y = typeflow_api._EDITOR_MODEL.posicion(0, 0)
    selected = json.loads(typeflow_api.editor_select_at(0, layer_x + int(xs[0]), layer_y + int(ys[0]), 12))
    assert selected["selected"] == 0, selected
    highlight_path = Path(tmp) / "editor_highlight.png"
    typeflow_api.editor_render_highlight(0, 0, str(highlight_path))
    highlighted = Image.open(highlight_path).convert("RGBA")
    orange = highlighted.getpixel((layer_x + int(xs[0]), layer_y + int(ys[0])))
    assert orange[:3] == (240, 140, 0) and orange[3] > 0, orange

    moved = json.loads(typeflow_api.editor_move(0, 0, 4, 3, False))
    assert moved["can_undo"] and moved["has_changes"], moved
    preview_path = Path(tmp) / "editor_preview.png"
    assert Path(typeflow_api.editor_render_preview(0, str(preview_path))).is_file()
    undone = json.loads(typeflow_api.editor_undo(0))
    assert undone["can_redo"], undone
    redone = json.loads(typeflow_api.editor_redo(0))
    assert redone["has_changes"], redone
    applied = json.loads(typeflow_api.editor_apply())
    assert Path(applied["files"][0]).is_file() and Path(applied["scene"]).is_file(), applied
print("OK: editor de renglones, vista previa y aplicar cambios.")
