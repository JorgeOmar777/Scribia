from pathlib import Path
import json, tempfile, sys
ROOT = Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "python"
sys.path.insert(0, str(ROOT))
import scribia_api

with tempfile.TemporaryDirectory() as tmp:
    result = json.loads(scribia_api.generate_text(
        "Prueba Scribia: áéíóú, ñ, números 123.", "Ian", "cuadros", "digital", "lapiz", 20261126, tmp
    ))
    assert result["pages"] >= 1 and Path(result["files"][0]).is_file(), result
    result2 = json.loads(scribia_api.generate_math(
        r"\frac{1}{2} + x^{2}", "Jorge", "rayas", "digital", "azul", 20261126, tmp
    ))
    assert result2["pages"] >= 1 and Path(result2["files"][0]).is_file(), result2
print("OK: texto y cálculo generaron PNG con Ian y Jorge.")
