"""Hojas escritas de mentira, con letras de personas de verdad y su respuesta, para medir la lectura de fotos.

    python tools/letras/hojas.py salida.png        # una hoja de ejemplo
"""
from __future__ import annotations

import json
import sys
from pathlib import Path

import cv2
import numpy as np
from PIL import Image

RAIZ = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(RAIZ / "app/src/main/python"))
import layout  # noqa: E402
import perfiles  # noqa: E402

ABECEDARIO = ["a b c d e f g h i j k l m", "n ñ o p q r s t u v w x y z", "A B C D E F G H I J K L M", "N Ñ O P Q R S T U V W X Y Z", "0 1 2 3 4 5 6 7 8 9", ". , ; : ¿ ? ¡ ! ( ) \" ' - / + = % *"]
PAREJAS = ["Aa Bb Cc Dd Ee Ff Gg", "Hh Ii Jj Kk Ll Mm Nn", "Ññ Oo Pp Qq Rr Ss Tt", "Uu Vv Ww Xx Yy Zz", "0123456789"]
REPETIDAS = ["aaaaa bbbbb ccccc ddddd", "eeeee fffff ggggg hhhhh", "iiiii jjjjj kkkkk lllll", "mmmmm nnnnn ooooo ppppp", "qqqqq rrrrr sssss ttttt", "uuuuu vvvvv wwwww", "xxxxx yyyyy zzzzz"]
TEXTO = ["El veloz murciélago hindú", "comía feliz cardillo y kiwi.", "La cigüeña tocaba el saxofón", "detrás del palenque de paja.", "¿Cuántos años tienes? ¡Muchos!", "Hoy es 24 de junio de 1983."]


class DePlantilla:
    """Las letras recortadas de las plantillas que llenaron a mano Ian y Jorge."""

    def __init__(self, nombre):
        base = RAIZ / "tools/muestras_originales" / nombre / "glyphs"
        idx = json.loads((base / "index.json").read_text(encoding="utf-8"))["glifos"]
        self.g = perfiles.Glifos.incluida(nombre)
        self.m = {}
        for s, fs in idx.items():
            k = self.g.factores.get(s, 1.0)
            for f in fs:
                a = np.array(Image.open(base / f).convert("L"))
                if abs(k - 1) > 0.01:
                    a = cv2.resize(a, None, fx=k, fy=k, interpolation=cv2.INTER_CUBIC)
                self.m.setdefault(layout.slug_to_char(s), []).append((a, self.g.base_desde_arriba(s, a.shape[0])))
        self.xh = self.g.xh
        self.usadas = {}

    def tiene(self, ch):
        return ch in self.m or (ch in perfiles.ACENTOS)

    def letra(self, ch, r):
        """(imagen, distancia de su borde de arriba a la línea base), con la «a» midiendo self.xh."""
        if ch in self.m:
            i = self.usadas.get(ch, 0)
            self.usadas[ch] = i + 1
            return self.m[ch][i % len(self.m[ch])]
        b, marca = perfiles.ACENTOS[ch]
        a, base = self.letra(b, r)
        if b == "i":                                   # sin su punto
            filas = np.flatnonzero(a.max(axis=1) < 90)
            filas = filas[(filas > 2) & (filas < 0.6 * len(a))]
            if len(filas):
                a, base = a[filas[-1]:], base - filas[-1]
        if marca == "dots":
            p, _ = self.letra(".", r)
            p = cv2.resize(p, None, fx=0.8, fy=0.8)
            m = np.zeros((p.shape[0], int(p.shape[1] * 3)), np.uint8)
            m[:, :p.shape[1]] = p
            m[:, -p.shape[1]:] = p
        else:
            m, _ = self.letra("´" if marca == "acute" else "~", r)
            k = min(1.0, 0.9 * a.shape[1] / m.shape[1]) if marca == "tilde" else 0.8
            m = cv2.resize(m, None, fx=k, fy=k)
        aire = int(0.22 * self.xh)
        W = max(a.shape[1], m.shape[1])
        s = np.zeros((m.shape[0] + aire + a.shape[0], W), np.uint8)
        x = (W - m.shape[1]) // 2
        s[:m.shape[0], x:x + m.shape[1]] = m
        x = (W - a.shape[1]) // 2
        s[-a.shape[0]:, x:x + a.shape[1]] = np.maximum(s[-a.shape[0]:, x:x + a.shape[1]], a)
        return s, base + m.shape[0] + aire


class DeTrazos:
    """Una persona de UJI: sus trazos, con su línea base y la altura de su «a»."""

    def __init__(self, datos, med, pluma=0.12):
        self.m, (self.base, self.xh0), self.xh, self.pluma, self.usadas = {}, med, 48.0, pluma, {}
        for c, ts in datos:
            self.m.setdefault(c, []).append(ts)

    def tiene(self, ch):
        return ch in self.m

    def letra(self, ch, r):
        i = self.usadas.get(ch, 0)
        self.usadas[ch] = i + 1
        k = self.xh / self.xh0
        ts = [(t - [0, self.base]) * k for t in self.m[ch][i % len(self.m[ch])]]
        g = max(1.0, self.pluma * self.xh)
        p = np.concatenate(ts)
        o = p.min(axis=0) - g
        w, h = (p.max(axis=0) - o + g).astype(int) + 2
        a = np.zeros((h, w), np.uint8)
        for t in ts:
            v = np.round((t - o) * 16).astype(np.int32)
            if len(v) == 1 or np.ptp(v, axis=0).max() < 12:
                cv2.circle(a, tuple(int(x) for x in v[0]), int(g * 0.6 * 16), 255, -1, cv2.LINE_AA, 4)
            else:
                cv2.polylines(a, [v[:, None]], False, 255, max(1, int(round(g))), cv2.LINE_AA, 4)
        return a, -o[1]


def hoja(persona, lineas, r, xh=34.0, papel="rayas", sueltas=True, ancho=1500, junto=0.16, ruido=1.0):
    """(foto en gris, [(signo, x0, y0, x1, y1)] en orden de lectura)."""
    k = xh / persona.xh
    paso = 3.1 * xh
    alto = int(paso * (len(lineas) + 1.4))
    tinta = np.zeros((alto, ancho), np.float32)
    dice = []
    for n, l in enumerate(lineas):
        x, y = 70 + r.uniform(0, 30), paso * (n + 1.35)
        pend = r.normal(0, 0.006)
        for ch in l:
            if ch == " ":
                x += xh * (r.uniform(0.7, 1.1) if not sueltas else r.uniform(0.9, 1.6))
                continue
            if not persona.tiene(ch):
                continue
            a, base = persona.letra(ch, r)
            z = k * float(np.exp(r.normal(0, 0.035)))
            a = cv2.warpAffine(a, np.array([[z, 0, 1], [0, z, 1]]), (int(a.shape[1] * z) + 3, int(a.shape[0] * z) + 3), flags=cv2.INTER_AREA if z < 0.7 else cv2.INTER_LINEAR)
            Y = int(round(y + pend * (x - 70) + r.normal(0, 0.05) * xh - base * z))
            X = int(round(x))
            if X + a.shape[1] >= ancho - 20:
                break
            if Y < 0 or Y + a.shape[0] >= alto:
                continue
            tinta[Y:Y + a.shape[0], X:X + a.shape[1]] = np.maximum(tinta[Y:Y + a.shape[0], X:X + a.shape[1]], a)
            ys, xs = np.nonzero(a > 100)
            if len(ys):
                dice.append((ch, X + xs.min(), Y + ys.min(), X + xs.max() + 1, Y + ys.max() + 1))
            x += a.shape[1] + xh * junto * float(np.exp(r.normal(0, 0.45)))
    # el papel: sus rayas, la luz que no es pareja, el grano y el desenfoque del teléfono
    g = np.full((alto, ancho), r.uniform(205, 240), np.float32)
    if papel in ("rayas", "cuadros"):
        s = paso if papel == "rayas" else paso / 3
        for i in range(int(alto / s) + 1):
            y = paso * 0.35 + i * s
            cv2.line(g, (0, int(y)), (ancho, int(y + ancho * r.normal(0, 0.002))), float(r.uniform(165, 190)), int(r.integers(1, 3)), cv2.LINE_AA)
        if papel == "cuadros":
            for i in range(int(ancho / s) + 1):
                cv2.line(g, (int(i * s), 0), (int(i * s + r.normal(0, 2)), alto), float(r.uniform(165, 190)), int(r.integers(1, 3)), cv2.LINE_AA)
    negro = r.uniform(35, 95)
    g = g * (1 - tinta / 255 * (1 - negro / 225))
    yy, xx = np.mgrid[0:alto, 0:ancho].astype(np.float32)
    luz = 1 - r.uniform(0, 0.4) * ((xx / ancho - r.uniform(0, 1)) ** 2 + (yy / alto - r.uniform(0, 1)) ** 2) - r.uniform(0, 0.25) * np.clip((xx / ancho + yy / alto - r.uniform(0.7, 1.4)) * 6, 0, 1)
    g = cv2.GaussianBlur(g * luz, (0, 0), float(r.uniform(0.5, 1.1)))
    g += ruido * (r.normal(0, 3.0, g.shape) + cv2.GaussianBlur(r.normal(0, 14, g.shape).astype(np.float32), (0, 0), 2.0))
    return np.clip(g, 0, 255).astype(np.uint8), dice


if __name__ == "__main__":
    r = np.random.default_rng(4)
    g, d = hoja(DePlantilla("Jorge"), ABECEDARIO, r, papel="cuadros")
    Image.fromarray(g).save(sys.argv[1] if len(sys.argv) > 1 else "hoja.png")
    print(len(d), "signos")
