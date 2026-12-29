package com.typeflow.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Iconos propios, todos con la misma línea: 24 x 24, trazo de 1.7 con puntas redondas, como hechos con
 * el mismo lápiz. Los nombres dicen qué representan, no dónde se usan.
 */
internal object Iconos {
    private const val GROSOR = 1.7f

    private fun icono(nombre: String, vararg trazos: String, relleno: String? = null): ImageVector =
        ImageVector.Builder(nombre, 24.dp, 24.dp, 24f, 24f).apply {
            trazos.forEach {
                addPath(
                    pathData = addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = GROSOR,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round
                )
            }
            relleno?.let { addPath(pathData = addPathNodes(it), fill = SolidColor(Color.Black)) }
        }.build()

    val Inicio by lazy { icono("inicio", "M4 11.2 L12 4.5 L20 11.2", "M6 9.8 V19.2 H18 V9.8", "M10 19 V14.2 H14 V19") }
    val Texto by lazy { icono("texto", "M5 6 H19", "M5 10.5 H19", "M5 15 H15", "M5 19.5 H11") }
    val Calculo by lazy { icono("calculo", "M3.5 13.2 L5.4 12.2 L8.4 19 L12.2 5 H20.5", "M13.6 11 L18.8 17.6", "M18.8 11 L13.6 17.6") }
    val Nota by lazy { icono("nota", "M4 16.5 C6 9 8.6 8.6 8.8 12 C9 15.4 7.4 18.6 9.6 18.2 C12 17.8 12 11.6 14.4 11.4 C16.6 11.2 14.8 16.6 17 16.4 C18.4 16.2 19 15 20 13.6", "M4 5.5 H20") }
    val Camara by lazy { icono("camara", "M4 8.2 H7.6 L9.2 5.8 H14.8 L16.4 8.2 H20 V18.6 H4 Z", "M12 10 A3.2 3.2 0 1 0 12 16.4 A3.2 3.2 0 1 0 12 10 Z") }
    val Escaneo by lazy { icono("escaneo", "M4.5 8.5 V4.5 H8.5", "M15.5 4.5 H19.5 V8.5", "M19.5 15.5 V19.5 H15.5", "M8.5 19.5 H4.5 V15.5", "M8 10 H16", "M8 14 H13") }
    val Tipografia by lazy { icono("tipografia", "M3.5 18.5 L8.4 6 L13.3 18.5", "M5.2 14.4 H11.6", "M20.3 11.4 V18.5", "M20.3 14.9 A2.9 3.4 0 1 1 20.3 14.8") }
    val TipografiaNueva by lazy { icono("tipografia_nueva", "M3 18.5 L7.4 6.6 L11.8 18.5", "M4.6 14.6 H10.2", "M17.6 9 V17", "M13.6 13 H21.6") }
    val Practicar by lazy { icono("practicar", "M4 20 H20", "M6.2 16.4 L7 13 L15.8 4.4 L18.8 7.4 L10 16 Z", "M13.8 6.4 L16.8 9.4") }
    val PracticarMate by lazy { icono("practicar_mate", "M4 20 H20", "M4.6 8 H10.2", "M7.4 5.2 V10.8", "M4.6 15 H10.2", "M12.6 15.6 L13.2 12.8 L18.6 7.4 L20.8 9.6 L15.4 15 Z") }
    val Fondo by lazy { icono("fondo", "M6 3.8 H18 V20.2 H6 Z", "M9 3.8 V20.2", "M11 8 H18", "M11 12 H18", "M11 16 H18") }
    val Trabajos by lazy { icono("trabajos", "M8 7.2 H18.5 V20 H8 Z", "M5.5 16.8 V4 H15.5", "M11 11.4 H15.6", "M11 15 H15.6") }
    val Ajustes by lazy { icono("ajustes", "M4 7.5 H12.6", "M17.4 7.5 H20", "M15 5.1 A2.4 2.4 0 1 0 15 9.9 A2.4 2.4 0 1 0 15 5.1 Z", "M4 16.5 H6.6", "M11.4 16.5 H20", "M9 14.1 A2.4 2.4 0 1 0 9 18.9 A2.4 2.4 0 1 0 9 14.1 Z") }
    val Crear by lazy { icono("crear", "M12 5 V19", "M5 12 H19") }
    val Atras by lazy { icono("atras", "M14.5 5.5 L8 12 L14.5 18.5") }
    val Adelante by lazy { icono("adelante", "M9.5 5.5 L16 12 L9.5 18.5") }
    val Abajo by lazy { icono("abajo", "M5.5 9.5 L12 16 L18.5 9.5") }
    val Arriba by lazy { icono("arriba", "M5.5 14.5 L12 8 L18.5 14.5") }
    val Cerrar by lazy { icono("cerrar", "M6.5 6.5 L17.5 17.5", "M17.5 6.5 L6.5 17.5") }
    val Listo by lazy { icono("listo", "M5 12.6 L10 17.5 L19.5 7") }
    val Mas by lazy { icono("mas", relleno = "M12 4.3 a1.5 1.5 0 1 0 0.01 0 Z M12 10.5 a1.5 1.5 0 1 0 0.01 0 Z M12 16.7 a1.5 1.5 0 1 0 0.01 0 Z") }
    val Editar by lazy { icono("editar", "M5 19 L5.8 15.4 L16 5.2 L18.8 8 L8.6 18.2 Z", "M14 7.2 L16.8 10") }
    val Renombrar by lazy { icono("renombrar", "M4 17.5 H20", "M8 13.6 L11.4 5.6 L14.8 13.6", "M9.2 11 H13.6") }
    val Duplicar by lazy { icono("duplicar", "M9 9 H19 V19.5 H9 Z", "M15 6.2 V4.5 H5 V15 H6.4") }
    val Eliminar by lazy { icono("eliminar", "M5 7.2 H19", "M9.4 7 V4.8 H14.6 V7", "M7 7.2 L7.8 19.5 H16.2 L17 7.2", "M10.4 10.6 V16", "M13.6 10.6 V16") }
    val Compartir by lazy { icono("compartir", "M12 15 V4.4", "M8 8 L12 4.2 L16 8", "M6.4 11.4 H5 V19.8 H19 V11.4 H17.6") }
    val Descargar by lazy { icono("descargar", "M12 4.5 V15", "M8 11.4 L12 15.4 L16 11.4", "M5 19.2 H19") }
    val Copiar by lazy { icono("copiar", "M8.5 8 H18.5 V20 H8.5 Z", "M5.5 16 V4.5 H15") }
    val Deshacer by lazy { icono("deshacer", "M8 5.5 L4.5 9 L8 12.5", "M4.8 9 H14 A4.8 4.8 0 0 1 14 18.6 H9") }
    val Rehacer by lazy { icono("rehacer", "M16 5.5 L19.5 9 L16 12.5", "M19.2 9 H10 A4.8 4.8 0 0 0 10 18.6 H15") }
    val Goma by lazy { icono("goma", "M8.6 19 L4.4 14.8 L13.8 5.4 L19.6 11.2 L11.8 19 Z", "M9.2 10 L15 15.8", "M8.6 19 H20") }
    val Lapiz by lazy { icono("lapiz", "M4.6 19.4 L6 14.6 L16.4 4.2 L19.8 7.6 L9.4 18 Z", "M6 14.6 L9.4 18") }
    val Gota by lazy { icono("gota", "M12 4 C15.4 8.2 17.6 11 17.6 14 A5.6 5.6 0 0 1 6.4 14 C6.4 11 8.6 8.2 12 4 Z") }
    val Tamano by lazy { icono("tamano", "M4 18 L8 8 L12 18", "M5.5 14.6 H10.5", "M17.5 6 V18", "M15 8.6 L17.5 6 L20 8.6", "M15 15.4 L17.5 18 L20 15.4") }
    val Margenes by lazy { icono("margenes", "M5 4 H19 V20 H5 Z", "M8.6 7.6 H15.4 V16.4 H8.6 Z") }
    val Renglon by lazy { icono("renglon", "M3.5 8 H20.5 V16 H3.5 Z", "M6.5 12 H17.5") }
    val Palabra by lazy { icono("palabra", "M3.5 12 H5", "M7.5 8 H16.5 V16 H7.5 Z", "M10 12 H14", "M19 12 H20.5") }
    val Glifo by lazy { icono("glifo", "M7.5 5.5 H16.5 V18.5 H7.5 Z", "M10 15.4 L12 8.8 L14 15.4", "M10.7 13.2 H13.3") }
    val Insertar by lazy { icono("insertar", "M4 6.5 H14", "M4 12 H10", "M4 17.5 H9", "M17 11.5 V20", "M12.8 15.8 H21.2") }
    val Galeria by lazy { icono("galeria", "M4 5 H20 V19 H4 Z", "M4 15.6 L9 11 L13 14.8 L16 12.4 L20 15.8", "M15.4 7.8 A1.3 1.3 0 1 0 15.41 7.8 Z") }
    val Recortar by lazy { icono("recortar", "M7 3.5 V17 H20.5", "M3.5 7 H17 V20.5") }
    val Girar by lazy { icono("girar", "M18.6 9 A7.4 7.4 0 1 0 19.4 13.4", "M19 4.6 V9.2 H14.4") }
    val Ver by lazy { icono("ver", "M3 12 C6 7.2 9 5.6 12 5.6 C15 5.6 18 7.2 21 12 C18 16.8 15 18.4 12 18.4 C9 18.4 6 16.8 3 12 Z", "M12 9.2 A2.8 2.8 0 1 0 12 14.8 A2.8 2.8 0 1 0 12 9.2 Z") }
    val Aviso by lazy { icono("aviso", "M12 4.5 L20.5 19 H3.5 Z", "M12 10 V14", relleno = "M12 15.6 a0.95 0.95 0 1 0 0.01 0 Z") }
    val Info by lazy { icono("info", "M12 4 A8 8 0 1 0 12 20 A8 8 0 1 0 12 4 Z", "M12 11 V16", relleno = "M12 7.2 a1 1 0 1 0 0.01 0 Z") }
    val Buscar by lazy { icono("buscar", "M10.6 4.6 A6 6 0 1 0 10.6 16.6 A6 6 0 1 0 10.6 4.6 Z", "M15 15 L20 20") }
    val Reiniciar by lazy { icono("reiniciar", "M5.4 9 A7.4 7.4 0 1 1 4.6 13.4", "M5 4.6 V9.2 H9.6") }
    val Sol by lazy { icono("sol", "M12 8 A4 4 0 1 0 12 16 A4 4 0 1 0 12 8 Z", "M12 3 V4.8", "M12 19.2 V21", "M3 12 H4.8", "M19.2 12 H21", "M5.6 5.6 L6.9 6.9", "M17.1 17.1 L18.4 18.4", "M5.6 18.4 L6.9 17.1", "M17.1 6.9 L18.4 5.6") }
    val Raiz by lazy { icono("raiz", "M3.5 13.6 L6 12.2 L9.4 19 L13 5 H20.5") }
    val Recuadro by lazy { icono("recuadro", "M4 6.5 H20 V17.5 H4 Z", "M8 12 H16") }
    val Subrayado by lazy { icono("subrayado", "M7 11 H17", "M4 17.5 H20") }
    val Pagina by lazy { icono("pagina", "M6 4 H14.5 L18 7.5 V20 H6 Z", "M14.2 4.2 V7.8 H17.8") }
    val PaginaNueva by lazy { icono("pagina_nueva", "M18 11 V7.5 L14.5 4 H6 V20 H11", "M17 14.4 V21", "M13.7 17.7 H20.3") }
    val Mover by lazy { icono("mover", "M12 4 V20", "M4 12 H20", "M9.6 6.4 L12 4 L14.4 6.4", "M9.6 17.6 L12 20 L14.4 17.6", "M6.4 9.6 L4 12 L6.4 14.4", "M17.6 9.6 L20 12 L17.6 14.4") }
    val Precision by lazy { icono("precision", "M12 3.5 V8", "M12 16 V20.5", "M3.5 12 H8", "M16 12 H20.5", "M12 10.4 A1.6 1.6 0 1 0 12 13.6 A1.6 1.6 0 1 0 12 10.4 Z") }

    // ------------------------------------------------------------ biblioteca
    val Carpeta by lazy { icono("carpeta", "M3.6 18.6 V6.4 C3.6 5.8 4 5.4 4.6 5.4 H9.2 L11.4 7.8 H19.4 C20 7.8 20.4 8.2 20.4 8.8 V18.6 Z", "M3.6 11 H20.4") }
    val CarpetaNueva by lazy { icono("carpeta_nueva", "M3.6 18.6 V6.4 C3.6 5.8 4 5.4 4.6 5.4 H9.2 L11.4 7.8 H19.4 C20 7.8 20.4 8.2 20.4 8.8 V18.6 Z", "M12 10.8 V16", "M9.4 13.4 H14.6") }
    val Libreta by lazy { icono("libreta", "M6 3.8 H18.6 V20.2 H6 Z", "M9.2 3.8 V20.2", "M4.2 7.4 H7.4", "M4.2 12 H7.4", "M4.2 16.6 H7.4", "M12 8 H15.8") }
    val Cuadricula by lazy { icono("cuadricula", "M4.6 4.6 H10.4 V10.4 H4.6 Z", "M13.6 4.6 H19.4 V10.4 H13.6 Z", "M4.6 13.6 H10.4 V19.4 H4.6 Z", "M13.6 13.6 H19.4 V19.4 H13.6 Z") }
    val Lista by lazy { icono("lista", "M4.4 6.4 H6.4", "M9.6 6.4 H19.6", "M4.4 12 H6.4", "M9.6 12 H19.6", "M4.4 17.6 H6.4", "M9.6 17.6 H19.6") }
    private const val PUNTAS = "M12 4 L14.4 9.2 L20 9.9 L15.9 13.8 L17 19.4 L12 16.6 L7 19.4 L8.1 13.8 L4 9.9 L9.6 9.2 Z"
    val Estrella by lazy { icono("estrella", PUNTAS) }
    val EstrellaLlena by lazy { icono("estrella_llena", PUNTAS, relleno = PUNTAS) }
    val Reciente by lazy { icono("reciente", "M12 4.4 A7.6 7.6 0 1 0 12 19.6 A7.6 7.6 0 1 0 12 4.4 Z", "M12 8 V12.4 L15 14.2") }
    val Paleta by lazy { icono("paleta", "M12 4 C7.2 4 3.8 7.4 3.8 11.8 C3.8 16.4 7.4 20 11.6 20 C13.4 20 13.4 18.4 12.8 17.4 C12.2 16.2 13 15 14.4 15 H16.8 C19 15 20.2 13.4 20.2 11.4 C20.2 7 16.6 4 12 4 Z", relleno = "M8 10.4 a1.2 1.2 0 1 0 0.01 0 Z M11.4 6.8 a1.2 1.2 0 1 0 0.01 0 Z M15.8 8.4 a1.2 1.2 0 1 0 0.01 0 Z") }
    val TodoElegido by lazy { icono("todo_elegido", "M4.4 4.4 H19.6 V19.6 H4.4 Z", "M8 12.2 L11 15.2 L16.2 9") }
    val Restaurar by lazy { icono("restaurar", "M5 7.2 H19", "M7 7.2 L7.8 19.5 H16.2 L17 7.2", "M12 16.4 V10.4", "M9.6 12.6 L12 10.2 L14.4 12.6") }
    val Microfono by lazy { icono("microfono", "M12 4 A2.8 2.8 0 0 0 9.2 6.8 V11.6 A2.8 2.8 0 0 0 14.8 11.6 V6.8 A2.8 2.8 0 0 0 12 4 Z", "M6.2 11.4 A5.8 5.8 0 0 0 17.8 11.4", "M12 17.2 V20.2") }

    // ------------------------------------------------------------ Free Notes
    val Hojas by lazy { icono("hojas", "M8 8 H19 V20 H8 Z", "M5 16.4 V4 H15.6") }
    val Capas by lazy { icono("capas", "M12 4 L20.4 8.6 L12 13.2 L3.6 8.6 Z", "M4.2 12.4 L12 16.6 L19.8 12.4", "M4.2 16 L12 20.2 L19.8 16") }
    val Plantilla by lazy { icono("plantilla", "M4.4 4.4 H19.6 V19.6 H4.4 Z", "M4.4 9 H19.6", "M10 9 V19.6", "M13 13 H16.8", "M13 16 H16.8") }
    val Regla by lazy { icono("regla", "M3.6 15.8 L15.8 3.6 L20.4 8.2 L8.2 20.4 Z", "M7 12.4 L8.8 14.2", "M10 9.4 L12.6 12", "M13 6.4 L14.8 8.2") }
    val Resaltador by lazy { icono("resaltador", "M8.4 13.2 L15.8 4.4 L20 8 L12.6 16.8 L8.8 16.8 Z", "M8.6 16.4 L6.4 18.8 H10.6", "M4 20.6 H15") }
    val Lazo by lazy { icono("lazo", "M12 4.6 C16.8 4.6 20.2 7 20.2 10.2 C20.2 13.4 16.8 15.8 12 15.8 C7.2 15.8 3.8 13.4 3.8 10.2 C3.8 7 7.2 4.6 12 4.6 Z", "M7.4 14.8 C5.8 16 5.8 18.2 7.6 18.6 C9 18.9 9.6 17.4 8.6 16.4", "M7.6 18.6 C7.6 19.6 7 20.4 6 20.6") }
    val Marquesina by lazy { icono("marquesina", "M4.4 8 V4.4 H8", "M10.6 4.4 H13.4", "M16 4.4 H19.6 V8", "M19.6 10.6 V13.4", "M19.6 16 V19.6 H16", "M13.4 19.6 H10.6", "M8 19.6 H4.4 V16", "M4.4 13.4 V10.6") }
    val Letra by lazy { icono("letra", "M5.4 7.6 V5 H18.6 V7.6", "M12 5 V19", "M9.4 19 H14.6") }
    val GomaParte by lazy { icono("goma_parte", "M3.6 17 C6 17 6.4 13.6 9 13.6", "M15.4 11 C17.4 10.4 18 8 20.4 7.6", "M12.2 9 A3.4 3.4 0 1 0 12.2 15.8 A3.4 3.4 0 1 0 12.2 9 Z") }
    val LetraMas by lazy { icono("letra_mas", "M3.6 18.4 L8.6 5.8 L13.6 18.4", "M5.4 14.2 H11.8", "M18 6.6 V12.6", "M15 9.6 H21") }
    val LetraMenos by lazy { icono("letra_menos", "M4.6 18.4 L8.6 8.4 L12.6 18.4", "M6 15 H11.2", "M15 9.6 H21") }
    val Negrita by lazy { icono("negrita", "M7.6 5 H12.6 C16.6 5 16.6 11.4 12.6 11.4 H7.6 Z", "M7.6 11.4 H13.4 C18 11.4 18 19 13.4 19 H7.6 Z", "M8.6 5 V19") }
    val Cursiva by lazy { icono("cursiva", "M10 5 H17", "M7 19 H14", "M13.8 5 L10.2 19") }
    val AlinearIzquierda by lazy { icono("al_izq", "M4.4 6 H19.6", "M4.4 10 H14", "M4.4 14 H19.6", "M4.4 18 H12") }
    val AlinearCentro by lazy { icono("al_cen", "M4.4 6 H19.6", "M7.4 10 H16.6", "M4.4 14 H19.6", "M8.4 18 H15.6") }
    val AlinearDerecha by lazy { icono("al_der", "M4.4 6 H19.6", "M10 10 H19.6", "M4.4 14 H19.6", "M12 18 H19.6") }
    val Cortar by lazy { icono("cortar", "M6.8 14.4 A2.6 2.6 0 1 0 6.8 19.6 A2.6 2.6 0 1 0 6.8 14.4 Z", "M17.2 14.4 A2.6 2.6 0 1 0 17.2 19.6 A2.6 2.6 0 1 0 17.2 14.4 Z", "M8.4 14.8 L16.4 4.2", "M15.6 14.8 L7.6 4.2") }
    val AlFrente by lazy { icono("al_frente", "M9 9 H20 V20 H9 Z", "M6 14.6 H4 V4 H14.6 V6", "M14.5 17 V12.4", "M12.4 14.2 L14.5 12 L16.6 14.2") }
    val AlFondo by lazy { icono("al_fondo", "M4 4 H15 V15 H4 Z", "M18 9.4 H20 V20 H9.4 V18", "M9.5 7 V11.6", "M7.4 9.8 L9.5 12 L11.6 9.8") }
    val Alinear by lazy { icono("alinear", "M4.6 4 V20", "M7.6 6.4 H18 V10.4 H7.6 Z", "M7.6 13.6 H14 V17.6 H7.6 Z") }
    val NoVer by lazy { icono("no_ver", "M3 12 C6 7.2 9 5.6 12 5.6 C15 5.6 18 7.2 21 12 C18 16.8 15 18.4 12 18.4 C9 18.4 6 16.8 3 12 Z", "M5 19 L19 5") }
    val Candado by lazy { icono("candado", "M6 10.8 H18 V19.6 H6 Z", "M8.6 10.6 V8 A3.4 3.4 0 0 1 15.4 8 V10.6", "M12 14 V16.4") }
    val CandadoAbierto by lazy { icono("candado_abierto", "M6 10.8 H18 V19.6 H6 Z", "M8.6 10.6 V7.4 A3.4 3.4 0 0 1 15.2 6.4", "M12 14 V16.4") }
    val Figuras by lazy { icono("figuras", "M4 13 H11.4 V20.4 H4 Z", "M16.8 12.4 A4 4 0 1 0 16.8 20.4 A4 4 0 1 0 16.8 12.4 Z", "M12 3.6 L16 10 H8 Z") }
    val Flecha by lazy { icono("flecha", "M4.6 19.4 L18.6 5.4", "M10.4 5 H19 V13.6") }
    val Conector by lazy { icono("conector", "M3.8 4.4 H9.8 V10.4 H3.8 Z", "M14.2 13.6 H20.2 V19.6 H14.2 Z", "M9.8 7.4 H12 V16.6 H14") }

    // ------------------------------------------------------------ audio
    val Sonar by lazy { icono("sonar", "M8.4 5.8 L18 12 L8.4 18.2 Z", relleno = "M8.4 5.8 L18 12 L8.4 18.2 Z") }
    val Pausa by lazy { icono("pausa", "M8.6 6 V18", "M15.4 6 V18", relleno = "M7.4 5.4 H9.8 V18.6 H7.4 Z M14.2 5.4 H16.6 V18.6 H14.2 Z") }
    val Parar by lazy { icono("parar", "M7 7 H17 V17 H7 Z", relleno = "M7 7 H17 V17 H7 Z") }
    val Antes by lazy { icono("antes", "M7.4 4.4 L4.6 7.4 L7.8 10", "M5 7.4 H12.4 A6.3 6.3 0 1 1 6.2 14.8") }
    val Despues by lazy { icono("despues", "M16.6 4.4 L19.4 7.4 L16.2 10", "M19 7.4 H11.6 A6.3 6.3 0 1 0 17.8 14.8") }
    val Volumen by lazy { icono("volumen", "M4.4 9.4 H7.8 L12 5.6 V18.4 L7.8 14.6 H4.4 Z", "M15 9.2 A4 4 0 0 1 15 14.8", "M17.4 6.8 A7.4 7.4 0 0 1 17.4 17.2") }
    val Transcribir by lazy { icono("transcribir", "M4 10 V14", "M7 7.4 V16.6", "M10 9.4 V14.6", "M14 7 H20.4", "M14 12 H20.4", "M14 17 H18") }
    // teclado integrado
    val Teclado by lazy { icono("teclado", "M3.5 6.5 H20.5 V17.5 H3.5 Z", "M7 10 H7.1", "M10.3 10 H10.4", "M13.6 10 H13.7", "M16.9 10 H17", "M8 14 H16") }
    val GuardarTeclado by lazy { icono("guardar_teclado", "M3.5 4 H20.5 V13.5 H3.5 Z", "M7 7 H7.1", "M10.3 7 H10.4", "M13.6 7 H13.7", "M16.9 7 H17", "M8 10.4 H16", "M9.4 17.4 L12 20 L14.6 17.4") }
    val Mayusculas by lazy { icono("mayusculas", "M12 4.5 L19.2 12.4 H15.2 V18.6 H8.8 V12.4 H4.8 Z") }
    val MayusculasFijas by lazy { icono("mayusculas_fijas", "M8.8 20.4 H15.2", relleno = "M12 3.4 L19.6 11.6 H15.4 V17.4 H8.6 V11.6 H4.4 Z") }
    val Retroceso by lazy { icono("retroceso", "M8.6 5.5 H20.5 V18.5 H8.6 L3.2 12 Z", "M11.6 9.4 L16.8 14.6", "M16.8 9.4 L11.6 14.6") }
    val Salto by lazy { icono("salto", "M19.5 6 V12.4 H5.4", "M9.2 8.6 L5.2 12.4 L9.2 16.2") }
    val Pegar by lazy { icono("pegar", "M9 5.2 H6 V20 H18 V5.2 H15", "M9.4 3.6 H14.6 V7 H9.4 Z", "M9 12 H15", "M9 15.6 H13") }
    val ElegirTexto by lazy { icono("elegir_texto", "M8 4.5 V19.5", "M5.8 4.5 H10.2", "M5.8 19.5 H10.2", "M13 8.5 H20", "M13 12 H20", "M13 15.5 H17.5") }
    val Reescribir by lazy { icono("reescribir", "M5 9.4 A7.4 7.4 0 0 1 18.6 8.6", "M18.9 4.6 V8.9 H14.6", "M19 14.6 A7.4 7.4 0 0 1 5.4 15.4", "M5.1 19.4 V15.1 H9.4") }
    val Menos by lazy { icono("menos", "M5.4 12 H18.6") }
    val Acercar by lazy { icono("acercar", "M10.6 4.6 A6 6 0 1 0 10.6 16.6 A6 6 0 1 0 10.6 4.6", "M15.2 15.2 L20 20", "M8 10.6 H13.2", "M10.6 8 V13.2") }
    val Alejar by lazy { icono("alejar", "M10.6 4.6 A6 6 0 1 0 10.6 16.6 A6 6 0 1 0 10.6 4.6", "M15.2 15.2 L20 20", "M8 10.6 H13.2") }
    val Ajustada by lazy { icono("ajustada", "M4.6 9 V4.6 H9", "M15 4.6 H19.4 V9", "M19.4 15 V19.4 H15", "M9 19.4 H4.6 V15") }
    val Comparar by lazy { icono("comparar", "M4 5 H10.4 V19 H4 Z", "M13.6 5 H20 V19 H13.6 Z", "M5.8 15.4 L7.2 9.6 L8.6 15.4", "M15.4 15.4 L16.8 9.6 L18.2 15.4") }
    val Enlazar by lazy { icono("enlazar", "M10.2 13.8 A3.6 3.6 0 0 0 15.3 13.8 L18.6 10.5 A3.6 3.6 0 0 0 13.5 5.4 L12.2 6.7", "M13.8 10.2 A3.6 3.6 0 0 0 8.7 10.2 L5.4 13.5 A3.6 3.6 0 0 0 10.5 18.6 L11.8 17.3") }

    /** Hueco del mismo tamaño, para alinear opciones que no llevan icono. */
    val Vacio by lazy { ImageVector.Builder("vacio", 24.dp, 24.dp, 24f, 24f).build() }
}
