package com.typeflow.app.datos

import android.content.Context
import com.typeflow.app.lienzo.Trazo
import com.typeflow.app.nota.Archivo
import com.typeflow.app.nota.Ayudas
import com.typeflow.app.nota.Papel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** Qué tipografía usar: una incluida (Ian, Jorge) o una propia, por su identificador. */
internal data class RefTipografia(val propia: Boolean, val id: String) {
    fun aTexto() = (if (propia) "propia:" else "incluida:") + id

    companion object {
        val INICIAL = RefTipografia(false, "Ian")
        fun de(s: String?): RefTipografia = when {
            s == null -> INICIAL
            s.startsWith("propia:") -> RefTipografia(true, s.substringAfter(':'))
            else -> RefTipografia(false, s.substringAfter(':').ifEmpty { "Ian" })
        }
    }
}

/** Márgenes en milímetros, medidos sobre una hoja carta. */
internal data class Margenes(val izquierdo: Float, val derecho: Float, val superior: Float, val inferior: Float) {
    /** En píxeles de la hoja. `primera` es la raya del primer renglón: la letra sube unos 50 sobre ella. */
    fun paraMotor(): JSONObject = JSONObject().put("izq", izquierdo * Trabajos.PX_MM).put("der", derecho * Trabajos.PX_MM).put("inf", inferior * Trabajos.PX_MM).put("primera", superior * Trabajos.PX_MM + 50.0)
}

/** Línea o recuadro de la respuesta: automático o dibujado por la persona, con sus ajustes. */
internal data class DisenoMarca(
    val trazos: List<Trazo> = emptyList(),
    /** Tamaño del ejemplo sobre el que se dibujó, en alturas de «a». */
    val ref: Pair<Float, Float> = 4f to 1.6f,
    val grosor: Float = 1f,
    val tamano: Float = 1f,
    val dx: Float = 0f,
    val dy: Float = 0f
) {
    fun aJson(): JSONObject = JSONObject().put("grosor", grosor.toDouble()).put("tamano", tamano.toDouble())
        .put("dx", dx.toDouble()).put("dy", dy.toDouble())
        .put("ref", JSONArray().put(ref.first.toDouble()).put(ref.second.toDouble()))
        .put("trazos", JSONArray().also { a -> trazos.forEach { a.put(it.aJson()) } })

    companion object {
        fun deJson(s: String?): DisenoMarca = if (s.isNullOrEmpty()) DisenoMarca() else runCatching {
            val o = JSONObject(s)
            val a = o.optJSONArray("trazos") ?: JSONArray()
            val r = o.optJSONArray("ref")
            DisenoMarca(
                (0 until a.length()).map { Trazo.deJson(a.getJSONArray(it)) },
                if (r != null) r.getDouble(0).toFloat() to r.getDouble(1).toFloat() else 4f to 1.6f,
                o.optDouble("grosor", 1.0).toFloat(), o.optDouble("tamano", 1.0).toFloat(),
                o.optDouble("dx", 0.0).toFloat(), o.optDouble("dy", 0.0).toFloat()
            )
        }.getOrDefault(DisenoMarca())
    }
}

internal object Formato {
    const val NORMAL = "normal"
    const val SUBRAYADA = "subrayada"
    const val RECUADRO = "recuadro"
}

/** Todo lo que decide cómo se ve un documento nuevo. Es lo que se elige en «Ajustes de escritura». */
internal data class Estilo(
    val tipografia: RefTipografia = RefTipografia.INICIAL,
    val tinta: String = "grafito:HB",
    val fondo: String = "rayas",
    val tamano: Float = 1f,
    val espaciado: Float = 1f,
    val espaciadoPalabras: Float = 1f,
    /** null = los márgenes propios de la hoja elegida. */
    val margenes: Margenes? = null,
    val formato: String = Formato.NORMAL,
    /** ultima = solo la respuesta final; cada = la de cada ejercicio. */
    val aplicar: String = "ultima",
    val simbolosPropios: Boolean = true,
    /** De qué tamaño es la hoja: uno de [PAPELES]. En una hoja hecha con una foto manda la foto. */
    val papel: String = PAPELES[0],
    val acostada: Boolean = false
) {
    /** Ancho y alto de la hoja, en píxeles. */
    fun medidas(): Pair<Int, Int> {
        val (_, ancho, alto) = Papel.TAMANOS.firstOrNull { it.first == papel } ?: Papel.TAMANOS.first()
        val a = (ancho * Trabajos.PX_MM).roundToInt(); val b = (alto * Trabajos.PX_MM).roundToInt()
        return if (acostada) b to a else a to b
    }

    /** Cómo es una hoja, del tamaño elegido. [datos] es lo que guarda [Fondo.datos]. */
    fun hojaDe(datos: JSONObject): JSONObject = JSONObject(datos.toString()).also { o ->
        val (a, b) = medidas()
        if (o.optString("tipo") == "foto" || a == CARTA.first && b == CARTA.second) o.remove("medidas") else o.put("medidas", JSONArray().put(a).put(b))
    }

    fun aJson(): JSONObject = JSONObject().put("tipografia", tipografia.aTexto()).put("tinta", tinta).put("fondo", fondo)
        .put("tamano", tamano.toDouble()).put("espaciado", espaciado.toDouble()).put("palabras", espaciadoPalabras.toDouble())
        .put("formato", formato).put("aplicar", aplicar).put("simbolos", simbolosPropios).put("papel", papel).put("acostada", acostada).also { o ->
            margenes?.let { o.put("margenes", JSONArray().put(it.izquierdo.toDouble()).put(it.derecho.toDouble()).put(it.superior.toDouble()).put(it.inferior.toDouble())) }
        }

    companion object {
        /** Tamaños de hoja para los documentos. Sus medidas están en [Papel.TAMANOS]. */
        val PAPELES = listOf("Carta", "A4", "Oficio", "Media carta", "A5")
        private val CARTA = 1700 to 2200

        fun deJson(s: String?): Estilo = if (s.isNullOrEmpty()) Estilo() else runCatching {
            val o = JSONObject(s)
            val m = o.optJSONArray("margenes")
            Estilo(
                RefTipografia.de(o.optString("tipografia")), o.optString("tinta", "grafito:HB"), o.optString("fondo", "rayas"),
                o.optDouble("tamano", 1.0).toFloat(), o.optDouble("espaciado", 1.0).toFloat(), o.optDouble("palabras", 1.0).toFloat(),
                m?.let { Margenes(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), it.getDouble(2).toFloat(), it.getDouble(3).toFloat()) },
                o.optString("formato", Formato.NORMAL), o.optString("aplicar", "ultima"), o.optBoolean("simbolos", true),
                o.optString("papel").takeIf { it in PAPELES } ?: PAPELES[0], o.optBoolean("acostada")
            )
        }.getOrDefault(Estilo())
    }
}

/** Preferencias de la app. Los borradores también se guardan aquí: cerrar la app no borra lo escrito. */
internal class Ajustes(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("typeflow", Context.MODE_PRIVATE)

    private val _tema = MutableStateFlow(p.getString("tema", "sistema")!!)
    val tema: StateFlow<String> = _tema
    private val _estilo = MutableStateFlow(Estilo.deJson(p.getString("estilo", null)))
    val estilo: StateFlow<Estilo> = _estilo
    private val _subrayado = MutableStateFlow(DisenoMarca.deJson(p.getString("subrayado", null)))
    val subrayado: StateFlow<DisenoMarca> = _subrayado
    private val _recuadro = MutableStateFlow(DisenoMarca.deJson(p.getString("recuadro", null)))
    val recuadro: StateFlow<DisenoMarca> = _recuadro
    private val _alta = MutableStateFlow(p.getBoolean("alta", false))
    /** Exportar PNG a 300 puntos por pulgada en vez de 200. */
    val altaDefinicion: StateFlow<Boolean> = _alta

    fun elegirTema(v: String) { p.edit().putString("tema", v).apply(); _tema.value = v }
    fun elegirEstilo(e: Estilo) { p.edit().putString("estilo", e.aJson().toString()).apply(); _estilo.value = e }
    fun cambiarEstilo(f: (Estilo) -> Estilo) = elegirEstilo(f(_estilo.value))
    fun elegirAlta(v: Boolean) { p.edit().putBoolean("alta", v).apply(); _alta.value = v }

    fun marca(formato: String): DisenoMarca = if (formato == Formato.SUBRAYADA) _subrayado.value else _recuadro.value
    fun elegirMarca(formato: String, d: DisenoMarca) {
        val s = d.aJson().toString()
        if (formato == Formato.SUBRAYADA) { p.edit().putString("subrayado", s).apply(); _subrayado.value = d }
        else { p.edit().putString("recuadro", s).apply(); _recuadro.value = d }
    }

    /** Lo que se escribió y todavía no es un documento. Cada origen («texto», «calculo», «escaneo:12»...) tiene el suyo. */
    fun borrador(clave: String) = Borrador(
        { p.getString("borrador_$clave", "")!! },
        { t -> p.edit().apply { if (t.isEmpty()) remove("borrador_$clave") else putString("borrador_$clave", t) }.apply() }
    )

    // ------------------------------------------------------------ Free Notes
    /** Papel de la última hoja que se configuró: con ese empieza la siguiente nota. */
    var papelNota: Papel
        get() = p.getString("papel_nota", null)?.let { runCatching { Archivo.papel(JSONObject(it)) }.getOrNull() } ?: Papel()
        set(v) = p.edit().putString("papel_nota", Archivo.aJson(v).toString()).apply()
    var ayudasNota: Ayudas
        get() = p.getString("ayudas_nota", null)?.let { s -> runCatching { JSONObject(s).let { o -> Ayudas(o.getBoolean("c"), o.getDouble("paso").toFloat(), o.getBoolean("ac"), o.getBoolean("m"), false, o.getBoolean("vg"), o.getBoolean("ag"), o.getBoolean("al"), o.getBoolean("f")) } }.getOrNull() } ?: Ayudas()
        set(v) = p.edit().putString("ayudas_nota", JSONObject().put("c", v.cuadricula).put("paso", v.paso.toDouble()).put("ac", v.ajustarCuadricula).put("m", v.medidas).put("vg", v.verGuias).put("ag", v.ajustarGuias).put("al", v.alinear).put("f", v.formas).toString()).apply()
    /** Últimas herramientas usadas en notas: digital, real, resaltador, y el grosor de cada una. */
    fun utilNota(k: String, si: String): String = p.getString("util_$k", si)!!
    fun guardarUtilNota(k: String, v: String) = p.edit().putString("util_$k", v).apply()

    /** Preferencias sueltas de una sola pantalla. */
    fun dato(k: String, si: String): String = p.getString("dato_$k", si)!!
    fun guardarDato(k: String, v: String) = p.edit().putString("dato_$k", v).apply()

    // ------------------------------------------------------------ biblioteca
    var ordenBiblioteca: Orden
        get() = runCatching { Orden.valueOf(p.getString("orden", null)!!) }.getOrDefault(Orden.Modificado)
        set(v) = p.edit().putString("orden", v.name).apply()
    var enLista: Boolean
        get() = p.getBoolean("en_lista", false)
        set(v) = p.edit().putBoolean("en_lista", v).apply()

    var practicarGuia: Boolean
        get() = p.getBoolean("guia", true)
        set(v) = p.edit().putBoolean("guia", v).apply()
    var soloLapiz: Boolean
        get() = p.getBoolean("solo_lapiz", false)
        set(v) = p.edit().putBoolean("solo_lapiz", v).apply()
}
