#!/bin/bash
# Compila el núcleo nativo para este equipo (las pruebas del motor lo usan; la app compila el suyo con el NDK).
set -e
cd "$(dirname "$0")/.."
mkdir -p build/nativo
${CC:-cc} -O3 -fno-math-errno -fno-trapping-math -ffp-contract=off -Wall -Wextra -fPIC -shared -o build/nativo/libtinta.so app/src/main/cpp/tinta.c app/src/main/cpp/letras.c -lm
