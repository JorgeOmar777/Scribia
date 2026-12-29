/* Grafito y tintas sobre papel. Ver tinta.c. */
#ifndef TYPEFLOW_TINTA_H
#define TYPEFLOW_TINTA_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* TF_CLASE: 0 tinta, 1 grafito, 2 marcador. */
/* Orden de los números que describen una punta (lo arma tinta.py con perfil_nativo y Nativo.kt lo recibe igual). */
enum { TF_CLASE, TF_RADIO, TF_ROJO, TF_VERDE, TF_AZUL, TF_CARGA, TF_BORDE, TF_CUBRE, TF_CIERRE, TF_SUAVE, TF_VETA, TF_BISEL, TF_POLVO, TF_GRUMO, TF_BRILLO, TF_LARGO };

int tf_listo(void);
int tf_papel(const float *diente, const float *fino, const float *medio, const float *amplio, const float *rayitas);
const float *tf_papel_capa(int k);

int tf_material(const float *pts, const int32_t *cuenta, const int32_t *sem, const uint8_t *lado, int n, const float *f, int W, int H,
                int ox, int oy, uint32_t semilla, float escala, float *cob, float *color);
int tf_aplicar_f32(float *base, int W, int H, int ox, int oy, const float *pts, const int32_t *cuenta, const int32_t *sem, const uint8_t *lado, int n,
                   const float *f, uint32_t semilla, float escala, const float *luz);
int tf_pintar_rgba(uint8_t *px, int paso, int W, int H, int ox, int oy, const int *clip, float k, float tx, float ty, const float *pts, const int32_t *cuenta,
                   const int32_t *sem, const float *desde, int n, const float *f, uint32_t semilla);

typedef struct TfVivo TfVivo;
TfVivo *tf_vivo_crear(int W, int H);
void tf_vivo_soltar(TfVivo *v);
void tf_vivo_empezar(TfVivo *v, float k, float tx, float ty, const float *f, uint32_t papel, int semilla);
void tf_vivo_puntos(TfVivo *v, const float *p, int n);
int tf_vivo_preparar(TfVivo *v, int *caja);
void tf_vivo_mezclar(TfVivo *v, const uint8_t *fondo, int paso_f, uint8_t *dest, int paso_d, int w, int h, int x0, int y0);

#ifdef __cplusplus
}
#endif
#endif
