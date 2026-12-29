"""Entrena la red que reconoce letras sueltas y la deja en app/src/main/python/letras.bin.

    pip install numpy opencv-python-headless pillow fonttools torch
    python tools/letras/datos.py         # baja las fuentes y arma los cuadros (unos 10 minutos)
    python tools/letras/entrenar.py      # aprende y mide (cerca de una hora en un equipo sin tarjeta gráfica)

La red es chica a propósito: corre en el teléfono con cpp/letras.c, sin bibliotecas aparte.
"""
from __future__ import annotations

import json
import os
import struct
import sys
import time
from pathlib import Path

import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F

RAIZ = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(RAIZ / "app/src/main/python"))
import letras as L  # noqa: E402

T = RAIZ / "build/letras"
CAPAS = [(24, 0), (24, 1), (48, 0), (48, 1), (96, 1)]          # canales y si después se agrupa
OCULTA = 192
VUELTAS = int(os.environ.get("VUELTAS", "12"))
# signos que sin su tamaño ni su lugar en el renglón son el mismo dibujo
MISMOS = [set("cC"), set("oO0°"), set("sS5"), set("vV"), set("wW"), set("xX×"), set("zZ2"), set("kK"), set("pP"), set("uU"), set("lI1|/\\"), set("óÓ"), set("úÚ"), set("üÜ"),
          set("ñÑ"), set("íÍ"), set("mM"), set("yY"), set("fF"), set("jJ"), set("-_"), set(".°*"), set("',´/"), set("9g"), set("tT+"), set("(cC<"), set("i¡;"), set(":÷")]


class Red(nn.Module):
    def __init__(self):
        super().__init__()
        c, self.conv, self.norma = 1, nn.ModuleList(), nn.ModuleList()
        for s, _ in CAPAS:
            self.conv.append(nn.Conv2d(c, s, 3, padding=1, bias=False)); self.norma.append(nn.BatchNorm2d(s)); c = s
        lado = L.LADO // 2 ** sum(j for _, j in CAPAS)
        self.a, self.b = nn.Linear(c * lado * lado, OCULTA), nn.Linear(OCULTA, len(L.CLASES))

    def forward(self, x):
        for (_, junta), c, n in zip(CAPAS, self.conv, self.norma):
            x = F.relu(n(c(x)))
            if junta:
                x = F.max_pool2d(x, 2)
        x = F.dropout(x.flatten(1), 0.35, self.training)
        return self.b(F.dropout(F.relu(self.a(x)), 0.25, self.training))


def pesos(red):
    """Un solo arreglo, con la normalización ya metida en cada convolución."""
    p = []
    for c, n in zip(red.conv, red.norma):
        k = n.weight / torch.sqrt(n.running_var + n.eps)
        p += [c.weight * k[:, None, None, None], n.bias - n.running_mean * k]
    p += [red.a.weight, red.a.bias, red.b.weight, red.b.bias]
    return [x.detach().numpy().astype(np.float32) for x in p]


def guardar(red, ruta):
    """Pesos en 8 bits con una escala por salida, y los sesgos completos."""
    forma = [L.LADO, len(CAPAS)] + [v for c in CAPAS for v in c] + [OCULTA, len(L.CLASES)]
    with open(ruta, "wb") as f:
        f.write(b"TFLT" + struct.pack("<II", 1, len(forma)) + np.array(forma, "<i4").tobytes())
        t = "".join(L.CLASES).encode("utf-8")
        f.write(struct.pack("<I", len(t)) + t)
        for x in pesos(red):
            if x.ndim == 1:
                f.write(x.astype("<f4").tobytes())
            else:
                q = x.reshape(len(x), -1)
                e = np.maximum(np.abs(q).max(axis=1), 1e-8) / 127
                f.write(e.astype("<f4").tobytes() + np.round(q / e[:, None]).astype("i1").tobytes())


def medir(red, d):
    red.eval()
    igual = np.arange(len(L.CLASES))
    res = {}
    for k in sorted(x[2:] for x in d.files if x.startswith("x_")):
        X, Y = d["x_" + k], d["y_" + k]
        s = []
        with torch.no_grad():
            for i in range(0, len(X), 2000):
                s.append(red(torch.from_numpy(X[i:i + 2000]).float()[:, None] / 255).numpy())
        s = np.concatenate(s)
        a = s.argmax(1)
        par = lambda x, y: x == y or any(L.CLASES[x] in m and L.CLASES[y] in m for m in MISMOS)
        tres = np.argsort(-s, 1)[:, :3]
        res[k] = [float((a == Y).mean()), float(np.mean([par(x, y) for x, y in zip(a, Y)])), float((tres == Y[:, None]).any(1).mean())]
        mal = {}
        for x, y in zip(a, Y):
            if not par(x, y):
                mal[(L.CLASES[y], L.CLASES[x])] = mal.get((L.CLASES[y], L.CLASES[x]), 0) + 1
        print(f"  {k}: exacta {100 * res[k][0]:.1f} %, sin contar gemelas {100 * res[k][1]:.1f} %, entre las tres primeras {100 * res[k][2]:.1f} %   "
              + " ".join(f"{a}→{b if b != L.BASURA else '#'}:{n}" for (a, b), n in sorted(mal.items(), key=lambda z: -z[1])[:14]), flush=True)
    return res


def main():
    torch.manual_seed(3)
    torch.set_num_threads(os.cpu_count())
    d, p = np.load(T / "aprende.npz"), np.load(T / "prueba.npz")
    X = np.concatenate([d[k] for k in d.files if k.startswith("x_")])
    Y = np.concatenate([d["y_" + k[2:]] for k in d.files if k.startswith("x_")])
    cuantos = np.bincount(Y, minlength=len(L.CLASES))
    print(len(Y), "cuadros;", "menos ejemplos:", [(L.CLASES[i], int(cuantos[i])) for i in np.argsort(cuantos)[:12]], flush=True)
    # cada vuelta ve de cada signo una cantidad parecida
    peso = 1.0 / np.maximum(cuantos, 400) ** 0.7
    prob = peso[Y] / peso[Y].sum()
    red, r = Red(), np.random.default_rng(1)
    print(sum(x.numel() for x in red.parameters()), "pesos", flush=True)
    por, lote = min(len(Y), 420_000), 256
    pasos = VUELTAS * (por // lote)
    opt = torch.optim.AdamW(red.parameters(), 2e-3, weight_decay=0.02)
    plan = torch.optim.lr_scheduler.OneCycleLR(opt, 4e-3, pasos, pct_start=0.15)
    for v in range(VUELTAS):
        t, s = time.time(), 0.0
        red.train()
        i = r.choice(len(Y), por, p=prob)
        for k in range(por // lote):
            j = i[k * lote:(k + 1) * lote]
            x = torch.from_numpy(X[j]).float()[:, None] / 255
            dx, dy = r.integers(-2, 3, 2)
            x = torch.roll(x, (int(dy), int(dx)), (2, 3))
            y = torch.from_numpy(Y[j])
            e = F.cross_entropy(red(x), y, label_smoothing=0.04)
            opt.zero_grad(); e.backward(); opt.step(); plan.step()
            s += float(e.detach())
        print(f"vuelta {v + 1}: {s / (por // lote):.3f} en {time.time() - t:.0f} s", flush=True)
        medir(red, p)
        guardar(red, T / "letras.bin")
    # lo que se guardó da lo mismo que la red completa
    (T / "medidas.json").write_text(json.dumps(medir(red, p)), encoding="utf-8")


if __name__ == "__main__":
    main()
