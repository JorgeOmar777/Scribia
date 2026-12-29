"""Convierte un texto en renglones manuscritos con la letra de una tipografía.

El resultado no es una imagen sino una Escena (escena.py): cada letra conserva sus trazos, y de ahí
se pinta la hoja (pintor.py), se edita (edicion.py) o se guarda.

Uso desde una terminal, para probar sin teléfono:

    python escribir.py --texto "Hola, esta es mi letra." --salida hoja.png
    python escribir.py --archivo apunte.txt --fondo cuadros --tinta grafito:2B --tipografia Jorge
"""
from __future__ import annotations

import argparse
import json
import math
import random
import sys
from pathlib import Path

import numpy as np

import cursiva as C
import escena as E
import fondos as F
import layout as L
import perfiles as P
import tinta as I
import trazos as T

MAX_PAGINAS = 40          # tope de hojas por generación (para no saturar la memoria)
PASO = 1.0                # separación de los puntos ya en la hoja (px)
SEMILLA_MAX = 2 ** 30


class _LimitePaginas(Exception):
    pass


def semilla_de_pagina(semilla, numero) -> int:
    """Semilla propia de cada hoja (papel + grano), para poder repintarla igual después de editar."""
    return int(np.random.default_rng([int(semilla), int(numero)]).integers(1, 2 ** 31 - 1))


class Fijo(random.Random):
    """Azar con memoria: para la misma semilla, cada letra de una palabra recibe siempre los mismos números."""

    def __init__(self, semilla):
        super().__init__(int(semilla))
        self.semilla = int(semilla)

    def para(self, i, fase):
        return random.Random((self.semilla * 1000003 + i * 97 + fase) & 0x7FFFFFFFFFFF)

    def turno(self, ch, veces, n):
        """Qué variante toca: la misma letra repetida en una palabra va cambiando."""
        return (random.Random(self.semilla * 31 + ord(ch)).randrange(n) + veces) % n


# ------------------------------------------------------------------ una palabra antes de colocarla
class Pieza:
    """Palabra ya formada, con la línea base en y = 0 y empezando en x = 0 (px de la hoja).

    partes: [(índice de carácter, clase, trazos)] en orden de escritura.
    fines:  x donde termina cada carácter; sirve para partir palabras que no caben.
    continuo: los trazos «letra» y «union» forman un solo recorrido (cursiva).
    """
    __slots__ = ("texto", "partes", "adv", "fines", "continuo")

    def __init__(self, texto, partes, adv, fines, continuo=False):
        self.texto, self.partes, self.adv, self.fines, self.continuo = texto, partes, adv, fines, continuo


class Escritor:
    def __init__(self, glifos: P.Glifos, ajustes: dict, conectada: bool | None = None):
        """ajustes: semilla, tamano, interlineado, espaciado, espaciado_palabras, tinta y geometría."""
        self.g = glifos
        self.a = dict(tamano=0.62, interlineado=62.0, espaciado=1.0, espaciado_palabras=1.0, tinta=I.PREDETERMINADA, semilla=7)
        self.a.update({k: v for k, v in ajustes.items() if v is not None})
        self.rng = random.Random(int(self.a["semilla"]))
        self.nrng = np.random.default_rng(int(self.a["semilla"]))
        self.escala = float(self.a["tamano"]) * float(self.a["interlineado"]) / glifos.cap
        self.faltan: set = set()
        self.truncado = False
        self.cursiva = None
        if glifos.perfil.get("estilo") == "cursiva":
            quiere = glifos.perfil.get("config", {}).get("conectada", True) if conectada is None else conectada
            if quiere:
                self.cursiva = _cursiva_de(glifos)
                self.cursiva.sin_muestra = set()
                self.cursiva.separacion = float(self.a["espaciado"])
                # la cursiva se mide por la altura de la «a»: sus mayúsculas varían mucho
                self.escala = 0.54 * float(self.a["tamano"]) * float(self.a["interlineado"]) / (C.XH * self.cursiva.k_modelo)

    @property
    def cap(self):
        """Altura de una mayúscula en la hoja."""
        return float(self.a["tamano"]) * float(self.a["interlineado"])

    @property
    def espacio(self):
        e = 0.5 * self.cap
        if self.cursiva is not None:
            e = (self.cursiva.espacio or 0.62 * C.XH) * self.escala + 0.10 * self.cap
        return e * float(self.a["espaciado_palabras"])

    # --- formar palabras -------------------------------------------------------------------------
    def _suelto(self, ch):
        """Un carácter escalado y girado: (trazos con la línea base en y = 0, ancho de avance) o None."""
        m = self.g.caracter(ch, self.rng)
        if m is None:
            self.faltan.add(ch)
            return None
        k = self.escala_letra * (1 + self.rng.uniform(-0.04, 0.04))
        ang = max(-3.0, min(3.0, self.rng.gauss(0, 1.3)))
        ts = T.mover(m.trazos, 0, -m.base)
        ts = T.transformar(ts, k)
        ts = T.transformar(ts, 1.0, angulo=ang, centro=(m.w * k / 2, (m.h / 2 - m.base) * k))
        return ts, m.w * k

    def _lados(self, ts, adv):
        """Cuánto aire deja un carácter a su izquierda y a su derecha, por franjas de altura (px de la hoja)."""
        h, tope = self.cap / 10, 0.45 * self.cap
        p = np.concatenate([t[:, :2] for t in ts])
        b = np.minimum(np.maximum(((p[:, 1] + 1.2 * self.cap) / h).astype(int), 0), 17)
        lados = []
        for v in (p[:, 0], adv - p[:, 0]):
            q = np.full(18, tope)
            np.minimum.at(q, b, v)
            q, salto = q.tolist(), 1.1 * h
            for i in range(1, 18):                 # una franja vacía junto a una con tinta no es un hueco de verdad
                if q[i] > q[i - 1] + salto:
                    q[i] = q[i - 1] + salto
            for i in range(16, -1, -1):
                if q[i] > q[i + 1] + salto:
                    q[i] = q[i + 1] + salto
            lados.append(np.maximum(q, 0))
        return lados

    def _acercar(self, der, izq):
        """Ajuste entre dos letras según el hueco que se ve entre ellas: «AV», «To» y «LT» se acercan, «nn» se queda igual."""
        aire = der + izq
        con = (der < 0.44 * self.cap) | (izq < 0.44 * self.cap)
        if not con.any():
            return 0.0
        sobra = float(np.minimum(aire[con], 0.5 * self.cap).mean()) - 0.13 * self.cap
        libre = float(aire[con].min())
        return -float(np.clip(0.6 * sobra, 0, min(0.28 * self.cap, max(0.0, libre - 0.01 * self.cap))))

    @property
    def escala_letra(self):
        """Factor de muestra a hoja de los caracteres sueltos (también signos dentro de cursiva)."""
        if self.cursiva is None:
            return self.escala
        return self.cap / self.g.cap

    def palabra_fija(self, txt: str, semilla: int) -> Pieza:
        """La misma palabra con la misma semilla sale igual, y con una letra más conserva las que ya tenía."""
        antes = self.rng, self.nrng
        self.rng, self.nrng = Fijo(semilla), np.random.default_rng(int(semilla))
        try:
            return self.palabra(txt)
        finally:
            self.rng, self.nrng = antes

    def palabra(self, txt: str) -> Pieza:
        """Forma una palabra. En cursiva, las letras seguidas salen en un solo recorrido."""
        partes, x, fines = [], 0.0, []
        continuo, antes = False, None
        i = 0
        while i < len(txt):
            j = i
            if self.cursiva is not None:
                while j < len(txt) and _es_letra_cursiva(txt[j]):
                    j += 1
            if j > i:
                piezas, ancho, fs = self.cursiva.cadena(txt[i:j], self.rng)
                k = self.escala
                for n, clase, t in piezas:
                    q = t.copy()
                    q[:, 0] = t[:, 0] * k + x
                    q[:, 1] = t[:, 1] * k
                    partes.append((i + n, clase, [q]))
                fines += [x + v * k for v in fs]
                x += ancho * k + 0.10 * self.cap
                continuo, antes = True, None
                i = j
                continue
            s = self._suelto(txt[i])
            if s is None:
                fines.append(x)
                i += 1
                continue
            ts, adv = s
            if txt[i].isalpha():
                izq, der = self._lados(ts, adv)
                if antes is not None:
                    x += self._acercar(antes, izq)
                antes = der
            else:                                      # cifras y signos conservan su aire: un punto pegado a un 7 se pierde
                antes = None
            partes.append((i, "suelta", T.mover(ts, x, 0)))
            x += adv + 0.12 * self.cap * float(self.a["espaciado"]) * (1 + self.rng.uniform(-0.35, 0.35))
            fines.append(x)
            i += 1
        return Pieza(txt, partes, x, fines, continuo)

    # --- ponerla en la hoja -------------------------------------------------------------------------
    def colocar(self, pz: Pieza, x: float, y: float, onda=None) -> E.Palabra:
        """Pasa una palabra a coordenadas de la hoja, con la presión y el pulso de la mano."""
        base = I.presion_base(self.a["tinta"])
        letras: dict = {}
        orden = []
        cadena, claves = [], []
        for n, clase, ts in pz.partes:
            temblor = 0.0 if pz.continuo and clase != "suelta" else max(-0.08, min(0.08, self.rng.gauss(0, 0.035))) * self.cap
            for t in ts:
                q = T.remuestrear(t, PASO)
                q[:, 0] += x
                q[:, 1] += y + temblor
                if onda is not None:
                    q[:, 1] += onda(q[:, 0])
                clave = (n, "union" if clase == "union" else "letra")
                if clave not in letras:
                    letras[clave] = []
                    orden.append(clave)
                if pz.continuo and clase in ("letra", "union"):
                    if cadena and np.hypot(*(cadena[-1][-1, :2] - q[0, :2])) > 0.8:
                        self._cerrar(cadena, claves, letras, base)
                    cadena.append(q)
                    claves.append((clave, len(letras[clave])))
                    letras[clave].append(None)
                else:
                    letras[clave].append(T.fijar(T.presion_natural(T.suavizar(q, 0.9), self.nrng, PASO, base)))
        self._cerrar(cadena, claves, letras, base)
        pal = E.Palabra(pz.texto)
        for n, clase in orden:
            ts = [t for t in letras[(n, clase)] if t is not None and len(t)]
            if ts:
                pal.letras.append(E.Letra(pz.texto[n] if clase == "letra" else "", ts, self.rng.randrange(1, SEMILLA_MAX),
                                          clase=clase))
        return pal

    def _cerrar(self, cadena, claves, letras, base):
        """La presión se calcula sobre el recorrido completo de la palabra y luego se reparte."""
        if not cadena:
            return
        junto = np.vstack([cadena[0]] + [q[1:] for q in cadena[1:]])
        junto = T.presion_natural(T.suavizar(junto, 1.1), self.nrng, PASO, base)
        junto = T.fijar(junto)
        i = 0
        for q, (clave, pos) in zip(cadena, claves):
            letras[clave][pos] = junto[i:i + len(q)].copy()
            i += len(q) - 1
        cadena.clear()
        claves.clear()

    def onda(self, x0):
        """Línea base de una mano: sube y baja apenas y a veces se inclina un poco."""
        amp, lam = 0.05 * self.cap, self.rng.uniform(500, 900)
        fase, tilt = self.rng.uniform(0, 6.28), self.rng.uniform(-0.003, 0.003)
        return lambda x: amp * np.sin(2 * math.pi * np.asarray(x) / lam + fase) + tilt * (np.asarray(x) - x0)

    def renglon(self, piezas, x: float, y: float, texto=None, cuerpo=1.0) -> E.Renglon | None:
        """Coloca una serie de palabras (None = espacio extra) a partir de x."""
        onda = self.onda(x)
        r = E.Renglon(texto if texto is not None else " ".join(p.texto for p in piezas if p), base=y, x=x, cuerpo=cuerpo)
        for i, pz in enumerate(piezas):
            if pz is None:
                x += self.espacio
                continue
            p = self.colocar(pz, x, y, onda)
            if p.letras:
                r.palabras.append(p)
            x += pz.adv
            if i < len(piezas) - 1:
                x += self.espacio * (1 + self.rng.uniform(-0.2, 0.2))
        return r if r.palabras else None

    # --- texto completo --------------------------------------------------------------------------------
    def renderizar(self, texto: str) -> list:
        """Lista de páginas; cada una es una lista de renglones."""
        a = self.a
        util = float(a["ancho"]) - float(a["izq"]) - float(a["der"])
        sep, piso = float(a["interlineado"]), float(a["alto"]) - float(a["inf"])
        paginas, estado = [], {"r": [], "y": float(a["primera"]), "sigue": 0}
        self.truncado = False

        def cerrar():
            if len(paginas) >= MAX_PAGINAS:
                raise _LimitePaginas()
            paginas.append(estado["r"])
            estado["r"], estado["y"] = [], float(a["primera"])

        def bajar():
            estado["y"] += sep
            if estado["y"] > piso:
                cerrar()

        def escribir(linea, sigue=1):
            while linea and linea[-1] is None:
                linea.pop()
            if linea:
                r = self.renglon(linea, float(a["izq"]) + self.rng.uniform(0, 5), estado["y"])
                if r is not None:
                    r.sigue = estado["sigue"]
                    estado["r"].append(r)
            estado["sigue"] = sigue            # hasta que termine el párrafo, lo que venga lo continúa
        try:
            for parrafo in texto.split("\n"):
                linea, ancho, estado["sigue"] = [], 0.0, 0
                for pal in parrafo.replace("\t", "    ").split(" "):
                    if pal == "":
                        if linea or ancho:
                            linea.append(None)
                            ancho += self.espacio
                        continue
                    pz = self.palabra(pal)
                    if not pz.partes:
                        continue
                    while pz.adv > util and len(pal) > 1:          # palabra más larga que el renglón: se parte
                        if linea:
                            escribir(linea)
                            bajar()
                            linea, ancho = [], 0.0
                        corte = max(1, sum(1 for f in pz.fines if f <= util))
                        corte = min(corte, len(pal) - 1)
                        escribir([self.palabra(pal[:corte])], E.PEGADO)
                        bajar()
                        pal = pal[corte:]
                        pz = self.palabra(pal)
                    extra = self.espacio if linea else 0.0
                    if linea and ancho + extra + pz.adv > util:
                        escribir(linea)
                        bajar()
                        linea, ancho, extra = [], 0.0, 0.0
                    linea.append(pz)
                    ancho += extra + pz.adv
                escribir(linea)
                bajar()
        except _LimitePaginas:
            self.truncado = True
            return paginas
        if estado["r"] or not paginas:
            cerrar()
        return paginas

    def avisos(self) -> dict:
        """Qué no salió con la letra de la persona, para decírselo."""
        return {"faltan": sorted(self.faltan), "prestados": sorted(self.g.prestados),
                "modelo": sorted(self.cursiva.sin_muestra) if self.cursiva else [], "truncado": self.truncado}


def _es_letra_cursiva(ch):
    b = P.ACENTOS[ch][0] if ch in P.ACENTOS else ch
    return len(b) == 1 and b.isascii() and b.isalpha()


_CURSIVAS: dict = {}


def _cursiva_de(g: P.Glifos) -> C.Cursiva:
    """El aprendizaje de palabras tarda un momento: se reutiliza mientras las muestras no cambien."""
    clave = getattr(g, "firma", None) or id(g)
    c = _CURSIVAS.pop(clave, None) or C.Cursiva(g)
    while len(_CURSIVAS) > 2:                      # bastan las tres últimas
        _CURSIVAS.pop(next(iter(_CURSIVAS)))
    _CURSIVAS[clave] = c
    c.g = g
    return c


# ------------------------------------------------------------------ configuración -> escena
def preparar(config: dict) -> dict:
    """Completa la configuración que manda la app y la deja lista para guardarse con el documento."""
    c = dict(config or {})
    c["fondo"] = F.completar(c.get("fondo") or "rayas")
    c["tinta"] = I.normalizar_id(c.get("tinta") or I.PREDETERMINADA)
    c.setdefault("tipografia", {"tipo": "incluida", "nombre": P.PREDETERMINADA})
    c["semilla"] = int(c.get("semilla") or random.randrange(1, 2 ** 31 - 1))
    geo = F.geometria(c["fondo"], c.get("margenes"), c.get("interlineado"))
    c["geometria"] = {k: round(float(v), 2) for k, v in geo.items()}
    return c


def escritor_de(config: dict, glifos=None, semilla=None) -> Escritor:
    """Escritor con los ajustes de un documento (el mismo para generar y para agregar una palabra)."""
    c, g = config, glifos or P.abrir(config["tipografia"])
    aj = dict(c["geometria"], semilla=semilla if semilla is not None else c["semilla"], tinta=c["tinta"],
              tamano=float(c.get("tamano") or 0.62), espaciado=float(c.get("espaciado") or 1.0),
              espaciado_palabras=float(c.get("espaciado_palabras") or 1.0))
    return Escritor(g, aj, c.get("conectada"))


def generar(texto: str, config: dict):
    """(Escena, avisos) de un texto. `config` es la que manda la app; ver preparar()."""
    c = preparar(config)
    e = escritor_de(c)
    paginas = e.renderizar(texto.replace("\r", ""))
    geo = c["geometria"]
    esc = E.Escena(int(geo["ancho"]), int(geo["alto"]), c["fondo"], c["tinta"], c["semilla"], "texto", c)
    esc.paginas = [E.Pagina(r, semilla_de_pagina(c["semilla"], i)) for i, r in enumerate(paginas, 1)]
    return esc, e.avisos()


def en_blanco(config: dict) -> E.Escena:
    """La misma hoja y los mismos ajustes, todavía sin nada escrito."""
    c = preparar(config)
    geo = c["geometria"]
    return E.Escena(int(geo["ancho"]), int(geo["alto"]), c["fondo"], c["tinta"], c["semilla"], "texto", c, [E.Pagina([], semilla_de_pagina(c["semilla"], 1))])


def main():
    ap = argparse.ArgumentParser(description="Escribe un texto con tu letra sobre una hoja.")
    ap.add_argument("--texto", help="texto a escribir (usa \\n para salto de línea)")
    ap.add_argument("--archivo", help="archivo .txt con el texto")
    ap.add_argument("--tipografia", default=P.PREDETERMINADA, help="nombre de una incluida o carpeta de una propia")
    ap.add_argument("--salida", default="hoja.png")
    ap.add_argument("--fondo", default="rayas", choices=list(F.DISENOS))
    ap.add_argument("--tinta", default=I.PREDETERMINADA)
    ap.add_argument("--semilla", type=int, default=7)
    ap.add_argument("--config", help="JSON con más ajustes (márgenes, tamaño, espaciado...)")
    a = ap.parse_args()
    texto = Path(a.archivo).read_text(encoding="utf-8") if a.archivo else (a.texto or "").replace("\\n", "\n")
    if not texto.strip():
        sys.exit("Dame un --texto o un --archivo.")
    import pintor
    tip = {"tipo": "propia", "ruta": a.tipografia} if "/" in a.tipografia else {"tipo": "incluida", "nombre": a.tipografia}
    conf = dict(json.loads(a.config) if a.config else {}, tipografia=tip, fondo=a.fondo, tinta=a.tinta, semilla=a.semilla)
    esc, avisos = generar(texto, conf)
    salida = Path(a.salida)
    for i in range(len(esc.paginas)):
        ruta = salida if len(esc.paginas) == 1 else salida.with_name(f"{salida.stem}_{i + 1}{salida.suffix}")
        pintor.imagen(esc, i).save(ruta, dpi=(200, 200), compress_level=1)
        print("Guardado:", ruta)
    print(avisos)


if __name__ == "__main__":
    main()
