> **Descarga directa de la última APK:** [Descargar Scribia para Android](https://github.com/18396938147sdjkan/Escrivya/releases/download/scribia-latest/app-debug.apk)  
> Este enlace es permanente: cada compilación exitosa de `main` reemplaza el APK detrás de este mismo enlace. Si una compilación falla, se conserva la última versión que sí compiló. La app sigue siendo una APK de prueba (debug), no una versión pública firmada.

# Scribia para Android — prototipo de prueba 0.1

Este proyecto parte del ZIP **Escritor_a_Mano_Windows_Calculo_v19**. No reemplaza los motores originales: integra `escribir.py`, `matematicas.py`, `escena.py`, `edicion.py`, `layout.py`, `tipografias.py`, las colecciones `Ian` y `Jorge` y las fotografías calibradas de `fondos_reales`.

## Qué incluye esta primera APK de prueba

- Interfaz Android táctil con identidad oscura inspirada en v19 y nombre Scribia.
- Nuevo texto y Nuevo cálculo.
- Selección de Ian / Jorge, tipo de hoja, fondo digital / real y tinta negro / azul / lápiz.
- Conserva textos separados al cambiar entre Nuevo texto y Nuevo cálculo.
- En Nuevo cálculo, incluye el botón original «Copiar reglas para transcribir con IA».
- Generación directa usando Python embebido con Chaquopy, sin iniciar procesos externos.
- Escáner integrado: toma una foto, conserva la captura para que el usuario enmarque con el dedo la zona a leer y después reconoce la escritura manuscrita en español con modelos ONNX locales.
- Corrector ortográfico automático local en español: usa diccionario, contexto, sustituciones frecuentes de escritura manuscrita y recuperación de letras confundidas con números. Elimina símbolos extraños, letras sueltas y fragmentos claramente imposibles, pero conserva nombres propios, términos poco comunes, números independientes y signos matemáticos habituales.
- Escáner de **Cálculo**: el mismo icono de cámara aparece en el modo Cálculo. La foto de tus apuntes (hoja blanca, rayada o cuadriculada) se limpia (quita rayas y cuadrícula, endereza), se separan los símbolos y las rayas de fracción, una red pequeña reconoce cada símbolo y un analizador de posiciones arma el código de la app (`\frac{}{}`, `\sqrt{}`, `^{}`, `_{}`, primas `'`, numeración `1)`, espacios alrededor de los operadores). Todo va dentro de la app y no descarga nada; la red se entrenó con las plantillas de letra de la propia app y se afinó con símbolos reales (`tools/glyphnet/`). La lectura es aproximada: se muestra en una pantalla de revisión editable antes de usarla. Los tachones y las letras muy pegadas pueden dar errores.
- El detector PP-OCRv5 y el reconocedor manuscrito PP-OCRv6 Latin de DocScanner se descargan juntos bajo demanda una sola vez (aprox. 78 MiB); se guardan en el almacenamiento privado y después las fotos se procesan en el teléfono, sin conexión ni envío a servidores.
- Vista previa que se actualiza después de cada generación, navegación de páginas y visor ampliado a pantalla completa con zoom.
- Editor táctil de renglones conectado al modelo de edición de v19: arrastre con previsualización translúcida en tiempo real, movimiento fino con el dedo o flechas, mover renglones siguientes, deshacer, rehacer, restablecer y aplicar cambios.
- Exportación de una página a PNG, todas las páginas a PNG, ZIP multipágina y documento PDF.
- Copia íntegra del ZIP de v19 dentro de `backup/` para restauración.

Siguen pendientes: importación de imágenes desde la galería, captura de nuevas tipografías por el usuario y restauración de escenas desde la UI. El reconocimiento manuscrito inicial admite texto latino y puede requerir correcciones según la letra y la calidad de la foto. La reconstrucción espacial evita convertir cada caja detectada en una línea nueva. El corrector hace dos pasadas de contexto: después de reparar una palabra, vuelve a evaluar las vecinas para resolver errores encadenados y prioriza alternativas respaldadas por pares frecuentes del español. Es un corrector estadístico local, no un modelo generativo que entienda todo el tema; por eso conviene revisar la transcripción, sobre todo nombres propios y vocabulario técnico. El flujo de descarga continua publica una APK debug con una firma de prueba fija guardada en el repositorio privado para permitir actualizaciones de prueba. Esta firma no debe utilizarse para una versión pública de producción.

## Diagnóstico del escáner (APK de prueba)

Cada escaneo en la APK debug guarda un ZIP en **Descargas/ScribiaOCR/** con: la foto (`original.jpg`), las regiones detectadas con su orden de lectura (`regiones.jpg`: verde = detectada, naranja = separada de una caja que abarcaba varios renglones, magenta = sin texto reconocido, rojo = candidato descartado por el detector con su motivo), el mapa de probabilidad del detector, el recorte exacto de cada renglón enviado al reconocedor y `reporte.txt` con coordenadas, texto bruto y texto final tras el corrector. Nada se sube a ningún servidor. Permite saber si un renglón se pierde en la detección, el recorte, el reconocimiento o la corrección.

Flujo del escáner: detectar regiones → separar cajas que fusionaron varios renglones (`ScribiaLineLayout.splitBands`) → agrupar fragmentos del mismo renglón y ordenarlos de izquierda a derecha (`ScribiaLineLayout.readingRows`) → reconocer → reconstruir cada renglón con los espacios de la foto (`assembleHandwrittenRow`) → conservar huecos de párrafo → autocorrección española.

## Arquitectura

- Kotlin + Jetpack Compose: interfaz Android.
- Chaquopy 17.2: puente para llamar al motor Python.
- Python 3.12, NumPy y Pillow: runtime del motor.
- `app/src/main/python/scribia_api.py`: API llamada desde Kotlin.
- `app/src/main/python/`: módulos portables del motor y recursos originales.
- `desktop-original/`: no se usa en Android; el original íntegro está preservado como ZIP en `backup/`.

### Nota sobre SciPy

La interfaz Android no incluye `extraer_letras.py` ni herramientas de plantilla de escritorio. En el runtime móvil, `escribir.py` sustituye las dos operaciones `scipy.ndimage` que usa al normalizar grosor por funciones equivalentes construidas sobre NumPy. El motor de Windows dentro del ZIP de backup no se modifica.

## Compilar localmente

Requisitos: Android SDK con plataforma API 37, JDK 21, Python 3.12 y Gradle 9.5.0.

```bash
gradle --no-daemon :app:assembleDebug
```

APK de depuración:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Compilar en GitHub Actions

El workflow `.github/workflows/scribia-bootstrap.yml` compila cuando se actualizan los archivos de la aplicación en `main`, y también se puede ejecutar manualmente desde **Actions → Bootstrap and build Scribia Android → Run workflow**.

Antes de compilar, el workflow ejecuta pruebas Python del motor, incluyendo generación, edición, deshacer/rehacer y aplicación de cambios. Después de compilar, publica o reemplaza el archivo `app-debug.apk` en el Release fijo `scribia-latest`. Los Artifacts de Actions se conservan solo como copia temporal; la descarga recomendada es el enlace permanente de arriba. Es una APK de depuración, no una versión de producción firmada.

## Instalar en Android

Descarga `app-debug.apk` en el dispositivo, ábrela y permite instalar desde la fuente que utilizaste para descargar el archivo. A partir de la versión `0.1.5-test`, todas las APK debug se firman con la misma clave de prueba (`app/keys/scribia-debug.keystore`), por lo que las próximas actualizaciones podrán instalarse encima sin desinstalar. **La primera instalación de esta nueva firma sí requiere desinstalar cualquier Scribia instalada anteriormente**, porque las APK previas se firmaron con certificados temporales diferentes. Desinstalar borra los datos locales de Scribia; guarda fuera de la app cualquier contenido importante antes de hacerlo. La firma fija actual es exclusiva para pruebas en este repositorio privado; antes de distribuir una versión pública, configura una clave de producción privada en GitHub Actions Secrets y no reutilices esta clave de prueba.

## Publicar cambios y actualizar Scribia desde GitHub

1. Modifica el archivo correspondiente y haz commit + push a `main` (el workflow automático de este repositorio está configurado para compilar `main`).
2. GitHub Actions ejecutará las pruebas Python y luego compilará la APK.
3. Cuando el build termine correctamente, el workflow actualizará el archivo del Release fijo `scribia-latest`.
4. Para instalar la actualización, vuelve a abrir el mismo enlace de descarga que aparece al principio de este README. La URL no cambia entre versiones.
5. También puedes consultar [la página del Release continuo](https://github.com/18396938147sdjkan/Escrivya/releases/tag/scribia-latest) para ver el APK y sus notas.
5. Los archivos que normalmente se modifican son:
   - Interfaz móvil: `app/src/main/java/com/scribia/app/MainActivity.kt`.
   - Puente Android/Python: `app/src/main/python/scribia_api.py`.
   - Generador original adaptado: `app/src/main/python/escribir.py` y `matematicas.py`.
   - Muestras de escritura: `app/src/main/python/tipografias/`.
   - Compilación y dependencias: `app/build.gradle.kts`.
   - Automatización y publicación de la descarga estable: `.github/workflows/scribia-bootstrap.yml`.
6. No modifiques `backup/Escritor_a_Mano_Windows_Calculo_v19.zip`: es la copia de seguridad de la versión de Windows.

Para futuras actualizaciones instalables sin desinstalar, mantén el mismo `applicationId` (`com.scribia.app`) y configura una clave de firma de release persistente como secreto de GitHub Actions. No pierdas esa clave: la firma debe seguir siendo la misma en las siguientes versiones. No reutilices una APK debug como si fuera una release.

## Reconocimiento manuscrito gratuito

Scribia descarga bajo demanda un conjunto compatible de DocScanner: detector de renglones PP-OCRv5 Mobile, reconocedor PP-OCRv6 Medium para escritura latina y su tabla de caracteres. El conjunto ocupa aproximadamente 78 MiB; la descarga requiere internet solo la primera vez. Después, el reconocimiento se ejecuta localmente y puede usarse sin conexión. Ninguna fotografía se envía a servidores y no hay coste por imagen. El modelo está publicado bajo Apache-2.0 y su ficha informa resultados en ejemplos manuscritos de español y francés; son mediciones del proveedor, no una garantía para todas las letras o condiciones de cámara. Revisa siempre la transcripción antes de generar la escritura.

Para mejorar el reconocimiento de apuntes, encuadra la hoja completa, evita sombras fuertes y procura que la foto esté enfocada. La fuente digital de una tipografía no reproduce por sí sola las variaciones de la escritura a mano; una personalización posterior necesitaría ejemplos manuscritos acompañados por su transcripción correcta.

Nota de tamaño: los modelos siguen descargándose fuera del APK, bajo demanda. Este cambio no reduce por sí solo el APK base; su tamaño también depende del runtime Python/Chaquopy y de las bibliotecas nativas que Scribia necesita.

Consulta `THIRD_PARTY_NOTICES.md` para las atribuciones de software y modelos incluidos.

## Identidad de aplicación

- Nombre mostrado: Scribia
- `applicationId`: `com.scribia.app`
- Versión de prueba: `0.1.8-test`
- `minSdk`: 29 (Android 10 o superior, para almacenamiento multimedia moderno sin permisos heredados)
- ABI incluida: `arm64-v8a` (teléfonos y tablets ARM64, incluyendo Samsung actuales)

El `applicationId` y la firma deben mantenerse después del primer release que quieras actualizar sin desinstalar.
