/*
 * De sonido a espectro: lo que «oye» el reconocedor de voz.
 *
 * Es la misma cuenta que usa NeMo (AudioToMelSpectrogramPreprocessor): preénfasis de 0.97, ventanas de Hann de 25 ms
 * cada 10 ms, transformada de 512, ochenta bandas mel de Slaney, logaritmo, y cada banda llevada a media 0 y
 * desviación 1 dentro del pedazo. tools/probar_voz.py la compara con la referencia en numpy.
 */
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "voz.h"

#define NF 512
#define SALTO 160
#define VENTANA 400
#define BINES (NF / 2 + 1)

static float ventana[NF], cosenos[NF / 2], senos[NF / 2];
static float banda[TF_BANDAS][BINES];
static int desde[TF_BANDAS], hasta[TF_BANDAS];
static volatile int listo = 0;

/* Escala mel de Slaney: recta hasta 1000 Hz y logarítmica después. */
static double a_mel(double f) { return f < 1000 ? f / (200.0 / 3) : 15.0 + log(f / 1000.0) / (log(6.4) / 27.0); }
static double a_hz(double m) { return m < 15 ? m * (200.0 / 3) : 1000.0 * exp((log(6.4) / 27.0) * (m - 15.0)); }

static void preparar(void) {
    if (listo) return;
    memset(ventana, 0, sizeof(ventana));
    for (int i = 0; i < VENTANA; i++) ventana[(NF - VENTANA) / 2 + i] = (float)(0.5 - 0.5 * cos(2 * M_PI * i / (VENTANA - 1)));
    for (int i = 0; i < NF / 2; i++) { cosenos[i] = (float)cos(2 * M_PI * i / NF); senos[i] = (float)-sin(2 * M_PI * i / NF); }
    double p[TF_BANDAS + 2], m1 = a_mel(8000.0);
    for (int i = 0; i < TF_BANDAS + 2; i++) p[i] = a_hz(m1 * i / (TF_BANDAS + 1));
    for (int b = 0; b < TF_BANDAS; b++) {
        double area = 2.0 / (p[b + 2] - p[b]);
        desde[b] = BINES; hasta[b] = 0;
        for (int k = 0; k < BINES; k++) {
            double f = k * 16000.0 / NF, sube = (f - p[b]) / (p[b + 1] - p[b]), baja = (p[b + 2] - f) / (p[b + 2] - p[b + 1]);
            double v = sube < baja ? sube : baja;
            banda[b][k] = v > 0 ? (float)(v * area) : 0.0f;
            if (v > 0) { if (k < desde[b]) desde[b] = k; hasta[b] = k + 1; }
        }
    }
    __sync_synchronize();
    listo = 1;
}

static void fft(float *re, float *im) {
    for (int i = 1, j = 0; i < NF; i++) {
        int b = NF >> 1;
        for (; j & b; b >>= 1) j ^= b;
        j ^= b;
        if (i < j) { float t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
    }
    for (int n = 2; n <= NF; n <<= 1) {
        int m = n / 2, s = NF / n;
        for (int i = 0; i < NF; i += n)
            for (int k = 0; k < m; k++) {
                float c = cosenos[k * s], d = senos[k * s], *a = re + i + k, *b = im + i + k;
                float x = a[m] * c - b[m] * d, y = a[m] * d + b[m] * c;
                a[m] = a[0] - x; b[m] = b[0] - y; a[0] += x; b[0] += y;
            }
    }
}

int tf_mel_cuadros(int n) { return n / SALTO + 1; }

/* pcm: 16 kHz, un canal, de -1 a 1. sale: TF_BANDAS filas de tf_mel_cuadros(n) valores. */
int tf_mel(const float *pcm, int n, float *sale) {
    preparar();
    int T = tf_mel_cuadros(n);
    if (n <= 0) return 0;
    float re[NF], im[NF], pot[BINES];
    for (int t = 0; t < T; t++) {
        int i0 = t * SALTO - NF / 2;                         /* cada ventana centrada en su momento */
        for (int i = 0; i < NF; i++) {
            int j = i0 + i;
            float v = j >= 0 && j < n ? pcm[j] - (j > 0 ? 0.97f * pcm[j - 1] : 0.0f) : 0.0f;
            re[i] = v * ventana[i];
            im[i] = 0;
        }
        fft(re, im);
        for (int k = 0; k < BINES; k++) pot[k] = re[k] * re[k] + im[k] * im[k];
        for (int b = 0; b < TF_BANDAS; b++) {
            float s = 0;
            for (int k = desde[b]; k < hasta[b]; k++) s += banda[b][k] * pot[k];
            sale[(size_t)b * T + t] = logf(s + 5.9604645e-8f);
        }
    }
    for (int b = 0; b < TF_BANDAS; b++) {
        float *f = sale + (size_t)b * T;
        double m = 0, v = 0;
        for (int t = 0; t < T; t++) m += f[t];
        m /= T;
        for (int t = 0; t < T; t++) v += (f[t] - m) * (f[t] - m);
        float d = (float)(sqrt(v / (T > 1 ? T - 1 : 1)) + 1e-5), mm = (float)m;
        for (int t = 0; t < T; t++) f[t] = (f[t] - mm) / d;
    }
    return T;
}

/* Volumen (raíz de la media de cuadrados) de cada tramo de «paso» muestras: sirve para saber dónde se guardó silencio. */
int tf_volumen(const float *pcm, int n, int paso, float *sale) {
    int m = n / paso;
    for (int i = 0; i < m; i++) {
        double s = 0;
        for (int j = i * paso; j < (i + 1) * paso; j++) s += pcm[j] * pcm[j];
        sale[i] = (float)sqrt(s / paso);
    }
    return m;
}

/* ------------------------------------------------------------------ cambio de frecuencia
 * Seno cardinal con ventana de Blackman: quita lo que no cabe en la nueva frecuencia antes de tomar las muestras. La
 * salida k está en la posición p0 + k * paso de la entrada; quien llama deja [tf_remuestrear_orilla] muestras a cada lado. */
#define CRUCES 16
#define FINO 512
static float nucleo[CRUCES * FINO + 2];
static volatile int nucleo_listo = 0;

static void preparar_nucleo(void) {
    if (nucleo_listo) return;
    for (int i = 0; i <= CRUCES * FINO + 1; i++) {
        double t = (double)i / FINO, u = t / CRUCES;
        double v = u >= 1 ? 0 : 0.42 + 0.5 * cos(M_PI * u) + 0.08 * cos(2 * M_PI * u);
        nucleo[i] = (float)(v * (i == 0 ? 1.0 : sin(M_PI * t) / (M_PI * t)));
    }
    __sync_synchronize();
    nucleo_listo = 1;
}

static double corte(double paso) { return (paso > 1 ? 1 / paso : 1) * 0.94; }
int tf_remuestrear_orilla(double paso) { return (int)ceil(CRUCES / corte(paso)) + 1; }

void tf_remuestrear(const float *x, int n, double p0, double paso, float *y, int m) {
    preparar_nucleo();
    double fc = corte(paso);
    int orilla = tf_remuestrear_orilla(paso);
    for (int k = 0; k < m; k++) {
        double p = p0 + k * paso;
        int c = (int)floor(p), a = c - orilla + 1, b = c + orilla;
        if (a < 0) a = 0;
        if (b > n - 1) b = n - 1;
        float s = 0;
        for (int i = a; i <= b; i++) {
            float t = (float)(fabs(i - p) * fc * FINO);
            int j = (int)t;
            if (j >= CRUCES * FINO) continue;
            s += x[i] * (nucleo[j] + (nucleo[j + 1] - nucleo[j]) * (t - j));
        }
        y[k] = (float)(s * fc);
    }
}
