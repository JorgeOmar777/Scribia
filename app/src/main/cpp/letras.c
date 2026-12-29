// Lectura de letras escritas en papel: de la fotografía a la tinta, de la tinta a sus piezas y su línea central,
// y la red pequeña que dice qué signo parece cada pieza. Todo ocurre en el teléfono.
#include "letras.h"

#include <math.h>
#include <stdlib.h>
#include <string.h>

#define MIN(a, b) ((a) < (b) ? (a) : (b))
#define MAX(a, b) ((a) > (b) ? (a) : (b))

// ------------------------------------------------------------------ distancia
// Distancia euclidiana exacta de cada punto marcado al punto sin marcar más cercano (Felzenszwalb y Huttenlocher).
static void parabolas(const float *f, int n, float *d, int *v, float *z) {
    int k = 0;
    v[0] = 0; z[0] = -1e20f; z[1] = 1e20f;
    for (int q = 1; q < n; q++) {
        float s;
        for (;;) {
            int p = v[k];
            s = ((f[q] + (float) q * q) - (f[p] + (float) p * p)) / (2.f * (q - p));
            if (s > z[k] || k == 0) break;
            k--;
        }
        if (s <= z[k]) { v[k] = q; z[k + 1] = 1e20f; }          // k == 0 y la nueva tapa por completo a la primera
        else { k++; v[k] = q; z[k] = s; z[k + 1] = 1e20f; }
    }
    k = 0;
    for (int q = 0; q < n; q++) {
        while (z[k + 1] < q) k++;
        float t = (float) (q - v[k]);
        d[q] = t * t + f[v[k]];
    }
}

int tf_distancia(const uint8_t *m, int w, int h, float *d) {
    int n = MAX(w, h);
    float *f = malloc(sizeof(float) * n * 3 + sizeof(float) * 2);
    int *v = malloc(sizeof(int) * n);
    if (!f || !v) { free(f); free(v); return -1; }
    float *g = f + n, *z = f + 2 * n;
    // fuera de la imagen no hay tinta: el borde cuenta como fondo a un punto de distancia
    for (int x = 0; x < w; x++) {
        int hasta = 0;
        for (int y = 0; y < h; y++) { hasta = m[(size_t) y * w + x] ? hasta + 1 : 0; d[(size_t) y * w + x] = (float) hasta; }
        hasta = 0;
        for (int y = h - 1; y >= 0; y--) { hasta = m[(size_t) y * w + x] ? hasta + 1 : 0; if (hasta < d[(size_t) y * w + x]) d[(size_t) y * w + x] = (float) hasta; }
    }
    for (int y = 0; y < h; y++) {
        float *r = d + (size_t) y * w;
        for (int x = 0; x < w; x++) f[x] = r[x] * r[x];
        parabolas(f, w, g, v, z);
        for (int x = 0; x < w; x++) { float b = (float) MIN(x + 1, w - x); r[x] = sqrtf(MIN(g[x], b * b)); }
    }
    free(f); free(v);
    return 0;
}

// ------------------------------------------------------------------ línea central
// Adelgazamiento de Zhang y Suen, hasta que ya no cambia nada. Los bordes de la imagen no se tocan: dejar un margen.
int tf_esqueleto(uint8_t *m, int w, int h) {
    size_t n = (size_t) w * h;
    uint32_t *lista = malloc(sizeof(uint32_t) * n);
    uint32_t *quita = malloc(sizeof(uint32_t) * n);
    if (!lista || !quita) { free(lista); free(quita); return -1; }
    size_t c = 0;
    for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) if (m[(size_t) y * w + x]) lista[c++] = (uint32_t) ((size_t) y * w + x);
    int cambia = 1;
    while (cambia) {
        cambia = 0;
        for (int paso = 0; paso < 2; paso++) {
            size_t q = 0;
            for (size_t i = 0; i < c; i++) {
                const uint8_t *p = m + lista[i];
                int a = p[-w] != 0, b = p[-w + 1] != 0, cc = p[1] != 0, d = p[w + 1] != 0, e = p[w] != 0, f = p[w - 1] != 0, g = p[-1] != 0, hh = p[-w - 1] != 0;
                int s = a + b + cc + d + e + f + g + hh;
                if (s < 2 || s > 6) continue;
                int t = (!a && b) + (!b && cc) + (!cc && d) + (!d && e) + (!e && f) + (!f && g) + (!g && hh) + (!hh && a);
                if (t != 1) continue;
                if (paso == 0 ? (a && cc && e) || (cc && e && g) : (a && cc && g) || (a && e && g)) continue;
                quita[q++] = lista[i];
            }
            if (!q) continue;
            cambia = 1;
            for (size_t i = 0; i < q; i++) m[quita[i]] = 0;
            size_t k = 0;
            for (size_t i = 0; i < c; i++) if (m[lista[i]]) lista[k++] = lista[i];
            c = k;
        }
    }
    // las esquinas de escalera sobran: sin ellas la línea mide un solo punto de ancho en todas partes
    size_t k = 0;
    for (size_t i = 0; i < c; i++) {
        uint8_t *p = m + lista[i];
        int a = p[-w] != 0, b = p[-w + 1] != 0, cc = p[1] != 0, d = p[w + 1] != 0, e = p[w] != 0, f = p[w - 1] != 0, g = p[-1] != 0, hh = p[-w - 1] != 0;
        int sobra = (a && ((cc && !b && !f && (!g || !e)) || (g && !hh && !d && (!e || !cc)))) || (e && ((cc && !d && !hh && (!g || !a)) || (g && !f && !b && (!a || !cc))));
        if (sobra) *p = 0; else lista[k++] = lista[i];
    }
    c = k;
    free(lista); free(quita);
    return (int) c;
}

// ------------------------------------------------------------------ piezas
static int32_t raiz(int32_t *p, int32_t i) { while (p[i] != i) { p[i] = p[p[i]]; i = p[i]; } return i; }

// Manchas unidas por cualquiera de sus ocho lados. cajas: x0, y0, x1, y1 (sin incluir) y área de cada una.
int tf_piezas(const uint8_t *m, int w, int h, int32_t *et, int32_t *cajas, int max) {
    int32_t cap = 1024, n = 1;
    int32_t *p = malloc(sizeof(int32_t) * cap);
    if (!p) return -1;
    p[0] = 0;
    for (int y = 0; y < h; y++) {
        const uint8_t *r = m + (size_t) y * w;
        int32_t *e = et + (size_t) y * w;
        for (int x = 0; x < w; x++) {
            if (!r[x]) { e[x] = 0; continue; }
            int32_t v = 0;
            int32_t cerca[4] = {x ? e[x - 1] : 0, y && x ? e[x - w - 1] : 0, y ? e[x - w] : 0, y && x < w - 1 ? e[x - w + 1] : 0};
            for (int k = 0; k < 4; k++) if (cerca[k]) {
                int32_t a = raiz(p, cerca[k]);
                if (!v) v = a;
                else if (a != v) { if (a < v) { p[v] = a; v = a; } else p[a] = v; }
            }
            if (!v) {
                if (n == cap) { cap *= 2; int32_t *q = realloc(p, sizeof(int32_t) * cap); if (!q) { free(p); return -1; } p = q; }
                p[n] = n; v = n++;
            }
            e[x] = v;
        }
    }
    int32_t *num = calloc(n, sizeof(int32_t));
    if (!num) { free(p); return -1; }
    int32_t c = 0;
    for (int y = 0; y < h; y++) {
        int32_t *e = et + (size_t) y * w;
        for (int x = 0; x < w; x++) if (e[x]) {
            int32_t a = raiz(p, e[x]);
            if (!num[a]) {
                num[a] = ++c;
                if (c <= max) { int32_t *b = cajas + (c - 1) * 5; b[0] = x; b[1] = y; b[2] = x + 1; b[3] = y + 1; b[4] = 0; }
            }
            int32_t k = num[a];
            e[x] = k;
            if (k <= max) { int32_t *b = cajas + (k - 1) * 5; b[0] = MIN(b[0], x); b[2] = MAX(b[2], x + 1); b[3] = y + 1; b[4]++; }
        }
    }
    free(num); free(p);
    return c;
}

// ------------------------------------------------------------------ tinta de una fotografía
static int cmp_u8_hist(const int *his, int total, float parte) { int s = 0, meta = (int) (total * parte); for (int i = 0; i < 256; i++) { s += his[i]; if (s > meta) return i; } return 255; }

// Oscuridad respecto al papel que rodea a cada punto, sin sombras: 0 = papel, 255 = negro. celda: lado con el que se mide el papel.
int tf_oscuro(const uint8_t *g, int w, int h, int celda, uint8_t *o) {
    int cw = (w + celda - 1) / celda, ch = (h + celda - 1) / celda;
    float *a = malloc(sizeof(float) * cw * ch), *b = malloc(sizeof(float) * cw * ch);
    if (!a || !b) { free(a); free(b); return -1; }
    // el papel de una celda es su parte clara; donde todo es letra manda lo de alrededor
    for (int j = 0; j < ch; j++) for (int i = 0; i < cw; i++) {
        int his[256] = {0}, t = 0;
        for (int y = j * celda; y < MIN(h, (j + 1) * celda); y += 2) for (int x = i * celda; x < MIN(w, (i + 1) * celda); x += 2) { his[g[(size_t) y * w + x]]++; t++; }
        a[j * cw + i] = (float) cmp_u8_hist(his, t, 0.85f);
    }
    for (int vuelta = 0; vuelta < 2; vuelta++) {                 // el máximo de alrededor quita las manchas y el promedio lo suaviza
        for (int j = 0; j < ch; j++) for (int i = 0; i < cw; i++) {
            float m = 0, s = 0; int n = 0;
            for (int y = MAX(0, j - 1); y <= MIN(ch - 1, j + 1); y++) for (int x = MAX(0, i - 1); x <= MIN(cw - 1, i + 1); x++) { float v = a[y * cw + x]; m = MAX(m, v); s += v; n++; }
            b[j * cw + i] = vuelta ? s / n : 0.5f * m + 0.5f * s / n;
        }
        memcpy(a, b, sizeof(float) * cw * ch);
    }
    for (int y = 0; y < h; y++) {
        float fy = (y + 0.5f) / celda - 0.5f; int j = (int) floorf(fy); fy -= j;
        int j0 = MIN(MAX(j, 0), ch - 1), j1 = MIN(MAX(j + 1, 0), ch - 1);
        for (int x = 0; x < w; x++) {
            float fx = (x + 0.5f) / celda - 0.5f; int i = (int) floorf(fx); fx -= i;
            int i0 = MIN(MAX(i, 0), cw - 1), i1 = MIN(MAX(i + 1, 0), cw - 1);
            float p = (a[j0 * cw + i0] * (1 - fx) + a[j0 * cw + i1] * fx) * (1 - fy) + (a[j1 * cw + i0] * (1 - fx) + a[j1 * cw + i1] * fx) * fy;
            float v = 1.f - g[(size_t) y * w + x] / MAX(p, 24.f);
            o[(size_t) y * w + x] = (uint8_t) (MIN(MAX(v, 0.f), 1.f) * 255.f + 0.5f);
        }
    }
    free(a); free(b);
    return 0;
}

// Mínimo y luego máximo a lo largo de una recta con pendiente: lo que queda son las rayas largas del cuaderno.
static void abrir_linea(const uint8_t *s, int w, int h, int largo, float pend, uint8_t *m, uint8_t *t1, uint8_t *t2, int16_t *corr) {
    int medio = largo / 2;
    for (int x = 0; x < w; x++) corr[x] = (int16_t) lroundf(pend * (x - w / 2.f));
    // la imagen se endereza por columnas, se abre por renglones con ventanas que se doblan y se regresa
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int q = y + corr[x]; t1[(size_t) y * w + x] = q < 0 || q >= h ? 0 : s[(size_t) q * w + x]; }
    for (int op = 0; op < 2; op++) {
        for (int y = 0; y < h; y++) {
            uint8_t *r = t1 + (size_t) y * w, *z = t2 + (size_t) y * w;
            memcpy(z, r, w);
            int k = 1;
            while (k * 2 <= largo) {                             // ventana de tamaño 2k a partir de dos de tamaño k
                for (int x = 0; x + k < w; x++) z[x] = op ? MAX(z[x], z[x + k]) : MIN(z[x], z[x + k]);
                if (!op) for (int x = w - k; x < w; x++) z[x] = 0;
                k *= 2;
            }
            int d = largo - k;
            if (d > 0) for (int x = 0; x + d < w; x++) z[x] = op ? MAX(z[x], z[x + d]) : MIN(z[x], z[x + d]);
            // la ventana empieza en x: se centra. Al volver, el máximo mira hacia el otro lado
            int corre = op ? largo - 1 - medio : medio;
            for (int x = 0; x < w; x++) { int q = x - corre; r[x] = q < 0 || q >= w ? 0 : z[q]; }
        }
    }
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { int q = y - corr[x]; uint8_t v = q < 0 || q >= h ? 0 : t1[(size_t) q * w + x]; uint8_t *p = m + (size_t) y * w + x; if (v > *p) *p = v; }
}

// Quita las rayas o cuadros impresos. o: oscuridad (se modifica). horizontales y verticales: largo mínimo de una raya, o 0.
int tf_sin_rayas(uint8_t *o, int w, int h, int horizontales, int verticales) {
    size_t n = (size_t) w * h;
    uint8_t *m = calloc(n, 1), *a = malloc(n), *b = malloc(n), *t = NULL, *u = NULL;
    int16_t *c = malloc(sizeof(int16_t) * MAX(w, h));
    int mal = !m || !a || !b || !c;
    if (!mal && horizontales > 8) for (int k = -4; k <= 4; k++) abrir_linea(o, w, h, horizontales, k * 0.012f, m, a, b, c);
    if (!mal && verticales > 8) {
        t = malloc(n); u = calloc(n, 1);
        mal = !t || !u;
        if (!mal) {
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) t[(size_t) x * h + y] = o[(size_t) y * w + x];
            for (int k = -4; k <= 4; k++) abrir_linea(t, h, w, verticales, k * 0.012f, u, a, b, c);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { uint8_t v = u[(size_t) x * h + y]; if (v > m[(size_t) y * w + x]) m[(size_t) y * w + x] = v; }
        }
    }
    if (!mal) for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
        // la orilla de una raya es menos oscura que su centro: se quita también un punto a cada lado
        int v = 0;
        for (int j = MAX(0, y - 1); j <= MIN(h - 1, y + 1); j++) for (int i = MAX(0, x - 1); i <= MIN(w - 1, x + 1); i++) v = MAX(v, m[(size_t) j * w + i]);
        size_t i = (size_t) y * w + x;
        int q = v > 10 ? (int) o[i] - v * 5 / 4 : o[i];
        a[i] = (uint8_t) MAX(q, 0);
    }
    if (!mal) memcpy(o, a, n);
    free(m); free(a); free(b); free(c); free(t); free(u);
    return mal ? -1 : 0;
}

// Tinta segura y, pegada a ella, la más tenue. Devuelve cuántos puntos quedaron.
int tf_marcar(const uint8_t *o, int w, int h, int fuerte, int suave, uint8_t *m) {
    size_t n = (size_t) w * h, c = 0;
    uint32_t *pila = malloc(sizeof(uint32_t) * n);
    if (!pila) return -1;
    memset(m, 0, n);
    size_t alto = 0;
    for (size_t i = 0; i < n; i++) if (o[i] >= fuerte) { m[i] = 1; pila[alto++] = (uint32_t) i; }
    while (alto) {
        uint32_t i = pila[--alto]; int x = (int) (i % w), y = (int) (i / w); c++;
        for (int j = MAX(0, y - 1); j <= MIN(h - 1, y + 1); j++) for (int k = MAX(0, x - 1); k <= MIN(w - 1, x + 1); k++) {
            size_t q = (size_t) j * w + k;
            if (!m[q] && o[q] >= suave) { m[q] = 1; pila[alto++] = (uint32_t) q; }
        }
    }
    free(pila);
    return (int) c;
}

// ------------------------------------------------------------------ cada candidato a letra, en su cuadro
// Junta las piezas que forman un candidato y las dibuja en un cuadro de lado puntos, ocupando util de ellos por su lado mayor.
// cajas: x0, y0, x1, y1. ids: las piezas de cada candidato, seguidas; cuantas dice cuántas tiene cada uno. lleno: la oscuridad que cuenta como tinta completa.
int tf_recortes(const uint8_t *o, const int32_t *et, int w, int h, int n, const int32_t *cajas, const int32_t *cuantas, const int32_t *ids, int lleno, int lado, int util, uint8_t *sale) {
    int hay = 0;
    for (int i = 0; i < n; i++) { const int32_t *c = cajas + i * 4; if (c[0] < 0 || c[1] < 0 || c[2] > w || c[3] > h || c[2] <= c[0] || c[3] <= c[1]) return -2; hay = MAX(hay, (c[2] - c[0] + 1) * (c[3] - c[1] + 1)); }
    float *s = malloc(sizeof(float) * (hay + 1));
    if (!s) return -1;
    float k = 255.f / MAX(lleno, 1);
    for (int i = 0; i < n; i++) {
        const int32_t *c = cajas + i * 4; int a = c[2] - c[0], b = c[3] - c[1], p = a + 1;
        // sumas acumuladas de la tinta de estas piezas: el promedio de cualquier rectángulo sale de cuatro valores
        for (int x = 0; x <= a; x++) s[x] = 0;
        for (int y = 0; y < b; y++) {
            const uint8_t *r = o + (size_t) (c[1] + y) * w + c[0]; const int32_t *e = et + (size_t) (c[1] + y) * w + c[0];
            float fila = 0, *t = s + (size_t) (y + 1) * p; t[0] = 0;
            for (int x = 0; x < a; x++) {
                int mia = 0;
                if (e[x]) for (int j = 0; j < cuantas[i]; j++) if (ids[j] == e[x]) { mia = 1; break; }
                if (mia) fila += MIN(r[x] * k, 255.f);
                t[x + 1] = t[x + 1 - p] + fila;
            }
        }
        float z = (float) MAX(a, b) / util, x0 = (a - z * lado) / 2, y0 = (b - z * lado) / 2;
        uint8_t *d = sale + (size_t) i * lado * lado;
        for (int y = 0; y < lado; y++) for (int x = 0; x < lado; x++) {
            float u0 = x0 + x * z, u1 = u0 + z, v0 = y0 + y * z, v1 = v0 + z, q[4]; float us[2] = {u0, u1}, vs[2] = {v0, v1};
            if (u1 <= 0 || v1 <= 0 || u0 >= a || v0 >= b) { d[y * lado + x] = 0; continue; }
            for (int m = 0; m < 4; m++) {
                float u = MIN(MAX(us[m & 1], 0.f), (float) a), v = MIN(MAX(vs[m >> 1], 0.f), (float) b);
                int iu = MIN((int) u, a - 1), iv = MIN((int) v, b - 1); float fu = u - iu, fv = v - iv; const float *t = s + (size_t) iv * p + iu;
                q[m] = (t[0] * (1 - fu) + t[1] * fu) * (1 - fv) + (t[p] * (1 - fu) + t[p + 1] * fu) * fv;
            }
            float v = (q[3] - q[2] - q[1] + q[0]) / (z * z);
            d[y * lado + x] = (uint8_t) MIN(MAX(v + 0.5f, 0.f), 255.f);
        }
        ids += cuantas[i];
    }
    free(s);
    return 0;
}

// ------------------------------------------------------------------ la red
// Capas 3x3 con relleno, ReLU y agrupaciones de 2x2; al final dos capas densas. Pesos seguidos en un solo arreglo:
//   por cada capa de convolución: pesos [salida][entrada][3][3] y sesgos [salida]; por cada densa: [salida][entrada] y [salida].
// forma: lado, número de convoluciones, y por cada una: canales y si después se agrupa; luego oculta y clases.
static void conv(const float *x, int c, int l, const float *p, const float *b, int s, float *y) {
    int q = l + 2;
    for (int o = 0; o < s; o++) {
        float *r = y + (size_t) o * l * l;
        for (int i = 0; i < l * l; i++) r[i] = b[o];
        for (int e = 0; e < c; e++) {
            const float *k = p + ((size_t) o * c + e) * 9, *z = x + (size_t) e * q * q;
            for (int j = 0; j < l; j++) {
                const float *a0 = z + (size_t) j * q, *a1 = a0 + q, *a2 = a1 + q; float *d = r + (size_t) j * l;
                for (int i = 0; i < l; i++) d[i] += k[0] * a0[i] + k[1] * a0[i + 1] + k[2] * a0[i + 2] + k[3] * a1[i] + k[4] * a1[i + 1] + k[5] * a1[i + 2] + k[6] * a2[i] + k[7] * a2[i + 1] + k[8] * a2[i + 2];
            }
        }
        for (int i = 0; i < l * l; i++) r[i] = r[i] > 0 ? r[i] : 0;
    }
}

static void densa(const float *x, int e, const float *p, int s, float *y) {
    const float *b = p + (size_t) e * s;
    for (int o = 0; o < s; o++) {
        const float *k = p + (size_t) o * e; float t[8] = {0}, v = b[o]; int i = 0;
        for (; i + 8 <= e; i += 8) for (int j = 0; j < 8; j++) t[j] += k[i + j] * x[i + j];
        for (; i < e; i++) v += k[i] * x[i];
        for (int j = 0; j < 8; j++) v += t[j];
        y[o] = v;
    }
}

int tf_red(const float *p, const int32_t *forma, const uint8_t *img, int n, float *sale) {
    int lado = forma[0], capas = forma[1], oculta = forma[2 + capas * 2], clases = forma[3 + capas * 2];
    int mayor = 1, l = lado, c = 1;
    for (int k = 0; k < capas; k++) { int s = forma[2 + k * 2]; mayor = MAX(mayor, MAX(c, s) * (l + 2) * (l + 2)); c = s; if (forma[3 + k * 2]) l /= 2; }
    float *a = malloc(sizeof(float) * mayor), *b = malloc(sizeof(float) * mayor), *h = malloc(sizeof(float) * oculta);
    if (!a || !b || !h) { free(a); free(b); free(h); return -1; }
    for (int i = 0; i < n; i++) {
        const uint8_t *g = img + (size_t) i * lado * lado; const float *w = p;
        l = lado; c = 1;
        memset(a, 0, sizeof(float) * (l + 2) * (l + 2));
        for (int y = 0; y < l; y++) for (int x = 0; x < l; x++) a[(size_t) (y + 1) * (l + 2) + x + 1] = g[y * l + x] / 255.f;
        for (int k = 0; k < capas; k++) {
            int s = forma[2 + k * 2], junta = forma[3 + k * 2];
            conv(a, c, l, w, w + (size_t) s * c * 9, s, b);
            w += (size_t) s * c * 9 + s; c = s;
            int m = junta ? l / 2 : l, q = k == capas - 1 ? m : m + 2, o = k == capas - 1 ? 0 : 1;      // la última pasa sin orilla a las densas
            memset(a, 0, sizeof(float) * c * q * q);
            for (int e = 0; e < c; e++) {
                const float *z = b + (size_t) e * l * l; float *d = a + (size_t) e * q * q;
                for (int y = 0; y < m; y++) for (int x = 0; x < m; x++) {
                    float v;
                    if (junta) { const float *t = z + (size_t) (2 * y) * l + 2 * x; v = MAX(MAX(t[0], t[1]), MAX(t[l], t[l + 1])); } else v = z[(size_t) y * l + x];
                    d[(size_t) (y + o) * q + x + o] = v;
                }
            }
            l = m;
        }
        int e = c * l * l;
        densa(a, e, w, oculta, h);
        for (int j = 0; j < oculta; j++) h[j] = h[j] > 0 ? h[j] : 0;
        densa(h, oculta, w + (size_t) e * oculta + oculta, clases, sale + (size_t) i * clases);
    }
    free(a); free(b); free(h);
    return 0;
}
