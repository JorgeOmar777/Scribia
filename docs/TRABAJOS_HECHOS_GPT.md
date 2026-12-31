# Trabajos hechos GPT — calculadora instantánea

Esta rama parte de `restore/base-estable-antes-de-cambios` y mantiene aislada esta función de `main`.

## Comportamiento

- La operación se evalúa localmente conforme se escribe. No usa Gemini, no hace solicitudes de red y no tiene un botón separado de «Calcular».
- Ejemplo: al escribir `2 + 2`, el resultado `2 + 2 = 4` aparece inmediatamente.
- La evaluación admite suma, resta, multiplicación, división, paréntesis, potencias, porcentajes y decimales.
- Para usarla, se toca primero el punto de la hoja donde irá la operación; la salida se inserta ahí como trazos editables, sin tapar automáticamente el centro de la página.
- El estilo inicial es Arial/sans serif del sistema Android (Roboto como equivalente disponible, sin incluir una copia propietaria de Arial). También se puede elegir una tipografía incluida o una tipografía personal guardada en TypeFlow.
- El cálculo y la selección de estilo están separados: cambiar la letra nunca altera el resultado matemático.

## Validación y APK

El workflow `.github/workflows/typeflow-trabajos-gpt.yml` ejecuta las pruebas Python, las pruebas unitarias Android y compila un APK de depuración. El APK queda como artefacto de Actions y no modifica el release de `main`.
