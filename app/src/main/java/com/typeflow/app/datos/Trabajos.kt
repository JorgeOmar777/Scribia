package com.typeflow.app.datos

import com.typeflow.app.motor.Avance
import com.typeflow.app.motor.Motor
import com.typeflow.app.motor.textos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.random.Random

/** Lo que el motor quiere que la persona sepa después de generar. */
internal data class Avisos(val faltan: List<String>, val prestados: List<String>, val modelo: List<String>, val truncado: Boolean) {
    /** Frase corta para mostrar, o null si todo salió con la letra elegida. */
    fun resumen(respaldo: String, cursiva: Boolean): String? = buildList {
        if (faltan.isNotEmpty()) add("No se pudo escribir: ${faltan.joinToString(" ")}")
        if (prestados.isNotEmpty()) add("Con «$respaldo» porque no tienen muestra: ${prestados.joinToString(" ")}")
        if (modelo.isNotEmpty()) add((if (cursiva) "Con la cursiva modelo porque no tienen muestra: " else "Con la forma modelo porque no los has practicado: ") + modelo.joinToString(" "))
        if (truncado) add("El texto es muy largo: se generaron las primeras 40 páginas.")
    }.joinToString("\n").ifEmpty { null }

    companion object {
        fun deJson(o: JSONObject?) = Avisos(o?.optJSONArray("faltan").textos(), o?.optJSONArray("prestados").textos(), o?.optJSONArray("modelo").textos(), o?.optBoolean("truncado") ?: false)
    }
}

/**
 * Mis trabajos. Cada documento tiene su carpeta con la escena editable, las páginas y una copia de la
 * tipografía, los símbolos y la foto de fondo con que se hizo. Por eso se abre igual aunque después se
 * cambie o se borre cualquiera de ellos, y una palabra agregada sale con la misma letra.
 */
internal class Trabajos(
    private val raiz: File,
    private val dao: TrabajosDao,
    private val tipografias: Tipografias,
    private val fondos: Fondos,
    private val ajustes: Ajustes
) {
    /** Los que no están en la papelera, del modificado más recientemente al más viejo. */
    val todos: Flow<List<Trabajo>> = dao.todos()
    private val base get() = File(raiz, "trabajos")

    fun observar(id: Long) = dao.observar(id)
    suspend fun uno(id: Long) = dao.uno(id)
    fun carpeta(t: Trabajo) = File(base, t.carpeta)
    fun escena(t: Trabajo) = File(carpeta(t), "escena.npz")
    fun miniatura(t: Trabajo) = File(carpeta(t), "miniatura.jpg")
    fun paginas(t: Trabajo): List<File> = (1..t.paginas).map { File(carpeta(t), "pagina_$it.jpg") }

    /** Genera un documento y lo deja guardado. */
    suspend fun generar(tipo: String, texto: String, estilo: Estilo, avance: Avance?, lugar: Long = 0): Pair<Trabajo, Avisos> {
        val nombre = UUID.randomUUID().toString().take(12)
        val c = File(base, nombre)
        try {
            val conf = configuracion(estilo, c, congelar = true)
            val r = Motor.json("generar", tipo, texto, conf.toString(), c.absolutePath, avance)
            val t = registro(tipo, texto, estilo, r, nombre).copy(lugar = lugar)
            return t.copy(id = dao.agregar(t)) to Avisos.deJson(r.optJSONObject("avisos"))
        } catch (e: Throwable) {
            withContext(Dispatchers.IO) { c.deleteRecursively() }
            throw e
        }
    }

    /**
     * Nota nueva. Con [portada] es una libreta. Una nota suelta no aparece en la biblioteca hasta que tiene algo: con
     * cero páginas todavía no cuenta (ver TrabajosDao.todos).
     */
    suspend fun crearNota(lugar: Long = 0, titulo: String = "", portada: String = ""): Trabajo {
        val ahora = System.currentTimeMillis()
        val t = Trabajo(
            titulo = titulo.ifEmpty { SIN_TITULO }, tipo = Tipo.NOTA, texto = "", tipografia = "", perfil = Perfil.MOLDE, fondo = "", tinta = "", margenes = "{}", mate = "{}", config = "{}",
            paginas = if (portada.isEmpty()) 0 else 1, carpeta = UUID.randomUUID().toString().take(12), creado = ahora, modificado = ahora, abierto = ahora, lugar = lugar, portada = portada
        )
        return t.copy(id = dao.agregar(t))
    }

    /** Deja al día el registro de una nota después de guardarla. */
    suspend fun anotar(id: Long, hojas: Int, texto: String) = dao.anotar(id, hojas, texto, System.currentTimeMillis())

    private fun registro(tipo: String, texto: String, estilo: Estilo, r: JSONObject, carpeta: String): Trabajo {
        val conf = r.getJSONObject("config")
        val ahora = System.currentTimeMillis()
        return Trabajo(
            titulo = if (tipo == Tipo.CALCULO) tituloDe(legible(texto), "Cálculo") else tituloDe(texto, "Texto"), tipo = tipo, texto = texto,
            tipografia = nombreTipografia(estilo.tipografia), perfil = tipografias.buscar(estilo.tipografia.id)?.estilo ?: Perfil.MOLDE,
            fondo = fondos.buscar(estilo.fondo)?.nombre ?: "Rayado", tinta = r.getString("tinta"),
            margenes = conf.optJSONObject("geometria")?.toString() ?: "{}", mate = conf.optJSONObject("mate")?.toString() ?: "{}",
            config = conf.toString(), paginas = r.getJSONArray("paginas").length(), carpeta = carpeta, creado = ahora, modificado = ahora, abierto = ahora
        )
    }

    /** Anota el resultado de editar: el texto, las páginas y que hubo un cambio más. */
    suspend fun editado(id: Long, r: JSONObject, contar: Boolean = true) {
        val t = dao.uno(id) ?: return
        val texto = r.optString("texto", t.texto)
        dao.actualizar(
            t.copy(
                texto = if (t.tipo == Tipo.NOTA) texto.trim() else texto, tinta = r.optString("tinta", t.tinta),
                config = r.optJSONObject("config")?.toString() ?: t.config, paginas = r.getJSONArray("paginas").length(),
                modificado = System.currentTimeMillis(), ediciones = t.ediciones + if (contar) 1 else 0,
                titulo = if (t.titulo == SIN_TITULO && texto.isNotBlank()) tituloDe(texto, t.titulo) else t.titulo
            )
        )
    }

    suspend fun renombrar(id: Long, titulo: String) {
        val t = dao.uno(id) ?: return
        dao.actualizar(t.copy(titulo = titulo.trim().ifEmpty { t.titulo }))
    }

    /** Color de la portada; vacío para que vuelva a ser una nota suelta. */
    suspend fun portada(id: Long, color: String) {
        dao.uno(id)?.let { dao.actualizar(it.copy(portada = color)) }
    }

    suspend fun cambiarFondo(id: Long, nombre: String) {
        dao.uno(id)?.let { dao.actualizar(it.copy(fondo = nombre)) }
    }

    /** Anota que se abrió, para Recientes. */
    suspend fun abierto(id: Long) = dao.abierto(id, System.currentTimeMillis())

    /** Copia completa e independiente. [lugar] nulo la deja junto al original. */
    suspend fun duplicar(id: Long, lugar: Long? = null, mismoNombre: Boolean = false): Long? = withContext(Dispatchers.IO) {
        val t = dao.uno(id) ?: return@withContext null
        val nombre = UUID.randomUUID().toString().take(12)
        carpeta(t).copyRecursively(File(base, nombre), overwrite = true)
        val ahora = System.currentTimeMillis()
        dao.agregar(
            t.copy(
                id = 0, titulo = if (mismoNombre) t.titulo else t.titulo + " (copia)", carpeta = nombre, creado = ahora, modificado = ahora, abierto = ahora,
                lugar = lugar ?: t.lugar, favorito = false, orden = 0
            )
        )
    }

    /** Una copia de un documento como nota libre: mismos trazos y mismo papel, pero todo se puede mover, borrar y anotar. */
    suspend fun aNota(id: Long): Trabajo? = withContext(Dispatchers.IO) {
        val t = dao.uno(id) ?: return@withContext null
        val x = crearNota(t.lugar, t.titulo + " (nota)")
        // la nota se arma con esta escena al abrirla por primera vez
        carpeta(x).mkdirs()
        escena(t).copyTo(escena(x), overwrite = true)
        dao.aparecer(x.id)
        x
    }

    /** Borra para siempre el registro y sus archivos. Desde la interfaz siempre se pasa antes por la papelera (ver Biblioteca). */
    suspend fun eliminar(id: Long) = withContext(Dispatchers.IO) {
        val t = dao.uno(id) ?: return@withContext
        dao.eliminar(id)
        carpeta(t).deleteRecursively()
        Unit
    }

    /** Quita lo que quedó a medias porque el teléfono cerró la app: carpetas sin registro y notas que nunca tuvieron nada. */
    suspend fun limpiar() = withContext(Dispatchers.IO) {
        dao.lista().filter { it.tipo == Tipo.NOTA && it.paginas == 0 && !File(carpeta(it), "nota.json").isFile && !escena(it).isFile }.forEach { dao.eliminar(it.id) }
        val vivas = dao.carpetas().toSet()
        val limite = System.currentTimeMillis() - 6 * 3600_000L
        base.listFiles { f -> f.isDirectory && f.name !in vivas && f.lastModified() < limite }?.forEach { it.deleteRecursively() }
        Unit
    }

    /** Con qué letra se escribió un documento. Los de antes recuerdan a las incluidas por el nombre de su carpeta. */
    fun letraDe(t: Trabajo): String = runCatching { JSONObject(t.config).getJSONObject("tipografia") }.getOrNull()?.takeIf { it.optString("tipo") == "incluida" }?.let { Tipografias.nombreIncluida(it.optString("nombre")) } ?: t.tipografia
    fun nombreTipografia(r: RefTipografia): String = if (r.propia) tipografias.buscar(r.id)?.nombre ?: "Tipografía borrada" else Tipografias.nombreIncluida(r.id)

    /**
     * Traduce un estilo a la configuración del motor. Con [congelar], copia a la carpeta del documento
     * la tipografía, los símbolos y la foto que usa.
     */
    suspend fun configuracion(e: Estilo, carpeta: File, congelar: Boolean): JSONObject = withContext(Dispatchers.IO) {
        val o = JSONObject()
        val propia = if (e.tipografia.propia) tipografias.buscar(e.tipografia.id) else null
        if (e.tipografia.propia) checkNotNull(propia) { "Esa tipografía ya no existe. Elige otra en Ajustes de escritura." }
        if (propia != null) {
            check(propia.total > 0) { "«${propia.nombre}» todavía no tiene letras. Practica algunas antes de usarla." }
            val origen = tipografias.carpeta(propia.id)
            val ruta = if (congelar) File(carpeta, "tipografia").also { origen.copyRecursively(it, overwrite = true) } else origen
            o.put("tipografia", JSONObject().put("tipo", "propia").put("nombre", propia.nombre).put("ruta", ruta.absolutePath).put("respaldo", tipografias.referenciaParaMotor(propia)))
            o.put("conectada", propia.conectada)
        } else {
            o.put("tipografia", JSONObject().put("tipo", "incluida").put("nombre", e.tipografia.id))
        }
        val fondo = fondos.buscar(e.fondo) ?: fondos.buscar("rayas")
        val datos = JSONObject(fondo?.datos?.toString() ?: """{"tipo":"digital","diseno":"rayas"}""")
        if (congelar && datos.optString("tipo") == "foto") {
            carpeta.mkdirs()
            val copia = File(carpeta, "fondo.jpg")
            File(datos.getString("imagen")).copyTo(copia, overwrite = true)
            datos.put("imagen", copia.absolutePath)
        }
        o.put("fondo", datos).put("tinta", e.tinta).put("semilla", Random.nextInt(1, 2_000_000_000))
        o.put("tamano", 0.62 * e.tamano).put("tamano_mate", e.tamano.toDouble())
        o.put("espaciado", e.espaciado.toDouble()).put("espaciado_palabras", e.espaciadoPalabras.toDouble())
        if (datos.optString("tipo") != "foto") e.margenes?.let { m ->
            o.put("margenes", JSONObject().put("izq", m.izquierdo * PX_MM).put("der", m.derecho * PX_MM)
                .put("inf", m.inferior * PX_MM).put("primera", m.superior * PX_MM + 50.0))
        }
        val mate = JSONObject().put("formato", e.formato).put("aplicar", e.aplicar)
            .put("subrayado", ajustes.subrayado.value.aJson()).put("recuadro", ajustes.recuadro.value.aJson())
        if (e.simbolosPropios && tipografias.simbolos.value.total > 0) {
            val origen = tipografias.carpeta(Tipografias.SIMBOLOS)
            val ruta = if (congelar) File(carpeta, "simbolos").also { origen.copyRecursively(it, overwrite = true) } else origen
            mate.put("simbolos", ruta.absolutePath)
        }
        o.put("mate", mate)
    }

    companion object {
        const val PX_MM = 1700.0 / 215.9
        const val SIN_TITULO = "Nota sin título"
    }
}
