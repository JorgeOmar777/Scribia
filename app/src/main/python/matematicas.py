"""Renderizador de un subconjunto de LaTeX usando los glifos manuscritos del usuario.
Soporta fracciones, raíces, exponentes/subíndices, funciones trigonométricas y ln.
"""
from __future__ import annotations
import re, random
from dataclasses import dataclass
from pathlib import Path
from PIL import Image, ImageChops
import numpy as np
import escribir
import escena as E

MAX_PAGINAS = 40  # tope de hojas por generación

TOKEN = re.compile(r"\\[a-zA-Z]+|\\.|[{}_^]|[0-9]+(?:\.[0-9]+)?|[a-zA-Z]+|\s+|[^\s]")
FUNCIONES = {
    r"\sin": "sin", r"\sen": "sen", r"\cos": "cos", r"\tan": "tan",
    r"\cot": "cot", r"\sec": "sec", r"\csc": "csc", r"\ln": "ln",
    r"\lim": "lim", r"\log": "log", r"\exp": "exp",
}
SIMBOLOS = {r"\cdot": "×", r"\times": "×", r"\div": "÷", r"\neq": "≠",
            r"\pi": "π", r"\infty": "∞", r"\int": "∫", r"\to": "->", r"\rightarrow": "->", r"\,": " ",
            r"\;": " ", r"\!": "", r"\left": "", r"\right": "",
            r"\,": " ", r"\quad": "  ", r"\qquad": "    "}

@dataclass
class Box:
    im: Image.Image  # máscara L
    base: float      # línea base desde arriba
    texto: str = ""  # código con el que se armó (para la lista del editor)

    @property
    def w(self): return self.im.width
    @property
    def h(self): return self.im.height

class Parser:
    def __init__(self, source):
        self.tokens = TOKEN.findall(source.replace("\\[", "").replace("\\]", ""))
        self.i = 0
    def peek(self): return self.tokens[self.i] if self.i < len(self.tokens) else None
    def pop(self):
        t = self.peek()
        if t is not None: self.i += 1
        return t
    def group(self):
        if self.peek() == "{":
            self.pop(); v = self.expr("}")
            if self.peek() == "}": self.pop()
            return v
        return self.atom()
    def expr(self, stop=None):
        nodes=[]
        while self.peek() is not None and self.peek() != stop:
            if self.peek() in ("^", "_"):
                op=self.pop(); script=self.group()
                if nodes and isinstance(nodes[-1], tuple) and nodes[-1][0] == "scripts":
                    old=nodes[-1]; nodes[-1]=( "scripts", old[1], script if op=="^" else old[2], old[3] if op=="^" else script)
                elif nodes:
                    nodes[-1]=( "scripts", nodes[-1], script if op=="^" else None, script if op=="_" else None)
                continue
            nodes.append(self.atom())
        return ("seq", nodes)
    def atom(self):
        t=self.pop()
        if t is None: return ("text", "")
        if t == "{":
            v=self.expr("}")
            if self.peek()=="}": self.pop()
            return v
        if t in ("}",): return ("text", "")
        if t == r"\frac": return ("frac", self.group(), self.group())
        if t == r"\sqrt": return ("sqrt", self.group())
        if t == r"\boxed": return ("boxed", self.group())
        if t == r"\underline": return ("underline", self.group())
        if t in FUNCIONES: return ("text", FUNCIONES[t])
        if t in SIMBOLOS: return ("text", SIMBOLOS[t])
        if t.startswith("\\"):
            return ("text", t[1:])
        return ("text", t)

class MathRenderer:
    def __init__(self, glyph_dir="tipografias/Ian/glyphs", scale=0.72, seed=None):
        self.g=escribir.Glifos(glyph_dir); self.scale=scale
        self.seed = int(seed) if seed is not None else random.randrange(1, 2**31 - 1)
        self.rng=random.Random(self.seed)
        self.missing=set()
    def glyph(self, ch, scale=None):
        scale = self.scale if scale is None else scale
        # El punto final es un signo diminuto: no debe heredar el tamaño de una letra.
        if ch == ".":
            scale *= 0.30
        sp=escribir.ACENTOS.get(ch)
        try:
            if sp: m,base=self.g.compuesto(sp[0],sp[1],self.rng)
            else:
                slug = "check" if ch == "√" else escribir.L.slug(escribir.SUSTITUCIONES.get(ch,ch))
                if slug not in self.g.m: raise KeyError(slug)
                m,base=self.g.simple(slug,self.rng)
        except (ValueError,KeyError):
            self.missing.add(ch); return None
        k=(self.g.cap*scale)/self.g.cap
        im=Image.fromarray(m).resize((max(1,round(m.shape[1]*k)),max(1,round(m.shape[0]*k))),Image.Resampling.LANCZOS)
        return Box(im,base*k)
    @staticmethod
    def blank(w,h,base): return Box(Image.new("L",(max(1,int(w)),max(1,int(h))),0),float(base))
    def rule_bar(self, width, scale):
        """Raya con grosor uniforme, tomando la mediana de las muestras manuscritas."""
        variants=self.g.m.get("rule", [])
        if not variants:
            return Image.new("L",(max(1,int(width)),max(2,int(3*scale))),220)
        source=variants[self.rng.randrange(len(variants))]
        mediana=sorted(v.shape[0] for v in variants)[len(variants)//2]
        target_h=max(3,int(round(mediana*scale)))
        return Image.fromarray(source).resize((max(1,int(width)),target_h),Image.Resampling.LANCZOS)

    @staticmethod
    def _pega(out, im, x, y):
        """Superpone una máscara sumando tinta, sin borrar trazos ya dibujados."""
        x=int(x); y=int(y)
        x0,y0=max(0,x),max(0,y); x1,y1=min(out.width,x+im.width),min(out.height,y+im.height)
        if x1<=x0 or y1<=y0: return
        parte=im.crop((x0-x,y0-y,x1-x,y1-y))
        out.paste(ImageChops.lighter(out.crop((x0,y0,x1,y1)),parte),(x0,y0))
    def text_box(self, text, scale):
        boxes=[]
        for ch in text:
            if ch==" ": boxes.append(self.blank( max(4, self.g.xh*scale*.45), self.g.xh*scale, self.g.xh*scale*.75)); continue
            b=self.glyph(ch,scale)
            if b: boxes.append(b)
        return self.join(boxes,scale)
    def join(self, boxes, scale):
        if not boxes: return self.blank(2,self.g.xh*scale,self.g.xh*scale*.75)
        gap=max(2,int(self.g.xh*scale*.12)); base=max(b.base for b in boxes); bottom=max(b.h-b.base for b in boxes)
        w=sum(b.w for b in boxes)+gap*(len(boxes)-1); h=max(1,int(base+bottom))
        out=Image.new("L",(w,h),0); x=0
        for b in boxes:
            y=int(base-b.base); out.paste(ImageChops.lighter(out.crop((x,y,x+b.w,y+b.h)),b.im),(x,y))
            x+=b.w+gap
        return Box(out,base)
    def render_node(self,node,scale):
        typ=node[0]
        if typ=="text": return self.text_box(node[1],scale)
        if typ=="seq": return self.join([self.render_node(n,scale) for n in node[1]],scale)
        if typ=="scripts":
            base=self.render_node(node[1],scale); sup=self.render_node(node[2],scale*.66) if node[2] else None; sub=self.render_node(node[3],scale*.66) if node[3] else None
            top=max(0,(sup.h if sup else 0)*.78); bot=max(0,(sub.h if sub else 0)*.78)
            w=base.w+max(sup.w if sup else 0,sub.w if sub else 0)+3
            h=int(top+base.h+bot); out=Image.new("L",(w,max(1,h)),0)
            self._pega(out,base.im,0,int(top))
            if sup: self._pega(out,sup.im,base.w+2,0)
            if sub: self._pega(out,sub.im,base.w+2,int(top+base.h-sub.base*.45))
            return Box(out,base.base+top)
        if typ=="frac":
            num=self.render_node(node[1],scale*.78); den=self.render_node(node[2],scale*.78)
            pad=max(8,int(self.g.xh*scale*.28)); w=max(num.w,den.w)+pad*2
            gap=max(7,int(self.g.xh*scale*.25)); bar=self.rule_bar(w,scale); line=bar.height
            h=num.h+den.h+gap*2+line
            out=Image.new("L",(w,h),0)
            self._pega(out,num.im,(w-num.w)//2,0); y=num.h+gap
            self._pega(out,bar,0,y); y+=line+gap
            self._pega(out,den.im,(w-den.w)//2,y)
            return Box(out,float(num.h+gap+line/2))
        if typ=="sqrt":
            content=self.render_node(node[1],scale)
            pad=max(8,int(self.g.xh*scale*.22))
            bar=self.rule_bar(pad+content.w+4,scale)
            top=bar.height+max(4,int(self.g.xh*scale*.16))
            h=content.h+top+3
            check=self.glyph("√",scale)
            if check:
                # La palomita se conserva con grosor uniforme: solo se estira su
                # tramo central cuando la expresión requiere más altura.
                ck=check.im; cw,chh=ck.size
                if h<=chh:
                    ci=ck.resize((cw,max(1,h)),Image.Resampling.LANCZOS)
                else:
                    ta=int(chh*.30); tb=int(chh*.30); mh=h-ta-tb
                    ci=Image.new("L",(cw,h),0)
                    ci.paste(ck.crop((0,0,cw,ta)),(0,0))
                    ci.paste(ck.crop((0,ta,cw,chh-tb)).resize((cw,mh),Image.Resampling.BICUBIC),(0,ta))
                    ci.paste(ck.crop((0,chh-tb,cw,chh)),(0,h-tb))
                rad_w=ci.width
            else:
                ci=None; rad_w=max(22,int(self.g.xh*scale*.72))
            w=rad_w+pad+content.w
            out=Image.new("L",(w,h),0)
            if ci is not None: self._pega(out,ci,0,0)
            self._pega(out,bar,rad_w-4,0)
            self._pega(out,content.im,rad_w+pad,top)
            return Box(out,content.base+top)
        if typ=="underline":
            content=self.render_node(node[1],scale)
            gap=max(4,int(self.g.xh*scale*.18)); ext=max(4,int(self.g.xh*scale*.15))
            bar=self.rule_bar(content.w+2*ext,scale)
            w=content.w+2*ext; h=content.h+gap+bar.height
            out=Image.new("L",(w,h),0)
            self._pega(out,content.im,ext,0); self._pega(out,bar,0,content.h+gap)
            return Box(out,content.base)
        if typ=="boxed":
            content=self.render_node(node[1],scale)
            padx=max(10,int(self.g.xh*scale*.55)); pady=max(8,int(self.g.xh*scale*.40))
            top=self.rule_bar(content.w+2*padx+30,scale); bot=self.rule_bar(content.w+2*padx+30,scale)
            t=max(top.height,bot.height)
            izq=self.rule_bar(content.h+2*pady+2*t,scale).rotate(90,expand=True)
            der=self.rule_bar(content.h+2*pady+2*t,scale).rotate(90,expand=True)
            tv=max(izq.width,der.width)
            W=content.w+2*padx+2*tv; H=content.h+2*pady+2*t
            out=Image.new("L",(W,H),0)
            def pega(im,x,y):
                x=max(0,min(x,W-im.width)); y=max(0,min(y,H-im.height))
                out.paste(ImageChops.lighter(out.crop((x,y,x+im.width,y+im.height)),im),(x,y))
            pega(top,(W-top.width)//2,0); pega(bot,(W-bot.width)//2,H-bot.height)
            pega(izq,0,(H-izq.height)//2); pega(der,W-der.width,(H-der.height)//2)
            out.paste(ImageChops.lighter(out.crop((tv+padx,t+pady,tv+padx+content.w,t+pady+content.h)),content.im),(tv+padx,t+pady))
            return Box(out,content.base+t+pady)
        return self.blank(2,self.g.xh*scale,self.g.xh*scale*.75)
    def render_line(self, source):
        ast=Parser(source).expr()
        return self.render_node(ast,self.scale)

    @staticmethod
    def _puntos_corte_superior(text, estricto=True, espacios=False):
        """Puntos donde se puede continuar un renglón sin partir fracciones, raíces ni exponentes.
        estricto: tampoco corta dentro de paréntesis (si hay paréntesis sin cerrar en tu código, usa estricto=False).
        espacios: además de los operadores, permite cortar en cualquier espacio de nivel superior."""
        cortes=[]; braces=0; parens=0; i=0
        operadores=(r"\\cdot", r"\\times", r"\\div", r"\\lim", " = ", " + ", " - ", " × ", " ÷ ", " [", " ...")
        while i < len(text):
            if text.startswith(r"\{", i) or text.startswith(r"\}", i):
                i += 2; continue
            ch=text[i]
            if ch=="{": braces+=1
            elif ch=="}": braces=max(0,braces-1)
            elif ch=="(": parens+=1
            elif ch==")": parens=max(0,parens-1)
            libre = braces==0 and (parens==0 or not estricto)
            if libre:
                matched=None
                for op in operadores:
                    if text.startswith(op,i): matched=op; break
                if matched:
                    # El corte va antes del operador: el operador abre el renglón siguiente.
                    pos=i + (1 if matched.startswith(" ") else 0)
                    if pos>0: cortes.append(pos)
                    i += len(matched); continue
                if espacios and ch==" " and i>0 and text[i-1]!=" " and text[i+1:].strip():
                    cortes.append(i+1)
            i+=1
        return sorted(set(cortes))

    def _ajustar_y_partir(self, content, indent_px, maxw):
        """Prefiere renglones nuevos; nunca reduce la escritura por debajo del mínimo legible.
        Prueba varias formas de cortar (de la más limpia a la más permisiva) hasta que todo quepa."""
        old=self.scale
        MIN_SCALE=0.66
        cache={}   # el mismo texto no se vuelve a dibujar: las pruebas de corte repetían el mismo trabajo
        def box(txt):
            b=cache.get(txt)
            if b is not None: return b
            self.scale=old
            b=self.render_line(txt)
            if b.w+indent_px > maxw:
                self.scale=MIN_SCALE
                b=self.render_line(txt)
            b.texto=txt
            cache[txt]=b
            return b
        def partir(estricto, espacios):
            chunks=[]; rest=content.strip()
            while rest:
                candidate=box(rest)
                if candidate.w+indent_px<=maxw:
                    chunks.append(candidate); return chunks, True
                # Se busca el corte MÁS LARGO que quepa: se prueba de mayor a menor y se para en el primero
                # (mismo resultado que probarlos todos, pero dibujando muchísimo menos).
                elegido=None
                for cut in reversed(self._puntos_corte_superior(rest, estricto, espacios)):
                    left=rest[:cut].rstrip()
                    if left and box(left).w+indent_px<=maxw:
                        elegido=(cut,left); break
                if elegido is None:
                    self.scale=MIN_SCALE; b=self.render_line(rest); b.texto=rest
                    chunks.append(b); return chunks, False
                cut,left=elegido
                chunks.append(box(left))
                rest=rest[cut:].strip()
            return chunks, True
        full=box(content)
        if full.w+indent_px<=maxw:
            self.scale=old
            return [full]
        mejor=None
        for estricto, espacios in ((True,False),(False,False),(True,True),(False,True)):
            chunks, ok = partir(estricto, espacios)
            if ok:
                self.scale=old
                return chunks
            if mejor is None: mejor=chunks
        # Último recurso: reducir un poco el segmento que no cabe, en vez de salirse de la hoja.
        self.scale=old
        ajustados=[]
        for b in mejor:
            if b.w+indent_px>maxw:
                k=(maxw-indent_px)/b.w
                b=Box(b.im.resize((max(1,int(b.w*k)),max(1,int(b.h*k))),Image.Resampling.LANCZOS), b.base*k, b.texto)
            ajustados.append(b)
        return ajustados

    def render_page(self, source, fondo="rayas", tinta="negro", width=1700, height=2200, interlineado=78):
        lines=source.splitlines() or [source]
        margin=150; maxw=width-margin-90
        rendered=[]
        line_positions = []
        space_width = max(4, int(self.g.xh*self.scale*.45))
        for line in lines:
            # Los espacios al inicio se conservan como sangría horizontal.
            indent = len(line) - len(line.lstrip(" \t"))
            content = line.lstrip(" \t")
            indent_px = int(indent * space_width)
            if not content:
                rendered.append((self.blank(2, self.g.xh*self.scale, self.g.xh*self.scale*.75), 0))
                continue
            # Si una expresión no cabe, se continúa en el siguiente renglón
            # conservando el tamaño manuscrito mínimo legible.
            chunks = self._ajustar_y_partir(content, indent_px, maxw)
            for j, b in enumerate(chunks):
                rendered.append((b, indent_px if j == 0 else int(space_width*1.5)))
        # Cada renglón se guarda como una CAPA (máscara + posición) para poder moverlo con «Editar».
        paginas_capas=[]; capas=[]; y=190; prev_bottom=None
        # Aire mínimo entre el fondo del renglón de arriba y el techo del siguiente.
        gap_min = max(6, int(self.g.xh*self.scale*0.30))
        for idx, (b, indent_px) in enumerate(rendered):
            # Los renglones vacíos separan bloques; no se dibujan como una línea normal.
            is_blank = b.w <= 2 and b.h <= max(2, int(self.g.xh*self.scale))
            if not is_blank and prev_bottom is not None:
                # Antes el avance solo dependía de la altura del renglón ANTERIOR: si el siguiente era una
                # fracción alta, su numerador se encimaba con el de arriba. Ahora se baja lo necesario.
                y = max(y, prev_bottom + gap_min + b.base)
            if y+b.h>height-100 and capas:
                if len(paginas_capas)>=MAX_PAGINAS-1:
                    self.missing.add(f"[el contenido superó el máximo de {MAX_PAGINAS} páginas; se guardaron las primeras {MAX_PAGINAS}]")
                    break
                paginas_capas.append(capas); capas=[]; y=190; prev_bottom=None
            if y+b.h>height-100:
                self.missing.add("[una expresión supera la altura disponible]")
                continue
            top=int(y-b.base); left=margin+indent_px
            if left+b.w > width-40:
                left = max(40, width-40-b.w)  # solo se corre a la izquierda; ya no es un error
            if is_blank:
                y += max(24, int(interlineado * 0.72))
            else:
                capa = E.capa_desde_mascara(np.asarray(b.im), left, top, b.texto)
                if capa is not None:
                    capas.append(capa)
                prev_bottom = y + (b.h - b.base)
                # Deja aire adicional cuando la expresión tiene fracciones, raíces o scripts altos.
                y += max(interlineado, b.h + int(self.g.xh*self.scale*0.65))
        if capas or not paginas_capas: paginas_capas.append(capas)
        escena = E.Escena(ancho=width, alto=height, fondo=fondo, tinta=tinta, interlineado=interlineado,
                          primera_linea=190, margen_izq=margin, semilla=self.seed, modo="calculo")
        real_order = escribir.secuencia_fondos_reales(self.seed, len(paginas_capas)) if fondo == "real" else []
        for i, capas_i in enumerate(paginas_capas):
            escena.paginas.append(E.PaginaEscena(
                capas=capas_i, semilla=self.rng.randrange(1,2**31-1),
                indice_real=real_order[i] if real_order else 0))
        self.escena = escena
        return [escribir.componer_pagina_escena(escena, i) for i in range(len(escena.paginas))]

def render_to_file(source, output, fondo="rayas", tinta="negro", seed=None, glyph_dir="tipografias/Ian/glyphs", escena_ruta=None):
    # Las fórmulas necesitan un poco más de presencia al proyectarse sobre la
    # fotografía de la cuadrícula, para conservar una lectura cómoda.
    real = fondo == "real"
    renderer=MathRenderer(glyph_dir=glyph_dir, scale=0.90 if real else 0.72, seed=seed)
    pages=renderer.render_page(source,fondo=fondo,tinta=tinta,
                               interlineado=96 if real else 78)
    output=Path(output)
    for i,image in enumerate(pages,1):
        destination=output if i==1 else output.with_name(f"{output.stem}_{i}{output.suffix}")
        image.save(destination, compress_level=1)   # PNG sin pérdida, guarda ~4 veces más rápido
    if escena_ruta:
        E.guardar_escena(renderer.escena, escena_ruta)
    return sorted(renderer.missing, key=str)

if __name__ == "__main__":
    import argparse
    ap=argparse.ArgumentParser(description="Convierte código matemático a escritura manuscrita.")
    ap.add_argument("--archivo", required=True); ap.add_argument("--salida", required=True)
    ap.add_argument("--fondo", default="rayas"); ap.add_argument("--tinta", default="negro", choices=list(escribir.TINTAS))
    ap.add_argument("--semilla", type=int, default=None)
    ap.add_argument("--glifos", default="tipografias/Ian/glyphs", help="carpeta glyphs de la tipografía a usar")
    ap.add_argument("--escena", default=None, help="guarda aquí (.npz) los renglones como capas para «Editar»")
    a=ap.parse_args()
    src=Path(a.archivo).read_text(encoding="utf-8")
    missing=render_to_file(src,a.salida,a.fondo,a.tinta,a.semilla,a.glifos,a.escena)
    if missing: print("Sin plantilla para:", ", ".join(missing))
