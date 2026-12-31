package com.typeflow.app.pantallas

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Calculadora de Free Notes. El resultado se revela con una transición breve y no altera
 * la hoja hasta que la persona pulsa Insertar.
 */
@Composable
internal fun DialogoCalculadoraInteligente(
    onInsertar: (String) -> Unit,
    onCerrar: () -> Unit
) {
    var expresion by remember { mutableStateOf("") }
    var resultado by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Calculadora inteligente") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Escribe una operación. También puedes terminarla con = para obtener la sugerencia.")
                OutlinedTextField(
                    value = expresion,
                    onValueChange = {
                        expresion = it
                        resultado = null
                        error = null
                        if (it.trimEnd().endsWith("=")) {
                            runCatching { calcular(it) }
                                .onSuccess { resultado = formatear(it) }
                                .onFailure { error = "Revisa la operación." }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Ej. 25 + 25 =") },
                    singleLine = true
                )
                AnimatedVisibility(
                    visible = resultado != null,
                    enter = fadeIn(tween(220)) + scaleIn(initialScale = .96f, animationSpec = tween(220)) + expandVertically(tween(220)),
                    exit = fadeOut(tween(150)) + shrinkVertically(tween(150))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Resultado")
                        Text(resultado.orEmpty(), modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
                if (error != null) Text(error.orEmpty())
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    runCatching { calcular(expresion) }
                        .onSuccess { resultado = formatear(it); error = null }
                        .onFailure { resultado = null; error = "No pude interpretar la operación. Comprueba los números y símbolos." }
                }) { Text("Calcular") }
                Button(onClick = { resultado?.let(onInsertar) }, enabled = resultado != null) { Text("Insertar") }
            }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } }
    )
}

private fun formatear(valor: Double): String {
    require(valor.isFinite()) { "Resultado no finito" }
    return java.math.BigDecimal.valueOf(if (valor == 0.0) 0.0 else valor)
        .stripTrailingZeros().toPlainString()
}

/** Analizador aritmético local: +, -, ×, ÷, *, /, potencias, paréntesis y porcentajes. */
private fun calcular(texto: String): Double {
    val limpio = texto.trim().removeSuffix("=").replace('×', '*').replace('÷', '/').replace('−', '-')
    val parser = Aritmetica(limpio)
    val valor = parser.expresion()
    parser.espacios()
    require(parser.fin()) { "Expresión incompleta" }
    require(valor.isFinite()) { "Resultado no finito" }
    return valor
}

private class Aritmetica(private val s: String) {
    private var i = 0
    fun fin() = i >= s.length
    fun espacios() { while (i < s.length && s[i].isWhitespace()) i++ }

    fun expresion(): Double {
        var v = termino()
        while (true) {
            espacios()
            v = when {
                consumir('+') -> v + termino()
                consumir('-') -> v - termino()
                else -> return v
            }
        }
    }

    private fun termino(): Double {
        var v = potencia()
        while (true) {
            espacios()
            v = when {
                consumir('*') -> v * potencia()
                consumir('/') -> v / potencia()
                else -> return v
            }
        }
    }

    private fun potencia(): Double {
        val base = unario()
        espacios()
        return if (consumir('^')) Math.pow(base, potencia()) else base
    }

    private fun unario(): Double {
        espacios()
        return when {
            consumir('+') -> unario()
            consumir('-') -> -unario()
            else -> primario()
        }
    }

    private fun primario(): Double {
        espacios()
        if (consumir('(')) {
            val v = expresion()
            espacios()
            require(consumir(')')) { "Falta cerrar paréntesis" }
            return porcentaje(v)
        }
        val inicio = i
        var punto = false
        while (i < s.length && (s[i].isDigit() || (s[i] == '.' && !punto))) {
            if (s[i] == '.') punto = true
            i++
        }
        require(i > inicio) { "Falta un número" }
        return porcentaje(s.substring(inicio, i).toDouble())
    }

    private fun porcentaje(v: Double): Double {
        espacios()
        return if (consumir('%')) v / 100.0 else v
    }

    private fun consumir(c: Char): Boolean {
        if (i < s.length && s[i] == c) { i++; return true }
        return false
    }
}
