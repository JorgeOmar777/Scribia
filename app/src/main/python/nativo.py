"""Puerta al núcleo nativo: cpp/tinta.c pinta cada píxel de grafito y de tinta, y cpp/letras.c revisa las fotos de letras.

En el teléfono la app ya cargó la biblioteca y entrega la dirección de cada función (conectar). En un
equipo de escritorio se compila con tools/compilar_nativo.sh y se abre desde build/nativo.
"""
from __future__ import annotations

import ctypes as ct
import os
from pathlib import Path

import numpy as np

_F = ct.POINTER(ct.c_float)
_I = ct.POINTER(ct.c_int32)
_B = ct.POINTER(ct.c_uint8)
_FIRMAS = {
    "tf_papel": (ct.c_int, [_F] * 5),
    "tf_material": (ct.c_int, [_F, _I, _I, _B, ct.c_int, _F, ct.c_int, ct.c_int, ct.c_int, ct.c_int, ct.c_uint32, ct.c_float, _F, _F]),
    "tf_aplicar_f32": (ct.c_int, [_F, ct.c_int, ct.c_int, ct.c_int, ct.c_int, _F, _I, _I, _B, ct.c_int, _F, ct.c_uint32, ct.c_float, _F]),
    # letras.c
    "tf_distancia": (ct.c_int, [_B, ct.c_int, ct.c_int, _F]),
    "tf_esqueleto": (ct.c_int, [_B, ct.c_int, ct.c_int]),
    "tf_piezas": (ct.c_int, [_B, ct.c_int, ct.c_int, _I, _I, ct.c_int]),
    "tf_oscuro": (ct.c_int, [_B, ct.c_int, ct.c_int, ct.c_int, _B]),
    "tf_sin_rayas": (ct.c_int, [_B, ct.c_int, ct.c_int, ct.c_int, ct.c_int]),
    "tf_marcar": (ct.c_int, [_B, ct.c_int, ct.c_int, ct.c_int, ct.c_int, _B]),
    "tf_recortes": (ct.c_int, [_B, _I, ct.c_int, ct.c_int, ct.c_int, _I, _I, _I, ct.c_int, ct.c_int, ct.c_int, _B]),
    "tf_red": (ct.c_int, [_F, _I, _B, ct.c_int, _F]),
}
FUNCIONES = list(_FIRMAS)          # el orden en que la app entrega las direcciones
_f: dict = {}


def conectar(direcciones) -> None:
    """Direcciones de las funciones, en el orden de FUNCIONES."""
    for nombre, d in zip(FUNCIONES, direcciones):
        res, args = _FIRMAS[nombre]
        _f[nombre] = ct.CFUNCTYPE(res, *args)(int(d))


def _abrir_local() -> None:
    ruta = os.environ.get("TYPEFLOW_NATIVO") or Path(__file__).resolve().parents[4] / "build/nativo/libtinta.so"
    if not Path(ruta).is_file():
        raise RuntimeError("Falta el núcleo de tinta. En un equipo de escritorio compílalo con tools/compilar_nativo.sh")
    lib = ct.CDLL(str(ruta))
    for nombre, (res, args) in _FIRMAS.items():
        g = getattr(lib, nombre)
        g.restype, g.argtypes = res, args
        _f[nombre] = g


def funcion(nombre):
    if not _f:
        _abrir_local()
    return _f[nombre]


def flotantes(a) -> "ct.POINTER":
    return a.ctypes.data_as(_F)


def juntar(trazos, semillas, lados):
    """Trazos (n, 4) -> una sola tira de puntos con sus cuentas, como los espera el núcleo."""
    pts = np.ascontiguousarray(np.concatenate(trazos), np.float32)
    n = np.fromiter((len(t) for t in trazos), np.int32, len(trazos))
    s = np.asarray(semillas, np.int64).astype(np.int32)
    l = np.zeros(len(trazos), np.uint8) if lados is None else np.asarray(lados, np.uint8)
    return pts, n, s, l
