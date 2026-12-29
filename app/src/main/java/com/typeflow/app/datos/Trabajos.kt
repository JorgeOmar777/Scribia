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

/** Cómo va lo que se está cambiando respecto a lo que ya está en el teléfono. */
internal enum class Guardado { Listo, Pendiente, Guardando, Falla }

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
    /** Cuándo se abrió la app esta vez. */
    private val arranque = System.currentTimeMillis()
    /** Lo que está en la pantalla. Al volver a una app que Android cerró, una hoja en blanco sigue siendo la de la persona: la limpieza no la toca. */
    private val enPantalla = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    fun alAbrir(id: Long) { enPantalla += id }
    fun alCerrar(id: Long) { enPantalla -= id }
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

    /** Una hoja en blanco para escribirla con el teclado. Como las notas, no aparece en la biblioteca hasta que dice algo. */
    suspend fun crearEnBlanco(estilo: Estilo, lugar: Long = 0): Trabajo {
        val nombre = UUID.randomUUID().toString().take(12)
        val c = File(base, nombre)
        try {
            val r = Motor.json("documento_nuevo", configuracion(estilo, c, congelar = true).toString(), c.absolutePath)
            val t = registro(Tipo.TEXTO, "", estilo, r, nombre).copy(titulo = SIN_TITULO_DOC, paginas = 0, lugar = lugar)
            return t.copy(id = dao.agregar(t))
        } catch (e: Throwable) {
            withContext(Dispatchers.IO) { c.deleteRecursively() }
            throw e
        }
    }

    /** Lo que se lleva escrito, anotado sin esperar a que se vuelvan a pintar las páginas. */
    suspend fun escrito(id: Long, texto: String, paginas: Int) = dao.anotar(id, paginas, texto, System.currentTimeMillis())

    /**
     * Otra letra para seguir escribiendo en un documento. Se copia dentro de él: lo escrito con ella no depende de que la
     * tipografía siga existiendo.
     */
    suspend fun letraParaEscribir(t: Trabajo, r: RefTipografia): JSONObject = withContext(Dispatchers.IO) {
        val o = JSONObject()
        if (r.propia) {
            val p = checkNotNull(tipografias.buscar(r.id)) { "Esa tipografía ya no existe." }
            check(p.total > 0) { "«${p.nombre}» todavía no tiene letras. Agrega algunas antes de usarla." }
            val copia = File(carpeta(t), "letras/${p.id}")
            tipografias.carpeta(p.id).copyRecursively(copia, overwrite = true)
            o.put("letra", p.id).put("conectada", p.conectada)
                .put("tipografia", JSONObject().put("tipo", "propia").put("nombre", p.nombre).put("ruta", copia.absolutePath).put("respaldo", tipografias.referenciaParaMotor(p)))
        } else o.put("letra", "incluida:" + r.id).put("tipografia", JSONObject().put("tipo", "incluida").put("nombre", r.id))
    }

    /** Si la app se cerró antes de volver a pintar las páginas de un documento, las pone al día. Devuelve si hizo falta. */
    suspend fun repintar(t: Trabajo): Boolean {
        val e = escena(t)
        if (t.tipo == Tipo.NOTA || !File(e.parentFile, PENDIENTE).isFile) return false
        val r = Motor.json("repintar", e.absolutePath)
        if (!r.has("paginas")) return false
        editado(t.id, r)
        return true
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
        val conf = r.optJSONObject("config")
        dao.actualizar(
            t.copy(
                // con el teclado se puede cambiar la hoja de un documento ya escrito
                fondo = conf?.optJSONObject("estilo")?.optString("fondo")?.let { fondos.buscar(it)?.nombre } ?: t.fondo, margenes = conf?.optJSONObject("geometria")?.toString() ?: t.margenes,
                texto = if (t.tipo == Tipo.NOTA) texto.trim() else texto, tinta = r.optString("tinta", t.tinta),
                config = conf?.toString() ?: t.config, paginas = r.getJSONArray("paginas").length(),
                modificado = System.currentTimeMillis(), ediciones = t.ediciones + if (contar) 1 else 0,
                titulo = if ((t.titulo == SIN_TITULO || t.titulo == SIN_TITULO_DOC) && texto.isNotBlank()) tituloDe(texto, t.titulo) else t.titulo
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
        // solo lo que ya estaba al abrir la app: una hoja que se acaba de empezar también está en blanco y no se toca
        val antes = dao.lista().filter { it.creado < arranque }
        val enBlanco = antes.filter { it.paginas == 0 }
        // si la app se cerró escribiendo, lo escrito está a salvo pero las imágenes de sus páginas se quedaron atrás
        antes.filter { it.tipo != Tipo.NOTA && it.paginas > 0 && it.id !in enPantalla && File(carpeta(it), PENDIENTE).isFile }.forEach { runCatching { repintar(it) } }
        enBlanco.filter { it.tipo == Tipo.NOTA && it.id !in enPantalla && !File(carpeta(it), "nota.json").isFile && !escena(it).isFile }.forEach { dao.eliminar(it.id) }
        // un documento en blanco con algo guardado se recupera; si nunca se escribió nada en él, se va
        enBlanco.filter { it.tipo != Tipo.NOTA && it.id !in enPantalla }.forEach { t -> if (File(carpeta(t), PENDIENTE).isFile) runCatching { repintar(t) } else dao.eliminar(t.id) }
        val vivas = dao.carpetas().toSet()
        val limite = System.currentTimeMillis() - 6 * 3600_000L
        base.listFiles { f -> f.isDirectory && f.name !in vivas && f.lastModified() < limite }?.forEach { it.deleteRecursively() }
        Unit
    }

    /** Las notas que había al abrir la app y que nadie está escribiendo ahora. */
    suspend fun notasCerradas(): List<Trabajo> = dao.lista().filter { it.tipo == Tipo.NOTA && it.paginas > 0 && it.creado < arranque && it.id !in enPantalla }
    suspend fun redibujado(id: Long) = dao.redibujado(id)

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
        val datos = e.hojaDe(fondo?.datos ?: JSONObject("""{"tipo":"digital","diseno":"rayas"}"""))
        if (congelar && datos.optString("tipo") == "foto") {
            carpeta.mkdirs()
            val copia = File(carpeta, "fondo.jpg")
            File(datos.getString("imagen")).copyTo(copia, overwrite = true)
            datos.put("imagen", copia.absolutePath)
        }
        o.put("fondo", datos).put("tinta", e.tinta).put("semilla", Random.nextInt(1, 2_000_000_000))
        o.put("tamano", 0.62 * e.tamano).put("tamano_mate", e.tamano.toDouble())
        o.put("espaciado", e.espaciado.toDouble()).put("espaciado_palabras", e.espaciadoPalabras.toDouble())
        if (datos.optString("tipo") != "foto") e.margenes?.let { o.put("margenes", it.paraMotor()) }
        val mate = JSONObject().put("formato", e.formato).put("aplicar", e.aplicar)
            .put("subrayado", ajustes.subrayado.value.aJson()).put("recuadro", ajustes.recuadro.value.aJson())
        if (e.simbolosPropios && tipografias.simbolos.value.total > 0) {
            val origen = tipografias.carpeta(Tipografias.SIMBOLOS)
            val ruta = if (congelar) File(carpeta, "simbolos").also { origen.copyRecursively(it, overwrite = true) } else origen
            mate.put("simbolos", ruta.absolutePath)
        }
        o.put("mate", mate)
        // con qué se pidió, para poder volver a escribirlo partiendo de lo mismo
        if (congelar) o.put("estilo", e.aJson())
        o
    }

    /** Una hoja para un documento que ya existe. Si es una foto, el documento se queda con su propia copia: así no depende de Mis fondos. */
    suspend fun hojaPara(t: Trabajo, e: Estilo, f: Fondo): JSONObject = withContext(Dispatchers.IO) {
        val datos = e.hojaDe(f.datos)
        if (f.esFoto) {
            val foto = File(datos.getString("imagen"))
            val copia = File(carpeta(t), "fondo_${f.id}_${foto.lastModified()}.jpg")
            if (!copia.isFile) { val tmp = File(copia.path + ".tmp"); foto.copyTo(tmp, overwrite = true); check(tmp.renameTo(copia)) { "No se pudo guardar la foto de la hoja." } }
            datos.put("imagen", copia.absolutePath)
        }
        datos
    }

    /** Los ajustes con los que se hizo un documento. Los de versiones anteriores no los guardaban: se toma lo que se pueda saber. */
    fun estiloDe(t: Trabajo): Estilo {
        val c = runCatching { JSONObject(t.config) }.getOrDefault(JSONObject())
        c.optJSONObject("estilo")?.let { return Estilo.deJson(it.toString()) }
        val e = ajustes.estilo.value
        val g = c.optJSONObject("tipografia")
        val propia = tipografias.todas.value.firstOrNull { it.nombre == t.tipografia }
        return e.copy(
            tipografia = if (g?.optString("tipo") == "incluida") RefTipografia(false, g.optString("nombre")) else propia?.let { RefTipografia(true, it.id) } ?: e.tipografia,
            tinta = t.tinta, fondo = fondos.todos.value.firstOrNull { it.nombre == t.fondo }?.id ?: e.fondo, tamano = (c.optDouble("tamano", 0.62) / 0.62).toFloat()
        )
    }

    /**
     * Vuelve a escribir un documento completo. Primero se genera aparte; solo si sale bien ocupa el lugar del anterior,
     * que se va entero a la papelera por si se prefiere.
     */
    suspend fun regenerar(id: Long, texto: String, estilo: Estilo, avance: Avance?): Pair<Trabajo, Avisos> {
        val t = checkNotNull(dao.uno(id)) { "Este trabajo ya no existe." }
        val nombre = UUID.randomUUID().toString().take(12)
        val c = File(base, nombre)
        try {
            val r = Motor.json("generar", t.tipo, texto, configuracion(estilo, c, congelar = true).toString(), c.absolutePath, avance)
            val x = registro(t.tipo, texto, estilo, r, nombre)
            val ahora = System.currentTimeMillis()
            val nuevo = x.copy(
                id = id, titulo = t.titulo, creado = t.creado, abierto = ahora, modificado = ahora, ediciones = t.ediciones + 1, lugar = t.lugar, favorito = t.favorito, orden = t.orden, portada = t.portada
            )
            dao.cambiar(nuevo, t.copy(id = 0, titulo = t.titulo + " (antes de regenerar)", borrado = ahora, borradoCon = 0, favorito = false))
            return nuevo to Avisos.deJson(r.optJSONObject("avisos"))
        } catch (e: Throwable) {
            withContext(Dispatchers.IO) { c.deleteRecursively() }
            throw e
        }
    }

    companion object {
        const val PX_MM = 1700.0 / 215.9
        const val SIN_TITULO = "Nota sin título"
        const val SIN_TITULO_DOC = "Documento sin título"
        /** Marca que deja el motor cuando las imágenes de un documento están atrasadas respecto a lo escrito. */
        private const val PENDIENTE = "pendiente"
    }
}
