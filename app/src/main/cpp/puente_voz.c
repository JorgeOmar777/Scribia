/* Paso entre Kotlin (audio/Voz.kt) y el oído del reconocedor. */
#include <jni.h>
#include <stdlib.h>

#include "voz.h"

#define FN(nombre) Java_com_typeflow_app_audio_Voz_##nombre

JNIEXPORT jint JNICALL FN(cuadros)(JNIEnv *e, jobject yo, jint muestras) { return tf_mel_cuadros(muestras); }

/* El espectro queda en sale, un búfer directo de 80 * cuadros números. */
JNIEXPORT jint JNICALL FN(mel)(JNIEnv *e, jobject yo, jfloatArray pcm, jint desde, jint n, jobject sale) {
    float *o = (*e)->GetDirectBufferAddress(e, sale);
    if (!o || desde < 0 || n <= 0 || desde + n > (*e)->GetArrayLength(e, pcm)) return 0;
    if ((*e)->GetDirectBufferCapacity(e, sale) < (jlong)tf_mel_cuadros(n) * TF_BANDAS) return 0;
    jfloat *p = (*e)->GetFloatArrayElements(e, pcm, NULL);
    if (!p) return 0;
    int t = tf_mel(p + desde, n, o);
    (*e)->ReleaseFloatArrayElements(e, pcm, p, JNI_ABORT);
    return t;
}

/* Volumen de cada paso muestras. */
JNIEXPORT jint JNICALL FN(volumen)(JNIEnv *e, jobject yo, jfloatArray pcm, jint n, jint paso, jfloatArray sale) {
    if (paso <= 0 || n > (*e)->GetArrayLength(e, pcm) || (*e)->GetArrayLength(e, sale) < n / paso) return 0;
    jfloat *p = (*e)->GetFloatArrayElements(e, pcm, NULL), *o = (*e)->GetFloatArrayElements(e, sale, NULL);
    int t = p && o ? tf_volumen(p, n, paso, o) : 0;
    if (p) (*e)->ReleaseFloatArrayElements(e, pcm, p, JNI_ABORT);
    if (o) (*e)->ReleaseFloatArrayElements(e, sale, o, 0);
    return t;
}

JNIEXPORT jint JNICALL FN(orilla)(JNIEnv *e, jobject yo, jdouble paso) { return tf_remuestrear_orilla(paso); }

JNIEXPORT void JNICALL FN(remuestrear)(JNIEnv *e, jobject yo, jfloatArray x, jint n, jdouble p0, jdouble paso, jfloatArray y, jint desde, jint m) {
    if (n > (*e)->GetArrayLength(e, x) || desde < 0 || desde + m > (*e)->GetArrayLength(e, y)) return;
    jfloat *a = (*e)->GetFloatArrayElements(e, x, NULL), *b = (*e)->GetFloatArrayElements(e, y, NULL);
    if (a && b) tf_remuestrear(a, n, p0, paso, b + desde, m);
    if (a) (*e)->ReleaseFloatArrayElements(e, x, a, JNI_ABORT);
    if (b) (*e)->ReleaseFloatArrayElements(e, y, b, 0);
}
