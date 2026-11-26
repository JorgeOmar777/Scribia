"""Escena editable: cada renglón escrito es una CAPA (su máscara de tinta + su posición en la hoja).

Los motores (escribir.py y matematicas.py) arman una Escena en vez de pintar todo en una sola
imagen; así el botón «Editar» puede mover cada renglón por separado y volver a componer la hoja
con el mismo fondo y la misma textura de tinta.

Este módulo no usa tkinter ni escribir.py (solo numpy), para poder probarse solo.
"""
from __future__ import annotations

import json
from dataclasses import dataclass, field
from pathlib import Path

import numpy as np


@dataclass
class Capa:
    mascara: np.ndarray      # uint8 (alto, ancho): 0 = sin tinta, 255 = tinta completa (recortada al borde de la tinta)
    x: int                   # esquina superior izquierda en la hoja, tal como salió del motor
    y: int
    texto: str = ""          # lo que dice el renglón (solo para mostrarlo en la lista del editor)
    dx: int = 0              # cuánto lo movió el usuario con «Editar»
    dy: int = 0

    @property
    def ancho(self) -> int:
        return int(self.mascara.shape[1])

    @property
    def alto(self) -> int:
        return int(self.mascara.shape[0])


@dataclass
class PaginaEscena:
    capas: list = field(default_factory=list)
    semilla: int = 1         # semilla del fondo y del grano de tinta de esta página
    indice_real: int = 0     # qué fotografía de libreta se usó (solo en «Fondo real»)


@dataclass
class Escena:
    ancho: int
    alto: int
    fondo: str               # rayas | cuadros | blanca | real | ruta a una foto
    tinta: str               # negro | azul | lapiz
    interlineado: int
    primera_linea: int
    margen_izq: int
    semilla: int
    modo: str = "texto"      # texto | calculo
    paginas: list = field(default_factory=list)


def capa_desde_mascara(mascara: np.ndarray, x: int, y: int, texto: str = "") -> Capa | None:
    """Crea una capa recortando la máscara al borde de su tinta. None si no tiene nada de tinta."""
    ys, xs = np.nonzero(mascara)
    if len(ys) == 0:
        return None
    y0, y1, x0, x1 = ys.min(), ys.max() + 1, xs.min(), xs.max() + 1
    return Capa(np.ascontiguousarray(mascara[y0:y1, x0:x1]), int(x + x0), int(y + y0), texto)


def tinta_de_capas(capas, ancho: int, alto: int) -> np.ndarray:
    """Junta todas las capas (con su desplazamiento dx, dy) en una sola máscara uint8 de la hoja."""
    ink = np.zeros((alto, ancho), np.uint8)
    for c in capas:
        x0, y0 = c.x + c.dx, c.y + c.dy
        h, w = c.mascara.shape
        xa, ya = max(x0, 0), max(y0, 0)
        xb, yb = min(x0 + w, ancho), min(y0 + h, alto)
        if xb <= xa or yb <= ya:
            continue
        reg = ink[ya:yb, xa:xb]
        np.maximum(reg, c.mascara[ya - y0:yb - y0, xa - x0:xb - x0], out=reg)
    return ink


# ------------------------------------------------------------------ guardar / cargar
def guardar_escena(escena: Escena, ruta) -> None:
    """Guarda la escena en un .npz (máscaras comprimidas + un JSON con posiciones y ajustes)."""
    ruta = Path(ruta)
    arrays = {}
    meta = {
        "version": 1, "ancho": escena.ancho, "alto": escena.alto, "fondo": escena.fondo,
        "tinta": escena.tinta, "interlineado": escena.interlineado,
        "primera_linea": escena.primera_linea, "margen_izq": escena.margen_izq,
        "semilla": escena.semilla, "modo": escena.modo, "paginas": [],
    }
    for p, pag in enumerate(escena.paginas):
        capas_meta = []
        for i, c in enumerate(pag.capas):
            arrays[f"m_{p}_{i}"] = c.mascara
            capas_meta.append({"x": c.x, "y": c.y, "dx": c.dx, "dy": c.dy, "texto": c.texto})
        meta["paginas"].append({"semilla": pag.semilla, "indice_real": pag.indice_real, "capas": capas_meta})
    datos = np.frombuffer(json.dumps(meta, ensure_ascii=False).encode("utf-8"), dtype=np.uint8)
    tmp = ruta.with_name(ruta.stem + "_tmp.npz")
    np.savez_compressed(tmp, meta=datos, **arrays)
    tmp.replace(ruta)    # se escribe aparte y se renombra: nunca queda un archivo a medias


def cargar_escena(ruta) -> Escena:
    with np.load(Path(ruta), allow_pickle=False) as z:
        meta = json.loads(bytes(z["meta"]).decode("utf-8"))
        paginas = []
        for p, pm in enumerate(meta["paginas"]):
            capas = []
            for i, cm in enumerate(pm["capas"]):
                capas.append(Capa(np.array(z[f"m_{p}_{i}"]), int(cm["x"]), int(cm["y"]),
                                  cm.get("texto", ""), int(cm.get("dx", 0)), int(cm.get("dy", 0))))
            paginas.append(PaginaEscena(capas, int(pm["semilla"]), int(pm.get("indice_real", 0))))
    return Escena(meta["ancho"], meta["alto"], meta["fondo"], meta["tinta"], meta["interlineado"],
                  meta["primera_linea"], meta["margen_izq"], meta["semilla"],
                  meta.get("modo", "texto"), paginas)
