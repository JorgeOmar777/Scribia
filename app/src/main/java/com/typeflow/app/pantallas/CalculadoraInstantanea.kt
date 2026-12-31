package com.typeflow.app.pantallas

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.typeflow.app.LocalNucleo
import com.typeflow.app.datos.Estilo
import com.typeflow.app.motor.Motor
import com.typeflow.app.ui.Tf
import java.io.File
import java.math.BigDecimal
import java.math.MathContext
import kotlinx.coroutines.delay
import kotlin.math.pow

/**
 * Calculadora local. No consulta Gemini, no espera una respuesta de red y no necesita pulsar
 * «Calcular»: resolver() se ejecuta en el mismo cambio de texto que actualiza el campo.
 */
internal object CalculadoraInstantanea {
    fun resolver(entrada: String): String? {
        val original = entrada.trim().substringBefore('=').trim()
        if (original.isEmpty() || original.length > 120) return null
        // No mostrar «2 = 2» mientras apenas se está introduciendo el primer número.
        if (original.none { it in "+-−*×·/÷^%" }) return null
        val expresion = original.replace(',', '.')
        val valor = runCatching { Parser(expresion).leer() }.getOrNull() ?: return null
        val numero = if (valor.signum() == 0) "0" else valor.stripTrailingZeros().toPlainString()
        return "$original = $numero"
    }

    private class Parser(private val texto: String) {
        private val precision = MathContext.DECIMAL128
        private var i = 0

        fun leer(): BigDecimal {
            val valor = suma()
            espacios()
            require(i == texto.length) { "Sobran caracteres" }
            return valor
        }

        private fun suma(): BigDecimal {
            var valor = producto()
            while (true) {
                espacios()
                valor = when {
                    consumir('+') -> valor.add(producto(), precision)
                    consumir('-') || consumir('−') -> valor.subtract(producto(), precision)
                    else -> return valor
                }
            }
        }

        private fun producto(): BigDecimal {
            var valor = unario()
            while (true) {
                espacios()
                valor = when {
                    consumir('*') || consumir('×') || consumir('·') -> valor.multiply(unario(), precision)
                    consumir('/') || consumir('÷') -> {
                        val divisor = unario()
                        require(divisor.signum() != 0) { "No se puede dividir entre cero" }
                        valor.divide(divisor, precision)
                    }
                    else -> return valor
                }
            }
        }

        private fun unario(): BigDecimal {
            espacios()
            return when {
                consumir('+') -> unario()
                consumir('-') || consumir('−') -> unario().negate(precision)
                else -> potencia()
            }
        }

        private fun potencia(): BigDecimal {
            val base = primario()
            espacios()
            if (!consumir('^')) return base
            val exponente = unario()
            val entero = runCatching { exponente.intValueExact() }.getOrNull()
            if (entero != null) {
                require(entero in -1000..1000) { "Exponente demasiado grande" }
                if (entero >= 0) return base.pow(entero, precision)
                val denominador = base.pow(-entero, precision)
                require(denominador.signum() != 0) { "No se puede dividir entre cero" }
                return BigDecimal.ONE.divide(denominador, precision)
            }
            val aproximado = base.toDouble().pow(exponente.toDouble())
            require(aproximado.isFinite()) { "Potencia no válida" }
            return BigDecimal.valueOf(aproximado)
        }

        private fun primario(): BigDecimal {
            espacios()
            if (consumir('(')) {
                val valor = suma()
                espacios()
                require(consumir(')')) { "Falta cerrar paréntesis" }
                return porcentaje(valor)
            }

            val inicio = i
            var punto = false
            while (i < texto.length) {
                val c = texto[i]
                when {
                    c.isDigit() -> i++
                    c == '.' && !punto -> { punto = true; i++ }
                    else -> break
                }
            }
            require(i > inicio) { "Falta un número" }
            return porcentaje(BigDecimal(texto.substring(inicio, i)))
        }

        private fun porcentaje(valor: BigDecimal): BigDecimal {
            espacios()
            return if (consumir('%')) valor.divide(BigDecimal("100"), precision) else valor
        }

        private fun espacios() {
            while (i < texto.length && texto[i].isWhitespace()) i++
        }

        private fun consumir(c: Char): Boolean {
            if (i < texto.length && texto[i] == c) { i++; return true }
            return false
        }
    }
}
@Composable
internal fun DialogoCalculoInstantaneo(
    onInsertar: (texto: String, usarArial: Boolean) -> Unit,
    onCerrar: () -> Unit
) {
    val n = LocalNucleo.current
    val estilo by n.ajustes.estilo.collectAsState()
    var operacion by rememberSaveable { mutableStateOf("") }
    var fuente by rememberSaveable { mutableStateOf("Arial") }
    var elegirTipografia by rememberSaveable { mutableStateOf(false) }

    // Es una evaluación local y síncrona; no se lanza ninguna petición ni coroutine para calcular.
    val salida = remember(operacion) { CalculadoraInstantanea.resolver(operacion) }
    val nombreLetra = n.trabajos.nombreTipografia(estilo.tipografia)

    AlertDialog(
        onDismissRequest = onCerrar,
        containerColor = Tf.c.superficie,
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(
                if (elegirTipografia) "Elegir tu letra" else "Cálculo instantáneo",
                style = Tf.t.titulo,
                color = Tf.c.texto
            )
        },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (elegirTipografia) {
                    TextButton(onClick = { elegirTipografia = false }) { Text("Volver al cálculo") }
                    ListaTipografias(dentro = true) {
                        fuente = "propia"
                        elegirTipografia = false
                    }
                } else {
                    Text(
                        "Escribe la operación. El resultado aparece conforme la completas, sin usar internet ni inteligencia artificial.",
                        style = Tf.t.nota,
                        color = Tf.c.suave
                    )
                    OutlinedTextField(
                        value = operacion,
                        onValueChange = { operacion = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Operación") },
                        placeholder = { Text("Ej. 2 + 2") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        listOf("+", "−", "×", "÷", "(", ")", "^", "%", "=").forEach { simbolo ->
                            TextButton(onClick = { operacion += simbolo }) { Text(simbolo) }
                        }
                        TextButton(onClick = { operacion = operacion.dropLast(1) }) { Text("⌫") }
                        TextButton(onClick = { operacion = "" }) { Text("C") }
                    }

                    Text("Así quedará escrito", style = Tf.t.nota, color = Tf.c.suave)
                    if (salida != null) {
                        if (fuente == "Arial") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = Tf.c.hundido,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    salida,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                                    style = Tf.t.cuerpo.copy(fontFamily = FontFamily.SansSerif, fontSize = 24.sp),
                                    color = Tf.c.texto
                                )
                            }
                        } else {
                            PreviaCalculoConLetra(salida, estilo)
                        }
                    } else {
                        Text(
                            "El resultado aparecerá aquí en cuanto la operación esté completa.",
                            style = Tf.t.cuerpo,
                            color = Tf.c.suave
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { fuente = "Arial" }) {
                            Text(if (fuente == "Arial") "✓ Arial" else "Arial")
                        }
                        TextButton(onClick = { fuente = "propia" }) {
                            Text(if (fuente == "propia") "✓ Mi letra" else "Mi letra")
                        }
                    }
                    if (fuente == "propia") {
                        Text(
                            "Tipografía seleccionada: $nombreLetra",
                            style = Tf.t.nota,
                            color = Tf.c.suave
                        )
                        TextButton(onClick = { elegirTipografia = true }) {
                            Text("Cambiar tipografía")
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!elegirTipografia) {
                Button(
                    onClick = { salida?.let { onInsertar(it, fuente == "Arial") } },
                    enabled = salida != null
                ) { Text("Poner en la hoja") }
            }
        },
        dismissButton = {
            TextButton(onClick = if (elegirTipografia) ({ elegirTipografia = false }) else onCerrar) {
                Text(if (elegirTipografia) "Cancelar" else "Cerrar")
            }
        }
    )
}

@Composable
private fun PreviaCalculoConLetra(texto: String, estilo: Estilo) {
    val n = LocalNucleo.current
    var imagen by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(texto, estilo) {
        imagen = null
        // La evaluación ya se actualizó de inmediato; esta pausa breve evita repintar cada tecla.
        delay(90)
        imagen = runCatching {
            val conf = n.trabajos.configuracion(
                estilo.copy(fondo = "blanca", margenes = null),
                File(""),
                congelar = false
            ).put("semilla", 5)
            Motor.imagen("vista_calculo", texto, conf.toString())
        }.getOrNull()
    }
    val bitmap = imagen
    if (bitmap != null) {
        Image(
            bitmap.asImageBitmap(),
            contentDescription = "Vista previa del cálculo con tu tipografía",
            modifier = Modifier.fillMaxWidth().heightIn(max = 150.dp),
            contentScale = ContentScale.Fit
        )
    } else {
        Text(texto, style = Tf.t.cuerpo, color = Tf.c.texto)
    }
}
