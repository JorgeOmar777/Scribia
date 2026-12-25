# Red de símbolos del escáner de Cálculo

`app/src/main/assets/math/glyphnet.bin` (≈ 650 KB) es la red convolucional pequeña que reconoce **un símbolo suelto**
(dígitos, letras, `+ - = × ÷ ≠ < > / | ( ) [ ] { } ' , . : √ ∫ ∞ π` y una clase "basura" `#`) en las fotos de
apuntes de cálculo. La lee `ScribiaGlyphNet.kt`; todo corre en el teléfono, sin descargas.

## Cómo se entrenó

1. `python gdata.py` — construye el conjunto de entrenamiento con las plantillas de letra de la app
   (`app/src/main/python/tipografias/{Ian,Jorge}/glyphs`) deformadas de muchas maneras (giro, inclinación, grosor de
   trazo, ruido, trazos cortados o pegados) más ejemplos de basura. Escribe `out/data.npz`.
2. `python gtrain.py` — entrena la red (JAX, CPU) y guarda `out/weights.npz` después de cada época.
3. `python gexport.py` — convierte los pesos al formato binario que lee la app y lo escribe en `assets/math/`.

Las mayúsculas que se escriben igual que su minúscula (C K O P S U V W X Z) se fusionan con la minúscula; el lector
decide la mayúscula por tamaño y contexto (`ScribiaMathLayout.capitalize`).

Los pesos que se publican con la app se **afinaron además con 151 símbolos etiquetados a mano** de una foto real de
apuntes de cálculo (esa foto es privada y no está en el repositorio). El afinado mezcla esos símbolos, muy
deformados, con una parte del conjunto sintético para no olvidar el resto.

## Dependencias de entrenamiento

`pip install numpy opencv-python jax jaxlib` (solo para reentrenar; la app no necesita nada de esto).

## Formato de `glyphnet.bin` (big-endian, como `DataOutputStream`)

`int magic=0x474C5950`, `int version=1`, `int lado=28`, `int c1`, `int c2`, `int oculta`, `int clases`, luego los
nombres de clase con `writeUTF`, luego los arreglos `float32`: `w1 (3·3·1·c1)`, `b1`, `w2 (3·3·c1·c2)`, `b2`,
`w3 (7·7·c2·oculta, orden NHWC)`, `b3`, `w4 (oculta·clases)`, `b4`.
