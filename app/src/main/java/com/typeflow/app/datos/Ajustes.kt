package com.typeflow.app.datos

import android.content.Context
import com.typeflow.app.lienzo.Trazo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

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
internal data class Margenes(val izquierdo: Float, val derecho: Float, val superior: Float, val inferior: Float)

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
    val simbolosPropios: Boolean = true
) {
    fun aJson(): JSONObject = JSONObject().put("tipografia", tipografia.aTexto()).put("tinta", tinta).put("fondo", fondo)
        .put("tamano", tamano.toDouble()).put("espaciado", espaciado.toDouble()).put("palabras", espaciadoPalabras.toDouble())
        .put("formato", formato).put("aplicar", aplicar).put("simbolos", simbolosPropios).also { o ->
            margenes?.let { o.put("margenes", JSONArray().put(it.izquierdo.toDouble()).put(it.derecho.toDouble()).put(it.superior.toDouble()).put(it.inferior.toDouble())) }
        }

    companion object {
        fun deJson(s: String?): Estilo = if (s.isNullOrEmpty()) Estilo() else runCatching {
            val o = JSONObject(s)
            val m = o.optJSONArray("margenes")
            Estilo(
                RefTipografia.de(o.optString("tipografia")), o.optString("tinta", "grafito:HB"), o.optString("fondo", "rayas"),
                o.optDouble("tamano", 1.0).toFloat(), o.optDouble("espaciado", 1.0).toFloat(), o.optDouble("palabras", 1.0).toFloat(),
                m?.let { Margenes(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), it.getDouble(2).toFloat(), it.getDouble(3).toFloat()) },
                o.optString("formato", Formato.NORMAL), o.optString("aplicar", "ultima"), o.optBoolean("simbolos", true)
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

    fun borrador(tipo: String): String = p.getString("borrador_$tipo", "")!!
    fun guardarBorrador(tipo: String, texto: String) = p.edit().putString("borrador_$tipo", texto).apply()

    /** Autoguardado independiente para cada cuaderno; desactivado por defecto. */
    fun autoGuardadoNota(id: Long): Boolean = p.getBoolean("autoguardado_nota_$id", false)
    fun elegirAutoGuardadoNota(id: Long, activo: Boolean) {
        p.edit().putBoolean("autoguardado_nota_$id", activo).apply()
    }

    /** Distingue una nota recién creada de una nota existente que se está reabriendo. */
    fun marcarNotaNueva(id: Long) { p.edit().putBoolean("nota_nueva_$id", true).apply() }
    fun esNotaNueva(id: Long): Boolean = p.getBoolean("nota_nueva_$id", false)
    fun finalizarNotaNueva(id: Long) { p.edit().remove("nota_nueva_$id").apply() }

    /** Calculadora de Free Notes: resolver sola al terminar con «=» y con qué letra escribir (se recuerda). */
    var calculoAutomatico: Boolean
        get() = p.getBoolean("calculo_automatico", true)
        set(v) = p.edit().putBoolean("calculo_automatico", v).apply()
    var letraResultado: String
        get() = p.getString("letra_resultado", "")!!
        set(v) = p.edit().putString("letra_resultado", v).apply()

    var practicarGuia: Boolean
        get() = p.getBoolean("guia", true)
        set(v) = p.edit().putBoolean("guia", v).apply()
    var soloLapiz: Boolean
        get() = p.getBoolean("solo_lapiz", false)
        set(v) = p.edit().putBoolean("solo_lapiz", v).apply()
}
