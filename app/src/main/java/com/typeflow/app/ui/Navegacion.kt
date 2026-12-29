package com.typeflow.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf

/** Pantallas de la app. Las que llevan [pestana] se abren también desde la barra inferior. */
internal enum class Pantalla {
    Inicio, Trabajos, Crear, MiLetra, Ajustes,
    CrearTexto, CrearCalculo, HojaNueva, Escritura, Documento, Editor, Escanear, Escaneos, VerEscaneo,
    Tipografias, NuevaTipografia, Perfil, LetrasDeFoto, Comparar, PracticarLetras, PracticarMate, Captura, FormatoRespuesta,
    Fondos, FondoDigital, FondoFoto, Notas, Nota, Audio, Papelera, Licencias, Guia;

    companion object {
        val PESTANAS = listOf(Inicio, Trabajos, Crear, MiLetra, Ajustes)
    }
}

/**
 * Lugar de la app con su dato (el id de un trabajo, de una tipografía...). [visita] distingue cada vez que
 * se entra: «Nuevo texto» abre siempre vacío aunque hace un momento se haya escrito ahí. Las pestañas
 * tienen un número fijo, para volver a encontrarlas como se dejaron.
 */
internal data class Destino(val pantalla: Pantalla, val dato: String = "", val extra: String = "", val visita: Int = 0) {
    val clave get() = "${pantalla.name}|$dato|$extra|$visita"
    fun mismoLugar(o: Destino) = pantalla == o.pantalla && dato == o.dato && extra == o.extra
}

internal class Navegador(val pila: SnapshotStateList<Destino>) {
    val actual: Destino get() = pila.last()
    /** 1 al avanzar, -1 al volver, 0 al cambiar de pestaña: decide hacia dónde se mueve la pantalla. */
    var sentido = 0
        private set
    private var visitas = pila.maxOf { it.visita }

    fun ir(p: Pantalla, dato: String = "", extra: String = "") {
        val d = Destino(p, dato, extra, if (p in Pantalla.PESTANAS) 0 else ++visitas)
        if (d.mismoLugar(actual)) return
        if (p in Pantalla.PESTANAS) {
            sentido = 0
            pila.clear()
            if (p != Pantalla.Inicio) pila.add(Destino(Pantalla.Inicio))
            pila.add(d)
        } else {
            sentido = 1
            pila.add(d)
        }
    }

    /** Cambia la pantalla actual por otra: al volver no se pasa otra vez por la que se dejó. */
    fun reemplazar(p: Pantalla, dato: String = "", extra: String = "") {
        sentido = 1
        pila[pila.lastIndex] = Destino(p, dato, extra, if (p in Pantalla.PESTANAS) 0 else ++visitas)
    }

    fun atras(): Boolean {
        if (pila.size <= 1) return false
        sentido = if (actual.pantalla in Pantalla.PESTANAS) 0 else -1
        pila.removeAt(pila.lastIndex)
        return true
    }

    /** Vuelve hasta una pantalla que ya estaba abierta; si no lo estaba, solo retrocede una. */
    fun volverA(p: Pantalla) {
        val i = pila.indexOfLast { it.pantalla == p }
        if (i < 0) { atras(); return }
        sentido = -1
        while (pila.lastIndex > i) pila.removeAt(pila.lastIndex)
    }
}

/** [conGuia]: la primera vez que se abre la app, la guía sale delante del inicio. */
@Composable
internal fun recordarNavegador(conGuia: Boolean = false): Navegador = rememberSaveable(
    saver = listSaver(
        save = { n -> n.pila.flatMap { listOf(it.pantalla.name, it.dato, it.extra, it.visita.toString()) } },
        restore = { l -> Navegador(mutableStateListOf<Destino>().apply { l.chunked(4).forEach { (p, d, e, v) -> add(Destino(Pantalla.valueOf(p), d, e, v.toInt())) } }) }
    )
) { Navegador(mutableStateListOf(Destino(Pantalla.Inicio)).apply { if (conGuia) add(Destino(Pantalla.Guia, visita = 1)) }) }

internal val LocalNavegador = staticCompositionLocalOf<Navegador> { error("Sin navegador") }

/** Avisos breves que aparecen abajo y se van solos. */
internal val LocalAvisar = staticCompositionLocalOf { Avisador() }
