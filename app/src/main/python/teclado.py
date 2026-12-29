"""Escribir dentro de un documento como en cualquier editor de texto, pero con la letra de la persona.

Trabaja sobre la misma escena que el editor (edicion.py): no hay un documento aparte. Cada tecla cambia solo lo que tiene que
cambiar —una letra nueva, lo que sigue en su renglón y, si ya no cabe, el renglón de abajo— y devuelve la zona que hay que
volver a pintar. Las letras que ya estaban conservan sus trazos.

El cursor es [página, renglón, palabra, letra]: la letra i-ésima de una palabra tiene el cursor delante. Un espacio separa dos
palabras; los espacios de más y el que se acaba de teclear son palabras vacías.
"""
from __future__ import annotations

import re
import time
import zlib

import numpy as np

import edicion as Ed
import escena as E
import escribir as W
import fondos as F
import tinta as I
import trazos as T

JUNTAS = 1.6                  # segundos entre teclas para que cuenten como un solo paso al deshacer
LARGO = 24                    # desde cuántos caracteres un texto se pega entero en vez de letra por letra
PEGADO = E.PEGADO


class Paso:
    """Cómo estaba lo que se cambió: las hojas tocadas, cuántas había, dónde estaba el cursor y, si cambió, el papel con sus márgenes."""
    __slots__ = ("hojas", "total", "cursor", "hoja")

    def __init__(self, total, cursor):
        self.hojas, self.total, self.cursor, self.hoja = {}, total, cursor, None


class Teclado:
    def __init__(self, modelo: Ed.ModeloEdicion):
        self.m = modelo
        self.escena = modelo.escena
        self.cursor, self.ancla = None, None
        self.tip, self.tam, self.tinta = None, 1.0, None        # con qué se escribe lo que sigue
        self._escritores: dict = {}
        self._glifos: dict = {}                                 # las otras tipografías que se usan en el documento, ya leídas
        self._z: dict = {}                                      # página -> cajas que cambiaron
        self._paso = None
        self._ultimo = (None, 0.0, None)
        self._medir()
        self._deducir_parrafos()

    def _medir(self):
        """Dónde se escribe en esta hoja: orillas, primer renglón, separación y cuántos caben."""
        g = (self.escena.config or {}).get("geometria") or F.geometria(self.escena.fondo)
        self.izq, self.der = float(g["izq"]), self.escena.ancho - float(g["der"])
        self.primera, self.sep = float(g["primera"]), float(g["interlineado"])
        self.F = max(1, int((self.escena.alto - float(g["inf"]) - self.primera) / self.sep + 1e-6) + 1)      # renglones del papel en cada hoja
        self._ondas = {}
        self._escritores.clear()
        self._version = self.m.version_hoja

    def _al_dia(self):
        """La hoja pudo cambiar sin pasar por aquí: al deshacer o descartar con el teclado guardado."""
        if self._version != self.m.version_hoja:
            self._medir()

    # ------------------------------------------------------------------ con qué se escribe
    def escritor(self, tip=None) -> W.Escritor:
        if tip not in self._escritores:
            conf = self.escena.config or {}
            otra = (conf.get("letras") or {}).get(tip) if tip else None
            if tip is None or otra is None:
                self._escritores[tip] = self.m.escritor()
            else:
                self._escritores[tip] = W.escritor_de(dict(conf, tipografia=otra["tipografia"], conectada=otra.get("conectada")), self._glifos.get(tip), int(time.time() * 1000) % (2 ** 31 - 1) + 1)
                self._glifos[tip] = self._escritores[tip].g
        return self._escritores[tip]

    def registrar_letra(self, clave, tipografia, conectada=None):
        """Otra tipografía dentro del mismo documento. Va en su configuración, así que el documento sigue siendo independiente."""
        conf = self.escena.config
        conf.setdefault("letras", {})[clave] = {"tipografia": tipografia, "conectada": conectada}
        self._escritores.pop(clave, None)
        self._glifos.pop(clave, None)

    # ------------------------------------------------------------------ medidas
    def _renglones(self, p):
        return self.escena.paginas[p].renglones

    def _ren(self, c=None):
        c = c or self.cursor
        return self._renglones(c[0])[c[1]]

    def _espacio(self, ren, tip=None, tam=1.0):
        return self.escritor(tip).espacio * ren.cuerpo * tam

    def _dentro(self, pal):
        """x de cada lugar donde puede ir el cursor en una palabra con letras."""
        cajas, j = [None] * len(pal.texto), 0
        for x in pal.letras:
            if x.clase == "union" or not x.trazos:
                continue
            while j < len(pal.texto) and pal.texto[j] != x.ch:
                j += 1
            if j >= len(pal.texto):
                break
            cajas[j] = E.caja_letra(x, 0)
            j += 1
        c = E.caja_palabra(pal)
        xs = [c[0] + 1.0]
        fin = xs[0]
        for i, b in enumerate(cajas):
            sig = next((q for q in cajas[i + 1:] if q is not None), None)
            fin = max(fin, b[2]) if b is not None else fin
            xs.append((fin + max(sig[0], fin - 6)) / 2 if sig is not None else fin + 1.5)
        return xs

    def _inicio(self, ren, w):
        """Dónde empieza una palabra; si está vacía, dónde empezaría."""
        if w < len(ren.palabras):
            c = E.caja_palabra(ren.palabras[w])
            if c is not None:
                return c[0]
        for k in range(min(w, len(ren.palabras)) - 1, -1, -1):
            q = ren.palabras[k]
            c = E.caja_palabra(q)
            if c is not None:
                return c[2] + self._espacio(ren, q.tip, self.m._estilo(q)[0]) * (w - k)
        return ren.x + self._espacio(ren) * w

    def _fin(self, ren):
        return max((c[2] for c in (E.caja_palabra(q) for q in ren.palabras) if c is not None), default=ren.x)

    def _arrimar(self, ren, w):
        """Las palabras desde w quedan a un espacio de la anterior y conservan la distancia que tenían entre ellas."""
        k = next((k for k in range(w, len(ren.palabras)) if ren.palabras[k].letras), None)
        if k is None:
            return
        j = next((j for j in range(min(w, k) - 1, -1, -1) if ren.palabras[j].letras), None)
        if j is None:
            x = ren.x + self._espacio(ren) * k
        else:
            q = ren.palabras[j]
            x = self._fin_de(q) + self._espacio(ren, q.tip, self.m._estilo(q)[0]) * (k - j)
        d = x - E.caja_palabra(ren.palabras[k])[0]
        for q in ren.palabras[k:]:
            for l in q.letras:
                E.mover_letra(l, d, 0)

    def _alto(self, ren) -> int:
        """Cuántos renglones del papel ocupa: con letra grande, o en un cálculo con fracciones, más de uno."""
        if ren.clase == "calculo":
            c = E.caja_renglon(ren)
            return max(1, int(np.ceil((ren.base - c[1]) / self.sep - 0.3))) if c else 1
        esc = max((l.esc for l in ren.letras()), default=1.0) * ren.cuerpo
        return max(1, int(np.ceil(0.72 * esc - 0.05)))

    def _fondo(self, ren) -> int:
        """Renglones del papel que ocupa además por debajo de su línea base."""
        if ren.clase == "calculo":
            c = E.caja_renglon(ren)
            return max(0, int(np.ceil((c[3] - ren.base) / self.sep - 0.45))) if c else 0
        esc = max((l.esc for l in ren.letras()), default=1.0) * ren.cuerpo
        return max(0, int(np.ceil(0.25 * esc - 0.55)))

    def _onda(self, ren):
        """El vaivén de la línea base de un renglón. Sale de su lugar, así que es el mismo cada vez que se escribe en él."""
        k = round(ren.base)
        if k not in self._ondas:
            a = np.random.default_rng([self.escena.semilla & 0x7FFFFFFF, k])
            amp, lam, fase = 0.05 * self.m.escritor().cap, a.uniform(500, 900), a.uniform(0, 6.28)
            self._ondas[k] = lambda x: amp * np.sin(2 * np.pi * np.asarray(x) / lam + fase)
        return self._ondas[k]

    def x_de(self, c):
        ren = self._ren(c)
        if not ren.palabras:
            return ren.x
        w = min(c[2], len(ren.palabras) - 1)
        q = ren.palabras[w]
        if not q.letras:
            return self._inicio(ren, w)
        xs = self._dentro(q)
        return xs[min(c[3], len(xs) - 1)]

    # ------------------------------------------------------------------ párrafos
    def _deducir_parrafos(self):
        """Los documentos de antes no dicen qué renglones continúan un párrafo: lo hacen los que siguen a uno donde ya no cabía su
        primera palabra."""
        previo = None
        for pag in self.escena.paginas:
            for r in pag.renglones:
                if r.sigue is None:
                    r.sigue = 0
                    if previo is not None and previo.clase == r.clase == "texto" and r.palabras and previo.palabras and abs(r.x - previo.x) < 0.6 * self.sep:
                        c = E.caja_palabra(r.palabras[0])
                        mismo = r.base - previo.base
                        if c is not None and (abs(mismo - self.sep) < 0.3 * self.sep or mismo < 0):
                            r.sigue = int(self._fin(previo) + self._espacio(previo) + c[2] - c[0] > self.der + 2)
                previo = r

    def _partes(self):
        """Los renglones en orden, cada uno con lo que lo separa del anterior: un espacio si continúa el párrafo, nada si parte una
        palabra larga y un salto por cada renglón del papel que baja."""
        previo, arriba, hondo = None, None, 0
        for p, pag in enumerate(self.escena.paginas):
            for r, ren in enumerate(pag.renglones):
                if previo is None:
                    sep = ""
                elif ren.sigue:
                    sep = "" if ren.sigue == PEGADO else " "
                else:
                    baja = (ren.base - arriba) / self.sep if arriba is not None and previo[0] == p else 1
                    sep = "\n" * max(1, int(round(baja)) - self._alto(ren) - hondo + 1)
                yield p, r, ren, sep
                previo, arriba, hondo = (p, r), ren.base, self._fondo(ren)

    @staticmethod
    def _dice(ren):
        return ren.texto if ren.clase == "calculo" else " ".join(q.texto for q in ren.palabras)

    def texto(self) -> str:
        """Todo lo que dice el documento, con sus párrafos."""
        self._al_dia()
        return "".join(sep + self._dice(ren) for _, _, ren, sep in self._partes())

    def _lugar(self, c):
        """Cuántos caracteres del texto hay antes de un cursor."""
        n = 0
        for p, r, ren, sep in self._partes():
            n += len(sep)
            if (p, r) == (c[0], c[1]):
                return n + (sum(len(q.texto) + 1 for q in ren.palabras[:c[2]]) + c[3] if ren.palabras else 0)
            n += len(self._dice(ren))
        return n

    def _de_lugar(self, n):
        ultimo = [0, 0, 0, 0]
        for p, r, ren, sep in self._partes():
            n -= len(sep)
            if n < 0:
                return ultimo
            if ren.clase == "calculo":
                n -= len(ren.texto)
                continue
            for w, q in enumerate(ren.palabras):
                if n <= len(q.texto):
                    return [p, r, w, n]
                n -= len(q.texto) + 1
            if ren.palabras:
                n += 1
            ultimo = [p, r, max(0, len(ren.palabras) - 1), len(ren.palabras[-1].texto) if ren.palabras else 0]
            if n == 0:
                return ultimo
        return ultimo

    # ------------------------------------------------------------------ historial y zonas
    def _empezar(self, accion):
        """Abre un paso para deshacer. Teclear seguido es un solo paso; se corta al terminar una palabra o al cambiar de acción."""
        ahora = time.monotonic()
        antes, cuando, donde = self._ultimo
        self._z = {}
        if not (accion and antes == accion and ahora - cuando < JUNTAS and donde == self.cursor and self._paso is not None and self.m._deshacer and self.m._deshacer[-1] is self._paso):
            self._paso = Paso(len(self.escena.paginas), list(self.cursor) if self.cursor else None)
            self.m._deshacer.append(self._paso)
            if len(self.m._deshacer) > Ed.MAX_DESHACER:
                del self.m._deshacer[0]
        self.m._rehacer.clear()
        self.m._ultimo = None
        self._accion = accion

    def _tocar(self, p):
        """Antes de cambiar una hoja se guarda cómo estaba."""
        if p < self._paso.total and p not in self._paso.hojas:
            self._paso.hojas[p] = self.escena.paginas[p].copia()
        self.m.tocadas.add(p)

    def _sucia(self, p, *cajas):
        self._z.setdefault(p, []).extend(c for c in cajas if c is not None)

    def _terminar(self, corta=False):
        self._ultimo = (None if corta else self._accion, time.monotonic(), list(self.cursor))
        self.ancla = None
        if not self._paso.hojas and self._paso.total == len(self.escena.paginas):       # no cambió nada
            self.m._deshacer.pop()
            self._paso = None
        return self.zonas()

    def zonas(self):
        z = [[p] + self.m.zona(*c) for p, c in sorted(self._z.items()) if c and p < len(self.escena.paginas)]
        self._z = {}
        return z

    def saltar(self, atras=True):
        """Deshacer o rehacer. Devuelve las zonas que cambiaron, o None si no había nada."""
        de, a = (self.m._deshacer, self.m._rehacer) if atras else (self.m._rehacer, self.m._deshacer)
        if not de:
            return None
        self._paso, self._ultimo, self.ancla = None, (None, 0.0, None), None
        paso = de[-1]
        if not isinstance(paso, Paso):                       # un cambio hecho con las otras herramientas del editor
            p, zona = self.m.deshacer() if atras else self.m.rehacer()
            self._acomodar_cursor()
            return [[p] + zona] if zona else []
        self._z = {}
        cursor = self.m.saltar_paso(de.pop(), a, self.cursor, self._sucia)
        if paso.hoja is not None:
            self._medir()
        if cursor:
            self.cursor = cursor
        self._acomodar_cursor()
        return self.zonas()

    def _acomodar_cursor(self):
        """El cursor siempre está en un lugar que existe."""
        if self.cursor is None:
            return
        p = min(self.cursor[0], len(self.escena.paginas) - 1)
        rr = self._renglones(p)
        if not rr:
            rr.append(E.Renglon("", base=self.primera, x=self.izq, sigue=0))
        r = min(self.cursor[1], len(rr) - 1)
        n = len(rr[r].palabras)
        w = min(self.cursor[2], max(0, n - 1))
        self.cursor = [p, r, w, min(self.cursor[3], len(rr[r].palabras[w].texto)) if n else 0]

    # ------------------------------------------------------------------ poner el cursor
    def tocar(self, p, xi, yi, extender=False):
        """El lugar del texto más cercano a un punto de la imagen. En lo vacío, el cursor queda sobre el renglón del papel."""
        x, y = (float(v) for v in self.m.proy.a_hoja([[xi, yi]])[0])
        rr = self._renglones(p)
        self.limpiar_vacios(p)
        cerca = None
        for i, r in enumerate(rr):
            if r.clase == "calculo":
                continue
            d = abs(y - (r.base - 0.25 * self.sep * r.cuerpo))
            if d < (0.62 if x < self._fin(r) + 2.2 * self.sep or r.palabras else 0.5) * self.sep * max(r.cuerpo, 1) and (cerca is None or d < cerca[0]):
                cerca = (d, i)
        if cerca is None and not extender:
            y0 = self.primera + max(0, round((y + 0.2 * self.sep - self.primera) / self.sep)) * self.sep
            # nada escrito cerca: se sigue el orden de los renglones del papel
            i = next((k for k, r in enumerate(rr) if r.base > y0), len(rr))
            rr.insert(i, E.Renglon("", base=min(y0, self.escena.alto - 0.2 * self.sep), x=self.izq, sigue=0))
            c = [p, i, 0, 0]
        else:
            i = cerca[1] if cerca else (min(range(len(rr)), key=lambda k: abs(rr[k].base - y)) if rr else None)
            if i is None:
                return self.estado()
            r = rr[i]
            c = [p, i, 0, 0]
            mejor = None
            for w, q in enumerate(r.palabras):
                for k, v in enumerate(self._dentro(q) if q.letras else [self._inicio(r, w)]):
                    if mejor is None or abs(v - x) < mejor:
                        mejor, c = abs(v - x), [p, i, w, k]
        self.poner(c, extender)
        return self.estado()

    def al_final(self):
        """El cursor después de lo último que se escribió en el documento."""
        for p in range(len(self.escena.paginas) - 1, -1, -1):
            rr = self._renglones(p)
            hay = [i for i, x in enumerate(rr) if x.palabras or x.clase == "calculo"]
            if not hay:
                continue
            i, ren = hay[-1], rr[hay[-1]]
            if ren.clase != "calculo":
                w = len(ren.palabras) - 1
                self.poner([p, i, w, len(ren.palabras[w].texto)])
                return self.estado()
            # lo último es un cálculo: se sigue en el renglón libre de abajo, o en otra hoja
            f = int(np.ceil((ren.base - self.primera) / self.sep - 0.3)) + self._fondo(ren) + 1
            if f >= self.F:
                p, f = p + 1, 0
                if p >= len(self.escena.paginas):
                    self._agregar_hoja()
            rr = self._renglones(p)
            nuevo = E.Renglon("", base=self.primera + f * self.sep, x=self.izq, sigue=0)
            self._acomodar(p, nuevo, nuevo.base)
            self.poner([*self._donde(nuevo), 0, 0])
            return self.estado()
        rr = self._renglones(0)
        rr.insert(0, E.Renglon("", base=self.primera, x=self.izq, sigue=0))
        self.poner([0, 0, 0, 0])
        return self.estado()

    def poner(self, c, extender=False):
        if extender:
            self.ancla = self.ancla or (list(self.cursor) if self.cursor else None)
        else:
            self.ancla = None
        self.cursor = list(c)
        self._acomodar_cursor()
        self._ultimo = (None, 0.0, None)
        if not extender:
            self._tomar_estilo()

    def _tomar_estilo(self):
        """Lo que se escriba junto a una palabra sale como ella: misma letra, tamaño y color."""
        ren = self._ren()
        w = self.cursor[2]
        q = ren.palabras[w] if w < len(ren.palabras) and ren.palabras[w].letras else next((ren.palabras[k] for k in range(min(w, len(ren.palabras)) - 1, -1, -1) if ren.palabras[k].letras), None)
        if q is not None:
            i = min(max(self.cursor[3] - 1, 0), sum(1 for x in q.letras if x.clase != "union") - 1) if ren.palabras[w] is q else None
            ls = [x for x in q.letras if x.clase != "union"]
            self.tip = q.tip
            self.tam, self.tinta = (ls[i].esc, ls[i].tinta) if i is not None and ls else self.m._estilo(q)

    def mover(self, a, extender=False):
        """Mueve el cursor: izquierda, derecha, arriba, abajo, inicio o fin."""
        p, r, w, i = self.cursor
        if self.ancla and not extender and a in ("izquierda", "derecha"):
            x, y = self.rango()
            self.poner(x if a == "izquierda" else y)
            return self.estado()
        ren = self._ren()
        if a == "izquierda":
            c = [p, r, w, i - 1] if i > 0 else [p, r, w - 1, 10 ** 6] if w > 0 else None
            if c is None:
                v = self._vecino(p, r, -1)
                c = [v[0], v[1], 10 ** 6, 10 ** 6] if v else self.cursor
                if v and ren.sigue == PEGADO:              # el final de arriba y el principio de abajo son el mismo lugar
                    c = [v[0], v[1], 10 ** 6, len(self._renglones(v[0])[v[1]].palabras[-1].texto) - 1]
        elif a == "derecha":
            n = len(ren.palabras[w].texto) if ren.palabras else 0
            c = [p, r, w, i + 1] if i < n else [p, r, w + 1, 0] if w + 1 < len(ren.palabras) else None
            if c is None:
                v = self._vecino(p, r, 1)
                c = [v[0], v[1], 0, int(self._renglones(v[0])[v[1]].sigue == PEGADO)] if v else self.cursor
        elif a in ("arriba", "abajo"):
            v = self._vecino(p, r, -1 if a == "arriba" else 1)
            if v is None:
                c = [p, r, 0, 0] if a == "arriba" else [p, r, 10 ** 6, 10 ** 6]
            else:
                x, q = self.x_de(self.cursor), self._renglones(v[0])[v[1]]
                op = [(abs(xx - x), [v[0], v[1], ww, k]) for ww, pal in enumerate(q.palabras) for k, xx in enumerate(self._dentro(pal) if pal.letras else [self._inicio(q, ww)])]
                c = min(op, key=lambda o: o[0])[1] if op else [v[0], v[1], 0, 0]
        else:
            c = [p, r, 0, 0] if a == "inicio" else [p, r, 10 ** 6, 10 ** 6]
        self.poner(c, extender)
        return self.estado()

    def _vecino(self, p, r, paso):
        r += paso
        while 0 <= p < len(self.escena.paginas):
            rr = self._renglones(p)
            while 0 <= r < len(rr):
                if rr[r].clase != "calculo":
                    return p, r
                r += paso
            p += paso
            if 0 <= p < len(self.escena.paginas):
                r = 0 if paso > 0 else len(self._renglones(p)) - 1
        return None

    def elegir(self, que):
        """Selecciona la palabra, la frase, el renglón, el párrafo, la página o todo el documento, según dónde está el cursor."""
        p, r, w, i = self.cursor
        ren = self._ren()
        if que == "palabra":
            con = [k for k, q in enumerate(ren.palabras) if q.texto]
            if con:
                k = min(con, key=lambda k: abs(k - w))
                self.ancla, self.cursor = [p, r, k, 0], [p, r, k, len(ren.palabras[k].texto)]
        elif que == "renglon" and ren.palabras:
            self.ancla, self.cursor = [p, r, 0, 0], [p, r, len(ren.palabras) - 1, len(ren.palabras[-1].texto)]
        elif que in ("frase", "parrafo"):
            cad = self._parrafo(ren)
            texto = "".join(("" if not k or x.sigue == PEGADO else " ") + self._dice(x) for k, x in enumerate(cad))
            a, b = 0, len(texto)
            if que == "frase":
                n = self._cuenta(cad, ren, self.cursor)
                cortes = [m.end() for m in _FIN_FRASE.finditer(texto)]
                a = max((c for c in cortes if c <= n and texto[c:].strip()), default=0)
                b = min((c for c in cortes if c > a and c > n), default=len(texto))
                a, b = a + len(texto[a:b]) - len(texto[a:b].lstrip()), a + len(texto[a:b].rstrip())
            self.ancla, self.cursor = self._cuenta_atras(cad, a), self._cuenta_atras(cad, b)
        elif que in ("pagina", "todo"):
            hay = [(q, k) for q in ([p] if que == "pagina" else range(len(self.escena.paginas))) for k, x in enumerate(self._renglones(q)) if x.clase != "calculo" and x.palabras]
            if hay:
                (a, k), (b, m) = hay[0], hay[-1]
                x = self._renglones(b)[m]
                self.ancla, self.cursor = [a, k, 0, 0], [b, m, len(x.palabras) - 1, len(x.palabras[-1].texto)]
        elif que == "nada":
            self.ancla = None
        if self.ancla == self.cursor:
            self.ancla = None
        self._ultimo = (None, 0.0, None)
        self._tomar_estilo()
        return self.estado()

    def _parrafo(self, ren):
        """Todos los renglones del párrafo de `ren`."""
        todos = [x for pag in self.escena.paginas for x in pag.renglones]
        k = next(i for i, x in enumerate(todos) if x is ren)
        while k and todos[k].sigue and todos[k - 1].clase == "texto":
            k -= 1
        z = k + 1
        while z < len(todos) and todos[z].sigue and todos[z].clase == "texto":
            z += 1
        return todos[k:z]

    def rango(self):
        """(principio, final) de lo seleccionado."""
        return (self.ancla, self.cursor) if tuple(self.ancla) <= tuple(self.cursor) else (self.cursor, self.ancla)

    def limpiar_vacios(self, p=None):
        """Quita los renglones donde se puso el cursor y no se escribió nada, y los espacios que quedaron colgando."""
        for q in [p] if p is not None else range(len(self.escena.paginas)):
            rr = self._renglones(q)
            rr[:] = [r for r in rr if any(x.letras for x in r.palabras) or r.clase == "calculo"]
            for r in rr:
                while r.clase != "calculo" and r.palabras and not r.palabras[-1].texto and not r.palabras[-1].letras:
                    r.palabras.pop()
                self._texto(r)

    # ------------------------------------------------------------------ escribir
    def escribir(self, texto):
        """Agrega texto donde está el cursor, o en lugar de lo seleccionado."""
        texto = texto.replace("\r", "").replace("\t", "    ")
        self._empezar("escribir" if len(texto) == 1 and not self.ancla else None)
        if self.ancla:
            self._quitar_rango()
        if len(texto) >= LARGO:
            self._pegar(texto.replace("\u00a0", " "))
            return self._terminar(corta=True)
        for ch in texto:
            if ch == "\n":
                self._salto()
            elif ch in " \u00a0":
                self._separar()
            else:
                self._letra(ch)
        return self._terminar(corta=texto[-1:] in (" ", "\n"))

    def _letra(self, ch):
        ren, w, i = self._ren(), self.cursor[2], self.cursor[3]
        p, _ = self.cursor[:2]
        self._tocar(p)
        if not ren.palabras:
            ren.palabras.append(E.Palabra("", tip=self.tip))
            w = i = 0
        pal, alto = ren.palabras[w], self._alto(ren)
        antes = E.caja_renglon(ren)
        if not pal.letras:
            pal.tip = self.tip
        e = self.escritor(pal.tip)
        if e.cursiva is not None and (W._es_letra_cursiva(ch) or any(x.clase == "union" for x in pal.letras)):
            self._reformar(ren, w, pal.texto[:i] + ch + pal.texto[i:], nueva=i)
        else:
            self._meter(ren, w, i, ch)
        self._sucia(p, antes, E.caja_renglon(ren))
        self._cerrar(ren, w, i + 1, alto)

    def _cerrar(self, ren, w, i, alto):
        """Después de cambiar un renglón: su texto, el cursor, el lugar que ocupa y el reparto de su párrafo."""
        self._texto(ren)
        self.cursor = [*self._donde(ren), w, i]
        self._crecer(ren, alto)
        self._reacomodar(ren)

    def _formar(self, ren, tip, ch, x, tam, tinta):
        """Trazos de un carácter suelto con su borde izquierdo en x."""
        e = self.escritor(tip)
        pz = Ed._escalar_pieza(e.palabra(ch), ren.cuerpo * tam)
        if not pz.partes:
            return []
        q = e.colocar(pz, x, ren.base, self._onda(ren))
        c = E.caja_palabra(q)
        for l in q.letras:
            E.mover_letra(l, x - c[0], 0)
            l.esc, l.tinta = tam, tinta
        return q.letras

    def _meter(self, ren, w, i, ch):
        """Una letra suelta entre las de una palabra: las demás solo se recorren."""
        pal, e = ren.palabras[w], self.escritor(ren.palabras[w].tip)
        k = ren.cuerpo * self.tam
        aire = 0.12 * e.cap * float(e.a["espaciado"]) * k * (1 + e.rng.uniform(-0.3, 0.3))
        j = self._indice(pal, i)
        ls = pal.letras
        izq, der = E.caja_letra(ls[j - 1], 0) if j else None, E.caja_letra(ls[j], 0) if j < len(ls) else None
        viejo_fin = self._fin_de(pal) if pal.letras else self._inicio(ren, w)
        x = izq[2] + aire if izq is not None else self._inicio(ren, w)
        nuevas = self._formar(ren, pal.tip, ch, x, self.tam, self.tinta)
        pal.texto = pal.texto[:i] + ch + pal.texto[i:]
        if not nuevas:
            e.faltan.add(ch)
            return
        if izq is not None and ch.isalpha() and ls[j - 1].ch.isalpha():
            d = self._juntar(e, ls[j - 1], nuevas[0], ren, k)
            for l in nuevas:
                E.mover_letra(l, d, 0)
        fin = max(E.caja_letra(l, 0)[2] for l in nuevas)
        # lo que sigue en la palabra deja el mismo aire; las palabras siguientes, el mismo espacio
        if der is not None:
            d = fin + aire - der[0]
            if ch.isalpha() and ls[j].ch.isalpha():
                d += self._juntar(e, nuevas[-1], ls[j], ren, k)
            for l in ls[j:]:
                E.mover_letra(l, d, 0)
        ls[j:j] = nuevas
        self._recorrer(ren, w + 1, viejo_fin, self._fin_de(pal))

    def _juntar(self, e, a, b, ren, k):
        """Lo que se acercan dos letras vecinas según el hueco que se ve entre ellas."""
        def lados(l):
            c = E.caja_letra(l, 0)
            return e._lados([np.column_stack([(t[:, 0] - c[0]) / k, (t[:, 1] - ren.base) / k]) for t in l.trazos], (c[2] - c[0]) / k)
        return e._acercar(lados(a)[1], lados(b)[0]) * k

    def _fin_de(self, pal):
        c = E.caja_palabra(pal)
        return c[2] if c is not None else None

    @staticmethod
    def _indice(pal, i):
        """Cuántas letras dibujadas hay antes del carácter i de una palabra."""
        n, j = 0, 0
        for x in pal.letras:
            if x.clase == "union":
                n += 1
                continue
            while j < len(pal.texto) and pal.texto[j] != x.ch:
                j += 1
            if j >= i:
                break
            j += 1
            n += 1
        return n

    def _recorrer(self, ren, desde, antes, ahora):
        """Mueve las palabras siguientes lo que creció o se encogió la que se cambió."""
        if antes is None or ahora is None:
            return
        for q in ren.palabras[desde:]:
            for l in q.letras:
                E.mover_letra(l, ahora - antes, 0)

    def _reformar(self, ren, w, texto, nueva=None, quitada=None, tip="igual", tam=None):
        """Vuelve a formar una palabra unida. Las letras a las que no les cambió nada conservan sus trazos."""
        pal = ren.palabras[w]
        tip = pal.tip if tip == "igual" else tip
        e = self.escritor(tip)
        x0 = self._inicio(ren, w)
        fin = self._fin_de(pal) if pal.letras else x0
        viejas = [l for l in pal.letras if l.clase != "union"]
        t0 = tam if tam is not None else self.m._estilo(pal)[0] if viejas else self.tam
        if not pal.sem:
            pal.sem = e.rng.randrange(1, W.SEMILLA_MAX)
        colores = [l.tinta for l in viejas]
        if nueva is not None:
            colores.insert(min(self._sin_union(pal, nueva), len(colores)), self.tinta)
        if quitada is not None and quitada < len(colores):
            del colores[quitada]
        pz = Ed._escalar_pieza(e.palabra_fija(texto, pal.sem), ren.cuerpo * t0)
        antes = pal.letras
        pal.texto, pal.tip = texto, tip
        if not pz.partes:
            pal.letras = []
            return
        guardado = e.rng, e.nrng
        e.rng, e.nrng = W.Fijo(pal.sem + 1), np.random.default_rng(pal.sem + 1)
        q = e.colocar(pz, x0, ren.base, self._onda(ren))
        e.rng, e.nrng = guardado
        c = E.caja_palabra(q)
        for l in q.letras:
            E.mover_letra(l, x0 - c[0], 0)
            l.esc = t0
        n = 0
        for k, l in enumerate(q.letras):
            if l.clase == "union":
                l.tinta = q.letras[k - 1].tinta if k else None
            else:
                l.tinta = colores[n] if n < len(colores) else (colores[-1] if colores else self.tinta)
                n += 1
            if k < len(antes) and antes[k].ch == l.ch and antes[k].clase == l.clase and antes[k].tinta == l.tinta and _iguales(antes[k], l):
                q.letras[k] = antes[k]
        pal.letras = q.letras
        self._recorrer(ren, w + 1, fin, self._fin_de(pal))

    @staticmethod
    def _sin_union(pal, i):
        return sum(1 for l in pal.letras[:Teclado._indice(pal, i)] if l.clase != "union")

    def _separar(self):
        """Un espacio: parte la palabra en dos, o deja lista la siguiente."""
        p, r, w, i = self.cursor
        self._tocar(p)
        ren = self._ren()
        if not ren.palabras:
            ren.palabras.append(E.Palabra("", tip=self.tip))
            w = i = 0
        antes, alto = E.caja_renglon(ren), self._alto(ren)
        izq, der = self._dividir(ren, w, i)
        ren.palabras[w:w + 1] = [izq, der]
        self._abrir(ren, w + 1, self._espacio(ren, self.tip, self.tam))
        self._sucia(p, antes, E.caja_renglon(ren))
        self._cerrar(ren, w + 1, 0, alto)

    def _abrir(self, ren, w, esp):
        """Lo que está desde la palabra w se recorre un espacio."""
        izq, der = ren.palabras[w - 1], ren.palabras[w]
        if der.letras and izq.letras:
            esp += self._fin_de(izq) - E.caja_palabra(der)[0]
        for q in ren.palabras[w:]:
            for l in q.letras:
                E.mover_letra(l, esp, 0)

    def _dividir(self, ren, w, i):
        """Una palabra en dos, cada una con sus letras tal como estaban (en cursiva se vuelven a cerrar los enlaces)."""
        pal = ren.palabras[w]
        if i <= 0 or i >= len(pal.texto) or not pal.letras:
            vacia = E.Palabra("", tip=pal.tip)
            return (vacia, pal) if i <= 0 and pal.texto else (pal, vacia)
        j = self._indice(pal, i)
        a, b = E.Palabra(pal.texto[:i], pal.letras[:j], pal.sem, pal.tip), E.Palabra(pal.texto[i:], pal.letras[j:], 0, pal.tip)
        if any(l.clase == "union" for l in pal.letras):
            a.letras = [l for l in a.letras]
            while b.letras and b.letras[0].clase == "union":
                b.letras.pop(0)
            while a.letras and a.letras[-1].clase == "union":
                a.letras.pop()
            for q in (a, b):
                aux = E.Renglon("", [q], ren.base, E.caja_palabra(q)[0], ren.cuerpo)
                self._reformar(aux, 0, q.texto)
        return a, b

    def _salto(self):
        """Fin de párrafo: lo que está después del cursor baja a un renglón nuevo."""
        p, r, w, i = self.cursor
        self._tocar(p)
        ren, alto = self._ren(), self._alto(self._ren())
        sig = self._siguiente(ren)
        if sig is not None and sig.sigue and (not ren.palabras or (w == len(ren.palabras) - 1 and i == len(ren.palabras[w].texto))):
            self._tocar(self._donde(sig)[0])               # lo que seguía ya estaba abajo: ahora empieza ahí otro párrafo
            sig.sigue = 0
            self.cursor = [*self._donde(sig), 0, 0]
            return
        self._sucia(p, E.caja_renglon(ren))
        resto = []
        if ren.palabras:
            izq, der = self._dividir(ren, w, i)
            resto = ([der] if der.texto or w + 1 < len(ren.palabras) else []) + ren.palabras[w + 1:]
            ren.palabras[w:] = [izq] if izq.texto or w else []
        self._texto(ren)
        nuevo = E.Renglon("", [], ren.base, self.izq, ren.cuerpo, sigue=0)
        self._insertar(ren, nuevo)
        self._colgar(nuevo, resto, ren.base)
        self._sucia(self._donde(nuevo)[0], E.caja_renglon(nuevo))
        self.cursor = [*self._donde(nuevo), 0, 0]
        self._crecer(ren, alto)
        self._crecer(nuevo, 1)
        self._reacomodar(nuevo)
        self._reacomodar(ren)

    def _pegar(self, texto):
        """Un texto largo de una vez: se forma palabra por palabra, llenando renglones, y lo que ya estaba se recorre una sola vez."""
        ren, w, i = self._ren(), self.cursor[2], self.cursor[3]
        p, r = self._donde(ren)
        self._ver(ren)
        antes, resto = self._alto(ren), []
        if ren.palabras:
            izq, der = self._dividir(ren, w, i)
            resto = [der] + ren.palabras[w + 1:]
            ren.palabras[w:] = [izq]
        f = fila = p * self.F + (ren.base - self.primera) / self.sep
        alto = max(1, int(np.ceil(0.72 * self.tam * ren.cuerpo - 0.05)))
        nuevos, act = [], ren
        for k, parrafo in enumerate(texto.split("\n")):
            for j, pal in enumerate(parrafo.split(" ")):
                x = self._inicio(act, len(act.palabras)) if j or not k else self.izq
                q = self._palabra_nueva(act, pal, x)
                c = E.caja_palabra(q)
                pegada = not k and not j                              # la primera va pegada a lo que había antes del cursor
                cabe = pegada or c is None or c[2] <= self.der or not act.letras()
                if not cabe or (k and not j):
                    n = fila + alto
                    if self._hoja(n) > self._hoja(fila):
                        n = float(self._hoja(n) * self.F)
                    fila = n
                    act = E.Renglon("", [], self.primera + (n - self._hoja(n) * self.F) * self.sep, self.izq, ren.cuerpo, sigue=int(not cabe))
                    nuevos.append((self._hoja(n), act))
                    q = self._palabra_nueva(act, pal, self.izq)
                act.palabras.append(q)
                if pegada and len(ren.palabras) > 1:
                    self._unir(ren, len(ren.palabras) - 2)
        if nuevos:
            self._empujar(p, r + 1, fila, f)
            for h, x in nuevos:
                while h >= len(self.escena.paginas):
                    self._agregar_hoja()
                self._tocar(h)
                self._acomodar(h, x, x.base)
                self._texto(x)
        w, i = len(act.palabras) - 1, len(act.palabras[-1].texto) if act.palabras else 0
        if resto:                                                    # lo que seguía continúa pegado a lo último
            for q in resto:
                for l in q.letras:
                    E.mover_letra(l, 0, act.base - ren.base)
            act.palabras += resto
            self._arrimar(act, w + 1)
            self._unir(act, w)
        for _, x in [(p, ren)] + nuevos:
            self._texto(x)
            self._ver(x)
        self.cursor = [*self._donde(act), max(0, w), i]
        self._crecer(ren, antes)
        self._reacomodar(act)
        if act is not ren:
            self._reacomodar(ren)

    def _palabra_nueva(self, ren, texto, x):
        """Una palabra completa con lo que esté elegido para escribir."""
        e = self.escritor(self.tip)
        pal = E.Palabra(texto, tip=self.tip)
        if not texto:
            return pal
        if e.cursiva is not None and any(W._es_letra_cursiva(c) for c in texto):
            aux = E.Renglon("", [pal], ren.base, x, ren.cuerpo)
            pal.texto = ""
            self._reformar(aux, 0, texto)
            for l in pal.letras:
                l.tinta = self.tinta
            return pal
        pz = Ed._escalar_pieza(e.palabra(texto), ren.cuerpo * self.tam)
        if pz.partes:
            pal.letras = e.colocar(pz, x, ren.base, self._onda(ren)).letras
            d = x - E.caja_palabra(pal)[0]
            for l in pal.letras:
                E.mover_letra(l, d, 0)
                l.esc, l.tinta = self.tam, self.tinta
        return pal

    def _colgar(self, ren, palabras, base):
        """Pone palabras que estaban sobre otra línea base al principio de un renglón, con los espacios que tenían entre sí."""
        c = E.unir_cajas(E.caja_palabra(q) for q in palabras)
        if c is not None:
            for q in palabras:
                for l in q.letras:
                    E.mover_letra(l, ren.x - c[0], ren.base - base)
        ren.palabras = list(palabras)
        self._texto(ren)

    # ------------------------------------------------------------------ renglones y hojas
    def _donde(self, ren):
        for p, pag in enumerate(self.escena.paginas):
            for r, x in enumerate(pag.renglones):
                if x is ren:
                    return p, r
        return None

    def _siguiente(self, ren):
        p, r = self._donde(ren)
        rr = self._renglones(p)
        while r + 1 >= len(rr):
            p, r = p + 1, -1
            if p >= len(self.escena.paginas):
                return None
            rr = self._renglones(p)
        return rr[r + 1]

    def _filas(self, p, r):
        """Los renglones desde (p, r), en orden, con la fila del papel en que están (contada desde la primera hoja). Lo que está fuera de
        los renglones del papel, como un encabezado o un pie, no se mueve con el texto."""
        for q in range(p, len(self.escena.paginas)):
            for ren in self._renglones(q)[r if q == p else 0:]:
                f = (ren.base - self.primera) / self.sep
                if -0.5 < f < self.F - 0.5:
                    yield q, ren, q * self.F + f

    def _hoja(self, f):
        return int((f + 0.35) // self.F)

    def _empujar(self, p, r, nueva, vieja):
        """El renglón anterior a (p, r) pasó de la fila `vieja` a la `nueva` (o entró uno nuevo): lo que estorba baja. Un hueco grande se
        aprovecha, pero entre dos bloques siempre queda el renglón en blanco que los separaba."""
        cambios = []
        hondo = self._fondo(self._renglones(p)[r - 1]) if 0 < r <= len(self._renglones(p)) else 0
        for q, ren, f in self._filas(p, r):
            alto = self._alto(ren)
            blanco = int(self._hoja(vieja) == q and f - vieja - hondo - alto > 0.5)
            toca = nueva + hondo + alto + blanco
            if f >= toca - 0.3 or self._hoja(nueva) < q:
                break
            n = f + np.ceil(toca - f - 0.3)
            if self._hoja(n) > self._hoja(nueva):
                n = float(self._hoja(n) * self.F + (alto - 1 if ren.clase == "calculo" else 0))
            cambios.append((q, ren, n))
            vieja, nueva, hondo = f, n, self._fondo(ren)
        self._poner_filas(reversed(cambios))

    def _recoger(self, p, r, vieja, filas):
        """Se desocuparon `filas` renglones hasta la fila `vieja`: suben los que la seguían de cerca. Otro bloque más abajo no se mueve."""
        cambios, hondo = [], 0
        for q, ren, f in self._filas(p, r):
            if f - vieja - hondo - self._alto(ren) > (1.4 if self._hoja(vieja) == q else 0.4):
                break
            cambios.append((q, ren, f - filas))
            vieja, hondo = f, self._fondo(ren)
        self._poner_filas(cambios)

    def _poner_filas(self, cambios):
        """Lleva cada renglón a su fila nueva, aunque sea de otra hoja."""
        for q, ren, n in cambios:
            self._tocar(q)
            self._sucia(q, E.caja_renglon(ren))
            h = max(0, self._hoja(n))
            while h >= len(self.escena.paginas):
                self._agregar_hoja()
            base = self.primera + (n - h * self.F) * self.sep
            if h != q:
                self._tocar(h)
                self._soltar(q, ren)
                self._acomodar(h, ren, base)
            d = round((base - ren.base) * 64) / 64
            for l in ren.letras():
                E.mover_letra(l, 0, d)
            ren.base += d
            self._sucia(h, E.caja_renglon(ren))

    def _marcas(self):
        """El cursor y el principio de la selección, sujetos a su renglón mientras las cosas se mueven."""
        return [(m, self._ren(m)) for m in (self.cursor, self.ancla) if m]

    def _reponer(self, marcas):
        for m, ren in marcas:
            m[:2] = self._donde(ren) or (0, 0)

    def _soltar(self, p, ren):
        rr = self._renglones(p)
        del rr[next(k for k, x in enumerate(rr) if x is ren)]

    def _acomodar(self, p, ren, base):
        rr = self._renglones(p)
        rr.insert(next((k for k, x in enumerate(rr) if x.base > base), len(rr)), ren)

    def _agregar_hoja(self):
        n = len(self.escena.paginas)
        self.escena.paginas.append(E.Pagina([], W.semilla_de_pagina(self.escena.semilla, n + 1)))
        self.m.tocadas.add(n)

    def _quitar_hojas(self, desde):
        """Las hojas que se quedaron sin nada al subir su texto se van."""
        p = desde
        while p < len(self.escena.paginas) and len(self.escena.paginas) > 1:
            if self._renglones(p) or not (p < self._paso.total and p in self._paso.hojas or p >= self._paso.total):
                p += 1
                continue
            for q in range(p, len(self.escena.paginas)):
                self._tocar(q)
                self._sucia(q, (0, 0, self.escena.ancho, self.escena.alto))
            marcas = self._marcas()
            del self.escena.paginas[p]
            self.m.tocadas.hasta(len(self.escena.paginas))
            self._reponer(marcas)

    def _insertar(self, ant, nuevo):
        """Un renglón nuevo debajo de `ant`; lo que estaba ahí le hace lugar."""
        p, r = self._donde(ant)
        f = p * self.F + (ant.base - self.primera) / self.sep
        n = f + 1
        h = self._hoja(n)
        if h > p:
            n = float(h * self.F)
        if h >= len(self.escena.paginas):
            self._agregar_hoja()
        self._tocar(h)
        self._empujar(p, r + 1, n, f)
        nuevo.base = self.primera + (n - h * self.F) * self.sep
        if h == p:
            self._renglones(p).insert(r + 1, nuevo)
        else:
            self._acomodar(h, nuevo, nuevo.base)

    def _quitar_renglon(self, ren):
        """Quita un renglón que ya no dice nada; los que lo seguían suben a su lugar."""
        p, r = self._donde(ren)
        self._tocar(p)
        self._sucia(p, E.caja_renglon(ren))
        del self._renglones(p)[r]
        self._recoger(p, r, p * self.F + (ren.base - self.primera) / self.sep, 1)

    def _crecer(self, ren, antes, marcas=True):
        """Si ahora ocupa más renglones del papel (o menos) porque cambió el tamaño de su letra, él y lo que sigue se acomodan."""
        d = self._alto(ren) - antes
        if not d:
            return
        marcas = self._marcas() if marcas else []
        p, r = self._donde(ren)
        f = p * self.F + (ren.base - self.primera) / self.sep
        if f - p * self.F < 0.5:                       # el primero de la hoja tiene el margen de arriba
            return
        if d > 0:
            n = f + d
            if self._hoja(n) > p:
                n = float(self._hoja(n) * self.F)
            self._empujar(p, r + 1, n, f)
            self._poner_filas([(p, ren, n)])
        else:
            self._poner_filas([(p, ren, f + d)])
            self._recoger(p, r + 1, f, -d)
        self._reponer(marcas)

    @staticmethod
    def _texto(ren):
        if ren.clase != "calculo":
            ren.texto = " ".join(q.texto for q in ren.palabras)

    # ------------------------------------------------------------------ repartir un párrafo en renglones
    def _cadena(self, ren):
        """Los renglones del párrafo desde el anterior a `ren` (si `ren` lo continúa) hasta el último."""
        todos = [x for pag in self.escena.paginas for x in pag.renglones]
        k = next(i for i, x in enumerate(todos) if x is ren)
        a = k - 1 if ren.sigue and k and todos[k - 1].clase == "texto" else k
        z = k + 1
        while z < len(todos) and todos[z].sigue and todos[z].clase == "texto":
            z += 1
        return todos[a:z]

    @staticmethod
    def _largo(ren):
        return sum(len(q.texto) + 1 for q in ren.palabras) - 1 if ren.palabras else 0

    def _reacomodar(self, ren, todo=False):
        """Reparte otra vez el párrafo desde `ren` (o un renglón antes): baja lo que ya no cabe, sube lo que ahora sí y se detiene donde ya
        nada cambia. El texto no cambia, así que el cursor se recupera contando caracteres."""
        if ren.clase != "texto" or ren.cuerpo > 2.5:
            return
        cad = self._cadena(ren)
        marcas, dentro = [], []
        for m, x in self._marcas():
            n = self._cuenta(cad, x, m)
            (marcas if n is None else dentro).append((m, x if n is None else n))
        k, hasta = 0, len(cad) - 1 if todo else next(j for j, x in enumerate(cad) if x is ren)
        hoja = self._donde(cad[0])[0]
        while k <= hasta and k < len(cad):
            altos = [(x, self._alto(x)) for x in cad[k:k + 2]]
            if self._ajustar(cad, k):
                hasta = max(hasta, k + 1)
                if k + 1 < len(cad) and all(x is not cad[k + 1] for x, _ in altos):
                    altos.append((cad[k + 1], 1))          # el que se acaba de abrir
                for x, h in altos:
                    if self._donde(x) is not None:
                        self._crecer(x, h, marcas=False)
            k += 1
        self._reponer(marcas)
        for m, n in dentro:
            m[:] = self._cuenta_atras(cad, n)
        self._quitar_hojas(hoja)

    def _cuenta(self, cad, ren, m):
        """Cuántos caracteres del párrafo hay antes de una marca; None si está en otro."""
        n = 0
        for k, x in enumerate(cad):
            n += 1 if k and x.sigue != PEGADO else 0
            if x is ren:
                return n + sum(len(q.texto) + 1 for q in x.palabras[:m[2]]) + m[3]
            n += self._largo(x)
        return None

    def _cuenta_atras(self, cad, n):
        for k, x in enumerate(cad):
            n -= 1 if k and x.sigue != PEGADO else 0
            if n <= self._largo(x) or k == len(cad) - 1:
                w = 0
                while w < len(x.palabras) - 1 and n > len(x.palabras[w].texto):
                    n -= len(x.palabras[w].texto) + 1
                    w += 1
                return [*self._donde(x), w, max(0, n) if x.palabras else 0]
            n -= self._largo(x)

    def _ajustar(self, cad, k) -> bool:
        """Deja en su lugar el renglón k del párrafo. Devuelve si cambió el siguiente."""
        a, cambia = cad[k], False
        while k + 1 < len(cad) and self._sube(a, cad[k + 1]):
            b = cad[k + 1]
            self._ver(a, b)
            self._pasar(a, b)
            if not b.palabras:
                self._quitar_renglon(b)
                cad.pop(k + 1)
            else:
                self._texto(b)
            self._texto(a)
            self._ver(a, b)
            cambia = True
        corte = self._no_cabe(a)
        if corte is None:
            return cambia
        w, i = corte
        self._ver(a)
        if i:                                              # una palabra más larga que el renglón se parte donde ya no cabe
            x, y = self._dividir(a, w, i)
            pasan, liga = [y] + a.palabras[w + 1:], PEGADO
            a.palabras[w:] = [x]
        else:
            pasan, liga = a.palabras[w:], 1
            del a.palabras[w:]
        self._texto(a)
        if k + 1 == len(cad):
            b, resto, unir = E.Renglon("", [], a.base, self.izq if a.sigue else a.x, a.cuerpo, sigue=liga), [], False
            self._insertar(a, b)
            cad.append(b)
        else:
            b = cad[k + 1]
            self._ver(b)
            resto, unir = b.palabras, b.sigue == PEGADO
        b.sigue = liga
        self._colgar(b, pasan, a.base)
        if resto:
            b.palabras = pasan + resto
            self._arrimar(b, len(pasan))
            if unir:
                self._unir(b, len(pasan) - 1)
            self._texto(b)
        self._ver(a, b)
        return True

    def _ver(self, *renglones):
        """Estos renglones van a cambiar, o acaban de cambiar."""
        for x in renglones:
            v = self._donde(x)
            if v is not None:
                self._tocar(v[0])
                self._sucia(v[0], E.caja_renglon(x))

    def _sube(self, a, b) -> bool:
        """¿Cabe arriba la primera palabra del renglón que sigue?"""
        p = b.palabras[0] if b.palabras else None
        if b.sigue == PEGADO:                              # el resto de una palabra partida: sube si cabe al menos otra letra, o si ya no va partida
            if p is None or not a.palabras or not a.palabras[-1].letras or not p.letras:
                return True
            if any(q.letras for q in a.palabras[:-1]):
                return True
            xs = self._dentro(p)
            return self._fin(a) + xs[1] - xs[0] + 0.05 * self.sep < self.der
        if p is None or not p.letras:
            return True
        c = E.caja_palabra(p)
        return self._inicio(a, max(1, len(a.palabras))) + c[2] - c[0] <= self.der

    def _pasar(self, a, b):
        """La primera palabra de `b` pasa al final de `a`."""
        junta = b.sigue == PEGADO
        if not junta and not a.palabras:
            a.palabras.append(E.Palabra(""))
        pal = b.palabras.pop(0) if b.palabras else E.Palabra("")
        for l in pal.letras:
            E.mover_letra(l, 0, a.base - b.base)
        a.palabras.append(pal)
        self._arrimar(a, len(a.palabras) - 1)
        if junta and len(a.palabras) > 1:
            self._unir(a, len(a.palabras) - 2)
        b.sigue = 1
        c = E.caja_renglon(b)
        if c is not None:
            k = next(j for j, q in enumerate(b.palabras) if q.letras)
            d = b.x + self._espacio(b) * k - E.caja_palabra(b.palabras[k])[0]
            for l in b.letras():
                E.mover_letra(l, d, 0)

    def _no_cabe(self, ren):
        """(palabra, letra) desde donde ya no cabe el renglón, o None. La letra solo cuenta si una palabra sola es más larga que él."""
        for w, q in enumerate(ren.palabras):
            c = E.caja_palabra(q)
            if c is None or c[2] <= self.der + 1:
                continue
            if any(x.letras for x in ren.palabras[:w]) or (w and c[2] - c[0] <= self.der - self.izq):
                return w, 0
            xs = self._dentro(q)
            i = max(1, sum(1 for x in xs[1:] if x <= self.der))
            return (w, i) if i < len(q.texto) else None
        return None

    # ------------------------------------------------------------------ borrar
    def borrar(self, adelante=False):
        """Retroceso (o suprimir): quita exactamente un carácter, o lo seleccionado."""
        if self.ancla:
            self._empezar(None)
            self._quitar_rango()
            return self._terminar(corta=True)
        if adelante:
            antes = list(self.cursor)
            self.mover("derecha")
            if self.cursor == antes:
                return []
        self._empezar("borrar")
        self._atras()
        return self._terminar()

    def _atras(self):
        p, r, w, i = self.cursor
        ren = self._ren()
        alto = self._alto(ren)
        if ren.palabras and (i > 0 or w > 0):
            self._ver(ren)
            if i > 0:
                self._quitar_letra(ren, w, i - 1)
                i -= 1
            else:                                          # el espacio entre dos palabras
                w -= 1
                i = len(ren.palabras[w].texto)
                self._unir(ren, w)
            self._ver(ren)
            self._cerrar(ren, w, i, alto)
            return
        # al principio: se une con el renglón de arriba
        v = (p, r - 1) if r else next(((q, len(self._renglones(q)) - 1) for q in range(p - 1, -1, -1) if self._renglones(q)), None)
        if v is None:
            return
        arriba = self._renglones(v[0])[v[1]]
        if arriba.clase == "calculo":                      # un cálculo no se borra letra por letra; una línea vacía debajo, sí
            v = self._vecino(p, r, -1) or self._vecino(p, r, 1)
            if not ren.palabras and v is not None:
                otro = self._renglones(v[0])[v[1]]
                self._quitar_renglon(ren)
                n = len(otro.palabras)
                self.cursor = [*self._donde(otro), max(0, n - 1), len(otro.palabras[-1].texto) if n else 0]
            return
        if ren.sigue == PEGADO:                            # no hay nada entre los dos: se borra la última letra de arriba
            self.cursor = [*v, len(arriba.palabras) - 1, len(arriba.palabras[-1].texto)]
            self._atras()
        elif not ren.sigue and v[0] == p and (ren.base - arriba.base) / self.sep - alto > 0.5:      # un renglón en blanco menos
            f = p * self.F + (ren.base - self.primera) / self.sep
            self._recoger(p, r, f - alto, 1)
        else:
            self._juntar_renglones(arriba, ren)

    def _quitar_letra(self, ren, w, i):
        pal = ren.palabras[w]
        if any(l.clase == "union" for l in pal.letras):
            q = self._sin_union(pal, i)
            self._reformar(ren, w, pal.texto[:i] + pal.texto[i + 1:], quitada=q)
            return
        j, fin = self._indice(pal, i), self._fin_de(pal)
        dibujada = j < len(pal.letras) and pal.letras[j].ch == pal.texto[i]
        if dibujada:
            c, sig = E.caja_letra(pal.letras[j], 0), E.caja_letra(pal.letras[j + 1], 0) if j + 1 < len(pal.letras) else None
            del pal.letras[j]
            if sig is not None:
                for l in pal.letras[j:]:
                    E.mover_letra(l, c[0] - sig[0], 0)
        pal.texto = pal.texto[:i] + pal.texto[i + 1:]
        if pal.letras:
            self._recorrer(ren, w + 1, fin, self._fin_de(pal))
        else:                                              # quedó vacía: lo que sigue conserva un espacio
            self._arrimar(ren, w + 1)

    def _unir(self, ren, w):
        """Junta la palabra w con la siguiente, sin el espacio que las separaba."""
        a, b = ren.palabras[w], ren.palabras[w + 1]
        if not a.letras or not b.letras:
            queda = b if b.letras else a
            queda.texto = a.texto + b.texto
            ren.palabras[w:w + 2] = [queda]
            self._arrimar(ren, w if queda is b else w + 1)
            return
        fin = self._fin_de(b)
        e = self.escritor(a.tip)
        unida = any(l.clase == "union" for l in a.letras + b.letras) or (e.cursiva is not None and W._es_letra_cursiva(a.texto[-1]) and W._es_letra_cursiva(b.texto[0]))
        esc = self.m._estilo(a)[0]
        aire = 0.12 * e.cap * float(e.a["espaciado"]) * ren.cuerpo * esc
        d = self._fin_de(a) + aire - E.caja_palabra(b)[0]
        for l in b.letras:
            E.mover_letra(l, d, 0)
        colores = b.letras
        a.texto, a.letras = a.texto + b.texto, a.letras + colores
        del ren.palabras[w + 1]
        if unida:
            self._reformar(ren, w, a.texto)
        self._recorrer(ren, w + 1, fin, self._fin_de(a))

    def _juntar_renglones(self, a, b):
        """El renglón `b` continúa donde termina `a`: la última palabra de uno y la primera del otro se vuelven una."""
        self._ver(a, b)
        alto, n = self._alto(a), len(a.palabras)
        i = len(a.palabras[-1].texto) if n else 0
        q, s = self._donde(b)
        f = q * self.F + (b.base - self.primera) / self.sep
        del self._renglones(q)[s]
        self._traer(a, b)
        self._recoger(q, s, f, self._alto(b))
        self._ver(a)
        self._cerrar(a, max(0, n - 1), i, alto)

    def _traer(self, a, b):
        """Las palabras de `b` pasan al final de `a`, sin espacio entre la última de uno y la primera del otro."""
        n = len(a.palabras)
        for q in b.palabras:
            for l in q.letras:
                E.mover_letra(l, 0, a.base - b.base)
        a.palabras += b.palabras
        if b.palabras:
            self._arrimar(a, n)
            if n:
                self._unir(a, n - 1)

    def _quitar_rango(self):
        ini, fin = (list(v) for v in self.rango())
        self.ancla = None
        a, b = self._ren(ini), self._ren(fin)
        alto = self._alto(a)
        if a is b:
            if not a.palabras:
                return
            self._ver(a)
            self._recortar(a, fin[2], 0, fin[3]) if ini[2] != fin[2] else self._recortar(a, ini[2], ini[3], fin[3])
            if ini[2] != fin[2]:
                self._recortar(a, ini[2], ini[3], None)
                del a.palabras[ini[2] + 1:fin[2]]
                self._arrimar(a, ini[2] + 1)
                self._unir(a, ini[2])
            self._ver(a)
            self._cerrar(a, ini[2], ini[3], alto)
            return
        todos = [(p, x) for p, pag in enumerate(self.escena.paginas) for x in pag.renglones]
        i, j = (next(k for k, (_, x) in enumerate(todos) if x is y) for y in (a, b))
        fa, fb = (p * self.F + (x.base - self.primera) / self.sep for p, x in (todos[i], todos[j]))
        # si lo que se quita iba corrido de una hoja a la siguiente, lo de abajo sube hasta quedar junto; si no, se queda en su hoja
        corrido = all(p == q or q * self.F + (y.base - x.base) / self.sep - p * self.F < 1.4 for (p, x), (q, y) in zip(todos[i:j], todos[i + 1:j + 1]))
        filas = round(fb - fa) if corrido else round(fb - todos[j][0] * self.F) + 1
        for _, x in todos[i:j + 1]:
            self._ver(x)
        if b.palabras:
            self._recortar(b, fin[2], 0, fin[3])
            del b.palabras[:fin[2]]
        if a.palabras:
            self._recortar(a, ini[2], ini[3], None)
            del a.palabras[ini[2] + 1:]
        q, s = todos[j][0], None
        for p, x in todos[i + 1:j + 1]:
            s = self._donde(x)[1]
            self._soltar(p, x)
        self._traer(a, b)
        self._recoger(q, s, fb, filas)
        self._ver(a)
        self._cerrar(a, ini[2], ini[3], alto)

    def _recortar(self, ren, w, desde, hasta):
        """Quita las letras desde..hasta de una palabra."""
        n = len(ren.palabras[w].texto)
        for i in range((n if hasta is None else hasta) - 1, desde - 1, -1):
            self._quitar_letra(ren, w, i)

    # ------------------------------------------------------------------ cambiar cómo se ve
    def aplicar(self, tip="igual", tam=None, tinta="igual", todo=False):
        """Cambia letra, tamaño o color de lo seleccionado, de todo el documento o, sin selección, de lo que se escriba después."""
        if tip != "igual":
            self.tip = tip
        if tam is not None:
            self.tam = float(np.clip(tam, 0.4, 4.0))
        if tinta != "igual":
            t = I.normalizar_id(tinta) if tinta else None
            self.tinta = None if t == self.escena.tinta else t
        if not todo and not self.ancla:
            return []
        return self._vestir_rango(todo, tip, tam, tinta)

    def _vestir_rango(self, todo, tip, tam, tinta):
        self._empezar(None)
        rango = None if todo else [list(v) for v in self.rango()]
        cambian = []
        for p, pag in enumerate(self.escena.paginas):
            for r, ren in enumerate(pag.renglones):
                if ren.clase != "texto" or not ren.palabras or (rango and not (tuple(rango[0][:2]) <= (p, r) <= tuple(rango[1][:2]))):
                    continue
                self._ver(ren)
                alto = self._alto(ren)
                for w, q in enumerate(ren.palabras):
                    desde = rango[0][3] if rango and (p, r, w) == tuple(rango[0][:3]) else 0
                    hasta = rango[1][3] if rango and (p, r, w) == tuple(rango[1][:3]) else len(q.texto)
                    if rango and ((p, r, w) < tuple(rango[0][:3]) or (p, r, w) > tuple(rango[1][:3])) or hasta <= desde or not q.letras:
                        continue
                    self._vestir(ren, w, desde, hasta, tip, tam, tinta)
                self._ver(ren)
                cambian.append((ren, alto))
        if tip != "igual" or tam is not None:              # lo que creció o se encogió se vuelve a repartir en renglones
            for ren, alto in cambian:
                self._crecer(ren, alto)
            for ren, _ in cambian:
                if self._donde(ren) is not None:
                    self._reacomodar(ren)
        marca, self.ancla = self.ancla, None
        z = self._terminar(corta=True)
        self.ancla = marca
        return z

    def regenerar(self, todo=False):
        """Vuelve a escribir lo seleccionado (o todo) con otras versiones de cada letra. El texto, el tamaño y el color no cambian."""
        if not todo and not self.ancla:
            return []
        for e in self._escritores.values():
            e.rng.seed(time.time_ns())
        return self._vestir_rango(todo, "nueva", None, "igual")

    def _vestir(self, ren, w, desde, hasta, tip, tam, tinta):
        pal = ren.palabras[w]
        fin = self._fin_de(pal)
        if tinta != "igual":
            t = self.tinta
            a, b = self._indice(pal, desde), self._indice(pal, hasta)
            for l in pal.letras[a:max(b, a + 1)]:
                l.tinta = t
        if tip == "igual" and tam is None:
            return
        entera = desde == 0 and hasta == len(pal.texto)
        nueva_tip = pal.tip if tip in ("igual", "nueva") or not entera else tip
        estilo = self.m._estilo(pal)[0]
        t = self.tam if tam is not None else estilo
        unida = any(l.clase == "union" for l in pal.letras) or self.escritor(nueva_tip).cursiva is not None
        if unida:
            if tip == "nueva":
                pal.sem = 0
            self._reformar(ren, w, pal.texto, tip=nueva_tip, tam=t if entera or tam is None else estilo)
            return
        # letra por letra: solo se vuelven a hacer las que cambian; las demás se recorren
        x, j, nuevas = self._inicio(ren, w), 0, []
        viejas, e = pal.letras, self.escritor(nueva_tip)
        for i, ch in enumerate(pal.texto):
            vieja = viejas[j] if j < len(viejas) and viejas[j].ch == ch else None
            j += vieja is not None
            if desde <= i < hasta and (tip != "igual" or vieja is None):
                ls = self._formar(ren, nueva_tip, ch, x, t if tam is not None else (vieja.esc if vieja else estilo), vieja.tinta if vieja else None)
            elif vieja is None:
                continue
            else:
                c = E.caja_letra(vieja)
                if desde <= i < hasta and tam is not None:
                    k = t / vieja.esc
                    vieja.trazos = [T.fijar(q) for q in T.transformar(vieja.trazos, k, centro=(c[0], ren.base))]
                    vieja.esc = t
                    c = E.caja_letra(vieja)
                E.mover_letra(vieja, x - c[0], 0)
                ls = [vieja]
            if ls:
                nuevas += ls
                x = max(E.caja_letra(l)[2] for l in ls) + 0.12 * e.cap * float(e.a["espaciado"]) * ren.cuerpo * ls[-1].esc
        pal.letras, pal.tip = nuevas, nueva_tip
        self._recorrer(ren, w + 1, fin, self._fin_de(pal))

    # ------------------------------------------------------------------ otra hoja, otros márgenes
    def hoja(self) -> dict:
        """El papel, los márgenes (px) y el aire entre letras y entre palabras que tiene ahora el documento, y los ajustes con los que se pidió."""
        c = self.escena.config or {}
        g = c.get("geometria") or F.geometria(self.escena.fondo)
        return {"fondo": self.escena.fondo, "propios": bool(c.get("margenes")), "palabras": round(float(c.get("espaciado_palabras") or 1.0), 3), "letras": round(float(c.get("espaciado") or 1.0), 3),
                "margenes": {k: round(float(g[k]), 2) for k in ("izq", "der", "inf", "primera")}, "estilo": c.get("estilo")}

    def cambiar_hoja(self, d: dict):
        """Pone lo escrito en otro papel (también de otro tamaño), con otros márgenes o con otro aire. d: {"fondo": hoja, "margenes": {izq, der,
        inf, primera} en px o None para los de la hoja, "palabras" y "letras": aire entre unas y otras, "estilo": los ajustes ya cambiados, para
        cuando se regenere}; lo que no venga se queda como está.

        El texto es el mismo y las letras también: se reparten otra vez en renglones, a la medida de los nuevos. Mover un control deslizante
        manda muchos cambios seguidos; todos parten de cómo estaba el documento al empezar, así que ir y volver lo deja igual.
        """
        conf = self.escena.config
        fondo = F.completar(d["fondo"]) if d.get("fondo") else self.escena.fondo
        # en una hoja hecha con una foto, los márgenes son los del área que la persona marcó
        mar = None if fondo.get("tipo") == "foto" else d["margenes"] if "margenes" in d else conf.get("margenes")
        geo = F.geometria(fondo, mar, None if d.get("fondo") else conf.get("interlineado"))
        ancho, alto, sep = geo["ancho"], geo["alto"], geo["interlineado"]
        # siempre queda dónde escribir: la mitad del ancho y cinco renglones
        for a, b, minimo, total in (("izq", "der", 0.35 * ancho, ancho), ("primera", "inf", 5 * sep, alto)):
            falta = minimo - (total - geo[a] - geo[b])
            if falta > 0:
                geo[b] -= min(falta, max(0.0, geo[b] - 20))
                geo[a] = min(geo[a], total - geo[b] - minimo)
        nueva = dict(conf, fondo=fondo, margenes=mar, geometria={k: round(float(v), 2) for k, v in geo.items()},
                     espaciado_palabras=float(d.get("palabras") or conf.get("espaciado_palabras") or 1.0), espaciado=float(d.get("letras") or conf.get("espaciado") or 1.0))
        if d.get("fondo"):
            nueva.pop("interlineado", None)
        if d.get("estilo"):
            nueva["estilo"] = d["estilo"]

        cursor, ancla = self._en_parrafo(self.cursor), self._en_parrafo(self.ancla)
        self._empezar("hoja")
        paso, pag = self._paso, self.escena.paginas
        if paso.hoja is None:
            for p in range(len(pag)):
                self._tocar(p)
            paso.hoja = self.m.hoja()
        # siempre desde el principio de este paso
        self.m.poner_hoja(paso.hoja)
        self._medir()
        antes = (self.izq, self.der - self.izq, self.sep, {t: self.escritor(t).espacio for t in {None} | {q.tip for h in paso.hojas.values() for r in h.renglones for q in r.palabras}})
        alto0, aire0 = self.escena.alto, float(paso.hoja[1].get("espaciado") or 1.0)
        bloques, sueltos = self._bloques([paso.hojas[p].copia() for p in range(paso.total)])
        aire = abs(nueva["espaciado"] - aire0) > 1e-4
        if aire:                                               # primero, sobre la hoja de antes, las letras de cada palabra se acercan o se separan
            self.m.poner_hoja((paso.hoja[0], dict(paso.hoja[1], espaciado=nueva["espaciado"])))
            self._medir()
            for cad, _, _ in bloques:
                for ren, _ in cad:
                    self._espaciar(ren, nueva["espaciado"] - aire0)
        self.m.poner_hoja((fondo, nueva))
        self._medir()
        hojas = self._componer(bloques, antes, aire)
        for p in range(paso.total - 1, 0, -1):                 # las hojas en blanco que la persona agregó al final siguen ahí
            if paso.hojas[p].renglones:
                break
            hojas.append([])
        for p, ren in sueltos:                                 # encabezados y pies: siguen en su lugar, junto a su orilla
            k, dy = self.sep / antes[2], float(self.escena.alto - alto0) if ren.base > alto0 / 2 else 0.0      # lo de abajo, a la misma distancia del filo
            for l in ren.letras():
                if k != 1:
                    l.trazos = [T.fijar(q) for q in T.transformar(l.trazos, k, centro=(ren.x, ren.base))]
                E.mover_letra(l, self.izq - antes[0], dy)
            ren.x, ren.base = ren.x + self.izq - antes[0], ren.base + dy
            rr = hojas[min(p, len(hojas) - 1)]
            rr.insert(next((i for i, x in enumerate(rr) if x.base > ren.base), len(rr)), ren)
        pag[:] = [E.Pagina(rr, paso.hojas[p].semilla if p < paso.total else W.semilla_de_pagina(self.escena.semilla, p + 1)) for p, rr in enumerate(hojas)]
        for p in range(len(pag)):
            self.m.tocadas.add(p)
            self._sucia(p, (0, 0, self.escena.ancho, self.escena.alto))
        self.m.tocadas.hasta(len(pag))
        self.cursor = self._de_parrafo(cursor) or [0, 0, 0, 0]
        ancla = self._de_parrafo(ancla)
        self._acomodar_cursor()
        z = self._terminar()
        self.ancla = ancla
        return z

    def _bloques(self, paginas):
        """Lo escrito, por párrafos: [([renglones], filas en blanco antes, salto de hoja)], y aparte lo que está fuera de los renglones."""
        bloques, sueltos, previo = [], [], None
        for p, pag in enumerate(paginas):
            for ren in pag.renglones:
                f = (ren.base - self.primera) / self.sep
                if not -0.5 < f < self.F - 0.5:
                    sueltos.append((p, ren))
                    continue
                if ren.sigue and bloques and ren.clase == "texto":
                    bloques[-1][0].append((ren, f - round(f)))
                else:
                    salto = False
                    if previo is None:
                        blanco = f - self._alto(ren) + 1
                    elif previo[0] == p:
                        blanco = f - previo[1] - previo[2] - self._alto(ren)
                    else:                                     # empezó en otra hoja: porque ya no cabía, o porque la persona quiso
                        salto = previo[1] + previo[2] + self._alto(ren) + 0.7 < self.F - 1 or p - previo[0] > 1
                        blanco = f - self._alto(ren) + 1 if salto else 0
                    bloques.append(([(ren, f - round(f))], max(0, int(round(blanco))), (p - previo[0]) if salto else 0))
                previo = (p, round(f), self._fondo(ren))
        return bloques, sueltos

    def _espaciar(self, ren, d):
        """Acerca o separa las letras de un renglón. En una letra unida lo que cambia es el largo de los enlaces; las demás solo se recorren."""
        if ren.clase != "texto":
            return
        for w, q in enumerate(ren.palabras):
            if not q.letras:
                continue
            if any(l.clase == "union" for l in q.letras) or self.escritor(q.tip).cursiva is not None:
                if not q.sem:                                  # siempre las mismas formas, aunque el control vaya y venga
                    q.sem = 1 + zlib.crc32(f"{q.texto}|{E.caja_palabra(q)[0]:.0f}|{ren.base:.0f}".encode()) % (W.SEMILLA_MAX - 1)
                self._reformar(ren, w, q.texto)
                continue
            fin, x = self._fin_de(q), 0.0
            paso = 0.12 * self.escritor(q.tip).cap * d * ren.cuerpo
            for j, l in enumerate(q.letras):
                x += paso * l.esc if j else 0.0
                E.mover_letra(l, x, 0)
            self._recorrer(ren, w + 1, fin, self._fin_de(q))

    def _componer(self, bloques, antes, aire=False):
        """Reparte los párrafos en renglones y hojas de la medida nueva. Devuelve los renglones de cada hoja."""
        hojas, fila, hondo = [[]], None, 0
        # si el renglón mide lo mismo de largo, cada uno se queda con sus palabras: solo cambian de lugar
        k = self.sep / antes[2]
        iguales = not aire and abs(self.der - self.izq - antes[1] * k) < 0.5 and abs(self.escritor().espacio - antes[3][None] * k) < 1e-3
        for cad, blanco, salto in bloques:
            reparte = not iguales and cad[0][0].clase == "texto" and cad[0][0].cuerpo <= 2.5
            nuevos = self._repartir(cad, antes) if reparte else [(self._recolocar(ren, antes), ren.base) for ren, _ in cad]
            for k, (ren, base) in enumerate(nuevos):
                alto = self._alto(ren)
                if fila is None:
                    n = float(alto - 1 + blanco)
                elif salto and not k:
                    n = float((self._hoja(fila) + salto) * self.F + alto - 1 + blanco)
                else:
                    n = fila + hondo + alto + (0 if k else blanco)
                    if self._hoja(n) > self._hoja(fila):
                        n = float(self._hoja(n) * self.F + (alto - 1 if ren.clase == "calculo" else 0))
                h = self._hoja(n)
                while h >= len(hojas):
                    hojas.append([])
                corrido = cad[k][1] if k < len(cad) else 0.0               # lo que la persona lo había subido o bajado
                y = self.primera + (n - h * self.F + corrido) * self.sep
                for l in ren.letras():
                    E.mover_letra(l, 0, y - base)
                ren.base = base + round((y - base) * 64) / 64
                hojas[h].append(ren)
                fila, hondo = n, self._fondo(ren)
        return hojas

    def _recolocar(self, ren, antes):
        """Un cálculo, o un título muy grande: conserva su forma; si ya no cabe a lo ancho, se encoge lo necesario."""
        k = self.sep / antes[2]
        c = E.caja_renglon(ren)
        x = self.izq + (ren.x - antes[0]) * k
        if c is not None:
            ancho, desde = (c[2] - c[0]) * k, x + (c[0] - ren.x) * k
            if desde + ancho > self.der + 2:
                x -= min(desde + ancho - self.der, max(0.0, desde - self.izq))
                desde = x + (c[0] - ren.x) * k
                if desde + ancho > self.der + 2:
                    m = max(0.35, (self.der - desde) / ancho)
                    k *= m
                    for l in ren.letras():
                        l.esc *= m
        for l in ren.letras():
            if abs(k - 1) > 1e-4:
                l.trazos = [T.fijar(q) for q in T.transformar(l.trazos, k, centro=(ren.x, ren.base))]
            E.mover_letra(l, x - ren.x, 0)
        ren.x = x
        return ren

    def _repartir(self, cad, antes):
        """Las palabras de un párrafo, en renglones del ancho nuevo: [(renglón, línea base sobre la que están sus letras)]."""
        izq0, _, sep0, espacios = antes
        k = self.sep / sep0
        primero = cad[0][0]
        base = primero.base

        def sangria(i):                                       # un renglón que la persona movió a los lados sigue igual de separado de la orilla
            d = (cad[i][0].x - izq0) * k if i < len(cad) else 0.0
            return self.izq + float(np.clip(d, 20 - self.izq, 0.6 * (self.der - self.izq)))

        # 1. todas en una sola fila: [palabra, dónde empieza, dónde termina, cuánto falta moverla a lo ancho y a lo alto, cuánto
        #    asoma de la orilla si era la primera de su renglón]; las vacías son espacios de más
        fila, fin, vacias, tip, esc = [], None, 0, None, 1.0
        for ren, _ in cad:
            c0, junta = None, bool(fila) and ren.sigue == PEGADO
            for q in ren.palabras:
                c = None
                if q.letras:
                    if abs(k - 1) > 1e-4:
                        for l in q.letras:
                            l.trazos = [T.fijar(t) for t in T.transformar(l.trazos, k, centro=(ren.x, ren.base))]
                    c = E.caja_palabra(q)
                if c is None:
                    fila.append([q, None, None, 0.0, 0.0, 0.0])
                    vacias += 1
                    continue
                nuevo = self.escritor(tip).espacio * ren.cuerpo * esc
                if fin is None:
                    a = self._espacio(ren) * vacias
                elif junta and not vacias:
                    a = fin + 0.12 * self.escritor(q.tip).cap * float(self.escritor(q.tip).a["espaciado"]) * ren.cuerpo * esc
                elif c0 is None:                              # primera de su renglón: a un espacio de la última del anterior
                    a = fin + nuevo * (vacias + 1)
                else:                                         # dentro de un renglón se respeta el aire que tenían
                    a = fin + (c[0] - c0) * nuevo / max(1e-3, espacios.get(tip, espacios[None]) * k * ren.cuerpo * esc)
                fila.append([q, a, a + c[2] - c[0], a - c[0], base - ren.base, c[0] - ren.x if c0 is None and not vacias else 0.0])
                if junta and not vacias:                      # el resto de una palabra que se había partido
                    self._pegar_partes(fila)
                junta, c0, fin, vacias, tip, esc = False, c[2], fila[-1][2], 0, q.tip, self.m._estilo(q)[0]

        # 2. se llenan los renglones; cada palabra se mueve una sola vez
        sale, act = [], E.Renglon("", [], base, sangria(0), primero.cuerpo, primero.clase, primero.dx, primero.dy, 0)
        d, hay = act.x + next((v[5] for v in fila if v[1] is not None), 0.0), False

        def otro(liga):
            nonlocal act, hay
            sale.append(act)
            i = len(sale)
            v = cad[i][0] if i < len(cad) else None
            act, hay = E.Renglon("", [], base, sangria(i), primero.cuerpo, primero.clase, v.dx if v else 0.0, v.dy if v else 0.0, liga), False
        for q, a, b, falta, dy, asoma in fila:
            if a is None:
                act.palabras.append(q)
                continue
            if b + d > self.der + 1 and (hay or (act.palabras and b - a <= self.der - self.izq)):
                otro(1)
                d = act.x + asoma - a
            for l in q.letras:
                E.mover_letra(l, falta + d, dy)
            act.palabras.append(q)
            while E.caja_palabra(q)[2] > self.der + 1:        # más larga que el renglón: se parte donde ya no cabe
                xs = self._dentro(q)
                i = max(1, sum(1 for x in xs[1:] if x <= self.der))
                if i >= len(q.texto):
                    break
                act.palabras[-1], q = self._dividir(act, len(act.palabras) - 1, i)
                otro(PEGADO)
                c = E.caja_palabra(q)
                for l in q.letras:
                    E.mover_letra(l, act.x - c[0], 0)
                act.palabras.append(q)
            hay, d = True, E.caja_palabra(q)[2] - b
        sale.append(act)
        for ren in sale:
            self._texto(ren)
        return [(ren, base) for ren in sale]

    def _pegar_partes(self, fila):
        """Las dos últimas de la fila son pedazos de la misma palabra: se vuelven una."""
        (p, a, _, f, dy, asoma), (q, _, _, f2, dy2, _) = fila[-2], fila[-1]
        for l in p.letras:
            E.mover_letra(l, f, dy)
        for l in q.letras:
            E.mover_letra(l, f2, dy2)
        aux = E.Renglon("", [p, q], self.primera, a, 1.0)
        aux.base = 0.0
        self._unir(aux, 0)
        c = E.caja_palabra(aux.palabras[0])
        fila[-2:] = [[aux.palabras[0], c[0], c[2], 0.0, 0.0, asoma]]

    def _en_parrafo(self, m):
        """Un lugar del texto que no depende de cómo están repartidos los renglones: (qué párrafo, cuántos caracteres de él hay antes)."""
        if m is None:
            return None
        k, cad = -1, []
        for p, pag in enumerate(self.escena.paginas):
            for r, ren in enumerate(pag.renglones):
                if not -0.5 < (ren.base - self.primera) / self.sep < self.F - 0.5:
                    if (p, r) == (m[0], m[1]):
                        return "suelto", p, ren.base, m[2], m[3]
                    continue
                if not (ren.sigue and cad and ren.clase == "texto"):
                    k, cad = k + 1, []
                cad.append(ren)
                if (p, r) == (m[0], m[1]):
                    return k, self._cuenta(cad, ren, m)
        return None

    def _de_parrafo(self, v):
        if v is None:
            return None
        if v[0] == "suelto":
            p = min(v[1], len(self.escena.paginas) - 1)
            r = next((i for i, x in enumerate(self._renglones(p)) if abs(x.base - v[2]) < 0.5), None)
            return None if r is None else [p, r, v[3], v[4]]
        k, cad = -1, []
        for pag in self.escena.paginas:
            for ren in pag.renglones:
                if not -0.5 < (ren.base - self.primera) / self.sep < self.F - 0.5:
                    continue
                if not (ren.sigue and cad and ren.clase == "texto"):
                    if k == v[0]:
                        return self._cuenta_atras(cad, v[1])
                    k, cad = k + 1, []
                cad.append(ren)
        return self._cuenta_atras(cad, v[1]) if k == v[0] else None

    # ------------------------------------------------------------------ varias órdenes de una vez
    def hacer(self, ordenes) -> dict:
        """Lo que se tecleó mientras se pintaba lo anterior: se aplica todo y se devuelve una sola zona por hoja."""
        self._al_dia()
        zonas, version = {}, self._version
        for nombre, *args in ordenes:
            z = getattr(self, "_o_" + nombre)(*args)
            for p, *c in z if isinstance(z, list) else []:
                a = zonas.get(p)
                zonas[p] = c if a is None else [min(a[0], c[0]), min(a[1], c[1]), max(a[2], c[2]), max(a[3], c[3])]
        if version != self._version:                           # cambió el papel: todo se vuelve a pintar, también lo que no es hoja en una foto
            zonas = {p: [0, 0, *self.m.proy.tamano] for p in range(len(self.escena.paginas))}
        faltan = sorted({c for e in self._escritores.values() for c in e.faltan})
        for e in self._escritores.values():
            e.faltan = set()
        return dict(self.estado(), zonas=[[p, *c] for p, c in sorted(zonas.items()) if p < len(self.escena.paginas)], faltan=faltan, util=self.util(), hoja=self._version)

    def _o_escribir(self, texto):
        return self.escribir(texto)

    def _o_borrar(self, veces=1, adelante=False):
        z = []
        for _ in range(int(veces)):
            z += self.borrar(bool(adelante))
        return z

    def _o_mover(self, a, extender=False, veces=1):
        for _ in range(int(veces)):
            self.mover(a, bool(extender))

    def _o_tocar(self, p, x, y, extender=False):
        self.tocar(int(p), float(x), float(y), bool(extender))

    def _o_palabra(self, p, x, y):
        self.tocar(int(p), float(x), float(y))
        self.elegir("palabra")

    def _o_tomar(self, principio):
        """El dedo tomó uno de los dos extremos de la selección: ese es el que se mueve."""
        if self.ancla:
            a, b = self.rango()
            self.ancla, self.cursor = (b, a) if principio else (a, b)

    def _o_final(self):
        self.al_final()

    def _o_elegir(self, que):
        self.elegir(que)

    def _o_estilo(self, d, todo=False):
        if "letra" in d and d["letra"]:
            self.registrar_letra(d["letra"], d["tipografia"], d.get("conectada"))
        return self.aplicar(d["letra"] or None if "letra" in d else "igual", d.get("tam"), d.get("tinta", "igual") or None, bool(todo))

    def _o_regenerar(self, todo=False):
        return self.regenerar(bool(todo))

    def _o_hoja(self, d):
        return self.cambiar_hoja(d)

    def _o_deshacer(self):
        return self.saltar(True)

    def _o_rehacer(self):
        return self.saltar(False)

    # ------------------------------------------------------------------ lo que ve la pantalla
    def seleccionado(self) -> str:
        if not self.ancla:
            return ""
        a, b = self.rango()
        sale, previo, sep = [], None, {(p, r): x for p, r, _, x in self._partes()}
        for p in range(a[0], b[0] + 1):
            for r, ren in enumerate(self._renglones(p)):
                if not (tuple(a[:2]) <= (p, r) <= tuple(b[:2])) or ren.clase == "calculo":
                    continue
                t = []
                for w, q in enumerate(ren.palabras):
                    if (p, r, w) < tuple(a[:3]) or (p, r, w) > tuple(b[:3]):
                        continue
                    t.append(q.texto[a[3] if (p, r, w) == tuple(a[:3]) else 0:b[3] if (p, r, w) == tuple(b[:3]) else None])
                sale.append(("" if previo is None else sep[(p, r)]) + " ".join(t))
                previo = ren
        return "".join(sale)

    def estado(self) -> dict:
        """Dónde está el cursor, qué está seleccionado y con qué se escribe. Las posiciones son píxeles de la imagen."""
        if self.cursor is None:
            return {"p": 0}
        p, r = self.cursor[:2]
        ren = self._ren()
        x, alto = self.x_de(self.cursor), self.sep * ren.cuerpo * self.tam
        q = self.m.proy.a_imagen([(x, ren.base - 0.72 * alto), (x, ren.base + 0.2 * alto)])
        d = {"p": p, "x0": round(float(q[0][0]), 1), "y0": round(float(q[0][1]), 1), "x1": round(float(q[1][0]), 1), "y1": round(float(q[1][1]), 1), "paginas": len(self.escena.paginas),
             "tip": self.tip or "", "tam": round(self.tam, 3), "tinta": self.tinta or self.escena.tinta, "deshacer": bool(self.m._deshacer), "rehacer": bool(self.m._rehacer), "sel": [],
             "frase": self._empieza_frase(), "vacio": not any(x.letras for pag in self.escena.paginas for x in pag.renglones for x in x.palabras)}
        if self.ancla:
            a, b = self.rango()
            for q_ in range(a[0], b[0] + 1):
                for k, y in enumerate(self._renglones(q_)):
                    if not (tuple(a[:2]) <= (q_, k) <= tuple(b[:2])) or not y.palabras:
                        continue
                    xa = self.x_de(a) if (q_, k) == tuple(a[:2]) else self._inicio(y, 0)
                    xb = self.x_de(b) if (q_, k) == tuple(b[:2]) else self._fin(y) + 6
                    h = self.sep * y.cuerpo
                    d["sel"].append([q_] + self.m._q((xa, y.base - 0.74 * h, max(xb, xa + 3), y.base + 0.22 * h)))
        return d

    def util(self) -> list:
        """La parte de la hoja donde se escribe: [x0, x1, separación entre renglones], en píxeles de la imagen."""
        q = self.m.proy.a_imagen([(self.izq, self.primera), (self.der, self.primera), (self.izq, self.primera + self.sep)])
        return [round(float(q[0][0]), 1), round(float(q[1][0]), 1), round(float(abs(q[2][1] - q[0][1])), 1)]

    def _empieza_frase(self) -> bool:
        """¿Lo que sigue lleva mayúscula? Al principio y después de un punto."""
        p, r, w, i = self.cursor
        if i > 0:
            return False
        ren = self._ren()
        antes = next((q.texto for q in reversed(ren.palabras[:w]) if q.texto), None)
        if antes is None:
            if not ren.sigue:
                return True
            v = self._vecino(p, r, -1)
            antes = self._renglones(v[0])[v[1]].texto.strip() if v else ""
        return not antes or antes[-1] in ".!?…"


_FIN_FRASE = re.compile(r"[.!?…]+[\"»”)]*\s+")


def _iguales(a: E.Letra, b: E.Letra) -> bool:
    """¿Son la misma letra en el mismo lugar? La presión puede variar apenas al volver a calcularla."""
    return len(a.trazos) == len(b.trazos) and all(len(s) == len(t) and float(np.abs(s[:, :2] - t[:, :2]).max()) < 0.4 for s, t in zip(a.trazos, b.trazos))
