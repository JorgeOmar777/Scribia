"""Edición de una hoja ya escrita: por renglón, por palabra o por letra, con deshacer y rehacer.

No sabe nada de pantallas. Trabaja con una Escena (escena.py) y cada operación devuelve la zona de la
imagen que cambió, para que la app vuelva a pintar solo ese pedazo. Lo que no se toca queda idéntico.

Las posiciones que entran y salen son píxeles de la imagen final; en fondos de foto se convierten a la
hoja plana (y al revés) con la misma perspectiva con la que se escribió.

Una selección es (nivel, renglón, palabra, letra) con nivel "renglon", "palabra" o "letra".
"""
from __future__ import annotations

import difflib
import time

import numpy as np

import escena as E
import escribir as W
import fondos as F
import matematicas as M
import tinta as I
import trazos as T

MARGEN_VISIBLE = 40        # px de cada elemento que siempre se quedan dentro de la hoja
FUSION_SEGUNDOS = 0.8      # flechas seguidas sobre el mismo elemento se deshacen de un solo golpe
MAX_DESHACER = 200
CELDA = 3                  # px de la rejilla con la que se detectan renglones encimados
COINCIDENCIAS = 5


class HojasTocadas(set):
    """Las hojas cuya imagen se quedó atrás de lo escrito. `por_escribir`: las que además cambiaron desde que se guardó el archivo."""

    def __init__(self):
        super().__init__()
        self.por_escribir: set = set()

    def add(self, p):
        super().add(p)
        self.por_escribir.add(p)

    def hasta(self, n):
        """El documento ahora tiene n hojas: las demás ya no existen."""
        self.intersection_update(range(n))
        self.por_escribir.intersection_update(range(n))


class ModeloEdicion:
    def __init__(self, escena: E.Escena, glifos=None):
        self.escena = escena
        self.proy = F.proyeccion(escena.fondo)
        self.inicial = [p.copia() for p in escena.paginas]
        self.hoja_inicial = self.hoja()
        self.version_hoja = 0              # cuántas veces ha cambiado el papel o los márgenes
        self.otras: list = []              # al deshacer: las demás hojas que también cambiaron
        self.hojas_al_abrir = len(self.inicial)
        self.tocadas = HojasTocadas()
        self.listas: dict = {}             # las páginas como están en el archivo, para no volver a prepararlas
        self.guardada = False              # ya se escribió al menos una vez en esta sesión
        self._deshacer: list = []
        self._rehacer: list = []
        self._ultimo = None                # (acción, selección, tiempo)
        self._glifos = glifos
        self._escritor = None
        self._mate = None

    # ------------------------------------------------------------------ consulta
    @property
    def n_paginas(self) -> int:
        return len(self.escena.paginas)

    def renglones(self, p):
        return self.escena.paginas[p].renglones

    def letras_de(self, p, sel):
        """Letras que abarca una selección, junto con su palabra: [(palabra, letra), ...]."""
        nivel, r, w, l = sel
        ren = self.renglones(p)[r]
        if nivel == "renglon":
            return [(q, x) for q in ren.palabras for x in q.letras]
        pal = ren.palabras[w]
        if nivel == "palabra":
            return [(pal, x) for x in pal.letras]
        return [(pal, pal.letras[l])]

    def caja(self, p, sel):
        return E.unir_cajas(E.caja_letra(x) for _, x in self.letras_de(p, sel))

    def zona(self, *cajas):
        """Zona de la imagen (x0, y0, x1, y1) que cubre esas cajas de la hoja, con aire para el grafito."""
        c = E.unir_cajas(cajas)
        if c is None:
            return None
        q = self.proy.a_imagen([(c[0], c[1]), (c[2], c[1]), (c[2], c[3]), (c[0], c[3])])
        W0, H0 = self.proy.tamano
        a = np.concatenate([q.min(axis=0) - 28, q.max(axis=0) + 28])
        return [int(max(0, np.floor(a[0]))), int(max(0, np.floor(a[1]))), int(min(W0, np.ceil(a[2]))), int(min(H0, np.ceil(a[3])))]

    def _q(self, c):
        """Cuatro esquinas en la imagen, para dibujar el marco de selección (con perspectiva si la hay)."""
        if self.proy.identidad:
            return [round(c[0], 1), round(c[1], 1), round(c[2], 1), round(c[1], 1), round(c[2], 1), round(c[3], 1), round(c[0], 1), round(c[3], 1)]
        q = self.proy.a_imagen([(c[0], c[1]), (c[2], c[1]), (c[2], c[3]), (c[0], c[3])])
        return [round(float(v), 1) for v in q.ravel()]

    def estado(self, p) -> dict:
        """Todo lo que la pantalla necesita para seleccionar y mostrar la hoja."""
        enc = self.encimadas(p)
        lista = []
        for i, r in enumerate(self.renglones(p)):
            c = E.caja_renglon(r)
            if c is None:
                continue
            pp = []
            for j, w in enumerate(r.palabras):
                cw = E.caja_palabra(w)
                if cw is None:
                    continue
                ll = [{"i": k, "c": x.ch, "q": self._q(E.caja_letra(x)), "t": x.tinta or ""}
                      for k, x in enumerate(w.letras) if x.clase != "union" and x.trazos]
                pp.append({"i": j, "t": w.texto, "q": self._q(cw), "l": ll})
            lista.append({"i": i, "t": r.texto, "q": self._q(c), "k": r.clase, "p": pp, "e": i in enc,
                          "x": round(c[0]), "y": round(r.base), "m": bool(r.dx or r.dy)})
        return {"pagina": p, "paginas": self.n_paginas, "ancho": self.proy.tamano[0], "alto": self.proy.tamano[1],
                "tinta": self.escena.tinta, "modo": self.escena.modo, "renglones": lista,
                "deshacer": bool(self._deshacer), "rehacer": bool(self._rehacer),
                "movidos": any(r.dx or r.dy for r in self.renglones(p)), "cambios": self.hay_cambios()}

    # ------------------------------------------------------------------ el papel y los márgenes
    def hoja(self):
        """Con qué hoja y qué márgenes está el documento, para poder regresar a ellos."""
        return self.escena.fondo, dict(self.escena.config or {})

    def poner_hoja(self, hoja):
        """Cambia el papel y los márgenes, sin mover lo escrito. Las tipografías que ya se usaron en el documento se conservan."""
        letras = (self.escena.config or {}).get("letras")
        self.escena.fondo, conf = hoja
        self.escena.config = dict(conf)
        if letras:
            self.escena.config["letras"] = dict(conf.get("letras") or {}, **letras)
        self.escena.ancho, self.escena.alto = F.tamano_hoja(self.escena.fondo)
        self.proy = F.proyeccion(self.escena.fondo)
        self._escritor = self._mate = None
        self.version_hoja += 1

    # ------------------------------------------------------------------ historial
    def _registrar(self, p, accion="", sel=None, ahora=None):
        """Guarda la hoja antes de un cambio. Empujones seguidos cuentan como uno solo."""
        ahora = time.monotonic() if ahora is None else ahora
        u = self._ultimo
        seguido = accion == "empujar" and u is not None and u[:2] == (accion, sel) and ahora - u[2] < FUSION_SEGUNDOS
        self._ultimo = (accion, sel, ahora)
        if not seguido:
            self._deshacer.append((p, self.escena.paginas[p].copia()))
            if len(self._deshacer) > MAX_DESHACER:
                del self._deshacer[0]
        self._rehacer.clear()
        self.tocadas.add(p)

    def saltar_paso(self, paso, destino, cursor, sucia):
        """Regresa las hojas de un paso del teclado (teclado.Paso), que puede tocar varias. Devuelve el cursor que tenía."""
        paginas, vuelta = self.escena.paginas, type(paso)(len(self.escena.paginas), cursor)
        if paso.hoja is not None:                              # también cambió el papel o los márgenes
            vuelta.hoja = self.hoja()
            self.poner_hoja(paso.hoja)
        sobran = paginas[paso.total:]
        for i in range(len(paginas), paso.total):              # al rehacer vuelven las hojas que se habían agregado
            paginas.append(E.Pagina([], paso.hojas[i].semilla))
        for i, q in enumerate(sobran):
            vuelta.hojas[paso.total + i] = q
        for p, antes in paso.hojas.items():
            if p < vuelta.total:
                vuelta.hojas[p] = paginas[p]
            for r in _distintos(paginas[p], antes):
                sucia(p, E.caja_renglon(r))
            paginas[p] = antes
            self.tocadas.add(p)
        del paginas[paso.total:]
        self.tocadas.hasta(len(paginas))
        if paso.hoja is not None:
            for p in range(len(paginas)):
                self.tocadas.add(p)
                sucia(p, (0, 0, self.escena.ancho, self.escena.alto))
        destino.append(vuelta)
        return paso.cursor

    def _saltar(self, origen, destino):
        self.otras = []
        if not origen:
            return None
        self._ultimo = None
        if not isinstance(origen[-1], tuple):                  # un paso del teclado integrado
            cajas, version = {}, self.version_hoja
            self.saltar_paso(origen.pop(), destino, None, lambda p, *c: cajas.setdefault(p, []).extend(x for x in c if x is not None))
            p = min(cajas, default=0)
            self.otras = [q for q in sorted(cajas) if q != p and q < self.n_paginas]
            return min(p, self.n_paginas - 1), self.zona(*cajas.get(p, [])) if version == self.version_hoja else [0, 0, *self.proy.tamano]
        p, antes = origen.pop()
        actual = self.escena.paginas[p]
        destino.append((p, actual.copia()))
        zona = self.zona(*[E.caja_letra(x) for r in _distintos(actual, antes) for x in r.letras()])
        self.escena.paginas[p] = antes
        self.tocadas.add(p)
        return p, zona

    def deshacer(self):
        """(página, zona que cambió) o None si no hay nada que deshacer."""
        return self._saltar(self._deshacer, self._rehacer)

    def rehacer(self):
        return self._saltar(self._rehacer, self._deshacer)

    def hay_cambios(self):
        return bool(self.tocadas) and (bool(self._deshacer) or self.guardada)

    def descartar(self):
        """Deja la hoja como estaba al abrir el editor."""
        del self.inicial[self.hojas_al_abrir:]
        self.poner_hoja(self.hoja_inicial)
        self.escena.paginas[:] = [p.copia() for p in self.inicial]
        self._deshacer.clear()
        self._rehacer.clear()
        self.tocadas.hasta(0)
        for p in range(self.n_paginas):
            self.tocadas.add(p)
        if not self.guardada:              # el archivo y las imágenes ya son los de siempre
            self.tocadas.clear()

    def paginas_listas(self) -> dict:
        """Las que no hace falta volver a preparar para guardar."""
        return {p: b for p, b in self.listas.items() if p not in self.tocadas.por_escribir and p < self.n_paginas}

    # ------------------------------------------------------------------ mover
    def _delta(self, c, dx, dy):
        """Desplazamiento de la imagen llevado a la hoja, medido donde está el elemento."""
        if self.proy.identidad:
            return dx / self.proy.escala, dy / self.proy.escala
        centro = np.array([(c[0] + c[2]) / 2, (c[1] + c[3]) / 2])
        q = self.proy.a_imagen([centro])[0]
        a, b = self.proy.a_hoja([q, q + [dx, dy]])
        return float(b[0] - a[0]), float(b[1] - a[1])

    def _acotar(self, c, dx, dy):
        """Nada se pierde fuera de la hoja: siempre queda una parte a la vista."""
        A, H = self.escena.ancho, self.escena.alto
        kx, ky = min(MARGEN_VISIBLE, c[2] - c[0]), min(MARGEN_VISIBLE, c[3] - c[1])
        dx = max(min(kx - c[2], 0), min(max(A - kx - c[0], 0), dx))
        dy = max(min(ky - c[3], 0), min(max(H - ky - c[1], 0), dy))
        return dx, dy

    def mover(self, p, sel, dx, dy, siguientes=False, accion="mover", ahora=None):
        """Mueve la selección (dx, dy en píxeles de la imagen). Devuelve la zona que cambió."""
        nivel, r, w, l = sel
        filas = list(range(r, len(self.renglones(p)))) if siguientes and nivel == "renglon" else [r]
        c = self.caja(p, sel) if len(filas) == 1 else E.unir_cajas(E.caja_renglon(self.renglones(p)[i]) for i in filas)
        dx, dy = self._delta(c, dx, dy)
        dx, dy = self._acotar(c, dx, dy)
        if abs(dx) < 0.01 and abs(dy) < 0.01:
            return None
        self._registrar(p, accion, (sel, siguientes), ahora)
        if nivel == "renglon":
            for i in filas:
                ren = self.renglones(p)[i]
                for x in ren.letras():
                    E.mover_letra(x, dx, dy)
                ren.dx, ren.dy, ren.base, ren.x = ren.dx + dx, ren.dy + dy, ren.base + dy, ren.x + dx
        elif nivel == "palabra":
            for x in self.renglones(p)[r].palabras[w].letras:
                E.mover_letra(x, dx, dy)
        else:
            pal = self.renglones(p)[r].palabras[w]
            E.mover_letra(pal.letras[l], dx, dy)
            # en cursiva, los enlaces siguen a la letra sin soltarse de sus vecinas
            for k, antes in ((l - 1, True), (l + 1, False)):
                if 0 <= k < len(pal.letras) and pal.letras[k].clase == "union":
                    ts = []
                    for t in pal.letras[k].trazos:
                        f = np.linspace(0, 1, len(t), dtype=np.float32)
                        f = f if antes else 1 - f
                        f = f * f * (3 - 2 * f)
                        q = t.copy()
                        q[:, 0] += f * dx
                        q[:, 1] += f * dy
                        ts.append(T.fijar(q))
                    pal.letras[k].trazos = ts
            c = E.unir_cajas([c, E.caja_palabra(pal)])
        return self.zona(c, (c[0] + dx, c[1] + dy, c[2] + dx, c[3] + dy))

    def restablecer(self, p):
        """Devuelve los renglones a donde los puso el generador (sin deshacer correcciones de texto)."""
        movidos = [r for r in self.renglones(p) if r.dx or r.dy]
        if not movidos:
            return None
        self._registrar(p)
        cajas = []
        for r in movidos:
            cajas.append(E.caja_renglon(r))
            for x in r.letras():
                E.mover_letra(x, -r.dx, -r.dy)
            r.base, r.x, r.dx, r.dy = r.base - r.dy, r.x - r.dx, 0.0, 0.0
            cajas.append(E.caja_renglon(r))
        return self.zona(*cajas)

    # ------------------------------------------------------------------ color, tamaño, borrar
    def colorear(self, p, sel, tinta):
        """Cambia la tinta de la selección. «» o None la regresa a la de la hoja."""
        ident = I.normalizar_id(tinta) if tinta else None
        if ident == self.escena.tinta:
            ident = None
        c = self.caja(p, sel)
        self._registrar(p)
        for pal, x in self.letras_de(p, sel):
            x.tinta = ident
        if sel[0] == "letra":                  # el enlace que sale de una letra cursiva es parte de ella
            pal = self.renglones(p)[sel[1]].palabras[sel[2]]
            if sel[3] + 1 < len(pal.letras) and pal.letras[sel[3] + 1].clase == "union":
                pal.letras[sel[3] + 1].tinta = ident
                c = E.unir_cajas([c, E.caja_letra(pal.letras[sel[3] + 1])])
        return self.zona(c)

    def escalar(self, p, sel, k):
        """Agranda o achica desde la línea base y el borde izquierdo de la selección."""
        k = float(np.clip(k, 0.3, 3.5))
        c = self.caja(p, sel)
        ren = self.renglones(p)[sel[1]]
        ancla, ancla_der = (c[0], min(max(ren.base, c[1]), c[3])), c[2]
        self._registrar(p)
        for _, x in self.letras_de(p, sel):
            nuevo = float(np.clip(x.esc * k, 0.25, 6.0))
            kk = nuevo / x.esc
            x.trazos = [T.fijar(t) for t in T.transformar(x.trazos, kk, centro=ancla)]
            x.esc = nuevo
        if sel[0] == "renglon":
            ren.cuerpo *= k
            return self.zona(c, self.caja(p, sel))
        # lo que sigue en el renglón se recorre: agrandar una palabra no la encima con la siguiente
        c = E.unir_cajas([c, E.caja_renglon(ren)])
        if ren.clase == "texto":
            d = self.caja(p, sel)[2] - ancla_der
            pal = ren.palabras[sel[2]]
            sigue = pal.letras[sel[3] + 1:] if sel[0] == "letra" and not any(x.clase == "union" for x in pal.letras) else []
            for x in sigue + [x for q in ren.palabras[sel[2] + 1:] for x in q.letras]:
                E.mover_letra(x, d, 0)
            self._apretar(ren)
        return self.zona(c, E.caja_renglon(ren))

    def eliminar(self, p, sel):
        """Borra la selección. En cursiva, quitar una letra vuelve a enlazar las que quedan."""
        nivel, r, w, l = sel
        c = E.caja_renglon(self.renglones(p)[r])
        self._registrar(p)
        pag = self.escena.paginas[p]
        ren = pag.renglones[r]
        if nivel == "renglon":
            del pag.renglones[r]
            return self.zona(c)
        pal = ren.palabras[w]
        if nivel == "palabra" or sum(1 for x in pal.letras if x.clase != "union") <= 1:
            del ren.palabras[w]
        elif any(x.clase == "union" for x in pal.letras):
            i = _indice_caracter(pal, l)
            self._rehacer_palabra(ren, w, pal.texto[:i] + pal.texto[i + 1:], quitado=i)
        else:
            i = _indice_caracter(pal, l)
            del pal.letras[l]
            if ren.clase != "calculo":
                pal.texto = pal.texto[:i] + pal.texto[i + 1:]
        self._texto_de(ren)
        if not ren.palabras:
            del pag.renglones[r]
        return self.zona(c, E.caja_renglon(ren))

    # ------------------------------------------------------------------ escribir de nuevo
    def escritor(self) -> W.Escritor:
        """El mismo escritor con el que se generó el documento: tipografía, tamaño y tinta originales."""
        if self._escritor is None:
            conf = self.escena.config or W.preparar({"fondo": self.escena.fondo, "tinta": self.escena.tinta})
            # semilla distinta en cada sesión: una palabra corregida no sale calcada de otra
            self._escritor = W.escritor_de(conf, self._glifos, int(time.time() * 1000) % (2 ** 31 - 1) + 1)
            self._glifos = self._escritor.g                    # al cambiar de hoja no hace falta leerla otra vez
        return self._escritor

    def matematico(self) -> M.MathRenderer:
        if self._mate is None:
            conf = self.escena.config or W.preparar({"fondo": self.escena.fondo, "tinta": self.escena.tinta})
            self._mate = M.MathRenderer(conf, self._glifos, int(time.time() * 1000) % (2 ** 31 - 1) + 1)
            self._escritor = self._escritor or self._mate.escritor
        return self._mate

    def _escribir(self, ren: E.Renglon, texto, x, esc=1.0, tinta=None):
        """Palabras nuevas a partir de x, sobre la línea base del renglón. Devuelve (palabras, x final)."""
        k = ren.cuerpo * esc
        if ren.clase == "calculo":
            m = self.matematico()
            m.scale = k
            b = m.render_line(texto)
            b.texto = texto
            m.scale = 1.0
            pals, fin = m.a_renglon(b, x, ren.base).palabras, x + b.w
        else:
            e = self.escritor()
            pals, cx = [], x
            for i, t in enumerate([t for t in texto.split(" ") if t]):
                pz = e.palabra(t)
                if not pz.partes:
                    continue
                if pals:
                    cx += e.espacio * k
                q = _escalar_pieza(pz, k)
                pals.append(e.colocar(q, cx, ren.base))
                cx += q.adv
            fin = cx
        for w in pals:
            for l in w.letras:
                l.esc, l.tinta = esc, tinta
        return pals, fin

    @staticmethod
    def _estilo(pal: E.Palabra):
        """Tamaño y tinta predominantes de una palabra, para que la nueva se vea igual."""
        ls = [x for x in pal.letras if x.clase != "union"] or pal.letras
        if not ls:
            return 1.0, None
        esc = float(np.median([x.esc for x in ls]))
        tintas = [x.tinta for x in ls]
        return esc, max(set(tintas), key=tintas.count)

    def _rehacer_palabra(self, ren, w, texto, quitado=None, cambiado=None):
        """Vuelve a escribir una palabra en su sitio y recorre las siguientes lo necesario."""
        vieja = ren.palabras[w]
        c = E.caja_palabra(vieja)
        esc, tinta = self._estilo(vieja)
        nuevas, _ = self._escribir(ren, texto, c[0], esc, tinta)
        if not nuevas:
            return False
        # si solo cambió una letra, las demás conservan su color
        if len(nuevas) == 1 and ren.clase != "calculo":
            colores = [x.tinta for x in vieja.letras if x.clase == "letra"]
            if quitado is not None and quitado < len(colores):
                del colores[quitado]
            letras = [x for x in nuevas[0].letras if x.clase == "letra"]
            if len(letras) == len(colores):
                for x, t in zip(letras, colores):
                    x.tinta = t
                for i, x in enumerate(nuevas[0].letras):
                    if x.clase == "union" and i:
                        x.tinta = nuevas[0].letras[i - 1].tinta
        self._cuadrar(ren, w, 1, nuevas, c)
        return True

    def _cuadrar(self, ren, w, quita, nuevas, caja_vieja):
        """Pone `nuevas` en lugar de `quita` palabras y recorre lo que sigue para conservar los espacios."""
        izq = caja_vieja[0]
        cn = E.unir_cajas(E.caja_palabra(q) for q in nuevas)
        if cn is not None and abs(cn[0] - izq) > 0.5:
            for q in nuevas:
                for x in q.letras:
                    E.mover_letra(x, izq - cn[0], 0)
            cn = E.unir_cajas(E.caja_palabra(q) for q in nuevas)
        ren.palabras[w:w + quita] = nuevas
        d = (cn[2] if cn else izq) - caja_vieja[2]
        for q in ren.palabras[w + len(nuevas):]:
            for x in q.letras:
                E.mover_letra(x, d, 0)
        self._apretar(ren)

    def _limite(self):
        g = (self.escena.config or {}).get("geometria") or {}
        return self.escena.ancho - 0.35 * float(g.get("der", 60))

    def _apretar(self, ren):
        """Si el renglón se pasa del margen, reparte el exceso entre los espacios (hasta la mitad)."""
        if ren.clase == "calculo" or len(ren.palabras) < 2:
            return
        exceso = E.caja_renglon(ren)[2] - self._limite()
        if exceso <= 0:
            return
        cajas = [E.caja_palabra(q) for q in ren.palabras]
        huecos = [max(0.0, b[0] - a[2]) for a, b in zip(cajas[:-1], cajas[1:])]
        total = sum(huecos)
        if total <= 0:
            return
        k = min(0.5, exceso / total)
        corre = 0.0
        for q, h in zip(ren.palabras[1:], huecos):
            corre += h * k
            for x in q.letras:
                E.mover_letra(x, -corre, 0)

    def desborda(self, p, r) -> bool:
        ren = self.renglones(p)
        return 0 <= r < len(ren) and E.caja_renglon(ren[r])[2] > self.escena.ancho - 8

    @staticmethod
    def _texto_de(ren):
        if ren.clase != "calculo":
            ren.texto = " ".join(q.texto for q in ren.palabras)

    def reemplazar(self, p, sel, texto):
        """Cambia lo que dice la selección. Devuelve la zona, o None si no hubo nada que escribir."""
        nivel, r, w, l = sel
        ren = self.renglones(p)[r]
        texto = " ".join(texto.split()) if ren.clase != "calculo" else texto.strip()
        if not texto:
            return self.eliminar(p, sel)
        c = E.caja_renglon(ren)
        self._registrar(p)
        if nivel == "renglon":
            ok = self._reemplazar_renglon(ren, texto)
        elif nivel == "palabra":
            ok = self._rehacer_palabra(ren, w, texto)
        else:
            ok = self._reemplazar_letra(ren, w, l, texto)
        if not ok:
            self._deshacer.pop()
            return None
        self._texto_de(ren)
        return self.zona(c, E.caja_renglon(ren))

    def _reemplazar_renglon(self, ren, texto):
        if ren.clase == "calculo":
            nuevas, _ = self._escribir(ren, texto, E.caja_renglon(ren)[0], *self._estilo(ren.palabras[0]))
            if not nuevas:
                return False
            ren.palabras, ren.texto = nuevas, texto
            return True
        viejas = [q.texto for q in ren.palabras]
        nuevas = texto.split(" ")
        # las palabras que no cambiaron se quedan como estaban; solo se escriben las distintas
        ops = [o for o in difflib.SequenceMatcher(a=viejas, b=nuevas, autojunk=False).get_opcodes() if o[0] != "equal"]
        for tag, a0, a1, b0, b1 in reversed(ops):
            trozo = " ".join(nuevas[b0:b1])
            if tag == "insert":
                self._insertar_en(ren, a0, trozo)
            elif tag == "delete":
                self._quitar_palabras(ren, a0, a1)
            else:
                c = E.unir_cajas(E.caja_palabra(q) for q in ren.palabras[a0:a1])
                pals, _ = self._escribir(ren, trozo, c[0], *self._estilo(ren.palabras[a0]))
                if pals:
                    self._cuadrar(ren, a0, a1 - a0, pals, c)
        return True

    def _quitar_palabras(self, ren, a, b):
        c = E.unir_cajas(E.caja_palabra(q) for q in ren.palabras[a:b])
        sig = E.caja_palabra(ren.palabras[b]) if b < len(ren.palabras) else None
        del ren.palabras[a:b]
        if sig is not None:
            for q in ren.palabras[a:]:
                for x in q.letras:
                    E.mover_letra(x, c[0] - sig[0], 0)

    def _reemplazar_letra(self, ren, w, l, texto):
        pal = ren.palabras[w]
        vieja = pal.letras[l]
        if ren.clase != "calculo":
            i = _indice_caracter(pal, l)
            if any(x.clase == "union" for x in pal.letras) or len(texto) > 1:
                return self._rehacer_palabra(ren, w, pal.texto[:i] + texto + pal.texto[i + 1:])
            e = self.escritor()
            pz = _escalar_pieza(e.palabra(texto), ren.cuerpo * vieja.esc)
            if not pz.partes:
                return False
            c = E.caja_letra(vieja)
            nueva = e.colocar(pz, c[0], ren.base)
        else:
            m = self.matematico()
            c = E.caja_letra(vieja)
            # mismo tamaño relativo que tenía el signo anterior (un exponente sigue siendo exponente)
            tipica = m.signo(vieja.ch, 1.0)
            k = float(np.clip((c[3] - c[1]) / tipica.h, 0.3, 3.0)) if tipica and len(vieja.ch) == 1 and vieja.ch not in ".-=" else 1.0
            b = m.text_box(texto, k)
            if not b.elems:
                return False
            base = c[1] + (tipica.base * k if tipica else c[3] - c[1])
            nueva = E.Palabra(texto, [x for q in m.a_renglon(b, c[0], base).palabras for x in q.letras])
        if not nueva.letras:
            return False
        cn = E.caja_palabra(nueva)
        for x in nueva.letras:
            E.mover_letra(x, c[0] - cn[0], 0)
            x.tinta, x.esc = vieja.tinta, vieja.esc
        d = (cn[2] - cn[0]) - (c[2] - c[0])
        pal.letras[l:l + 1] = nueva.letras
        if ren.clase != "calculo":
            i = _indice_caracter(pal, l)
            pal.texto = pal.texto[:i] + texto + pal.texto[i + 1:]
            for x in pal.letras[l + len(nueva.letras):]:
                E.mover_letra(x, d, 0)
            for q in ren.palabras[w + 1:]:
                for x in q.letras:
                    E.mover_letra(x, d, 0)
            self._apretar(ren)
        return True

    # ------------------------------------------------------------------ insertar
    def _insertar_en(self, ren, pos, texto):
        e = self.escritor()
        k = ren.cuerpo
        pos = max(0, min(pos, len(ren.palabras)))
        vecina = ren.palabras[pos - 1] if pos else (ren.palabras[0] if ren.palabras else None)
        esc = self._estilo(vecina)[0] if vecina else 1.0
        hueco = e.espacio * k * esc if ren.clase != "calculo" else 0.45 * self.matematico().xh * k
        if pos:
            x = E.caja_palabra(ren.palabras[pos - 1])[2] + hueco
        else:
            x = E.caja_palabra(ren.palabras[0])[0] if ren.palabras else ren.x
        nuevas, _ = self._escribir(ren, texto, x, esc)
        if not nuevas:
            return False
        cn = E.unir_cajas(E.caja_palabra(q) for q in nuevas)
        if pos < len(ren.palabras):
            d = cn[2] + hueco - E.caja_palabra(ren.palabras[pos])[0]
            for q in ren.palabras[pos:]:
                for y in q.letras:
                    E.mover_letra(y, d, 0)
        ren.palabras[pos:pos] = nuevas
        self._apretar(ren)
        return True

    def insertar_en_renglon(self, p, r, pos, texto):
        """Agrega palabras dentro de un renglón, antes de la palabra `pos`."""
        ren = self.renglones(p)[r]
        c = E.caja_renglon(ren)
        self._registrar(p)
        if not self._insertar_en(ren, pos, texto.strip()):
            self._deshacer.pop()
            return None
        if ren.clase == "calculo":
            ren.texto = (ren.texto + " " + texto.strip()).strip()
        self._texto_de(ren)
        return self.zona(c, E.caja_renglon(ren))

    def insertar_libre(self, p, xi, yi, texto, calculo=False, tinta=None):
        """Escribe en un espacio vacío, con la letra, el tamaño y la tinta del documento.

        En hoja rayada la línea base cae sobre el renglón impreso más cercano. Devuelve (zona, índice).
        """
        x, y = (float(v) for v in self.proy.a_hoja([[xi, yi]])[0])
        geo = (self.escena.config or {}).get("geometria") or F.geometria(self.escena.fondo)
        sep, y0 = float(geo["interlineado"]), float(geo["primera"])
        f = self.escena.fondo
        if f.get("tipo") == "foto" or F._tiene_lineas(f):
            y = y0 + round((y + 0.18 * sep - y0) / sep) * sep
        else:
            y += 0.3 * sep
        self._registrar(p)
        bloques, cajas = [t for t in texto.split("\n") if t.strip()], []
        pag = self.escena.paginas[p]
        primero = None
        util = self._limite()
        for t in bloques:
            resto = t.strip()
            while resto:
                ren = E.Renglon(resto, base=y, x=x, clase="calculo" if calculo else "texto")
                pals, fin = self._escribir(ren, resto, x, 1.0, I.normalizar_id(tinta) if tinta else None)
                if not pals:
                    break
                usado = pals
                if not calculo and fin > util and len(pals) > 1:      # continúa en el renglón de abajo
                    usado = [q for q in pals if E.caja_palabra(q)[2] <= util] or pals[:1]
                ren.palabras = usado
                self._texto_de(ren)
                resto = " ".join(q.texto for q in pals[len(usado):]) if not calculo else ""
                i = next((k for k, q in enumerate(pag.renglones) if q.base > ren.base), len(pag.renglones))
                pag.renglones.insert(i, ren)
                primero = ren if primero is None else primero
                cajas.append(E.caja_renglon(ren))
                y += sep
        if primero is None:
            self._deshacer.pop()
            return None, -1
        return self.zona(*cajas), next(k for k, q in enumerate(pag.renglones) if q is primero)

    # ------------------------------------------------------------------ avisos de encimado
    def encimadas(self, p) -> set:
        """Índices de renglones cuya escritura se cruza con la de otro."""
        celdas = []
        for r in self.renglones(p):
            ts = [t for x in r.letras() for t in x.trazos if len(t)]
            if not ts:
                celdas.append((None, None))
                continue
            a = np.floor(np.concatenate([t[:, :2] for t in ts]) / CELDA).astype(np.int64)
            celdas.append((np.unique(a[:, 1] * 100003 + a[:, 0]), E.caja_renglon(r)))
        res: set = set()
        for i in range(len(celdas)):
            for j in range(i + 1, len(celdas)):
                (a, ca), (b, cb) = celdas[i], celdas[j]
                if a is None or b is None or ca[2] < cb[0] or cb[2] < ca[0] or ca[3] < cb[1] or cb[3] < ca[1]:
                    continue
                if len(np.intersect1d(a, b, assume_unique=True)) >= COINCIDENCIAS:
                    res |= {i, j}
        return res


def _indice_caracter(pal: E.Palabra, l: int) -> int:
    """Posición en el texto del carácter que dibuja la letra `l` (los enlaces no cuentan)."""
    return sum(1 for x in pal.letras[:l] if x.clase != "union")


def _escalar_pieza(pz: W.Pieza, k: float) -> W.Pieza:
    if abs(k - 1) < 1e-3:
        return pz
    return W.Pieza(pz.texto, [(i, c, T.transformar(ts, k)) for i, c, ts in pz.partes], pz.adv * k, [f * k for f in pz.fines], pz.continuo)


def _distintos(a: E.Pagina, b: E.Pagina):
    """Renglones que no son iguales entre dos versiones de una hoja (de las dos)."""
    def firma(r):
        return tuple((id(t), x.tinta) for x in r.letras() for t in x.trazos)
    fa, fb = {firma(r) for r in a.renglones}, {firma(r) for r in b.renglones}
    return [r for r in a.renglones if firma(r) not in fb] + [r for r in b.renglones if firma(r) not in fa]
