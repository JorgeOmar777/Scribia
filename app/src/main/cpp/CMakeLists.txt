cmake_minimum_required(VERSION 3.22)
project(typeflow C)

add_library(tinta SHARED tinta.c puente.c voz.c puente_voz.c letras.c)
# Sin contracción de operaciones: un trazo da los mismos píxeles pintado entero, por zonas o en vivo.
target_compile_options(tinta PRIVATE -O3 -fno-math-errno -fno-trapping-math -ffp-contract=off -Wall -Wextra -Wno-unused-parameter)
target_link_options(tinta PRIVATE -Wl,-z,max-page-size=16384)
target_link_libraries(tinta jnigraphics m)
