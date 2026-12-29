package com.typeflow.app.lienzo

import android.graphics.Bitmap

/**
 * El núcleo que pinta grafito y tinta (cpp/tinta.c). Es el mismo que usa el motor para las hojas
 * generadas, así que un trazo se ve igual mientras se escribe, al guardarlo y al exportarlo.
 *
 * Un trazo son puntos seguidos de cuatro números: x, y, presión y grosor. El perfil describe la punta
 * con quince números y llega del catálogo del motor.
 */
internal object Nativo {
    init { System.loadLibrary("tinta") }

    /** Direcciones de las funciones que usa el motor, en el orden de nativo.FUNCIONES. */
    external fun direcciones(): LongArray

    /** El motor ya entregó el relieve del papel; antes de eso no se puede pintar. */
    external fun listo(): Boolean

    /** Pinta [n] trazos, uno encima de otro, sin salirse del recorte. (k, tx, ty) lleva la hoja al mapa. */
    external fun pintar(
        mapa: Bitmap, x0: Int, y0: Int, x1: Int, y1: Int, k: Float, tx: Float, ty: Float,
        puntos: FloatArray, cuentas: IntArray, semillas: IntArray, n: Int, perfil: FloatArray, papel: Int
    ): Boolean

    external fun vivoCrear(ancho: Int, alto: Int): Long
    external fun vivoSoltar(vivo: Long)
    external fun vivoEmpezar(vivo: Long, k: Float, tx: Float, ty: Float, perfil: FloatArray, papel: Int, semilla: Int)
    external fun vivoPuntos(vivo: Long, puntos: FloatArray, desde: Int, n: Int)

    /** Deja en [destino] lo que hay en [fondo] más el trazo, solo donde cambió; esa zona queda en [caja]. */
    external fun vivoComponer(vivo: Long, fondo: Bitmap, destino: Bitmap, caja: IntArray): Boolean
}
