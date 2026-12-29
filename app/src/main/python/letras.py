"""Letras escritas en papel: de una fotografía a muestras de cada signo.

Todo ocurre en el teléfono y sin conexión. El recorrido es:

  1. tinta     la foto se empareja (sombras, papel) y se le quitan las rayas del cuaderno
  2. piezas    manchas de tinta separadas, agrupadas por renglones
  3. lectura   una red pequeña dice a qué se parece cada pieza o grupo de piezas, y un recorrido busca la mejor manera de
               partir el renglón en signos, contando con el tamaño, la altura y lo que suele seguir a cada letra
  4. trazos    cada signo aceptado se convierte en la línea central y el grosor de la pluma que lo escribió

La lectura siempre se le enseña a la persona, con lo dudoso señalado, y nada entra a su tipografía sin su permiso.
"""
from __future__ import annotations

import ctypes as ct

import numpy as np

import nativo as N

BASURA = "\0"
CLASES = list("abcdefghijklmnñopqrstuvwxyzABCDEFGHIJKLMNÑOPQRSTUVWXYZ0123456789áéíóúüÁÉÍÓÚÜ.,;:?!¿¡'\"()-/%@$€<>+=*&#_[]{}°×÷|´~¨") + [BASURA]
LADO, UTIL = 32, 26              # cuadro que mira la red y cuánto de él ocupa el signo


def _p8(a):
    return a.ctypes.data_as(ct.POINTER(ct.c_uint8))


def _i32(a):
    return a.ctypes.data_as(ct.POINTER(ct.c_int32))


def _f32(a):
    return a.ctypes.data_as(ct.POINTER(ct.c_float))


# ------------------------------------------------------------------ núcleo nativo
def distancia(m) -> np.ndarray:
    m = np.ascontiguousarray(m, np.uint8)
    d = np.empty(m.shape, np.float32)
    N.funcion("tf_distancia")(_p8(m), m.shape[1], m.shape[0], _f32(d))
    return d


def esqueleto(m) -> np.ndarray:
    """Línea central de una mancha. La mancha no debe tocar la orilla."""
    m = np.array(m, np.uint8, order="C")
    N.funcion("tf_esqueleto")(_p8(m), m.shape[1], m.shape[0])
    return m


def piezas(m):
    """(etiquetas, cajas): cajas[i] = x0, y0, x1, y1, área de la etiqueta i + 1."""
    m = np.ascontiguousarray(m, np.uint8)
    et, tope = np.empty(m.shape, np.int32), 8192
    while True:
        c = np.zeros((tope, 5), np.int32)
        n = N.funcion("tf_piezas")(_p8(m), m.shape[1], m.shape[0], _i32(et), _i32(c), tope)
        if n < 0:
            raise MemoryError("No alcanzó la memoria para revisar la foto.")
        if n <= tope:
            return et, c[:n]
        tope = n


def recortes(oscuro, et, cajas, grupos, lleno) -> np.ndarray:
    """Cada candidato (caja y las piezas que lo forman) en su cuadro de LADO x LADO."""
    n = len(grupos)
    sale = np.zeros((n, LADO, LADO), np.uint8)
    if n:
        c = np.ascontiguousarray(cajas, np.int32).reshape(n, 4)
        cuantas = np.fromiter((len(g) for g in grupos), np.int32, n)
        ids = np.fromiter((i for g in grupos for i in g), np.int32, int(cuantas.sum()))
        o, e = np.ascontiguousarray(oscuro, np.uint8), np.ascontiguousarray(et, np.int32)
        if N.funcion("tf_recortes")(_p8(o), _i32(e), o.shape[1], o.shape[0], n, _i32(c), _i32(cuantas), _i32(ids), int(lleno), LADO, UTIL, _p8(sale)) != 0:
            raise ValueError("No se pudo recortar una letra de la foto.")
    return sale
