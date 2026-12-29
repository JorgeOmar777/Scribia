/* Espectro mel para reconocer voz. Ver voz.c. */
#ifndef TYPEFLOW_VOZ_H
#define TYPEFLOW_VOZ_H

#define TF_BANDAS 80

int tf_mel_cuadros(int muestras);
int tf_mel(const float *pcm, int n, float *sale);
int tf_volumen(const float *pcm, int n, int paso, float *sale);
int tf_remuestrear_orilla(double paso);
void tf_remuestrear(const float *x, int n, double p0, double paso, float *y, int m);

#endif
