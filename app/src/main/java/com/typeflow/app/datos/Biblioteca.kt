package com.typeflow.app.datos

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Collator
import java.util.Locale

/** Algo que se puede acomodar en la biblioteca: una carpeta o un trabajo. */
internal sealed interface Cosa {
    val id: Long
    val nombre: String
    val lugar: Long
    val orden: Long
    val creado: Long
    val modificado: Long
    val favorito: Boolean
    val borrado: Long
    /** Distinta para cada cosa, aunque una carpeta y un trabajo tengan el mismo número. */
    val clave: String

    data class DeCarpeta(val c: Carpeta) : Cosa {
        override val id get() = c.id
        override val nombre get() = c.nombre
        override val lugar get() = c.padre
        override val orden get() = c.orden
        override val creado get() = c.creada
        override val modificado get() = c.modificada
        override val favorito get() = c.favorita
        override val borrado get() = c.borrado
        override val clave get() = "c${c.id}"
    }

    data class DeTrabajo(val t: Trabajo) : Cosa {
        override val id get() = t.id
        override val nombre get() = t.titulo
        override val lugar get() = t.lugar
        override val orden get() = t.orden
        override val creado get() = t.creado
        override val modificado get() = t.modificado
        override val favorito get() = t.favorito
        override val borrado get() = t.borrado
        override val clave get() = "t${t.id}"
    }
}

internal enum class Orden(val nombre: String) { Modificado("Última modificación"), Creado("Fecha de creación"), Nombre("Nombre"), Mio("Mi orden") }

/** Cuentas sobre las carpetas que no necesitan la base de datos. */
internal object Arbol {
    /** Camino desde la raíz hasta [id], incluida ella. */
    fun ruta(carpetas: List<Carpeta>, id: Long): List<Carpeta> {
        val por = carpetas.associateBy { it.id }
        val r = ArrayDeque<Carpeta>()
        var c = por[id]
        while (c != null && r.none { it.id == c!!.id }) { r.addFirst(c); c = por[c.padre] }
        return r.toList()
    }

    /** Todas las carpetas que hay dentro de [id], a cualquier profundidad, sin contarla a ella. */
    fun dentro(carpetas: List<Carpeta>, id: Long): Set<Long> {
        val hijas = carpetas.groupBy { it.padre }
        val r = LinkedHashSet<Long>()
        fun baja(x: Long) { hijas[x]?.forEach { if (it.id != id && r.add(it.id)) baja(it.id) } }
        baja(id)
        return r
    }

    /** Una carpeta no puede quedar dentro de sí misma ni de algo que ya contiene. */
    fun puedeMover(carpetas: List<Carpeta>, id: Long, destino: Long) = destino != id && destino !in dentro(carpetas, id)

    /** Primero las carpetas y después lo demás; dentro de cada grupo, como pidió la persona. */
    fun <T : Cosa> ordenar(cosas: List<T>, orden: Orden): List<T> {
        val letras = Collator.getInstance(Locale("es")).apply { strength = Collator.PRIMARY }
        val nombre = Comparator<T> { a, b -> comparaNumeros(letras, a.nombre, b.nombre) }
        val c: Comparator<T> = when (orden) {
            Orden.Modificado -> compareByDescending { it.modificado }
            Orden.Creado -> compareByDescending { it.creado }
            Orden.Nombre -> nombre
            // lo que nunca se movió va arriba, de lo más nuevo a lo más viejo
            Orden.Mio -> compareBy<T> { it.orden }.thenByDescending { it.creado }
        }
        return cosas.sortedWith(compareBy<T> { it !is Cosa.DeCarpeta }.then(c))
    }

    /** «Tema 2» va antes que «Tema 10». */
    private fun comparaNumeros(letras: Collator, a: String, b: String): Int {
        val pa = PARTES.findAll(a).map { it.value }.toList()
        val pb = PARTES.findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(pa.size, pb.size)) {
            val na = pa[i].toBigIntegerOrNull(); val nb = pb[i].toBigIntegerOrNull()
            val r = if (na != null && nb != null) na.compareTo(nb) else letras.compare(pa[i], pb[i])
            if (r != 0) return r
        }
        return pa.size - pb.size
    }

    private val PARTES = Regex("\\d+|\\D+")

    /** Mueve lo que está en [de] justo antes de lo que está en [a] (o al final) y devuelve el orden nuevo. */
    fun <T> mover(lista: List<T>, de: Int, a: Int): List<T> {
        if (de !in lista.indices) return lista
        val r = lista.toMutableList()
        val x = r.removeAt(de)
        r.add((if (a > de) a - 1 else a).coerceIn(0, r.size), x)
        return r
    }
}

/** Dónde caería lo que se lleva en el dedo si se soltara ahora: en una carpeta, junto a otra cosa, o en ningún lado. */
internal sealed interface Caida {
    data object Nada : Caida
    data class Dentro(val carpeta: Long) : Caida
    data class Junto(val clave: String, val despues: Boolean) : Caida

    companion object {
        /**
         * [t]: en qué parte de la pieza está el dedo, de 0 a 1 en el sentido en que se ordenan. [suelto]: lo que se ve no
         * es una carpeta (una búsqueda, los favoritos), así que no hay un orden que cambiar.
         */
        fun sobre(llevadas: List<Cosa>, debajo: Cosa, t: Float, carpetas: List<Carpeta>, suelto: Boolean): Caida {
            if (llevadas.any { it.clave == debajo.clave }) return Nada
            val iguales = llevadas.all { (it is Cosa.DeCarpeta) == (debajo is Cosa.DeCarpeta) }
            val cabe = debajo is Cosa.DeCarpeta && cabe(llevadas, debajo.id, carpetas)
            // en medio de una carpeta se guarda dentro; en sus orillas se acomoda a su lado
            return if (cabe && (!iguales || suelto || t in 0.24f..0.76f)) Dentro(debajo.id) else if (iguales && !suelto) Junto(debajo.clave, t > 0.5f) else Nada
        }

        fun cabe(llevadas: List<Cosa>, destino: Long, carpetas: List<Carpeta>) = llevadas.none { it is Cosa.DeCarpeta && !Arbol.puedeMover(carpetas, it.id, destino) }

        /** Cómo queda lo que se ve al soltar junto a otra cosa; null si no cambia nada. */
        fun acomodar(visibles: List<Cosa>, llevadas: List<Cosa>, j: Junto): List<Cosa>? {
            val ids = llevadas.map { it.clave }.toSet()
            val resto = visibles.filter { it.clave !in ids }
            val i = resto.indexOfFirst { it.clave == j.clave }.takeIf { it >= 0 } ?: return null
            val a = if (j.despues) i + 1 else i
            return (resto.take(a) + visibles.filter { it.clave in ids } + resto.drop(a)).takeIf { l -> l.map { it.clave } != visibles.map { it.clave } }
        }
    }
}

/**
 * La biblioteca: carpetas, lo que hay en ellas y la papelera.
 *
 * Eliminar solo manda a la papelera. Una carpeta se va con todo lo que tiene dentro y vuelve igual; pasados
 * [DIAS] días, o cuando la persona lo pide, se borra de verdad.
 */
internal class Biblioteca(private val base: Base, private val trabajos: Trabajos, private val audios: File) {
    private val dc = base.carpetas()
    private val dt = base.trabajos()
    private val da = base.audios()

    val carpetas: Flow<List<Carpeta>> = dc.todas()

    /** Lo que se ve en la papelera: cada cosa eliminada por su cuenta, con lo que se llevó consigo. */
    val papelera: Flow<List<Eliminado>> = combine(dc.eliminadas(), dt.eliminados(), da.eliminados()) { cs, ts, xs ->
        val r = cs.filter { it.borradoCon == 0L }.map { c ->
            Eliminado.DeCarpeta(c, cs.count { it.borradoCon == c.id }, ts.filter { it.borradoCon == c.id })
        } + ts.filter { it.borradoCon == 0L }.map { Eliminado.DeTrabajo(it) } + xs.map { Eliminado.DeAudio(it) }
        r.sortedByDescending { it.cuando }
    }

    internal sealed interface Eliminado {
        val cuando: Long
        val nombre: String
        val clave: String

        data class DeCarpeta(val c: Carpeta, val subcarpetas: Int, val trabajos: List<Trabajo>) : Eliminado {
            override val cuando get() = c.borrado
            override val nombre get() = c.nombre
            override val clave get() = "c${c.id}"
        }
        data class DeTrabajo(val t: Trabajo) : Eliminado {
            override val cuando get() = t.borrado
            override val nombre get() = t.titulo
            override val clave get() = "t${t.id}"
        }
        data class DeAudio(val a: Audio) : Eliminado {
            override val cuando get() = a.borrado
            override val nombre get() = a.nombre
            override val clave get() = "a${a.id}"
        }
    }

    // ------------------------------------------------------------ carpetas
    suspend fun crearCarpeta(nombre: String, padre: Long, color: String = ""): Long {
        val ahora = System.currentTimeMillis()
        val lugar = if (padre == 0L || dc.una(padre)?.borrado == 0L) padre else 0L
        return dc.agregar(Carpeta(nombre = nombreLibre(nombre.trim().ifEmpty { "Carpeta" }, dc.lista().filter { it.padre == lugar && it.borrado == 0L }.map { it.nombre }), padre = lugar, color = color, creada = ahora, modificada = ahora))
    }

    suspend fun cambiarCarpeta(id: Long, nombre: String? = null, color: String? = null, favorita: Boolean? = null) {
        val c = dc.una(id) ?: return
        dc.actualizar(c.copy(nombre = nombre?.trim()?.ifEmpty { null } ?: c.nombre, color = color ?: c.color, favorita = favorita ?: c.favorita, modificada = if (nombre != null) System.currentTimeMillis() else c.modificada))
    }

    suspend fun favorito(c: Cosa, si: Boolean) = when (c) {
        is Cosa.DeCarpeta -> cambiarCarpeta(c.id, favorita = si)
        is Cosa.DeTrabajo -> dt.favorito(c.id, si)
    }

    /** Copia una carpeta con todo lo que contiene. */
    suspend fun duplicarCarpeta(id: Long): Long? = withContext(Dispatchers.IO) {
        val todas = dc.lista().filter { it.borrado == 0L }
        val c = todas.firstOrNull { it.id == id } ?: return@withContext null
        val copias = HashMap<Long, Long>()
        copias[id] = crearCarpeta(c.nombre + " (copia)", c.padre, c.color)
        for (x in Arbol.dentro(todas, id)) {                  // en orden: cada una después de la que la contiene
            val o = todas.first { it.id == x }
            copias[x] = dc.agregar(o.copy(id = 0, padre = copias.getValue(o.padre), favorita = false, creada = System.currentTimeMillis()))
        }
        dt.lista().filter { it.borrado == 0L && it.lugar in copias }.forEach { t -> trabajos.duplicar(t.id, copias.getValue(t.lugar), mismoNombre = true) }
        copias[id]
    }

    // ------------------------------------------------------------ acomodar
    /** Lleva unas cosas a otra carpeta. Devuelve cuántas cambiaron de lugar; lo que no cabe ahí se queda donde está. */
    suspend fun mover(cosas: List<Cosa>, destino: Long): Int = base.withTransaction {
        val todas = dc.lista()
        if (destino != 0L && todas.none { it.id == destino && it.borrado == 0L }) return@withTransaction 0
        var n = 0
        for (x in cosas) {
            if (x.lugar == destino) continue
            when (x) {
                is Cosa.DeCarpeta -> if (Arbol.puedeMover(todas, x.id, destino)) { dc.actualizar(x.c.copy(padre = destino, orden = 0)); n++ }
                is Cosa.DeTrabajo -> { dt.mover(x.id, destino); dt.ordenar(x.id, 0); n++ }
            }
        }
        n
    }

    /** Vuelve a poner cada cosa donde estaba antes de moverla. */
    suspend fun regresar(cosas: List<Cosa>) = base.withTransaction {
        for (x in cosas) when (x) {
            is Cosa.DeCarpeta -> dc.una(x.id)?.let { dc.actualizar(it.copy(padre = x.lugar, orden = x.orden)) }
            is Cosa.DeTrabajo -> { dt.mover(x.id, x.lugar); dt.ordenar(x.id, x.orden) }
        }
    }

    /** Guarda el orden en que la persona dejó lo que se ve en una carpeta. */
    suspend fun acomodar(enOrden: List<Cosa>) = base.withTransaction {
        enOrden.forEachIndexed { i, x -> if (x is Cosa.DeCarpeta) dc.ordenar(x.id, i + 1L) else dt.ordenar(x.id, i + 1L) }
    }

    // ------------------------------------------------------------ papelera
    /** Manda a la papelera. Una carpeta se lleva lo que tiene dentro, y así mismo vuelve. */
    suspend fun aPapelera(cosas: List<Cosa>) = base.withTransaction {
        val ahora = System.currentTimeMillis()
        val todas = dc.lista()
        val hojas = dt.lista()
        for (x in cosas) when (x) {
            is Cosa.DeCarpeta -> {
                val dentro = Arbol.dentro(todas, x.id)
                dc.borrar(x.id, ahora, 0)
                todas.filter { it.id in dentro && it.borrado == 0L }.forEach { dc.borrar(it.id, ahora, x.id) }
                hojas.filter { (it.lugar == x.id || it.lugar in dentro) && it.borrado == 0L }.forEach { dt.borrar(it.id, ahora, x.id) }
            }
            is Cosa.DeTrabajo -> dt.borrar(x.id, ahora, 0)
        }
    }

    suspend fun audioAPapelera(id: Long) = da.borrar(id, System.currentTimeMillis(), 0)

    /** Cuánto hay dentro de una carpeta, para decirlo antes de eliminarla. */
    suspend fun contenido(id: Long): Pair<Int, Int> {
        val dentro = Arbol.dentro(dc.lista().filter { it.borrado == 0L }, id)
        return dentro.size to dt.lista().count { it.borrado == 0L && (it.lugar == id || it.lugar in dentro) }
    }

    /** Devuelve algo a su lugar. Si la carpeta donde estaba ya no existe, queda en la raíz. */
    suspend fun restaurar(e: Eliminado) = base.withTransaction {
        val vivas = dc.lista().filter { it.borrado == 0L }.map { it.id }.toSet()
        when (e) {
            is Eliminado.DeCarpeta -> {
                dc.borrar(e.c.id, 0, 0)
                if (e.c.padre !in vivas) dc.una(e.c.id)?.let { dc.actualizar(it.copy(padre = 0)) }
                dc.lista().filter { it.borradoCon == e.c.id }.forEach { dc.borrar(it.id, 0, 0) }
                dt.lista().filter { it.borradoCon == e.c.id }.forEach { dt.borrar(it.id, 0, 0) }
            }
            is Eliminado.DeTrabajo -> { dt.borrar(e.t.id, 0, 0); if (e.t.lugar != 0L && e.t.lugar !in vivas) dt.mover(e.t.id, 0) }
            is Eliminado.DeAudio -> da.borrar(e.a.id, 0, 0)
        }
    }

    /** Saca un solo trabajo de una carpeta que sigue en la papelera. */
    suspend fun rescatar(t: Trabajo) = restaurar(Eliminado.DeTrabajo(t))

    /** Borra de verdad. No hay vuelta atrás: siempre se confirma antes. */
    suspend fun eliminar(e: Eliminado) = withContext(Dispatchers.IO) {
        when (e) {
            is Eliminado.DeCarpeta -> {
                dt.lista().filter { it.borradoCon == e.c.id }.forEach { quitar(it) }
                dc.lista().filter { it.borradoCon == e.c.id }.forEach { dc.eliminar(it.id) }
                dc.eliminar(e.c.id)
            }
            is Eliminado.DeTrabajo -> quitar(e.t)
            is Eliminado.DeAudio -> { da.eliminar(e.a.id); File(audios, e.a.archivo).delete(); File(audios, e.a.archivo.substringBeforeLast('.') + ".onda").delete() }
        }
        Unit
    }

    private suspend fun quitar(t: Trabajo) {
        // las grabaciones son independientes: se quedan en Audio aunque ya no exista la nota
        da.lista().filter { it.trabajoId == t.id }.forEach { da.actualizar(it.copy(trabajoId = 0, hoja = "")) }
        trabajos.eliminar(t.id)
    }

    /** Lo que lleva demasiado en la papelera se va solo. */
    suspend fun caducar(ahora: Long = System.currentTimeMillis()) {
        val limite = ahora - DIAS * 86_400_000L
        dc.lista().filter { it.borrado in 1 until limite && it.borradoCon == 0L }.forEach { eliminar(Eliminado.DeCarpeta(it, 0, emptyList())) }
        dt.lista().filter { it.borrado in 1 until limite && it.borradoCon == 0L }.forEach { eliminar(Eliminado.DeTrabajo(it)) }
        da.lista().filter { it.borrado in 1 until limite }.forEach { eliminar(Eliminado.DeAudio(it)) }
    }

    companion object {
        /** Días que algo espera en la papelera. */
        const val DIAS = 30

        fun nombreLibre(nombre: String, usados: List<String>): String {
            if (usados.none { it.equals(nombre, ignoreCase = true) }) return nombre
            var i = 2
            while (usados.any { it.equals("$nombre $i", ignoreCase = true) }) i++
            return "$nombre $i"
        }
    }
}

/** Sin acentos ni mayúsculas y con las mismas letras: «Física» y «fisica» se encuentran igual, y las posiciones coinciden. */
internal fun String.plano(): String {
    val s = StringBuilder(length)
    for (x in this) s.append(when (val c = x.lowercaseChar()) { 'á', 'à', 'ä', 'â' -> 'a'; 'é', 'è', 'ë', 'ê' -> 'e'; 'í', 'ì', 'ï', 'î' -> 'i'; 'ó', 'ò', 'ö', 'ô' -> 'o'; 'ú', 'ù', 'ü', 'û' -> 'u'; else -> c })
    return s.toString()
}

/** El pedazo de un texto donde aparece lo que se buscó. */
internal fun fragmento(texto: String, buscado: String): String? {
    val q = buscado.trim().plano()
    val i = if (q.isEmpty()) -1 else texto.plano().indexOf(q)
    if (i < 0) return null
    val a = if (i < 34) 0 else texto.lastIndexOf(' ', i - 24).let { if (it < 0) 0 else it + 1 }
    return (if (a > 0) "…" else "") + texto.substring(a, minOf(texto.length, i + 90)).replace('\n', ' ') + if (texto.length > i + 90) "…" else ""
}
