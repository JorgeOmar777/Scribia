/* De una fotografía de letras a sus piezas. Ver letras.c; las llama letras.py. */
#ifndef TYPEFLOW_LETRAS_H
#define TYPEFLOW_LETRAS_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

int tf_distancia(const uint8_t *m, int w, int h, float *d);
int tf_esqueleto(uint8_t *m, int w, int h);
int tf_piezas(const uint8_t *m, int w, int h, int32_t *et, int32_t *cajas, int max);
int tf_oscuro(const uint8_t *g, int w, int h, int celda, uint8_t *o);
int tf_sin_rayas(uint8_t *o, int w, int h, int horizontales, int verticales);
int tf_marcar(const uint8_t *o, int w, int h, int fuerte, int suave, uint8_t *m);
int tf_recortes(const uint8_t *o, const int32_t *et, int w, int h, int n, const int32_t *cajas, const int32_t *cuantas, const int32_t *ids, int lleno, int lado, int util, uint8_t *sale);
int tf_red(const float *p, const int32_t *forma, const uint8_t *img, int n, float *sale);

#ifdef __cplusplus
}
#endif
#endif
