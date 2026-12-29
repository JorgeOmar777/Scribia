"""Escribir dentro de un documento como en cualquier editor de texto, pero con la letra de la persona.

Trabaja sobre la misma escena que el editor (edicion.py): no hay un documento aparte. Cada tecla cambia solo lo que tiene que
cambiar —una letra nueva, lo que sigue en su renglón y, si ya no cabe, el renglón de abajo— y devuelve la zona que hay que
volver a pintar. Las letras que ya estaban conservan sus trazos.

El cursor es [página, renglón, palabra, letra]: la letra i-ésima de una palabra tiene el cursor delante. Un espacio separa dos
palabras; los espacios de más y el que se acaba de teclear son palabras vacías.
"""
from __future__ import annotations

import time

import numpy as np

import edicion as Ed
import escena as E
import escribir as W
import fondos as F
import tinta as I
import trazos as T

JUNTAS = 1.6                  # segundos entre teclas para que cuenten como un solo paso al deshacer
PEGADO = "pegado"             # el renglón continúa una palabra que no cupo entera en el de arriba


class Paso:
    """Cómo estaba lo que se cambió: las hojas tocadas, cuántas había y dónde estaba el cursor."""
    __slots__ = ("hojas", "total", "cursor")

    def __init__(self, total, cursor):
        self.hojas, self.total, self.cursor = {}, total, cursor


class Teclado:
    def __init__(self, modelo: Ed.ModeloEdicion):
        self.m = modelo
        self.escena = modelo.escena
        self.cursor, self.ancla = None, None
        self.tip, self.tam, self.tinta = None, 1.0, None        # con qué se escribe lo que sigue
        self._escritores: dict = {}
        self._z: dict = {}                                      # página -> cajas que cambiaron
        self._paso = None
        self._ultimo = (None, 0.0, None)
        g = (self.escena.config or {}).get("geometria") or F.geometria(self.escena.fondo)
        self.izq, self.der = float(g["izq"]), self.escena.ancho - float(g["der"])
        self.primera, self.sep, self.piso = float(g["primera"]), float(g["interlineado"]), self.escena.alto - float(g["inf"])
        self._deducir_parrafos()

    # ------------------------------------------------------------------ con qué se escribe
    def escritor(self, tip=None) -> W.Escritor:
        if tip not in self._escritores:
            conf = self.escena.config or {}
            otra = (conf.get("letras") or {}).get(tip) if tip else None
            if tip is None or otra is None:
                self._escritores[tip] = self.m.escritor()
            else:
                self._escritores[tip] = W.escritor_de(dict(conf, tipografia=otra["tipografia"], conectada=otra.get("conectada")), None, int(time.time() * 1000) % (2 ** 31 - 1) + 1)
        return self._escritores[tip]

    def registrar_letra(self, clave, tipografia, conectada=None):
        """Otra tipografía dentro del mismo documento. Va en su configuración, así que el documento sigue siendo independiente."""
        conf = self.escena.config
        conf.setdefault("letras", {})[clave] = {"tipografia": tipografia, "conectada": conectada}
        self._escritores.pop(clave, None)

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
                    r.sigue = False
                    if previo is not None and previo.clase == r.clase == "texto" and r.palabras and previo.palabras and abs(r.x - previo.x) < 0.6 * self.sep:
                        c = E.caja_palabra(r.palabras[0])
                        mismo = r.base - previo.base
                        if c is not None and (abs(mismo - self.sep) < 0.3 * self.sep or mismo < 0):
                            r.sigue = self._fin(previo) + self._espacio(previo) + c[2] - c[0] > self.der + 2
                previo = r

    def _partes(self):
        """Los renglones en orden, cada uno con lo que lo separa del anterior: un espacio si continúa el párrafo, nada si parte una
        palabra larga y un salto por cada renglón del papel que baja."""
        previo, arriba = None, None
        for p, pag in enumerate(self.escena.paginas):
            for r, ren in enumerate(pag.renglones):
                if previo is None:
                    sep = ""
                elif ren.sigue:
                    sep = "" if ren.sigue == PEGADO else " "
                else:
                    baja = ren.base - arriba if arriba is not None and previo[0] == p else self.sep
                    sep = "\n" * max(1, int(round(baja / self.sep)))
                yield p, r, ren, sep
                previo, arriba = (p, r), ren.base

    @staticmethod
    def _dice(ren):
        return ren.texto if ren.clase == "calculo" else " ".join(q.texto for q in ren.palabras)

    def texto(self) -> str:
        """Todo lo que dice el documento, con sus párrafos."""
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
            rr.append(E.Renglon("", base=self.primera, x=self.izq, sigue=False))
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
            rr.insert(i, E.Renglon("", base=min(y0, self.escena.alto - 0.2 * self.sep), x=self.izq, sigue=False))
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
            for i in range(len(rr) - 1, -1, -1):
                if rr[i].clase != "calculo" and rr[i].palabras:
                    w = len(rr[i].palabras) - 1
                    self.poner([p, i, w, len(rr[i].palabras[w].texto)])
                    return self.estado()
        rr = self._renglones(0)
        rr.insert(0, E.Renglon("", base=self.primera, x=self.izq, sigue=False))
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
        elif a == "derecha":
            n = len(ren.palabras[w].texto) if ren.palabras else 0
            c = [p, r, w, i + 1] if i < n else [p, r, w + 1, 0] if w + 1 < len(ren.palabras) else None
            if c is None:
                v = self._vecino(p, r, 1)
                c = [v[0], v[1], 0, 0] if v else self.cursor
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
        """Selecciona la palabra, el renglón, el párrafo o todo."""
        p, r, w, i = self.cursor
        ren = self._ren()
        if que == "palabra" and ren.palabras:
            self.ancla, self.cursor = [p, r, w, 0], [p, r, w, len(ren.palabras[w].texto)]
        elif que == "renglon" and ren.palabras:
            self.ancla, self.cursor = [p, r, 0, 0], [p, r, len(ren.palabras) - 1, len(ren.palabras[-1].texto)]
        elif que == "todo":
            self.al_final()
            self.ancla = next(([q, k, 0, 0] for q, pag in enumerate(self.escena.paginas) for k, x in enumerate(pag.renglones) if x.clase != "calculo"), None)
        elif que == "nada":
            self.ancla = None
        if self.ancla == self.cursor:
            self.ancla = None
        return self.estado()

    def rango(self):
        """(principio, final) de lo seleccionado."""
        return (self.ancla, self.cursor) if tuple(self.ancla) <= tuple(self.cursor) else (self.cursor, self.ancla)

    def limpiar_vacios(self, p=None):
        """Quita los renglones donde se puso el cursor y no se escribió nada."""
        for q in [p] if p is not None else range(len(self.escena.paginas)):
            rr = self._renglones(q)
            k = [r for r in rr if any(x.letras for x in r.palabras) or r.clase == "calculo"]
            if len(k) != len(rr):
                rr[:] = k

    # ------------------------------------------------------------------ escribir
    def escribir(self, texto):
        """Agrega texto donde está el cursor, o en lugar de lo seleccionado."""
        texto = texto.replace("\r", "").replace("\t", "    ")
        self._empezar("escribir" if len(texto) == 1 and not self.ancla else None)
        if self.ancla:
            self._quitar_rango()
        for ch in texto:
            if ch == "\n":
                self._salto()
            elif ch in " \u00a0":
                self._separar()
            else:
                self._letra(ch)
        return self._terminar(corta=texto[-1:] in (" ", "\n"))

    def _letra(self, ch):
        p, r, w, i = self.cursor
        self._tocar(p)
        ren = self._ren()
        if not ren.palabras:
            ren.palabras.append(E.Palabra("", tip=self.tip))
            w = i = 0
        pal = ren.palabras[w]
        antes = E.caja_renglon(ren)
        if not pal.letras:
            pal.tip = self.tip
        e = self.escritor(pal.tip)
        if e.cursiva is not None and (W._es_letra_cursiva(ch) or any(x.clase == "union" for x in pal.letras)):
            self._reformar(ren, w, pal.texto[:i] + ch + pal.texto[i:], nueva=i)
        else:
            self._meter(ren, w, i, ch)
        self.cursor = [p, r, w, i + 1]
        self._texto(ren)
        self._sucia(p, antes, E.caja_renglon(ren))
        self._reacomodar(p, r)

    def _formar(self, ren, tip, ch, x, tam, tinta):
        """Trazos de un carácter suelto con su borde izquierdo en x."""
        e = self.escritor(tip)
        pz = Ed._escalar_pieza(e.palabra(ch), ren.cuerpo * tam)
        if not pz.partes:
            return []
        q = e.colocar(pz, x, ren.base)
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
        q = e.colocar(pz, x0, ren.base)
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
        antes = E.caja_renglon(ren)
        izq, der = self._dividir(ren, w, i)
        ren.palabras[w:w + 1] = [izq, der]
        esp = self._espacio(ren, self.tip, self.tam)
        if der.letras:                                # lo que sigue se recorre un espacio
            falta = (self._fin_de(izq) + esp if izq.letras else self._inicio(ren, w) + esp) - E.caja_palabra(der)[0]
            for q in ren.palabras[w + 1:]:
                for l in q.letras:
                    E.mover_letra(l, falta, 0)
        elif w + 2 < len(ren.palabras):               # un espacio de más antes de la palabra siguiente
            for q in ren.palabras[w + 2:]:
                for l in q.letras:
                    E.mover_letra(l, esp, 0)
        self.cursor = [p, r, w + 1, 0]
        self._texto(ren)
        self._sucia(p, antes, E.caja_renglon(ren))
        self._reacomodar(p, r)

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
        ren = self._ren()
        self._sucia(p, E.caja_renglon(ren))
        if ren.palabras:
            izq, der = self._dividir(ren, w, i)
            resto = ([der] if der.texto or w + 1 < len(ren.palabras) else []) + ren.palabras[w + 1:]
            ren.palabras[w:] = [izq] if izq.texto or w else []
        else:
            resto = []
        self._texto(ren)
        nuevo = E.Renglon("", [], ren.base, self.izq, ren.cuerpo, sigue=False)
        q, s = self._abrir_renglon(p, r, nuevo)
        self._colgar(nuevo, resto, ren.base)
        self._sucia(q, E.caja_renglon(nuevo))
        self.cursor = [q, s, 0, 0]
        self._reacomodar(q, s)
        self._reacomodar(p, r)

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
    def _abrir_renglon(self, p, r, nuevo):
        """Hace lugar para un renglón debajo de (p, r). Devuelve dónde quedó."""
        base = self._renglones(p)[r].base + self.sep
        if base > self.piso + 1:
            if p + 1 >= len(self.escena.paginas):
                self._agregar_hoja()
            self._bajar(p + 1, 0, self.primera)
            nuevo.base = self.primera
            self._tocar(p + 1)
            self._renglones(p + 1).insert(0, nuevo)
            return p + 1, 0
        self._bajar(p, r + 1, base)
        nuevo.base = base
        self._renglones(p).insert(r + 1, nuevo)
        return p, r + 1

    def _agregar_hoja(self):
        n = len(self.escena.paginas)
        self.escena.paginas.append(E.Pagina([], W.semilla_de_pagina(self.escena.semilla, n + 1)))
        self.m.tocadas.add(n)

    def _bajar(self, p, r, libre):
        """Baja un renglón todo lo que estorbe a partir de (p, r) para dejar libre la altura `libre`. Un hueco que ya había se aprovecha."""
        while p < len(self.escena.paginas):
            rr = self._renglones(p)
            if r >= len(rr) or rr[r].base >= libre + 0.7 * self.sep:
                return
            self._tocar(p)
            hasta = r
            while hasta < len(rr) and rr[hasta].base < libre + (hasta - r + 0.7) * self.sep:
                hasta += 1
            for ren in rr[r:hasta]:
                self._sucia(p, E.caja_renglon(ren))
                self._mover_renglon(ren, 0, self.sep)
                self._sucia(p, E.caja_renglon(ren))
            fuera = [ren for ren in rr if ren.base > self.piso + 1 and any(ren is x for x in rr[r:hasta])]
            if not fuera:
                return
            # el que ya no cabe pasa a ser el primero de la hoja siguiente
            for ren in fuera:
                self._sucia(p, E.caja_renglon(ren))
                rr.remove(ren)
            if p + 1 >= len(self.escena.paginas):
                self._agregar_hoja()
            p, r = p + 1, 0
            self._tocar(p)
            for k, ren in enumerate(fuera):
                self._bajar(p, k, self.primera + k * self.sep)
                self._mover_renglon(ren, 0, self.primera + k * self.sep - ren.base)
                self._renglones(p).insert(k, ren)
                self._sucia(p, E.caja_renglon(ren))
            return

    def _subir(self, p, r, hueco):
        """Un renglón desapareció: los que siguen, si iban pegados, suben a ocupar su lugar."""
        esperado = hueco
        while p < len(self.escena.paginas):
            rr = self._renglones(p)
            cambia = False
            while r < len(rr) and abs(rr[r].base - (esperado + self.sep)) < 0.35 * self.sep:
                if not cambia:
                    self._tocar(p)
                    cambia = True
                self._sucia(p, E.caja_renglon(rr[r]))
                self._mover_renglon(rr[r], 0, -self.sep)
                self._sucia(p, E.caja_renglon(rr[r]))
                esperado += self.sep
                r += 1
            # si quedó lugar al final de la hoja, sube el primero de la siguiente
            if r < len(rr) or esperado > self.piso + 1 or p + 1 >= len(self.escena.paginas):
                return
            sig = self._renglones(p + 1)
            if not sig or abs(sig[0].base - self.primera) > 0.35 * self.sep:
                return
            self._tocar(p); self._tocar(p + 1)
            ren = sig.pop(0)
            self._sucia(p + 1, E.caja_renglon(ren))
            self._mover_renglon(ren, 0, esperado - ren.base)
            rr.append(ren)
            self._sucia(p, E.caja_renglon(ren))
            if self.cursor and self.cursor[0] == p + 1:
                self.cursor = [p, len(rr) - 1] + self.cursor[2:] if self.cursor[1] == 0 else [p + 1, self.cursor[1] - 1] + self.cursor[2:]
            esperado, p, r = self.primera, p + 1, 0
            if not sig and p == len(self.escena.paginas) - 1 and p > 0:
                self.escena.paginas.pop()
                self.m.tocadas.discard(p)
                return

    @staticmethod
    def _mover_renglon(ren, dx, dy):
        for l in ren.letras():
            E.mover_letra(l, dx, dy)
        ren.base, ren.x = ren.base + dy, ren.x + dx

    @staticmethod
    def _texto(ren):
        if ren.clase != "calculo":
            ren.texto = " ".join(q.texto for q in ren.palabras)

    def _reacomodar(self, p, r):
        """Pasa al renglón de abajo lo que ya no cabe, o sube lo que ahora sí. Sigue hasta el final del párrafo o hasta que nada cambie."""
        for _ in range(4000):
            if not (0 <= p < len(self.escena.paginas) and 0 <= r < len(self._renglones(p))):
                return
            ren = self._renglones(p)[r]
            if ren.clase != "texto" or ren.cuerpo > 2.5:
                return
            v = self._vecino_directo(p, r)
            sig = self._renglones(v[0])[v[1]] if v else None
            k = self._no_cabe(ren)
            if k is not None:
                w, i = k
                self._tocar(p)
                self._sucia(p, E.caja_renglon(ren))
                if i:                                     # una palabra más larga que el renglón se parte donde ya no cabe
                    a, b = self._dividir(ren, w, i)
                    pasan = [b] + ren.palabras[w + 1:]
                    ren.palabras[w:] = [a]
                    corte, liga = (w, i), PEGADO
                else:
                    pasan = ren.palabras[w:]
                    del ren.palabras[w:]
                    corte, liga = (w, 0), True
                self._texto(ren)
                if sig is None or not sig.sigue or sig.clase != "texto":
                    sig = E.Renglon("", [], ren.base, self.izq if ren.sigue else ren.x, ren.cuerpo, sigue=liga)
                    q, s = self._abrir_renglon(p, r, sig)
                    resto, unir = [], False
                else:
                    q, s = v
                    self._tocar(q)
                    resto, unir, sig.sigue = sig.palabras, sig.sigue == PEGADO, liga
                    self._sucia(q, E.caja_renglon(sig))
                self._colgar(sig, pasan, ren.base)
                if resto:
                    c = E.unir_cajas(E.caja_palabra(x) for x in resto)
                    if c is not None:
                        d = self._fin(sig) + self._espacio(sig, pasan[-1].tip, self.m._estilo(pasan[-1])[0]) - c[0]
                        for x in resto:
                            for l in x.letras:
                                E.mover_letra(l, d, 0)
                    sig.palabras = pasan + resto
                    if unir:                              # la palabra partida se vuelve a juntar con su final
                        n = len(pasan) - 1
                        largo = len(pasan[-1].texto)
                        self._unir(sig, n)
                        if self.cursor and self.cursor[0] == q and self.cursor[1] == s:
                            cw = self.cursor[2]
                            self.cursor = [q, s, n, largo + self.cursor[3]] if cw == 0 else [q, s, n + cw, self.cursor[3]]
                    self._texto(sig)
                self._sucia(q, E.caja_renglon(sig))
                # el cursor se va con su palabra
                c = self.cursor
                if c and c[0] == q and c[1] >= s and not (q == p and c[1] == r) and resto == [] and not (c[0] == p and c[1] <= r):
                    self.cursor = c = [c[0], c[1] + 1, c[2], c[3]]
                if c and c[0] == p and c[1] == r and (c[2], c[3]) >= corte and (c[2] > w or i or c[2] == w):
                    self.cursor = [q, s, c[2] - w, c[3] - i if c[2] == w and i else c[3]]
                elif c and resto and not unir and c[0] == q and c[1] == s:
                    self.cursor = [q, s, c[2] + len(pasan), c[3]]
                p, r = q, s
                continue
            # ¿cabe la primera palabra del renglón que sigue?
            if sig is None or not sig.sigue or sig.clase != "texto":
                return
            if sig.sigue == PEGADO:
                # el resto de una palabra partida sube si cabe al menos una letra más
                c = E.caja_palabra(sig.palabras[0]) if sig.palabras else None
                xs = self._dentro(sig.palabras[0]) if c is not None else None
                if c is not None and (not ren.palabras or self._fin(ren) + xs[1] - xs[0] + 0.05 * self.sep > self.der):
                    return
                self._tocar(p); self._tocar(v[0])
                self._sucia(p, E.caja_renglon(ren)); self._sucia(v[0], E.caja_renglon(sig))
                cur, n, largo = self.cursor, max(0, len(ren.palabras) - 1), len(ren.palabras[-1].texto) if ren.palabras else 0
                self._tomar_palabra(ren, sig, junta=True)
                if cur and cur[0] == v[0] and cur[1] == v[1]:
                    self.cursor = [p, r, n, largo + cur[3]] if cur[2] == 0 else [cur[0], cur[1], cur[2] - 1, cur[3]]
                sig.sigue = True
            else:
                primera = sig.palabras[0] if sig.palabras else None
                c = E.caja_palabra(primera) if primera else None
                x = self._inicio(ren, len(ren.palabras))
                if c is not None and x + c[2] - c[0] > self.der:
                    return
                if primera is not None:
                    self._tocar(p); self._tocar(v[0])
                    self._sucia(p, E.caja_renglon(ren)); self._sucia(v[0], E.caja_renglon(sig))
                    cur = self.cursor
                    self._tomar_palabra(ren, sig)
                    if cur and cur[0] == v[0] and cur[1] == v[1]:
                        self.cursor = [p, r, len(ren.palabras) - 1, cur[3]] if cur[2] == 0 else [cur[0], cur[1], cur[2] - 1, cur[3]]
                elif not ren.palabras:
                    pass
            self._texto(ren); self._texto(sig)
            self._sucia(p, E.caja_renglon(ren)); self._sucia(v[0], E.caja_renglon(sig))
            if not sig.palabras:
                hueco = sig.base
                self._tocar(v[0])
                del self._renglones(v[0])[v[1]]
                if self.cursor and self.cursor[0] == v[0] and self.cursor[1] >= v[1]:
                    self.cursor = [p, r, len(ren.palabras) - 1, len(ren.palabras[-1].texto)] if self.cursor[1] == v[1] and ren.palabras else [v[0], max(0, self.cursor[1] - 1)] + self.cursor[2:]
                # si el que sigue continuaba este párrafo, lo sigue continuando
                self._subir(v[0], v[1], hueco)
                if v[0] == len(self.escena.paginas) - 1 and v[0] > p and not self._renglones(v[0]):
                    self.escena.paginas.pop()
                    self.m.tocadas.discard(v[0])
        return

    def _tomar_palabra(self, ren, sig, junta=False):
        """La primera palabra de `sig` pasa al final de `ren`; con `junta`, pegada a la última."""
        pal = sig.palabras.pop(0)
        c = E.caja_palabra(pal)
        x = self._inicio(ren, len(ren.palabras)) if ren.palabras else ren.x
        if c is not None:
            for l in pal.letras:
                E.mover_letra(l, x - c[0], ren.base - sig.base)
        ren.palabras.append(pal)
        if junta and len(ren.palabras) > 1:
            self._unir(ren, len(ren.palabras) - 2)
        cr = E.unir_cajas(E.caja_palabra(q) for q in sig.palabras)
        if cr is not None:
            for q in sig.palabras:
                for l in q.letras:
                    E.mover_letra(l, sig.x - cr[0], 0)

    def _estilo_final(self, ren):
        q = next((q for q in reversed(ren.palabras) if q.letras), None)
        return (q.tip, self.m._estilo(q)[0]) if q else (None, 1.0)

    def _vecino_directo(self, p, r):
        if r + 1 < len(self._renglones(p)):
            return p, r + 1
        if p + 1 < len(self.escena.paginas) and self._renglones(p + 1):
            return p + 1, 0
        return None

    def _no_cabe(self, ren):
        """(palabra, letra) desde donde ya no cabe el renglón, o None. La letra solo cuenta si una palabra sola es más larga que él."""
        for w, q in enumerate(ren.palabras):
            c = E.caja_palabra(q)
            if c is None or c[2] <= self.der + 1:
                continue
            hay = any(x.letras for x in ren.palabras[:w])
            if hay:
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
        if ren.palabras and i > 0:
            self._tocar(p)
            pal, antes = ren.palabras[w], E.caja_renglon(ren)
            self._quitar_letra(ren, w, i - 1)
            self.cursor = [p, r, w, i - 1]
            self._texto(ren)
            self._sucia(p, antes, E.caja_renglon(ren))
            self._reacomodar(p, r)
        elif ren.palabras and w > 0:                       # el espacio entre dos palabras
            self._tocar(p)
            antes = E.caja_renglon(ren)
            n = len(ren.palabras[w - 1].texto)
            self._unir(ren, w - 1)
            self.cursor = [p, r, w - 1, n]
            self._texto(ren)
            self._sucia(p, antes, E.caja_renglon(ren))
            self._reacomodar(p, r)
        else:                                              # al principio: se une con el renglón de arriba
            v = self._vecino(p, r, -1)
            if v is None:
                return
            alto = self._renglones(v[0])[v[1]]
            if ren.sigue == PEGADO:                        # no hay nada entre los dos: se borra la última letra de arriba
                self.cursor = [v[0], v[1], len(alto.palabras) - 1, len(alto.palabras[-1].texto)]
                self._atras()
            elif not ren.sigue and v[0] == p and ren.base - alto.base > 1.5 * self.sep:      # un renglón en blanco menos
                self._tocar(p)
                self._subir(p, r, ren.base - self.sep)
            else:
                self._juntar_renglones(v, (p, r))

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
        elif fin is not None:                              # quedó vacía: lo que sigue conserva un espacio
            sigue = next((q for q in ren.palabras[w + 1:] if q.letras), None)
            if sigue is not None:
                k = ren.palabras.index(sigue)
                d = self._inicio(ren, w) + self._espacio(ren) * (k - w) - E.caja_palabra(sigue)[0]
                for q in ren.palabras[w + 1:]:
                    for l in q.letras:
                        E.mover_letra(l, d, 0)

    def _unir(self, ren, w):
        """Junta la palabra w con la siguiente, sin el espacio que las separaba."""
        a, b = ren.palabras[w], ren.palabras[w + 1]
        if not a.letras or not b.letras:
            x = self._inicio(ren, w)
            queda = b if b.letras else a
            queda.texto = a.texto + b.texto
            del ren.palabras[w + 1]
            ren.palabras[w] = queda
            c = E.caja_palabra(queda)
            base = queda if c is not None else next((q for q in ren.palabras[w + 1:] if q.letras), None)
            if base is not None and queda is not a:
                d = x - E.caja_palabra(base)[0] + (0 if base is queda else self._espacio(ren))
            elif base is not None and base is not queda:
                d = x + self._espacio(ren) * (ren.palabras.index(base) - w) - E.caja_palabra(base)[0]
            elif base is queda and w + 1 < len(ren.palabras):
                sig = next((q for q in ren.palabras[w + 1:] if q.letras), None)
                if sig is not None:
                    d = self._fin_de(queda) + self._espacio(ren) * (ren.palabras.index(sig) - w) - E.caja_palabra(sig)[0]
                    for q in ren.palabras[w + 1:]:
                        for l in q.letras:
                            E.mover_letra(l, d, 0)
                return
            else:
                return
            for q in ren.palabras[w:]:
                for l in q.letras:
                    E.mover_letra(l, d, 0)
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

    def _juntar_renglones(self, arriba, abajo):
        """El renglón de abajo continúa donde termina el de arriba: la última palabra de uno y la primera del otro se vuelven una."""
        (p, r), (q, s) = arriba, abajo
        self._tocar(p); self._tocar(q)
        a, b = self._renglones(p)[r], self._renglones(q)[s]
        self._sucia(p, E.caja_renglon(a)); self._sucia(q, E.caja_renglon(b))
        hueco, pasan = b.base, b.palabras
        n = len(a.palabras)
        donde = [p, r, max(0, n - 1), len(a.palabras[-1].texto) if n else 0]
        del self._renglones(q)[s]
        if pasan:
            x = self._inicio(a, n)
            c = E.unir_cajas(E.caja_palabra(z) for z in pasan)
            if c is not None:
                for z in pasan:
                    for l in z.letras:
                        E.mover_letra(l, x - c[0], a.base - b.base)
            a.palabras += pasan
            if n:
                self._unir(a, n - 1)
        self._texto(a)
        self.cursor = donde
        self._sucia(p, E.caja_renglon(a))
        if (q, s) != (p, r):
            self._subir(q, s, hueco)
            if q == len(self.escena.paginas) - 1 and q > 0 and not self._renglones(q):
                self.escena.paginas.pop()
                self.m.tocadas.discard(q)
        self._reacomodar(p, r)

    def _quitar_rango(self):
        a, b = (list(v) for v in self.rango())
        self.ancla = None
        if a[:2] == b[:2]:
            p, r = a[:2]
            self._tocar(p)
            ren = self._ren(a)
            antes = E.caja_renglon(ren)
            if not ren.palabras:
                return
            if a[2] == b[2]:
                for i in range(b[3] - 1, a[3] - 1, -1):
                    self._quitar_letra(ren, a[2], i)
            else:
                for i in range(b[3] - 1, -1, -1):
                    self._quitar_letra(ren, b[2], i)
                self._sacar(ren, a[2] + 1, b[2])
                for i in range(len(ren.palabras[a[2]].texto) - 1, a[3] - 1, -1):
                    self._quitar_letra(ren, a[2], i)
                self._unir(ren, a[2])
            self.cursor = a
            self._texto(ren)
            self._sucia(p, antes, E.caja_renglon(ren))
            self._reacomodar(p, r)
            return
        # el principio del último renglón, los de en medio y el final del primero
        ren = self._ren(b)
        self._tocar(b[0])
        self._sucia(b[0], E.caja_renglon(ren))
        if ren.palabras:
            for i in range(b[3] - 1, -1, -1):
                self._quitar_letra(ren, b[2], i)
            self._sacar(ren, 0, b[2])
            self._texto(ren)
        ren = self._ren(a)
        self._tocar(a[0])
        self._sucia(a[0], E.caja_renglon(ren))
        if ren.palabras:
            for i in range(len(ren.palabras[a[2]].texto) - 1, a[3] - 1, -1):
                self._quitar_letra(ren, a[2], i)
            del ren.palabras[a[2] + 1:]
            self._texto(ren)
        p, r = b[:2]
        while True:                                        # se quitan de abajo hacia arriba: los números de arriba no cambian
            v = self._vecino(p, r, -1)
            if v is None or v == (a[0], a[1]):
                break
            self._tocar(v[0])
            x = self._renglones(v[0])[v[1]]
            self._sucia(v[0], E.caja_renglon(x))
            hueco = x.base
            del self._renglones(v[0])[v[1]]
            self.cursor = [p, r, 0, 0] if v[0] != p else [p, r - 1, 0, 0]
            self._subir(v[0], v[1], hueco)
            p, r = self.cursor[:2]
        self._juntar_renglones((a[0], a[1]), (p, r))
        self.cursor = [a[0], a[1], a[2], a[3]] if not ren.palabras or a[2] < len(ren.palabras) else self.cursor
        self._acomodar_cursor()

    def _sacar(self, ren, a, b):
        """Quita las palabras a..b-1 y acerca las que siguen."""
        if a >= b:
            return
        sig = next((q for q in ren.palabras[b:] if q.letras), None)
        x = self._inicio(ren, a)
        del ren.palabras[a:b]
        if sig is not None:
            d = x + self._espacio(ren) * (ren.palabras.index(sig) - a) - E.caja_palabra(sig)[0]
            for q in ren.palabras[a:]:
                for l in q.letras:
                    E.mover_letra(l, d, 0)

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
        self._empezar(None)
        rango = None if todo else [list(v) for v in self.rango()]
        cursor, ancla = list(self.cursor) if self.cursor else [0, 0, 0, 0], self.ancla and list(self.ancla)
        lugar = self._lugar(cursor), self._lugar(ancla) if ancla else None
        paginas = range(len(self.escena.paginas)) if todo else range(rango[0][0], rango[1][0] + 1)
        parrafos = []
        for p in list(paginas):
            for r, ren in enumerate(self._renglones(p)):
                if ren.clase != "texto" or not ren.palabras or (rango and not (tuple(rango[0][:2]) <= (p, r) <= tuple(rango[1][:2]))):
                    continue
                self._tocar(p)
                self._sucia(p, E.caja_renglon(ren))
                for w, q in enumerate(ren.palabras):
                    desde = rango[0][3] if rango and (p, r, w) == tuple(rango[0][:3]) else 0
                    hasta = rango[1][3] if rango and (p, r, w) == tuple(rango[1][:3]) else len(q.texto)
                    if rango and ((p, r, w) < tuple(rango[0][:3]) or (p, r, w) > tuple(rango[1][:3])) or hasta <= desde or not q.letras:
                        continue
                    self._vestir(ren, w, desde, hasta, tip, tam, tinta)
                self._sucia(p, E.caja_renglon(ren))
                parrafos.append(ren)
        for ren in parrafos:                               # lo que creció o se encogió se vuelve a repartir en renglones
            v = next(((p, r) for p, pag in enumerate(self.escena.paginas) for r, x in enumerate(pag.renglones) if x is ren), None)
            if v:
                self._reacomodar(*v)
        self.cursor = self._de_lugar(lugar[0])
        marca = self._de_lugar(lugar[1]) if lugar[1] is not None else None
        z = self._terminar(corta=True)
        self.ancla = marca
        return z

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
        nueva_tip = pal.tip if tip == "igual" or not entera else tip
        estilo = self.m._estilo(pal)[0]
        t = self.tam if tam is not None else estilo
        unida = any(l.clase == "union" for l in pal.letras) or self.escritor(nueva_tip).cursiva is not None
        if unida:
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

    # ------------------------------------------------------------------ lo que ve la pantalla
    def seleccionado(self) -> str:
        if not self.ancla:
            return ""
        a, b = self.rango()
        sale, previo = [], None
        for p in range(a[0], b[0] + 1):
            for r, ren in enumerate(self._renglones(p)):
                if not (tuple(a[:2]) <= (p, r) <= tuple(b[:2])) or ren.clase == "calculo":
                    continue
                t = []
                for w, q in enumerate(ren.palabras):
                    if (p, r, w) < tuple(a[:3]) or (p, r, w) > tuple(b[:3]):
                        continue
                    t.append(q.texto[a[3] if (p, r, w) == tuple(a[:3]) else 0:b[3] if (p, r, w) == tuple(b[:3]) else None])
                sale.append(("" if previo is None else " " if ren.sigue else "\n") + " ".join(t))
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
             "frase": self._empieza_frase()}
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


def _iguales(a: E.Letra, b: E.Letra) -> bool:
    """¿Son la misma letra en el mismo lugar? La presión puede variar apenas al volver a calcularla."""
    return len(a.trazos) == len(b.trazos) and all(len(s) == len(t) and float(np.abs(s[:, :2] - t[:, :2]).max()) < 0.4 for s, t in zip(a.trazos, b.trazos))
