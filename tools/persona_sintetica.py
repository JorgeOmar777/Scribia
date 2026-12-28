"""Escribe un perfil completo como lo haría una persona en la app, para las pruebas automáticas.

Parte de los modelos de letra y les da un carácter propio (inclinación, anchura, tamaño, temblor y
separación), con marcas de tiempo y, si se pide, presión de lápiz táctil. El resultado tiene el mismo
formato que guarda la aplicación: perfil.json y muestras/<clave>.json.
"""
from __future__ import annotations

import json
import random
import string
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "app/src/main/python"))
import cursiva as C      # noqa: E402
import guias as G        # noqa: E402
import layout as L       # noqa: E402
import trazos as T       # noqa: E402

FRASES = ["hola", "cómo estás", "buenos días", "mi nombre es", "TypeFlow es mi aplicación"]
UNIONES = ["al", "ar", "as", "br", "ca", "ci", "co", "de", "el", "en", "es", "ie", "la", "lo", "me", "na", "no", "on", "or", "os",
           "pa", "qu", "ra", "re", "se", "ta", "te", "ti", "un", "vi"]


class Mano:
    def __init__(self, semilla=1, inclinacion=0.05, ancho=1.0, alto=1.0, temblor=0.025, lapiz=False):
        self.r = np.random.default_rng(semilla)
        self.inc, self.ancho, self.alto, self.temblor, self.lapiz = inclinacion, ancho, alto, temblor, lapiz

    def trazos(self, modelo):
        """Trazos del modelo (unidades de guía) dibujados con esta mano: [[x, y, presión, ms, ...], ...]."""
        r, ms, res = self.r, 0.0, []
        k = 1 + r.normal(0, 0.03)
        fase, vx, vy = r.uniform(0, 6.28, 4), r.normal(0, 1, 4), r.normal(0, 1, 4)
        ox, oy = r.normal(0, 0.04), r.normal(0, 0.03)
        for q in modelo:
            t = T.remuestrear(T.trazo(q), 0.07)
            x, y = t[:, 0].astype(float), t[:, 1].astype(float)
            dx = sum(vx[i] * np.sin((0.8 + 0.5 * i) * (x + y) + fase[i]) for i in range(4)) * self.temblor
            dy = sum(vy[i] * np.sin((0.7 + 0.6 * i) * (x - y) + fase[i]) for i in range(4)) * self.temblor
            yy = (y + dy) * self.alto * k + oy
            xx = (x + dx) * self.ancho * k - self.inc * yy + ox
            v = 0.0035 * (1 + 0.5 * np.sin(np.linspace(0, 7, len(x)) + fase[0]))
            d = np.concatenate([[0], np.hypot(np.diff(xx), np.diff(yy))])
            tiempo = ms + np.cumsum(d / v)
            ms = float(tiempo[-1]) + 140
            p = np.full(len(x), -1.0)
            if self.lapiz:
                p = np.clip(0.45 + 0.16 * np.gradient(yy) / (np.hypot(np.gradient(xx), np.gradient(yy)) + 1e-6)
                            + 0.06 * np.sin(np.linspace(0, 5, len(x)) + fase[1]), 0.05, 1)
            ruido = r.normal(0, 0.004, (2, len(x)))          # temblor de la pantalla
            m = np.column_stack([xx + ruido[0], yy + ruido[1], p, tiempo])
            res.append([round(float(v), 3) for v in m.ravel()])
        return res

    def muestra(self, modelo, i, pos="", texto=""):
        return {"id": f"s{i}", "pos": pos, "texto": texto, "lapiz": self.lapiz, "trazos": self.trazos(modelo)}


def _guardar(carpeta: Path, clave, muestras):
    (carpeta / "muestras").mkdir(parents=True, exist_ok=True)
    (carpeta / "muestras" / f"{clave}.json").write_text(json.dumps({"clave": clave, "muestras": muestras}, ensure_ascii=False), encoding="utf-8")


def _perfil(carpeta: Path, nombre, estilo, config=None):
    carpeta.mkdir(parents=True, exist_ok=True)
    (carpeta / "perfil.json").write_text(json.dumps({"version": 1, "id": carpeta.name, "nombre": nombre, "estilo": estilo,
                                                     "creado": 0, "modificado": 0, "config": config or {}}, ensure_ascii=False), encoding="utf-8")


def molde(carpeta, mano: Mano, por_letra=5, letras=string.ascii_letters):
    carpeta = Path(carpeta)
    _perfil(carpeta, "Prueba molde", "molde")
    for ch in letras:
        _guardar(carpeta, L.slug(ch), [mano.muestra(G.modelo("molde", ch), i) for i in range(por_letra)])
    return carpeta


def cursiva(carpeta, mano: Mano, separacion=1.0, con_palabras=True, por_letra=2, letras=string.ascii_letters):
    carpeta = Path(carpeta)
    _perfil(carpeta, "Prueba cursiva", "cursiva", {"conectada": True})
    for ch in letras:
        m = [mano.muestra(G.modelo("cursiva", ch), i, pos) for i, pos in enumerate(("aislada", "inicial", "media", "final")[:por_letra])]
        _guardar(carpeta, L.slug(ch), m)
    if con_palabras:
        for tipo, lista in (("union", UNIONES), ("palabra", [f for f in FRASES if " " not in f]), ("frase", [f for f in FRASES if " " in f])):
            for t in lista:
                _guardar(carpeta, f"{tipo}_{t.replace(' ', '_')}", [mano.muestra(palabra_escrita(t, separacion), 0, texto=t)])
    return carpeta


def palabra_escrita(texto, separacion=1.0):
    """La palabra de guía, con la separación entre letras propia de esta mano."""
    cur = C.Cursiva(C.modelo_cursiva())
    cur.separacion = separacion
    x, salida, r = 0.0, [], random.Random(5)
    for p in texto.split(" "):
        piezas, ancho, _ = cur.cadena(p, r, vida=0.4, elegir=lambda c, n: 0)
        actual, marcas = None, []
        for _, clase, t in piezas:
            q = t[:, :2].astype(float) / C.XH + [x, 0]
            if clase == "marca":
                marcas.append(q)
            elif clase != "suelto" and actual is not None and np.hypot(*(actual[-1] - q[0])) < 0.02:
                actual = salida[-1] = np.vstack([actual, q[1:]])
            else:
                salida.append(q)
                actual = q if clase != "suelto" else None
        salida += marcas                     # los puntos y rayas, al terminar la palabra
        x += ancho / C.XH + 0.8
    return salida


def matematicas(carpeta, mano: Mano, por_signo=5, signos=None):
    carpeta = Path(carpeta)
    _perfil(carpeta, "Símbolos", "mate")
    for ch in signos or list(G.MATE) + list(G.COLOCADOS) + list(G.PALABRAS):
        clave = "rule" if ch == "raya" else ch if ch in G.COLOCADOS or ch in G.PALABRAS else L.slug("-" if ch == "−" else ch)
        _guardar(carpeta, clave, [mano.muestra(G.modelo("mate", ch), i) for i in range(por_signo)])
    return carpeta
