/* Paso entre Kotlin (lienzo/Nativo.kt) y el núcleo de tinta. */
#include <jni.h>
#include <android/bitmap.h>
#include <stdlib.h>

#include "tinta.h"

#define FN(nombre) Java_com_typeflow_app_lienzo_Nativo_##nombre

/* El motor en Python llama a estas mismas funciones: recibe sus direcciones en el orden de nativo.FUNCIONES. */
JNIEXPORT jlongArray JNICALL FN(direcciones)(JNIEnv *e, jobject yo) {
    jlong d[3] = {(jlong)(intptr_t)tf_papel, (jlong)(intptr_t)tf_material, (jlong)(intptr_t)tf_aplicar_f32};
    jlongArray a = (*e)->NewLongArray(e, 3);
    if (a) (*e)->SetLongArrayRegion(e, a, 0, 3, d);
    return a;
}

JNIEXPORT jboolean JNICALL FN(listo)(JNIEnv *e, jobject yo) { return tf_listo() != 0; }

static int abrir(JNIEnv *e, jobject mapa, AndroidBitmapInfo *info, void **px) {
    return AndroidBitmap_getInfo(e, mapa, info) == 0 && info->format == ANDROID_BITMAP_FORMAT_RGBA_8888 && AndroidBitmap_lockPixels(e, mapa, px) == 0;
}

/* Pinta trazos uno por uno sobre un mapa de bits. clip: x0, y0, x1, y1 dentro del mapa. */
JNIEXPORT jboolean JNICALL FN(pintar)(JNIEnv *e, jobject yo, jobject mapa, jint x0, jint y0, jint x1, jint y1, jfloat k, jfloat tx, jfloat ty,
                                      jfloatArray puntos, jintArray cuentas, jintArray semillas, jint n, jfloatArray perfil, jint papel) {
    AndroidBitmapInfo info;
    void *px;
    if (n <= 0) return JNI_TRUE;
    if ((*e)->GetArrayLength(e, perfil) < TF_LARGO || (*e)->GetArrayLength(e, cuentas) < n || (*e)->GetArrayLength(e, semillas) < n) return JNI_FALSE;
    float f[TF_LARGO];
    (*e)->GetFloatArrayRegion(e, perfil, 0, TF_LARGO, f);
    jint *c = (*e)->GetIntArrayElements(e, cuentas, NULL), *s = (*e)->GetIntArrayElements(e, semillas, NULL);
    jfloat *p = (*e)->GetFloatArrayElements(e, puntos, NULL);
    jboolean ok = JNI_FALSE;
    if (c && s && p) {
        long total = 0;
        for (int i = 0; i < n; i++) total += c[i];
        if (total * 4 <= (*e)->GetArrayLength(e, puntos) && abrir(e, mapa, &info, &px)) {
            int clip[4] = {x0, y0, x1, y1};
            ok = tf_pintar_rgba((uint8_t *)px, (int)info.stride, (int)info.width, (int)info.height, clip, k, tx, ty, p, (const int32_t *)c, (const int32_t *)s, n, f, (uint32_t)papel) != 0;
            AndroidBitmap_unlockPixels(e, mapa);
        }
    }
    if (p) (*e)->ReleaseFloatArrayElements(e, puntos, p, JNI_ABORT);
    if (c) (*e)->ReleaseIntArrayElements(e, cuentas, c, JNI_ABORT);
    if (s) (*e)->ReleaseIntArrayElements(e, semillas, s, JNI_ABORT);
    return ok;
}

/* ------------------------------------------------------------------ el trazo que se está haciendo */
JNIEXPORT jlong JNICALL FN(vivoCrear)(JNIEnv *e, jobject yo, jint ancho, jint alto) { return (jlong)(intptr_t)tf_vivo_crear(ancho, alto); }
JNIEXPORT void JNICALL FN(vivoSoltar)(JNIEnv *e, jobject yo, jlong v) { tf_vivo_soltar((TfVivo *)(intptr_t)v); }

JNIEXPORT void JNICALL FN(vivoEmpezar)(JNIEnv *e, jobject yo, jlong v, jfloat k, jfloat tx, jfloat ty, jfloatArray perfil, jint papel, jint semilla) {
    float f[TF_LARGO];
    if (!v || (*e)->GetArrayLength(e, perfil) < TF_LARGO) return;
    (*e)->GetFloatArrayRegion(e, perfil, 0, TF_LARGO, f);
    tf_vivo_empezar((TfVivo *)(intptr_t)v, k, tx, ty, f, (uint32_t)papel, semilla);
}

JNIEXPORT void JNICALL FN(vivoPuntos)(JNIEnv *e, jobject yo, jlong v, jfloatArray puntos, jint desde, jint n) {
    if (!v || n <= 0 || (*e)->GetArrayLength(e, puntos) < (desde + n) * 4) return;
    jfloat *p = (*e)->GetFloatArrayElements(e, puntos, NULL);
    if (!p) return;
    tf_vivo_puntos((TfVivo *)(intptr_t)v, p + (size_t)desde * 4, n);
    (*e)->ReleaseFloatArrayElements(e, puntos, p, JNI_ABORT);
}

/* destino = fondo + trazo, solo donde cambió. Los dos mapas miden lo mismo que el trazo en vivo. */
JNIEXPORT jboolean JNICALL FN(vivoComponer)(JNIEnv *e, jobject yo, jlong v, jobject fondo, jobject destino, jintArray caja) {
    AndroidBitmapInfo a, b;
    void *pa, *pb;
    int c[4];
    jboolean ok = JNI_FALSE;
    if (!v || !abrir(e, fondo, &a, &pa)) return ok;
    if (abrir(e, destino, &b, &pb)) {
        if (a.width == b.width && a.height == b.height && tf_vivo_componer((TfVivo *)(intptr_t)v, (const uint8_t *)pa, (int)a.stride, (uint8_t *)pb, (int)b.stride, c)) {
            (*e)->SetIntArrayRegion(e, caja, 0, 4, (const jint *)c);
            ok = JNI_TRUE;
        }
        AndroidBitmap_unlockPixels(e, destino);
    }
    AndroidBitmap_unlockPixels(e, fondo);
    return ok;
}
