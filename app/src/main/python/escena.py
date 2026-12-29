"""Escena editable: hoja -> renglones -> palabras -> letras, cada letra con sus propios trazos.

Los motores (escribir.py y matematicas.py) arman una Escena en vez de pintar una imagen. Con eso el
editor puede tocar un renglón, una palabra o una sola letra y volver a dibujar únicamente esa zona,
y un trabajo guardado se abre igual aunque la tipografía original cambie o se borre: los trazos y su
presión van dentro del archivo.

Todas las coordenadas son píxeles de la hoja plana (1700 de ancho).
"""
from __future__ import annotations

import json
from dataclasses import dataclass, field
from pathlib import Path

import numpy as np

import trazos as T

VERSION = 2
PEGADO = 2                       # Renglon.sigue: continúa una palabra que no cupo entera en el de arriba


@dataclass
class Letra:
    ch: str                      # lo que representa: "a", "≥", "raya", "raíz"...
    trazos: list                 # matrices (n, 4): x, y, presión, grosor (ver trazos.py)
    sem: int = 1                 # semilla de su textura: al moverla conserva el mismo aspecto
    tinta: str | None = None     # None = la tinta de la hoja
    clase: str = "letra"         # letra | union (enlace de cursiva) | marca (rayas, raíces, recuadros) | libre
    esc: float = 1.0             # cuánto la agrandó o achicó la persona
    _caja: tuple = field(default=None, repr=False, compare=False)       # (trazos medidos, cuántos, caja sin margen, grosor)

    def copia(self):
        q = Letra(self.ch, list(self.trazos), self.sem, self.tinta, self.clase, self.esc)
        c = self._caja
        if c is not None and c[0] is self.trazos:
            q._caja = (q.trazos, *c[1:])
        return q


@dataclass
class Palabra:
    texto: str                   # vacío: un espacio de más, o el lugar donde el cursor espera la primera letra
    letras: list = field(default_factory=list)
    sem: int = 0                 # con qué semilla se formó; al seguir escribiéndola, lo que ya estaba queda igual
    tip: str | None = None       # con qué otra tipografía del documento se escribió (None = la del documento)

    def copia(self):
        return Palabra(self.texto, [x.copia() for x in self.letras], self.sem, self.tip)


@dataclass
class Renglon:
    texto: str
    palabras: list = field(default_factory=list)
    base: float = 0.0            # y de la línea base
    x: float = 0.0               # donde empieza a escribirse
    cuerpo: float = 1.0          # tamaño relativo de la letra (1 = el de la hoja)
    clase: str = "texto"         # texto | calculo | libre
    dx: float = 0.0              # cuánto lo movió la persona (para «Restablecer»)
    dy: float = 0.0
    sigue: int | None = None     # ¿continúa el párrafo del renglón de arriba? 0, 1 o PEGADO. None: documento de antes, se deduce

    def copia(self):
        return Renglon(self.texto, [p.copia() for p in self.palabras], self.base, self.x, self.cuerpo,
                       self.clase, self.dx, self.dy, self.sigue)

    def letras(self):
        return [x for p in self.palabras for x in p.letras]


@dataclass
class Pagina:
    renglones: list = field(default_factory=list)
    semilla: int = 1             # papel y grano de esta hoja

    def copia(self):
        return Pagina([r.copia() for r in self.renglones], self.semilla)


@dataclass
class Escena:
    ancho: int
    alto: int
    fondo: dict
    tinta: str
    semilla: int
    modo: str = "texto"          # texto | calculo | nota
    config: dict = field(default_factory=dict)   # con qué se generó: tipografía, márgenes, tamaños...
    paginas: list = field(default_factory=list)


# ------------------------------------------------------------------ cajas
def caja_letra(l: Letra, margen: float = 2.6):
    """Se mide una vez: mientras la letra no cambie de trazos, su caja es la misma."""
    c = l._caja
    if c is None or c[0] is not l.trazos or c[1] != len(l.trazos):
        g = max((float(t[:, 3].max()) for t in l.trazos if len(t)), default=1.0)
        c = l._caja = (l.trazos, len(l.trazos), T.caja(l.trazos), max(g, 1.0))
    b, m = c[2], margen * c[3]
    return None if b is None else (b[0] - m, b[1] - m, b[2] + m, b[3] + m)


def unir_cajas(cajas):
    c = [b for b in cajas if b is not None]
    if not c:
        return None
    return min(b[0] for b in c), min(b[1] for b in c), max(b[2] for b in c), max(b[3] for b in c)


def caja_palabra(p: Palabra):
    return unir_cajas(caja_letra(x) for x in p.letras)


def caja_renglon(r: Renglon):
    return unir_cajas(caja_palabra(p) for p in r.palabras)


def mover_letra(l: Letra, dx, dy):
    # en pasos de 1/64 px, que es lo que se guarda: la hoja editada y la reabierta son idénticas
    dx, dy = round(float(dx) * 64) / 64, round(float(dy) * 64) / 64
    if not dx and not dy:
        return
    c, medida = l._caja, l._caja is not None and l._caja[0] is l.trazos and l._caja[1] == len(l.trazos)
    l.trazos = T.mover(l.trazos, dx, dy)
    if medida and c[2] is not None:
        b = c[2]
        l._caja = (l.trazos, c[1], (b[0] + dx, b[1] + dy, b[2] + dx, b[3] + dy), c[3])


# ------------------------------------------------------------------ guardar / cargar
def guardar_escena(escena: Escena, ruta) -> None:
    """Un .npz con todos los puntos en una matriz compacta y la estructura en JSON."""
    ruta = Path(ruta)
    pts, cuentas = [], []
    paginas = []
    for pag in escena.paginas:
        rr = []
        for r in pag.renglones:
            pp = []
            for p in r.palabras:
                ll = []
                for x in p.letras:
                    ns = []
                    for t in x.trazos:
                        if len(t) == 0:
                            continue
                        pts.append(t)
                        ns.append(len(t))
                    cuentas += ns
                    d = {"c": x.ch, "n": len(ns), "s": int(x.sem)}
                    if x.tinta:
                        d["t"] = x.tinta
                    if x.clase != "letra":
                        d["k"] = x.clase
                    if x.esc != 1.0:
                        d["e"] = round(x.esc, 4)
                    ll.append(d)
                e = {"t": p.texto, "l": ll}
                if p.sem:
                    e["s"] = int(p.sem)
                if p.tip:
                    e["f"] = p.tip
                pp.append(e)
            e = {"t": r.texto, "b": round(r.base, 2), "x": round(r.x, 2), "z": round(r.cuerpo, 4), "k": r.clase,
                 "dx": round(r.dx, 2), "dy": round(r.dy, 2), "p": pp}
            if r.sigue is not None:
                e["g"] = int(r.sigue)
            rr.append(e)
        paginas.append({"semilla": int(pag.semilla), "renglones": rr})
    meta = {"version": VERSION, "ancho": escena.ancho, "alto": escena.alto, "fondo": escena.fondo, "tinta": escena.tinta,
            "semilla": int(escena.semilla), "modo": escena.modo, "config": escena.config, "paginas": paginas}
    a = np.concatenate(pts) if pts else np.zeros((0, 4), np.float32)
    xy, pg = T.empacar(a)
    tmp = ruta.with_name(ruta.stem + "_tmp.npz")
    np.savez_compressed(tmp, meta=np.frombuffer(json.dumps(meta, ensure_ascii=False).encode("utf-8"), dtype=np.uint8),
                        xy=xy, pg=pg, n=np.asarray(cuentas, np.int32))
    tmp.replace(ruta)            # se escribe aparte y se renombra: nunca queda un archivo a medias


def cargar_escena(ruta) -> Escena:
    with np.load(Path(ruta), allow_pickle=False) as z:
        meta = json.loads(bytes(z["meta"]).decode("utf-8"))
        if meta.get("version") != VERSION:
            raise ValueError("Este documento se guardó con un formato que esta versión no puede abrir.")
        a = T.desempacar(z["xy"], z["pg"])
        n = z["n"]
    cortes = np.concatenate([[0], np.cumsum(n)]).astype(int)
    i = 0
    paginas = []
    for pm in meta["paginas"]:
        renglones = []
        for rm in pm["renglones"]:
            palabras = []
            for pp in rm["p"]:
                letras = []
                for d in pp["l"]:
                    ts = [a[cortes[j]:cortes[j + 1]].copy() for j in range(i, i + d["n"])]
                    i += d["n"]
                    letras.append(Letra(d["c"], ts, d["s"], d.get("t"), d.get("k", "letra"), d.get("e", 1.0)))
                palabras.append(Palabra(pp["t"], letras, pp.get("s", 0), pp.get("f")))
            renglones.append(Renglon(rm["t"], palabras, rm["b"], rm["x"], rm["z"], rm["k"], rm["dx"], rm["dy"], rm.get("g")))
        paginas.append(Pagina(renglones, pm["semilla"]))
    return Escena(meta["ancho"], meta["alto"], meta["fondo"], meta["tinta"], meta["semilla"], meta["modo"],
                  meta.get("config", {}), paginas)
