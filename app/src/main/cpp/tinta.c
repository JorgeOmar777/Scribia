/*
 * Grafito y tintas sobre papel. Es la parte del motor que toca cada píxel, y la usan por igual las hojas
 * generadas (Python, tinta.py) y lo que se escribe con el dedo o con lápiz (Kotlin, Nativo.kt): así un
 * trazo se ve idéntico mientras se hace, al guardarlo y al exportarlo.
 *
 * Un trazo es una lista de puntos (x, y, presión, grosor). Primero se calcula con cuánta presión tocó la
 * punta cada píxel; después se compara esa presión con el relieve del papel (grafito) o se carga de color
 * parejo (tinta). Todo depende de la posición en la hoja y de la semilla: pintar una zona da lo mismo que
 * recortarla de la hoja completa.
 */
#include <math.h>
#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "tinta.h"

#define LADO 1024
#define MASC (LADO - 1)
#define LUT 1024

static float *papel[4];            /* diente (0..1), fino, medio, amplio (media 0, desviación 1) */
static float *vetas;               /* 256 x 256 */
static volatile int hay_papel = 0;

static inline float acota(float v, float a, float b) { return v < a ? a : (v > b ? b : v); }
static inline int mini(int a, int b) { return a < b ? a : b; }
static inline int maxi(int a, int b) { return a > b ? a : b; }

int tf_listo(void) { return hay_papel; }

/* Relieve del papel y rayitas de la punta; las prepara el motor una sola vez y aquí se copian. */
int tf_papel(const float *diente, const float *fino, const float *medio, const float *amplio, const float *rayitas) {
    if (hay_papel) return 1;
    const float *de[4] = {diente, fino, medio, amplio};
    for (int k = 0; k < 4; k++) {
        float *c = (float *)malloc(sizeof(float) * LADO * LADO);
        if (!c) return 0;
        memcpy(c, de[k], sizeof(float) * LADO * LADO);
        papel[k] = c;
    }
    float *v = (float *)malloc(sizeof(float) * 256 * 256);
    if (!v) return 0;
    memcpy(v, rayitas, sizeof(float) * 256 * 256);
    vetas = v;
    __sync_synchronize();
    hay_papel = 1;
    return 1;
}

const float *tf_papel_capa(int k) { return hay_papel && k >= 0 && k < 4 ? papel[k] : (hay_papel && k == 4 ? vetas : NULL); }

/* ------------------------------------------------------------------ contacto de la punta */

/*
 * Un tramo recto de a hacia b, con presión y grosor que cambian a lo largo. (gx, gy) es el píxel de la hoja
 * que ocupa la esquina de P: las cuentas se hacen en la hoja, y así una zona sale idéntica a la hoja completa.
 */
static void tramo(float *P, int W, int H, int gx, int gy, float ax, float ay, float bx, float by, float pa, float pb, float ra, float rb,
                  float rec0, float vt, const float *perfil_borde, float veta, float bisel, int *caja) {
    float r1 = ra > rb ? ra : rb;
    if (r1 <= 0.01f) return;
    float x0f = (ax < bx ? ax : bx) - r1, x1f = (ax > bx ? ax : bx) + r1;
    float y0f = (ay < by ? ay : by) - r1, y1f = (ay > by ? ay : by) + r1;
    if (x1f < gx || y1f < gy || x0f > gx + W || y0f > gy + H) return;
    int x0 = maxi(gx, (int)floorf(x0f - 0.5f)), x1 = mini(gx + W, (int)ceilf(x1f + 0.5f));
    int y0 = maxi(gy, (int)floorf(y0f - 0.5f)), y1 = mini(gy + H, (int)ceilf(y1f + 0.5f));
    if (x0 >= x1 || y0 >= y1) return;
    float dx = bx - ax, dy = by - ay;
    float L = sqrtf(dx * dx + dy * dy);
    if (L < 1e-3f) L = 1e-3f;
    float ux = dx / L, uy = dy / L, iL = 1.0f / L;
    for (int y = y0; y < y1; y++) {
        float py = y + 0.5f - ay;
        float *fila = P + (ptrdiff_t)(y - gy) * W - gx;
        for (int x = x0; x < x1; x++) {
            float px = x + 0.5f - ax;
            float av = acota(px * ux + py * uy, 0.0f, L);
            float ex = px - av * ux, ey = py - av * uy;
            float f = av * iL;
            float r = ra + f * (rb - ra);
            float d2 = ex * ex + ey * ey;
            if (d2 >= r * r) continue;
            float u2 = d2 / (r * r) * LUT;
            int i = (int)u2;
            float q = u2 - i;
            float v = (pa + f * (pb - pa)) * (perfil_borde[i] + q * (perfil_borde[i + 1] - perfil_borde[i]));
            if (bisel != 0.0f) v *= 1.0f + bisel * ((ex * 0.55f + ey * 0.83f) / r);
            if (veta != 0.0f) {
                int a1 = ((int)((py * ux - px * uy) * 2.1f + vt)) & 255;
                int a2 = ((int)((rec0 + av) * 0.45f)) & 255;
                v *= 1.0f + veta * vetas[a1 * 256 + a2];
            }
            if (v > fila[x]) fila[x] = v;
        }
    }
    if (caja) {
        if (x0 - gx < caja[0]) caja[0] = x0 - gx;
        if (y0 - gy < caja[1]) caja[1] = y0 - gy;
        if (x1 - gx > caja[2]) caja[2] = x1 - gx;
        if (y1 - gy > caja[3]) caja[3] = y1 - gy;
    }
}

static void tabla_borde(float *t, float borde) {
    for (int i = 0; i <= LUT; i++) t[i] = 1.0f - powf(i / (float)LUT, borde * 0.5f);
    t[LUT + 1] = 0.0f;
}

/*
 * Suma un trazo al mapa de presión P, cuya esquina es el píxel (gx, gy). Los puntos vienen en medidas de la
 * hoja; k, tx y ty los llevan a píxeles. El recorrido se reparte en pasos iguales de 2.2 px.
 */
static void trazo(float *P, int W, int H, int gx, int gy, const float *p, int n, float k, float tx, float ty, float radio,
                  int semilla, const float *borde, float veta, float bisel, int *caja) {
    if (n <= 0) return;
    float vt = (float)(((long long)semilla * 31) % 251), s0 = (float)(semilla % 997);
    float ax = p[0] * k + tx, ay = p[1] * k + ty;
    if (n == 1) {
        tramo(P, W, H, gx, gy, ax, ay, ax + 0.01f, ay, p[2], p[2], p[3] * radio, p[3] * radio, s0, vt, borde, veta, bisel, caja);
        return;
    }
    double total = 0;
    float x = ax, y = ay;
    for (int i = 1; i < n; i++) {
        float bx = p[i * 4] * k + tx, by = p[i * 4 + 1] * k + ty;
        total += hypotf(bx - x, by - y);
        x = bx; y = by;
    }
    if (total < 1e-4) {
        tramo(P, W, H, gx, gy, ax, ay, ax + 0.01f, ay, p[2], p[2], p[3] * radio, p[3] * radio, s0, vt, borde, veta, bisel, caja);
        return;
    }
    int m = maxi(2, (int)ceil(total / 2.2) + 1);
    double paso = total / (m - 1);
    float qx = ax, qy = ay, qp = p[2], qg = p[3];
    int i = 0;
    double acum = 0;                        /* recorrido hasta el punto i */
    float cx = ax, cy = ay, dx = p[4] * k + tx, dy = p[5] * k + ty;
    double tr = hypotf(dx - cx, dy - cy);   /* largo del tramo i -> i+1 */
    for (int j = 1; j < m; j++) {
        double u = j == m - 1 ? total : j * paso;
        while (i < n - 2 && acum + tr < u) {
            acum += tr;
            i++;
            cx = dx; cy = dy;
            dx = p[(i + 1) * 4] * k + tx; dy = p[(i + 1) * 4 + 1] * k + ty;
            tr = hypotf(dx - cx, dy - cy);
        }
        float f = tr > 1e-9 ? (float)((u - acum) / tr) : 1.0f;
        f = acota(f, 0.0f, 1.0f);
        const float *a = p + i * 4, *b = a + 4;
        float rx = cx + f * (dx - cx), ry = cy + f * (dy - cy);
        float rp = a[2] + f * (b[2] - a[2]), rg = a[3] + f * (b[3] - a[3]);
        tramo(P, W, H, gx, gy, qx, qy, rx, ry, qp, rp, qg * radio, rg * radio, (float)((j - 1) * paso) + s0, vt, borde, veta, bisel, caja);
        qx = rx; qy = ry; qp = rp; qg = rg;
    }
}

/*
 * Un trazo hecho a mano se suma punto por punto, tal como llega de la pantalla. Lo usan el trazo que se está
 * haciendo y el que se vuelve a pintar después, así que al levantar el lápiz nada cambia de aspecto.
 */
typedef struct { float x, y, p, g, s; int hay; } Mano;

static void a_mano(Mano *u, float *P, int W, int H, int gx, int gy, const float *q, int n, float k, float tx, float ty, float radio,
                   int semilla, const float *borde, float veta, float bisel, int *caja) {
    float vt = (float)(((long long)semilla * 31) % 251), s0 = (float)(semilla % 997);
    for (int i = 0; i < n; i++, q += 4) {
        float x = q[0] * k + tx, y = q[1] * k + ty;
        if (!u->hay) {
            tramo(P, W, H, gx, gy, x, y, x + 0.01f, y, q[2], q[2], q[3] * radio, q[3] * radio, u->s + s0, vt, borde, veta, bisel, caja);
            u->hay = 1;
        } else {
            float d = hypotf(x - u->x, y - u->y);
            int m = maxi(1, (int)ceilf(d / 2.2f));
            float ax = u->x, ay = u->y, ap = u->p, ag = u->g;
            for (int j = 1; j <= m; j++) {
                float t = j / (float)m, bx = u->x + t * (x - u->x), by = u->y + t * (y - u->y);
                float bp = u->p + t * (q[2] - u->p), bg = u->g + t * (q[3] - u->g);
                tramo(P, W, H, gx, gy, ax, ay, bx, by, ap, bp, ag * radio, bg * radio, u->s + s0, vt, borde, veta, bisel, caja);
                u->s += d / m;
                ax = bx; ay = by; ap = bp; ag = bg;
            }
        }
        u->x = x; u->y = y; u->p = q[2]; u->g = q[3];
    }
}

/* ------------------------------------------------------------------ material */

typedef struct { int fila0, col0, voltea_f, voltea_c; } Lugar;

static Lugar lugar(uint32_t semilla, int ox, int oy) {
    uint32_t h = semilla * 2654435761u;
    Lugar l = {(int)(h % LADO), (int)((h >> 12) % LADO), (int)(h & 1), (int)(h & 2)};
    l.fila0 += oy;
    l.col0 += ox;
    return l;
}
static inline const float *fila_de(const float *c, Lugar l, int y) {
    int f = (l.fila0 + y) & MASC;
    return c + (size_t)(l.voltea_f ? MASC - f : f) * LADO;
}
static inline int col_de(Lugar l, int x) {
    int c = (l.col0 + x) & MASC;
    return l.voltea_c ? MASC - c : c;
}

/*
 * Desenfoque con tres promedios móviles: casi un gaussiano, y cuesta lo mismo con cualquier radio. Las sumas
 * van en enteros (16 bits de fracción): en coma flotante arrastrarían redondeos y el resultado dependería de
 * dónde empieza la zona que se pinta.
 */
static void promedio(const int32_t *a, int32_t *b, int n, int r) {
    int32_t s = 0;
    float k = 1.0f / (2 * r + 1);
    for (int i = 0; i <= r && i < n; i++) s += a[i];
    for (int i = 0; i < n; i++) {
        b[i] = (int32_t)(s * k + 0.5f);
        int sale = i - r, entra = i + r + 1;
        if (entra < n) s += a[entra];
        if (sale >= 0) s -= a[sale];
    }
}
/* por filas completas, para no saltar de línea en línea de la memoria */
static void columnas(const int32_t *a, int32_t *b, int32_t *s, int W, int H, int r) {
    float k = 1.0f / (2 * r + 1);
    memset(s, 0, sizeof(int32_t) * W);
    for (int i = 0; i <= r && i < H; i++) for (int x = 0; x < W; x++) s[x] += a[(size_t)i * W + x];
    for (int y = 0; y < H; y++) {
        int32_t *d = b + (size_t)y * W;
        for (int x = 0; x < W; x++) d[x] = (int32_t)(s[x] * k + 0.5f);
        int sale = y - r, entra = y + r + 1;
        if (entra < H) for (int x = 0; x < W; x++) s[x] += a[(size_t)entra * W + x];
        if (sale >= 0) for (int x = 0; x < W; x++) s[x] -= a[(size_t)sale * W + x];
    }
}
static int desenfocar(const float *a, float *res, int W, int H, float sigma) {
    int r = maxi(1, (int)(sqrtf(4.0f * sigma * sigma + 1.0f) / 2.0f));     /* tres pasadas de ancho 2r+1 ~ sigma */
    size_t n = (size_t)W * H;
    int32_t *u = (int32_t *)malloc(sizeof(int32_t) * (n * 2 + W * 3)), *v = u + n, *f = v + n, *g = f + W, *s = g + W;
    if (!u) return 0;
    for (int y = 0; y < H; y++) {
        const float *o = a + (size_t)y * W;
        int32_t *d = u + (size_t)y * W;
        for (int x = 0; x < W; x++) d[x] = (int32_t)(o[x] * 65536.0f);
        promedio(d, f, W, r); promedio(f, g, W, r); promedio(g, d, W, r);
    }
    columnas(u, v, s, W, H, r);
    columnas(v, u, s, W, H, r);
    columnas(u, v, s, W, H, r);
    for (size_t i = 0; i < n; i++) res[i] = v[i] * (1.0f / 65536.0f);
    free(u);
    return 1;
}

/* Mezcla leve de cada punto con los de al lado: un lente nunca separa del todo dos píxeles vecinos. */
static void optica(float *d, float *t, int W, int H) {
    const float a = 0.82f, b = 0.09f;
    for (int y = 0; y < H; y++) {
        const float *m = d + (size_t)y * W, *ar = y ? m - W : NULL, *ab = y < H - 1 ? m + W : NULL;
        float *o = t + (size_t)y * W;
        for (int x = 0; x < W; x++) o[x] = a * m[x];
        if (ar) for (int x = 0; x < W; x++) o[x] += b * ar[x];
        if (ab) for (int x = 0; x < W; x++) o[x] += b * ab[x];
    }
    for (int y = 0; y < H; y++) {
        const float *m = t + (size_t)y * W;
        float *o = d + (size_t)y * W;
        for (int x = 0; x < W; x++) o[x] = a * m[x];
        for (int x = 1; x < W; x++) o[x] += b * m[x - 1];
        for (int x = 0; x < W - 1; x++) o[x] += b * m[x + 1];
    }
}

/*
 * De la presión al material: cob (0..1) y color (tres planos seguidos por píxel, 0..255) de la región.
 * f es el perfil (ver tinta.h). ox, oy: lugar de la región en la hoja, para que el grano no se mueva.
 */
static int material(const float *P, int W, int H, int ox, int oy, const float *f, uint32_t semilla, float escala, float *cob, float *color) {
    size_t n = (size_t)W * H;
    const float *diente = papel[0], *fino = papel[1], *medio = papel[2], *amplio = papel[3];
    if (f[TF_CLASE] < 0.5f || f[TF_CLASE] > 1.5f) {         /* tinta y marcador */
        Lugar ld = lugar(semilla, ox, oy), lm = lugar(semilla + 2, ox, oy), la = lugar(semilla + 3, ox, oy);
        for (int y = 0; y < H; y++) {
            const float *p = P + (size_t)y * W, *d = fila_de(diente, ld, y), *m = fila_de(medio, lm, y), *a = fila_de(amplio, la, y);
            float *c = cob + (size_t)y * W, *k = color + (size_t)y * W * 3;
            for (int x = 0; x < W; x++) {
                if (p[x] <= 0.0f) { c[x] = 0; continue; }
                float vm = m[col_de(lm, x)];
                float q = acota((p[x] - 0.10f - 0.05f * (d[col_de(ld, x)] - 0.5f)) / 0.22f, 0.0f, 1.0f);
                q = q * q * (3 - 2 * q);
                float carga = 1.0f - f[TF_CARGA] * acota(0.75f - p[x], 0.0f, 0.6f) - 0.030f * vm - 0.025f * a[col_de(la, x)];
                c[x] = acota(q * f[TF_CUBRE] * carga, 0.0f, 1.0f);
                float os = 1.0f - 0.16f * acota((p[x] - 0.86f) / 0.3f, 0.0f, 1.0f), v = 2.0f * vm;
                k[x * 3] = f[TF_ROJO] * os + v; k[x * 3 + 1] = f[TF_VERDE] * os + v; k[x * 3 + 2] = f[TF_AZUL] * os + v;
            }
        }
        return 1;
    }
    float *d = (float *)malloc(sizeof(float) * n), *t = (float *)malloc(sizeof(float) * n);
    float *h1 = NULL, *h2 = NULL;
    int polvo = f[TF_POLVO] > 0;
    if (polvo) { h1 = (float *)malloc(sizeof(float) * n); h2 = (float *)malloc(sizeof(float) * n); }
    if (!d || !t || (polvo && (!h1 || !h2))) { free(d); free(t); free(h1); free(h2); return 0; }
    Lugar ld = lugar(semilla, ox, oy), lf = lugar(semilla + 1, ox, oy), lm = lugar(semilla + 2, ox, oy), la = lugar(semilla + 3, ox, oy);
    /* cuánto del relieve alcanza a tocar la mina según la presión */
    float alcance[LUT + 2], tapa[LUT + 2];
    for (int i = 0; i <= LUT + 1; i++) { alcance[i] = f[TF_CIERRE] * powf(1.4f * i / LUT, 0.92f); tapa[i] = 1.0f - expf(-f[TF_CARGA] * 3.0f * i / LUT); }
    float isuave = 1.0f / f[TF_SUAVE], grumo = f[TF_GRUMO];
    for (int y = 0; y < H; y++) {
        const float *p = P + (size_t)y * W;
        const float *vd = fila_de(diente, ld, y), *vf = fila_de(fino, lf, y), *vm = fila_de(medio, lm, y), *va = fila_de(amplio, la, y);
        float *o = d + (size_t)y * W;
        for (int x = 0; x < W; x++) {
            if (p[x] <= 0.004f) { o[x] = 0; continue; }
            float q = p[x] * (1.0f + 0.055f * va[col_de(la, x)] + 0.050f * vm[col_de(lm, x)]);
            float g = acota(q, 0.0f, 1.4f) * (LUT / 1.4f);
            int i = (int)g;
            float al = alcance[i] + (g - i) * (alcance[i + 1] - alcance[i]);
            float toca = acota((vd[col_de(ld, x)] - (1.0f - al)) * isuave, 0.0f, 1.0f);
            o[x] = toca * (0.34f + 0.76f * acota(q, 0.0f, 1.25f)) * acota(1.0f + grumo * vf[col_de(lf, x)], 0.35f, 1.7f);
        }
    }
    optica(d, t, W, H);
    int cx = 0, cy = 0;
    if (polvo) {
        if (!desenfocar(P, h1, W, H, 2.6f * escala) || !desenfocar(P, h2, W, H, 7.0f * escala)) { free(d); free(t); free(h1); free(h2); return 0; }
        cx = (int)lroundf(2 * escala); cy = (int)lroundf(escala);        /* la mano lo corre a la derecha y abajo */
    }
    Lugar lr = lugar(semilla, ox - 1, oy - 1);
    for (int y = 0; y < H; y++) {
        const float *vd = fila_de(diente, ld, y), *vr = fila_de(diente, lr, y), *vf = fila_de(fino, lf, y), *vm = fila_de(medio, lm, y), *va = fila_de(amplio, la, y);
        const float *q1 = polvo ? h1 + (size_t)y * W : NULL, *q2 = polvo ? h2 + (size_t)maxi(0, y - cy) * W : NULL;
        float *o = d + (size_t)y * W, *c = cob + (size_t)y * W, *k = color + (size_t)y * W * 3;
        for (int x = 0; x < W; x++) {
            float v = o[x];
            float di = vd[col_de(ld, x)], me = vm[col_de(lm, x)];
            if (polvo) {
                float velo = f[TF_POLVO] * (0.85f * q1[x] + 1.1f * q2[maxi(0, x - cx)]);
                if (velo > 1e-5f) {
                    velo *= (0.45f + 0.85f * di) * acota(1 + 0.45f * me, 0.2f, 2.0f);
                    v = v > velo ? v + 0.35f * velo : velo + 0.35f * v;
                }
            }
            if (v <= 1e-5f) { c[x] = 0; continue; }
            float g = acota(v, 0.0f, 3.0f) * (LUT / 3.0f);
            int i = (int)g;
            float cb = tapa[i] + (g - i) * (tapa[i + 1] - tapa[i]);
            float fi = vf[col_de(lf, x)];
            float luz = 11.0f * (di - vr[col_de(lr, x)]) * cb + 5.5f * fi - 4.0f * me;
            if (v > 0.66f) luz += f[TF_BRILLO] * acota((v - 0.66f) / 0.42f, 0.0f, 1.0f) * (8.0f + 9.0f * acota(me * 0.6f + 0.4f * va[col_de(la, x)], -0.8f, 1.6f) + 6.0f * acota(fi, 0.0f, 2.5f));
            c[x] = cb;
            k[x * 3] = f[TF_ROJO] + luz; k[x * 3 + 1] = f[TF_VERDE] + luz; k[x * 3 + 2] = f[TF_AZUL] + 1.03f * luz;
        }
    }
    free(d); free(t); free(h1); free(h2);
    return 1;
}

/* ------------------------------------------------------------------ funciones que usa el motor */

static int margen(const float *f, float escala) { return f[TF_CLASE] > 0.5f && f[TF_CLASE] < 1.5f && f[TF_POLVO] > 0 ? (int)(24 * maxi(1, (int)ceilf(escala))) : 2; }

/* Junta varios trazos de la misma punta: donde se cruzan dos de lados distintos queda más material. */
static float *contacto(const float *pts, const int32_t *cuenta, const int32_t *sem, const uint8_t *lado, int n, const float *f,
                       int W, int H, int gx, int gy, int *caja) {
    size_t t = (size_t)W * H;
    float *A = (float *)calloc(t, sizeof(float)), *B = NULL;
    if (!A) return NULL;
    float borde[LUT + 2];
    tabla_borde(borde, f[TF_BORDE]);
    caja[0] = W; caja[1] = H; caja[2] = 0; caja[3] = 0;
    int hay = 0;
    for (int i = 0; i < n; i++) if (lado && lado[i]) hay = 1;
    if (hay && !(B = (float *)calloc(t, sizeof(float)))) { free(A); return NULL; }
    const float *p = pts;
    for (int i = 0; i < n; i++) {
        trazo(lado && lado[i] ? B : A, W, H, gx, gy, p, cuenta[i], 1.0f, 0, 0, f[TF_RADIO], sem[i], borde, f[TF_VETA], f[TF_BISEL], caja);
        p += (size_t)cuenta[i] * 4;
    }
    if (B) {
        for (size_t i = 0; i < t; i++) { float a = A[i], b = B[i]; A[i] = a > b ? a + 0.38f * b : b + 0.38f * a; }
        free(B);
    }
    return A;
}

int tf_material(const float *pts, const int32_t *cuenta, const int32_t *sem, const uint8_t *lado, int n, const float *f, int W, int H,
                int ox, int oy, uint32_t semilla, float escala, float *cob, float *color) {
    if (!hay_papel || W <= 0 || H <= 0) return 0;
    int c[4];
    float *P = contacto(pts, cuenta, sem, lado, n, f, W, H, ox, oy, c);
    if (!P) return 0;
    memset(cob, 0, sizeof(float) * (size_t)W * H);
    int ok = c[0] < c[2] ? material(P, W, H, ox, oy, f, semilla, escala, cob, color) : 1;
    free(P);
    return ok;
}

/* Recorta de P solo la parte tocada y devuelve su caja con margen para el polvo. */
static int recorte(const int *c, int W, int H, int m, int *r) {
    if (c[0] >= c[2] || c[1] >= c[3]) return 0;
    r[0] = maxi(0, c[0] - m); r[1] = maxi(0, c[1] - m); r[2] = mini(W, c[2] + m); r[3] = mini(H, c[3] + m);
    return 1;
}

static float *trozo(const float *P, int W, const int *r) {
    int w = r[2] - r[0], h = r[3] - r[1];
    float *q = (float *)malloc(sizeof(float) * (size_t)w * h);
    if (q) for (int y = 0; y < h; y++) memcpy(q + (size_t)y * w, P + (size_t)(r[1] + y) * W + r[0], sizeof(float) * w);
    return q;
}

/* Escribe sobre una imagen en coma flotante (alto x ancho x 3): lo usa el pintor de hojas. */
int tf_aplicar_f32(float *base, int W, int H, int ox, int oy, const float *pts, const int32_t *cuenta, const int32_t *sem, const uint8_t *lado, int n,
                   const float *f, uint32_t semilla, float escala, const float *luz) {
    if (!hay_papel || W <= 0 || H <= 0 || n <= 0) return hay_papel;
    int c[4], r[4];
    float *P = contacto(pts, cuenta, sem, lado, n, f, W, H, ox, oy, c);
    if (!P) return 0;
    if (!recorte(c, W, H, margen(f, escala), r)) { free(P); return 1; }
    int w = r[2] - r[0], h = r[3] - r[1], ok = 0;
    float *q = trozo(P, W, r), *cob = (float *)malloc(sizeof(float) * (size_t)w * h), *col = (float *)malloc(sizeof(float) * (size_t)w * h * 3);
    free(P);
    if (q && cob && col && material(q, w, h, ox + r[0], oy + r[1], f, semilla, escala, cob, col)) {
        for (int y = 0; y < h; y++) {
            float *b = base + ((size_t)(r[1] + y) * W + r[0]) * 3;
            const float *a = cob + (size_t)y * w, *k = col + (size_t)y * w * 3, *l = luz ? luz + (size_t)(r[1] + y) * W + r[0] : NULL;
            for (int x = 0; x < w; x++) {
                if (a[x] <= 0) continue;
                float il = l ? l[x] : 1.0f;
                for (int j = 0; j < 3; j++) b[x * 3 + j] += (k[x * 3 + j] * il - b[x * 3 + j]) * a[x];
            }
        }
        ok = 1;
    }
    free(q); free(cob); free(col);
    return ok;
}

static inline uint8_t byte_de(float v) { return (uint8_t)(v <= 0 ? 0 : v >= 254.5f ? 255 : v + 0.5f); }

/*
 * Mezcla el material sobre píxeles RGBA de 8 bits, opacos o con transparencia (alfa premultiplicado, como los
 * de Android). El marcador no tapa: tiñe lo que hay debajo, así que lo escrito se sigue leyendo.
 */
static void mezclar(uint8_t *px, int paso, int x0, int y0, int w, int h, const float *cob, const float *col, int tine) {
    if (tine) {
        for (int y = 0; y < h; y++) {
            uint8_t *b = px + (size_t)(y0 + y) * paso + (size_t)x0 * 4;
            const float *a = cob + (size_t)y * w, *k = col + (size_t)y * w * 3;
            for (int x = 0; x < w; x++, b += 4) {
                float c = a[x];
                if (c <= 0.0015f) continue;
                float al = b[3] / 255.0f;                       /* sobre transparente se comporta como una tinta aguada */
                for (int j = 0; j < 3; j++) {
                    float q = acota(k[x * 3 + j], 0, 255);
                    b[j] = byte_de(b[j] * (1.0f - c + c * q / 255.0f) + (1.0f - al) * q * c * 0.55f);
                }
                b[3] = byte_de(b[3] + (1.0f - al) * 255.0f * c * 0.55f);
            }
        }
        return;
    }
    for (int y = 0; y < h; y++) {
        uint8_t *b = px + (size_t)(y0 + y) * paso + (size_t)x0 * 4;
        const float *a = cob + (size_t)y * w, *k = col + (size_t)y * w * 3;
        for (int x = 0; x < w; x++, b += 4) {
            float c = a[x];
            if (c <= 0.0015f) continue;
            float r = 1.0f - c;
            for (int j = 0; j < 3; j++) b[j] = byte_de(b[j] * r + acota(k[x * 3 + j], 0, 255) * c);
            b[3] = byte_de(b[3] * r + 255.0f * c);
        }
    }
}

/*
 * Pinta trazos uno por uno sobre un mapa de bits RGBA, sin salirse de clip (x0, y0, x1, y1). (k, tx, ty)
 * llevan la hoja a una superficie, y el mapa es el pedazo de esa superficie que empieza en (ox, oy): pintar por
 * pedazos da lo mismo que pintarla entera. El grano sigue a la hoja: se mide desde el entero más próximo a su esquina.
 */
int tf_pintar_rgba(uint8_t *px, int paso, int W, int H, int ox, int oy, const int *clip, float k, float tx, float ty, const float *pts, const int32_t *cuenta,
                   const int32_t *sem, const float *desde, int n, const float *f, uint32_t semilla) {
    if (!hay_papel) return 0;
    int cx0 = maxi(0, clip[0]) + ox, cy0 = maxi(0, clip[1]) + oy, cx1 = mini(W, clip[2]) + ox, cy1 = mini(H, clip[3]) + oy;
    if (cx0 >= cx1 || cy0 >= cy1) return 1;
    int gx = -(int)floorf(tx + 0.5f), gy = -(int)floorf(ty + 0.5f);
    int m = margen(f, k);
    float borde[LUT + 2];
    tabla_borde(borde, f[TF_BORDE]);
    const float *p = pts;
    for (int i = 0; i < n; p += (size_t)cuenta[i] * 4, i++) {
        if (cuenta[i] <= 0) continue;
        float a0 = 1e9f, b0 = 1e9f, a1 = -1e9f, b1 = -1e9f, g = 0;
        for (int j = 0; j < cuenta[i]; j++) {
            float x = p[j * 4] * k + tx, y = p[j * 4 + 1] * k + ty;
            if (x < a0) a0 = x;
            if (x > a1) a1 = x;
            if (y < b0) b0 = y;
            if (y > b1) b1 = y;
            if (p[j * 4 + 3] > g) g = p[j * 4 + 3];
        }
        float r = f[TF_RADIO] * k * g + 1;
        /* región de trabajo: lo que toca el trazo, más el aire del polvo, dentro del recorte */
        int x0 = maxi(cx0 - m, (int)floorf(a0 - r) - m), y0 = maxi(cy0 - m, (int)floorf(b0 - r) - m);
        int x1 = mini(cx1 + m, (int)ceilf(a1 + r) + m), y1 = mini(cy1 + m, (int)ceilf(b1 + r) + m);
        int w = x1 - x0, h = y1 - y0;
        if (w <= 0 || h <= 0) continue;
        size_t t = (size_t)w * h;
        float *P = (float *)calloc(t, sizeof(float)), *cob = (float *)malloc(sizeof(float) * t), *col = (float *)malloc(sizeof(float) * t * 3);
        if (!P || !cob || !col) { free(P); free(cob); free(col); return 0; }
        Mano u = {0};
        if (desde) u.s = desde[i] * k;             /* si es lo que quedó de un trazo más largo, sus rayitas siguen donde iban */
        a_mano(&u, P, w, h, x0, y0, p, cuenta[i], k, tx, ty, f[TF_RADIO] * k, sem[i], borde, f[TF_VETA], f[TF_BISEL], NULL);
        if (material(P, w, h, x0 + gx, y0 + gy, f, semilla, k < 1 ? 1 : k, cob, col)) {
            int vx0 = maxi(cx0, x0), vy0 = maxi(cy0, y0), vx1 = mini(cx1, x1), vy1 = mini(cy1, y1);
            for (int y = vy0; y < vy1; y++)
                mezclar(px, paso, vx0 - ox, y - oy, vx1 - vx0, 1, cob + (size_t)(y - y0) * w + (vx0 - x0), col + ((size_t)(y - y0) * w + (vx0 - x0)) * 3, f[TF_CLASE] > 1.5f);
        }
        free(P); free(cob); free(col);
    }
    return 1;
}

/* ------------------------------------------------------------------ el trazo que se está haciendo */

struct TfVivo {
    int W, H;
    float *P;
    float perfil[TF_LARGO], borde[LUT + 2];
    float k, tx, ty;
    uint32_t papel;
    int semilla;
    Mano u;
    int caja[4];                        /* lo tocado desde la última vez que se compuso */
    int total[4];
    float *cob, *col;                   /* material de la zona calculada en tf_vivo_preparar */
    size_t cabe;
    int e[4], r[4];                     /* esa zona con el aire del polvo, y la parte que hay que repintar */
};

static void sin_caja(int *c, int W, int H) { c[0] = W; c[1] = H; c[2] = 0; c[3] = 0; }

TfVivo *tf_vivo_crear(int W, int H) {
    TfVivo *v = (TfVivo *)calloc(1, sizeof(TfVivo));
    if (!v) return NULL;
    v->W = W; v->H = H;
    v->P = (float *)calloc((size_t)W * H, sizeof(float));
    if (!v->P) { free(v); return NULL; }
    sin_caja(v->caja, W, H);
    sin_caja(v->total, W, H);
    return v;
}
void tf_vivo_soltar(TfVivo *v) { if (v) { free(v->P); free(v->cob); free(v->col); free(v); } }

void tf_vivo_empezar(TfVivo *v, float k, float tx, float ty, const float *f, uint32_t papel_, int semilla) {
    for (int j = 0; j < 2; j++) { v->total[j] = mini(v->total[j], v->caja[j]); v->total[j + 2] = maxi(v->total[j + 2], v->caja[j + 2]); }
    if (v->total[2] > v->total[0]) for (int y = v->total[1]; y < v->total[3]; y++) memset(v->P + (size_t)y * v->W + v->total[0], 0, sizeof(float) * (v->total[2] - v->total[0]));
    memcpy(v->perfil, f, sizeof(float) * TF_LARGO);
    tabla_borde(v->borde, f[TF_BORDE]);
    v->k = k; v->tx = tx; v->ty = ty; v->papel = papel_; v->semilla = semilla;
    memset(&v->u, 0, sizeof(v->u));
    sin_caja(v->caja, v->W, v->H);
    sin_caja(v->total, v->W, v->H);
}

/* Agrega puntos (x, y, presión, grosor) en coordenadas de la hoja. */
void tf_vivo_puntos(TfVivo *v, const float *p, int n) {
    a_mano(&v->u, v->P, v->W, v->H, 0, 0, p, n, v->k, v->tx, v->ty, v->perfil[TF_RADIO] * v->k, v->semilla, v->borde, v->perfil[TF_VETA], v->perfil[TF_BISEL], v->caja);
}

/* Calcula el material de lo que cambió desde la última vez. En caja deja la zona por repintar; devuelve 0 si no hubo nada. */
int tf_vivo_preparar(TfVivo *v, int *caja) {
    int m = margen(v->perfil, v->k), *e = v->e;
    if (!hay_papel || !recorte(v->caja, v->W, v->H, m, v->r)) return 0;
    for (int j = 0; j < 2; j++) { v->total[j] = mini(v->total[j], v->caja[j]); v->total[j + 2] = maxi(v->total[j + 2], v->caja[j + 2]); }
    sin_caja(v->caja, v->W, v->H);
    /* el desenfoque del polvo necesita ver lo que hay alrededor de la zona que se repinta */
    e[0] = maxi(0, v->r[0] - m); e[1] = maxi(0, v->r[1] - m); e[2] = mini(v->W, v->r[2] + m); e[3] = mini(v->H, v->r[3] + m);
    int w = e[2] - e[0], h = e[3] - e[1];
    size_t n = (size_t)w * h;
    if (n > v->cabe) {
        free(v->cob); free(v->col);
        v->cob = (float *)malloc(sizeof(float) * n);
        v->col = (float *)malloc(sizeof(float) * n * 3);
        v->cabe = v->cob && v->col ? n : 0;
        if (!v->cabe) { free(v->cob); free(v->col); v->cob = v->col = NULL; return 0; }
    }
    float *q = trozo(v->P, v->W, e);
    int gx = -(int)floorf(v->tx + 0.5f), gy = -(int)floorf(v->ty + 0.5f);
    int ok = q && material(q, w, h, e[0] + gx, e[1] + gy, v->perfil, v->papel, v->k < 1 ? 1 : v->k, v->cob, v->col);
    free(q);
    if (ok) memcpy(caja, v->r, sizeof(v->r));
    return ok;
}

/*
 * Pone lo preparado en un cuadro de w x h cuya esquina está en (x0, y0) de la hoja: destino = fondo + trazo. Cada
 * renglón se arma aparte y se copia entero: la pantalla puede estar leyendo el cuadro en ese momento.
 */
void tf_vivo_mezclar(TfVivo *v, const uint8_t *fondo, int paso_f, uint8_t *dest, int paso_d, int w, int h, int x0, int y0) {
    int a0 = maxi(v->r[0], x0), b0 = maxi(v->r[1], y0), a1 = mini(v->r[2], x0 + w), b1 = mini(v->r[3], y0 + h), ew = v->e[2] - v->e[0];
    if (a0 >= a1 || !v->cob) return;
    size_t largo = (size_t)(a1 - a0) * 4;
    uint8_t *fila = (uint8_t *)malloc(largo);
    if (!fila) return;
    for (int y = b0; y < b1; y++) {
        memcpy(fila, fondo + (size_t)(y - y0) * paso_f + (size_t)(a0 - x0) * 4, largo);
        size_t o = (size_t)(y - v->e[1]) * ew + (a0 - v->e[0]);
        mezclar(fila, 0, 0, 0, a1 - a0, 1, v->cob + o, v->col + o * 3, v->perfil[TF_CLASE] > 1.5f);
        memcpy(dest + (size_t)(y - y0) * paso_d + (size_t)(a0 - x0) * 4, fila, largo);
    }
    free(fila);
}
