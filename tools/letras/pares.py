"""Qué letra suele seguir a cuál en español, para deshacer empates al leer una foto. Deja la tabla en letras.py (PARES).

    python tools/letras/pares.py textos en español...
"""
import base64
import re
import sys
from pathlib import Path

import numpy as np

LETRAS = "abcdefghijklmnñopqrstuvwxyzáéíóúü"


def main():
    t = " ".join(Path(f).read_text(encoding="utf-8") for f in sys.argv[1:]).lower()
    n = len(LETRAS)
    a = np.zeros((n + 1, n + 1))                       # la última fila y columna son el principio y el final de una palabra
    for p in re.findall(f"[{LETRAS}]+", t):
        i = [LETRAS.index(c) for c in p]
        for x, y in zip([n] + i, i + [n]):
            a[x, y] += 1
    solas = (a.sum(axis=0) + 1) / (a.sum() + n + 1)
    p = (a + 25 * solas) / (a.sum(axis=1, keepdims=True) + 25)
    q = np.clip(np.round(-np.log(p) * 20), 0, 255).astype(np.uint8)
    s = base64.b85encode(q.tobytes()).decode()
    f = Path(__file__).resolve().parents[2] / "app/src/main/python/letras.py"
    c = f.read_text(encoding="utf-8")
    lineas = "\n".join(f'    r"""{s[i:i + 116]}"""' for i in range(0, len(s), 116))
    c = re.sub(r"PARES = \(.*?\n\)\n", lambda _: f"PARES = (\n{lineas}\n)\n", c, flags=re.S)
    f.write_text(c, encoding="utf-8")
    print(int(a.sum()), "parejas")


if __name__ == "__main__":
    main()
