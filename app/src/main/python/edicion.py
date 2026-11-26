"""Lógica del botón «Editar»: mover renglones, deshacer/rehacer, elegir con el clic y avisar de encimados.

No usa tkinter (la ventana está en editor_lineas.py), así se puede probar sola.
Trabaja con una Escena (ver escena.py). Todas las coordenadas son píxeles de la hoja completa
(por ejemplo 1700 x 2200), no de la pantalla.
"""
from __future__ import annotations

import time

import numpy as np

MARGEN_VISIBLE = 40        # px de cada renglón que siempre se quedan dentro de la hoja (no se pierde fuera)
UMBRAL_TINTA = 96          # de 0 a 255: desde aquí un píxel cuenta como tinta
PIXELES_ENCIMADOS = 30     # tinta con tinta de otro renglón a partir de esta cantidad de píxeles = aviso ⚠
FUSION_SEGUNDOS = 0.8      # flechas seguidas sobre el mismo renglón se deshacen de un solo golpe
MAX_DESHACER = 200


class ModeloEdicion:
    def __init__(self, escena):
        self.escena = escena
        # Desplazamientos de trabajo: [dx, dy] por renglón. La escena solo se toca al aplicar.
        self.desp = [[[c.dx, c.dy] for c in pag.capas] for pag in escena.paginas]
        self.inicial = [[tuple(d) for d in pag] for pag in self.desp]
        self._deshacer: list = []
        self._rehacer: list = []
        self._ultimo_empuje = None     # (pagina, indice, siguientes, tiempo)

    # ------------------------------------------------------------------ consulta
    @property
    def n_paginas(self) -> int:
        return len(self.escena.paginas)

    def capas(self, p):
        return self.escena.paginas[p].capas

    def posicion(self, p, i):
        c = self.capas(p)[i]
        d = self.desp[p][i]
        return c.x + d[0], c.y + d[1]

    def rect(self, p, i):
        """(x0, y0, x1, y1) del renglón `i` de la página `p`, con su desplazamiento actual."""
        c = self.capas(p)[i]
        x, y = self.posicion(p, i)
        return x, y, x + c.ancho, y + c.alto

    def etiqueta(self, p, i, largo=34):
        t = " ".join(self.capas(p)[i].texto.split()) or "(renglón sin texto)"
        return f"{i + 1}. " + (t if len(t) <= largo else t[:largo - 1] + "…")

    def copia_pagina(self, p):
        return [tuple(d) for d in self.desp[p]]

    def indices(self, p, i, siguientes):
        """Renglones que se mueven juntos: solo el elegido, o él y todos los que le siguen en la hoja."""
        n = len(self.capas(p))
        return list(range(i, n)) if siguientes else [i]

    # ------------------------------------------------------------------ límites
    def _rango(self, p, indices, base):
        """Cuánto se puede mover el grupo (mismo desplazamiento para todos) sin sacar nada de la hoja."""
        W, H = self.escena.ancho, self.escena.alto
        lo_x, hi_x, lo_y, hi_y = -10**9, 10**9, -10**9, 10**9
        for j in indices:
            c = self.capas(p)[j]
            kx, ky = min(MARGEN_VISIBLE, c.ancho), min(MARGEN_VISIBLE, c.alto)
            bx, by = base[j]
            # si ya estaba fuera de lo permitido, siempre se le deja quedarse o acercarse
            lo_x = max(lo_x, min(-(c.ancho - kx) - c.x - bx, 0))
            hi_x = min(hi_x, max(W - kx - c.x - bx, 0))
            lo_y = max(lo_y, min(-(c.alto - ky) - c.y - by, 0))
            hi_y = min(hi_y, max(H - ky - c.y - by, 0))
        return lo_x, hi_x, lo_y, hi_y

    # ------------------------------------------------------------------ cambios (con deshacer)
    def _registrar(self, p, estado_anterior):
        self._deshacer.append((p, estado_anterior))
        if len(self._deshacer) > MAX_DESHACER:
            del self._deshacer[0]
        self._rehacer.clear()

    def comenzar_cambio(self, p):
        """Foto de la página ANTES de un arrastre; se entrega luego a terminar_cambio()."""
        self._ultimo_empuje = None
        return self.copia_pagina(p)

    def terminar_cambio(self, p, antes):
        """Cierra un arrastre: si algo cambió de verdad, queda como un paso de «deshacer». True si cambió."""
        if self.copia_pagina(p) == antes:
            return False
        self._registrar(p, antes)
        return True

    def mover_desde(self, p, i, antes, ddx, ddy, siguientes=False):
        """Pone el renglón `i` (y los siguientes si se pidió) en su posición de `antes` + (ddx, ddy).
        Se usa mientras se arrastra con el ratón. Devuelve (índices movidos, ddx real, ddy real)."""
        idx = self.indices(p, i, siguientes)
        lo_x, hi_x, lo_y, hi_y = self._rango(p, idx, antes)
        ddx = int(max(lo_x, min(hi_x, ddx)))
        ddy = int(max(lo_y, min(hi_y, ddy)))
        for j in idx:
            self.desp[p][j] = [antes[j][0] + ddx, antes[j][1] + ddy]
        return idx, ddx, ddy

    def empujar(self, p, i, dx, dy, siguientes=False, ahora=None):
        """Mueve con las flechas/botones (relativo). Devuelve (índices movidos, dx real, dy real)."""
        ahora = time.monotonic() if ahora is None else ahora
        antes = self.copia_pagina(p)
        idx, ddx, ddy = self.mover_desde(p, i, antes, dx, dy, siguientes)
        if ddx == 0 and ddy == 0:
            return idx, 0, 0
        u = self._ultimo_empuje
        seguido = u is not None and u[:3] == (p, i, siguientes) and ahora - u[3] < FUSION_SEGUNDOS
        if not seguido:
            self._registrar(p, antes)
        self._ultimo_empuje = (p, i, siguientes, ahora)
        return idx, ddx, ddy

    def restablecer(self, p):
        """Devuelve todos los renglones de la página a donde los dejó el programa. True si había algo que deshacer."""
        antes = self.copia_pagina(p)
        if all(d == (0, 0) for d in antes):
            return False
        self._ultimo_empuje = None
        self.desp[p] = [[0, 0] for _ in antes]
        self._registrar(p, antes)
        return True

    def puede_deshacer(self):
        return bool(self._deshacer)

    def puede_rehacer(self):
        return bool(self._rehacer)

    def deshacer(self):
        """Devuelve la página que cambió, o None si no hay nada que deshacer."""
        if not self._deshacer:
            return None
        self._ultimo_empuje = None
        p, estado = self._deshacer.pop()
        self._rehacer.append((p, self.copia_pagina(p)))
        self.desp[p] = [list(d) for d in estado]
        return p

    def rehacer(self):
        if not self._rehacer:
            return None
        self._ultimo_empuje = None
        p, estado = self._rehacer.pop()
        self._deshacer.append((p, self.copia_pagina(p)))
        self.desp[p] = [list(d) for d in estado]
        return p

    # ------------------------------------------------------------------ elegir con el clic
    def candidatos(self, p, x, y, radio=4):
        """Renglones bajo el punto (x, y) de la hoja. Primero los que tienen TINTA a `radio` px del punto
        (el de abajo del montón primero, o sea el último dibujado); si no hay tinta, los que lo contienen
        en su recuadro, del más chico al más grande."""
        con_tinta, en_caja = [], []
        for i, c in enumerate(self.capas(p)):
            x0, y0, x1, y1 = self.rect(p, i)
            if not (x0 - radio <= x <= x1 + radio and y0 - radio <= y <= y1 + radio):
                continue
            xa, ya = int(round(x)) - x0, int(round(y)) - y0
            ventana = c.mascara[max(ya - radio, 0):max(ya + radio + 1, 0), max(xa - radio, 0):max(xa + radio + 1, 0)]
            if ventana.size and (ventana > UMBRAL_TINTA).any():
                con_tinta.append(i)
            elif x0 <= x <= x1 and y0 <= y <= y1:
                en_caja.append((c.ancho * c.alto, i))
        if con_tinta:
            return list(reversed(con_tinta))
        return [i for _, i in sorted(en_caja)]

    @staticmethod
    def siguiente_candidato(candidatos, actual):
        """Para el clic repetido sobre renglones encimados: pasa al siguiente de la lista."""
        if not candidatos:
            return None
        if actual in candidatos:
            return candidatos[(candidatos.index(actual) + 1) % len(candidatos)]
        return candidatos[0]

    # ------------------------------------------------------------------ avisos de encimado
    def encimadas(self, p):
        """{índice: [índices con los que se encima]} para los renglones cuya tinta se pisa con la de otro."""
        capas = self.capas(p)
        rects = [self.rect(p, i) for i in range(len(capas))]
        salida: dict = {}
        for i in range(len(capas)):
            for j in range(i + 1, len(capas)):
                ax0, ay0, ax1, ay1 = rects[i]
                bx0, by0, bx1, by1 = rects[j]
                x0, y0, x1, y1 = max(ax0, bx0), max(ay0, by0), min(ax1, bx1), min(ay1, by1)
                if x1 <= x0 or y1 <= y0:
                    continue
                a = capas[i].mascara[y0 - ay0:y1 - ay0, x0 - ax0:x1 - ax0] > UMBRAL_TINTA
                b = capas[j].mascara[y0 - by0:y1 - by0, x0 - bx0:x1 - bx0] > UMBRAL_TINTA
                if np.count_nonzero(a & b) >= PIXELES_ENCIMADOS:
                    salida.setdefault(i, []).append(j)
                    salida.setdefault(j, []).append(i)
        return salida

    # ------------------------------------------------------------------ aplicar
    def modificadas(self):
        """Páginas cuyos renglones están en un lugar distinto al de cuando se abrió el editor."""
        return [p for p in range(self.n_paginas) if self.copia_pagina(p) != self.inicial[p]]

    def hay_cambios(self):
        return bool(self.modificadas())

    def aplicar_a_escena(self):
        """Pasa los desplazamientos a la Escena. Devuelve las páginas que cambiaron (las que hay que recomponer)."""
        cambiadas = self.modificadas()
        for p in range(self.n_paginas):
            for c, d in zip(self.capas(p), self.desp[p]):
                c.dx, c.dy = int(d[0]), int(d[1])
        self.inicial = [[tuple(d) for d in pag] for pag in self.desp]
        return cambiadas
