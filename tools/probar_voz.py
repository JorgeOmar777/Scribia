"""Prueba el reconocimiento de voz de TypeFlow fuera del teléfono, con grabaciones reales en español.

    python tools/probar_voz.py                      # baja los paquetes y unas frases de FLEURS, y mide los errores
    python tools/probar_voz.py audio.wav            # transcribe un archivo
    python tools/probar_voz.py --preparar CARPETA   # deja voz.wav y voz.txt para la prueba dentro del teléfono

Hace lo mismo que la app: el espectro lo calcula cpp/voz.c, el modelo corre en ONNX Runtime y las letras se leen
con la regla de CTC. Además compara el espectro con la referencia escrita en numpy.
"""
from __future__ import annotations

import ctypes
import hashlib
import json
import re
import struct
import subprocess
import sys
import tarfile
import time
import unicodedata
import urllib.request
import wave
from pathlib import Path

import numpy as np

RAIZ = Path(__file__).resolve().parents[1]
TRABAJO = RAIZ / "build/voz"
# los mismos paquetes que ofrece la app, con la versión exacta y su suma de control
PAQUETES = {p["id"]: p for p in json.loads((RAIZ / "app/src/main/assets/voces.json").read_text(encoding="utf-8"))}


def bajar(url: str, a: Path) -> Path:
    if not a.is_file():
        a.parent.mkdir(parents=True, exist_ok=True)
        t = a.with_suffix(".parte")
        with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "TypeFlow"}), timeout=120) as r, open(t, "wb") as f:
            while b := r.read(1 << 20):
                f.write(b)
        t.replace(a)
    return a


def paquete(idioma: str) -> Path:
    c, p = TRABAJO / idioma, PAQUETES[idioma]
    m, l = bajar(p["base"] + p["modelo"], c / "modelo.onnx"), bajar(p["base"] + "tokens.txt", c / "tokens.txt")
    assert m.stat().st_size == p["bytes"] and hashlib.sha256(m.read_bytes()).hexdigest() == p["sha256"], f"{idioma}: el modelo no es el que se espera"
    b = l.read_bytes()
    assert len(b) == p["bytesLetras"] and hashlib.sha1(b"blob %d\0" % len(b) + b).hexdigest() == p["gitLetras"], f"{idioma}: las letras no son las que se esperan"
    en_la_app = RAIZ / f"app/src/main/assets/voces/{idioma}.txt"
    assert not en_la_app.is_file() or en_la_app.read_bytes() == b, f"{idioma}: las letras de la app no son las del paquete"
    return c


# ------------------------------------------------------------------ espectro
def nucleo():
    so = TRABAJO / "libvoz.so"
    so.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(["cc", "-O3", "-Wall", "-Wextra", "-fPIC", "-shared", "-o", str(so), str(RAIZ / "app/src/main/cpp/voz.c"), "-lm"], check=True)
    return ctypes.CDLL(str(so))


def mel_c(lib, x):
    x = np.ascontiguousarray(x, np.float32)
    T = lib.tf_mel_cuadros(len(x))
    o = np.zeros((80, T), np.float32)
    p = ctypes.POINTER(ctypes.c_float)
    lib.tf_mel(x.ctypes.data_as(p), len(x), o.ctypes.data_as(p))
    return o


def mel_referencia(x):
    """NeMo: AudioToMelSpectrogramPreprocessor con los valores de fábrica, sin ruido añadido."""
    x = np.asarray(x, np.float64)
    y = np.concatenate([[x[0]], x[1:] - 0.97 * x[:-1]])
    y = np.pad(y, 256)
    T = (len(y) - 512) // 160 + 1
    v = np.zeros(512)
    v[56:456] = 0.5 - 0.5 * np.cos(2 * np.pi * np.arange(400) / 399)
    P = np.abs(np.fft.rfft(np.stack([y[t * 160:t * 160 + 512] * v for t in range(T)]), axis=1)) ** 2
    a_mel = lambda f: np.where(f < 1000, f / (200 / 3), 15 + np.log(np.maximum(f, 1e-9) / 1000) / (np.log(6.4) / 27))
    a_hz = lambda m: np.where(m < 15, m * (200 / 3), 1000 * np.exp((np.log(6.4) / 27) * (m - 15)))
    p = a_hz(np.linspace(0, a_mel(np.array(8000.0)), 82))
    f = np.arange(257) * 16000 / 512
    B = np.stack([np.maximum(0, np.minimum((f - p[i]) / (p[i + 1] - p[i]), (p[i + 2] - f) / (p[i + 2] - p[i + 1]))) * 2 / (p[i + 2] - p[i]) for i in range(80)])
    M = np.log(B @ P.T + 2.0 ** -24)
    return (M - M.mean(axis=1, keepdims=True)) / (M.std(axis=1, ddof=1, keepdims=True) + 1e-5)


# ------------------------------------------------------------------ leer
class Lector:
    def __init__(self, carpeta: Path, lib):
        import onnxruntime as ort
        o = ort.SessionOptions()
        o.intra_op_num_threads = 4
        self.s, self.lib = ort.InferenceSession(str(carpeta / "modelo.onnx"), o, providers=["CPUExecutionProvider"]), lib
        print("  entradas", [(i.name, i.shape, i.type) for i in self.s.get_inputs()], "salidas", [(i.name, i.shape) for i in self.s.get_outputs()])
        print("  datos", {k: v[:60] for k, v in self.s.get_modelmeta().custom_metadata_map.items()})
        self.t = {}
        for l in (carpeta / "tokens.txt").read_text(encoding="utf-8").splitlines():
            a, _, b = l.rpartition(" ")
            self.t[int(b)] = a

    def __call__(self, x):
        m = mel_c(self.lib, x)[None]
        e = [i.name for i in self.s.get_inputs()]
        y = self.s.run(None, {e[0]: m, e[1]: np.array([m.shape[2]], np.int64)})[0][0]
        a, vacio, palabras, antes = y.argmax(axis=1), max(self.t), [], -1
        for i, k in enumerate(a):
            if k != antes and k != vacio:
                s = self.t[int(k)]
                p = float(np.exp(y[i, k]))
                if s.startswith("▁") or not palabras:
                    palabras.append([i * 0.08, i * 0.08, s.lstrip("▁"), [p]])
                else:
                    palabras[-1][2] += s
                    palabras[-1][1] = i * 0.08
                    palabras[-1][3].append(p)
            antes = k
        return " ".join(p[2] for p in palabras), palabras


def limpio(s):
    s = unicodedata.normalize("NFC", s.lower())
    return re.sub(r"[^\wáéíóúüñ]+", " ", s).split()


def errores(ref, hip):
    d = np.arange(len(hip) + 1)
    for i, r in enumerate(ref, 1):
        antes, d[0] = d.copy(), i
        for j, h in enumerate(hip, 1):
            d[j] = min(antes[j] + 1, d[j - 1] + 1, antes[j - 1] + (r != h))
    return int(d[-1])


def leer_wav(b) -> np.ndarray:
    """WAV de 16 bits o de decimales, a 16 kHz y un solo canal."""
    i, canales, hz, x = 12, 1, 16000, np.zeros(0, np.float32)
    clase = 1
    while i + 8 <= len(b):
        n = struct.unpack("<I", b[i + 4:i + 8])[0]
        if b[i:i + 4] == b"fmt ":
            clase, canales, hz = struct.unpack("<HHI", b[i + 8:i + 16])
        elif b[i:i + 4] == b"data":
            d = b[i + 8:i + 8 + n]
            x = np.frombuffer(d[:len(d) // 4 * 4], "<f4").astype(np.float32) if clase == 3 else np.frombuffer(d[:len(d) // 2 * 2], "<i2").astype(np.float32) / 32768
        i += 8 + n + (n & 1)
    x = x[:len(x) // canales * canales].reshape(-1, canales).mean(axis=1)
    if hz != 16000:
        x = np.interp(np.arange(int(len(x) * 16000 / hz)) * hz / 16000, np.arange(len(x)), x)
    return x.astype(np.float32)


def fleurs(n=60, conf="es_419"):
    """Frases leídas por personas distintas, con lo que dicen. El archivo se va leyendo mientras llega: solo se baja lo que hace falta."""
    u = f"https://huggingface.co/datasets/google/fleurs/resolve/main/data/{conf}/"
    pide = lambda f: urllib.request.urlopen(urllib.request.Request(u + f, headers={"User-Agent": "TypeFlow"}), timeout=120)
    with pide("test.tsv") as r:
        dichos = {c[1]: c[2] for c in (l.split("\t") for l in r.read().decode("utf-8").splitlines()) if len(c) > 2}
    with pide("audio/test.tar.gz") as r, tarfile.open(fileobj=r, mode="r|gz") as t:
        for f in t:
            ref = dichos.get(Path(f.name).name)
            if f.isfile() and ref:
                yield t.extractfile(f).read(), ref
                n -= 1
                if n == 0:
                    return


def preparar(c: Path, frases=4):
    """Varias frases de personas distintas en una sola grabación, con silencios entre ellas como en una clase."""
    c.mkdir(parents=True, exist_ok=True)
    partes, dichas = [np.zeros(8000, np.float32)], []
    for i, (a, ref) in enumerate(fleurs(20)):
        if len(dichas) == frases:
            break
        if any(ch.isdigit() for ch in ref) or len(ref) > 170:        # las cifras se pueden escribir de dos maneras
            continue
        y = leer_wav(a)
        partes += [y * min(1.0, 0.5 / max(np.abs(y).max(), 1e-3)), np.zeros(22000, np.float32)]
        dichas.append(ref)
    with wave.open(str(c / "voz.wav"), "wb") as w:
        w.setnchannels(1), w.setsampwidth(2), w.setframerate(16000)
        w.writeframes((np.concatenate(partes) * 32767).astype("<i2").tobytes())
    (c / "voz.txt").write_text("\n".join(dichas), encoding="utf-8")
    print("\n".join(dichas))


def main():
    if len(sys.argv) > 2 and sys.argv[1] == "--preparar":
        preparar(Path(sys.argv[2]))
        return
    lib = nucleo()
    if len(sys.argv) > 1:
        print(Lector(paquete("es"), lib)(leer_wav(Path(sys.argv[1]).read_bytes()))[0])
        return
    x = np.random.default_rng(1).normal(0, 0.1, 48000).astype(np.float32) * np.sin(np.arange(48000) / 900)
    d = np.abs(mel_c(lib, x) - mel_referencia(x))
    print(f"espectro: diferencia media {d.mean():.2e}, máxima {d.max():.2e}")
    assert d.max() < 0.02
    lee = Lector(paquete("es"), lib)
    e = t = 0
    seg = seg_audio = 0.0
    for i, (a, ref) in enumerate(fleurs()):
        y = leer_wav(a)
        t0 = time.time()
        hip, _ = lee(y)
        seg += time.time() - t0
        seg_audio += len(y) / 16000
        r = limpio(ref)
        e, t = e + errores(r, limpio(hip)), t + len(r)
        if i < 6:
            print(f"  dice : {ref}\n  lee  : {hip}")
    print(f"español: {100 * e / t:.1f} % de palabras distintas en {t} palabras; {seg_audio / seg:.0f} veces más rápido que el audio con cuatro hilos")
    assert e / t < 0.16
    for otro in PAQUETES:
        c = paquete(otro)
        w = bajar(PAQUETES[otro]["base"] + PAQUETES[otro]["muestra"], c / "muestra.wav")
        print(f"  {PAQUETES[otro]['nombre']}: {Lector(c, lib)(leer_wav(w.read_bytes()))[0]}")


if __name__ == "__main__":
    main()
