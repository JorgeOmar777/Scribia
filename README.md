# TypeFlow para Android

TypeFlow es una aplicación Android para escribir con tu propia letra: aprende cómo escribes, desde fotos de tu cuaderno o dibujando cada signo, y con ella escribe textos, cálculos y documentos. También es un cuaderno para tomar apuntes a mano, grabar la clase y pasarla a texto.

En [COMO_PROBAR.md](COMO_PROBAR.md) está, función por función, dónde se encuentra y qué debe pasar al usarla.

## Qué hace

- **Tu letra.** Crea tipografías con fotos (galería o cámara, varias a la vez, con recorte y giro) o dibujando con el dedo o un lápiz táctil. Reconoce mayúsculas, minúsculas, números y signos en el teléfono, pide confirmar lo dudoso y lleva la cuenta de lo que falta. De 3 a 10 versiones de cada signo, que se van turnando al escribir. Hay letra de molde y cursiva con sus enlaces.
- **Usarla en otras apps.** Convierte una tipografía en un archivo de fuente `.ttf` con contornos, medidas, espaciado por parejas y formas alternativas.
- **Teclado integrado.** Lo que tecleas aparece en la hoja con tu letra, tecla por tecla. Se puede corregir en medio, seleccionar, copiar, cambiar de letra, tamaño, color, hoja, tamaño de página y márgenes sin volver a empezar. También acepta un teclado físico.
- **Crear texto y matemáticas** completos a partir de un texto, como antes. «Agregar contenido» conserva lo que hay; «Regenerar» solo ocurre cuando se pide.
- **Digital y Real.** Colores rápidos (negro, azul y rojo), más colores y los tuyos con nombre y favoritos; y nueve grados de grafito, del 2H al 6B, más un lápiz mecánico, cada uno con su tono, su grano y su respuesta a la presión.
- **Free Notes.** Páginas de cualquier papel, tamaño y orientación; escritura libre, figuras, flechas, conectores, texto e imágenes; formas inteligentes opcionales; regla, guías, cuadrícula, alinear y distribuir; plantillas incluidas y propias; capas; y pasar a texto lo escrito a mano.
- **Audio.** Graba dentro de Free Notes con pausa, aunque se apague la pantalla; reproduce, busca y organiza. La transcripción se hace en el teléfono, queda por párrafos con su momento y se puede corregir, buscar e insertar en una nota.
- **Biblioteca.** Carpetas, subcarpetas y libretas, con arrastrar y soltar, favoritos, recientes, búsqueda dentro de los textos y las transcripciones, y papelera de 30 días.
- **Guardado.** Todo se guarda solo mientras trabajas y se recupera después de un cierre inesperado. Deshacer y rehacer en todos los editores.
- **Exportar** a PDF con texto que se puede buscar, PNG, JPG, SVG, Word y texto, con vista previa de la misma función que hace el archivo.
- **Escanear apuntes** con la cámara para convertirlos en texto o cálculo editable.

Todo funciona sin Internet, salvo leer una foto con el escáner. Hay dos ayudas que se bajan una sola vez, si se quieren usar: el paquete de voz para transcribir (131 MB el de español) y el que lee la escritura a mano en Free Notes.

## Cómo está organizado

| Carpeta | Contenido |
| --- | --- |
| `app/src/main/python` | Motor de escritura. `escribir.py` y `cursiva.py` forman la letra; `matematicas.py`, los cálculos; `teclado.py`, la escritura tecla por tecla; `edicion.py`, los cambios y el historial; `fondos.py`, las hojas; `pintor.py` y `tinta.py`, el grafito y la tinta; `letras.py`, la lectura de letras en fotos; `fuente.py`, el archivo `.ttf`. `typeflow_api.py` es la única puerta hacia la app. |
| `app/src/main/cpp` | Núcleo nativo que comparten el motor y los lienzos: pintar trazos y separar signos en una foto. |
| `app/src/main/java/.../motor` | Puente con Python en un hilo propio y generación en segundo plano. |
| `.../datos` | Trabajos, carpetas, papelera e historial en Room; tipografías y hojas en archivos; exportación y copia de seguridad. |
| `.../nota` | Free Notes: modelo de la hoja, lienzo, pintor, figuras, plantillas, archivo y lector de escritura. |
| `.../audio` | Grabadora, reproductor, paquetes de voz y transcripción. |
| `.../lienzo`, `.../foto` | Dibujo con dedo o lápiz, vista de la hoja, cámara, recorte y escáner. |
| `.../pantallas`, `.../ui` | Pantallas, navegación, animaciones, avisos, componentes, iconos y tema. |
| `tools` | Pruebas del motor, recorrido en emulador, cómo se entrenó el lector de letras (`tools/letras`) y las muestras originales. |

El motor dibuja trazos, no imágenes: cada letra guarda su recorrido y su presión, y el lápiz deposita grafito según la textura del papel. Por eso un documento se puede corregir letra por letra y siempre se ve igual al volver a abrirlo.

## Reconocimiento de apuntes

TypeFlow utiliza **Gemini Developer API + Cloudflare Workers**:

1. La cámara toma la fotografía y permite recortar la zona que se quiere leer.
2. La aplicación comprime la imagen y la envía al Worker de Cloudflare.
3. Cloudflare añade la API Key de Gemini desde un secreto privado y llama a Gemini Developer API.
4. El Worker devuelve únicamente la transcripción a TypeFlow.

Modelo configurado: **`gemini-3.1-flash-lite`**, un modelo multimodal de bajo costo que admite imágenes y devuelve texto. Se utiliza el nivel de pensamiento `MINIMAL` y un máximo de 8,192 tokens de salida para una tarea de transcripción.

El modo Texto transcribe sin autocorrección. El modo Cálculo conserva signos, números, variables y estructura visible, sin resolver ni simplificar. La persona puede revisar y editar el resultado antes de usarlo.

## Arquitectura y costos

- **Android:** Kotlin, Jetpack Compose, Room, CameraX y Chaquopy. ONNX Runtime transcribe las grabaciones y ML Kit Digital Ink lee la escritura a mano, los dos dentro del teléfono.
- **Proxy:** Cloudflare Workers, sin base de datos ni almacenamiento de fotografías.
- **Modelo:** Gemini Developer API `gemini-3.1-flash-lite`.
- **Clave:** se guarda como secreto `GEMINI_API_KEY` en Cloudflare. Nunca se guarda en Android ni en GitHub.
- **Plan de Cloudflare:** el Worker está configurado para el nivel gratuito. Workers Free incluye 100,000 solicitudes al día y 10 ms de CPU por invocación. Consulta los límites actuales antes de distribuir la app: https://developers.cloudflare.com/workers/platform/limits/
- **Gemini:** el modelo dispone de nivel gratuito con límites de uso. La cuota exacta del proyecto se consulta en Google AI Studio. Si el proyecto no tiene acceso gratuito o agota su cuota, la API devolverá un error; no actives facturación si no deseas cargos.
- En el nivel gratuito, Google puede utilizar las entradas y salidas para mejorar sus productos. No envíes apuntes con información confidencial: https://ai.google.dev/gemini-api/docs/pricing

## Configuración actual del servidor

El Worker está publicado en:

`https://typeflow.jorgeomaraguadozuniga.workers.dev`

La dirección de comprobación es `https://typeflow.jorgeomaraguadozuniga.workers.dev/health`. Debe responder con `ok: true` y el modelo `gemini-3.1-flash-lite`.

En Cloudflare, el secreto `GEMINI_API_KEY` debe estar configurado como **Secret** en Settings → Variables and Secrets. Nunca agregues esta clave al repositorio ni al APK.

El despliegue está conectado a GitHub con el repositorio `JorgeOmar777/TypeFlow`. En la configuración de Workers Builds:
- Root directory: `/`
- Build command: vacío / None
- Deploy command: `npx wrangler deploy --config cloudflare-worker/wrangler.jsonc`

Wrangler configura un límite aproximado de **30 solicitudes por minuto por IP y por ubicación de Cloudflare**. Este límite es local a cada ubicación y eventual; no constituye una cuota global estricta ni reemplaza la autenticación de usuarios.

## Conectar la aplicación Android al Worker

En GitHub, el repositorio tiene configurada la variable de Actions:

- Nombre: `TYPEFLOW_WORKER_URL`
- Valor: `https://typeflow.jorgeomaraguadozuniga.workers.dev`

Esta dirección se incorpora como configuración pública en el APK. No es una clave secreta. La clave privada de Gemini permanece en Cloudflare.

## Compilar Android con GitHub Actions

El workflow está en `.github/workflows/typeflow-android.yml`. Se ejecuta automáticamente cuando hay cambios en la rama `main` dentro de las rutas configuradas, incluyendo `README.md`, o puede iniciarse manualmente desde Actions → Build Typeflow Android → Run workflow.

La rama `rediseno-typeflow` tiene además `.github/workflows/typeflow-verificacion.yml`, que corre las pruebas del motor, las locales y un recorrido completo de la app en un emulador de Android 14 (`tools/pruebas_emulador.sh`): crea tipografías, teclea, toma apuntes, graba, organiza y exporta como lo haría una persona, parte de ello sin conexión, y repasa todas las pantallas en teléfono, teléfono chico, acostado, modo oscuro y tableta.

Con `[voz]` en el mensaje del commit también se transcriben audios reales con los modelos de voz, y con `[gemini]` se hace una lectura real de una foto.

El proceso ejecuta las pruebas y genera un APK de depuración. Si termina correctamente:
- El release de prueba se publica o actualiza con la etiqueta `typeflow-latest`.
- También queda disponible el artefacto `typeflow-debug-apk` en la ejecución de GitHub Actions.

El APK de depuración sirve para instalar y probar la aplicación; no es todavía una versión firmada de producción para Google Play.

Los APK de prueba se instalan como una app aparte, «TypeFlow 2» (`com.typeflow.app.prueba`): no quitan ni tocan la TypeFlow 1.0 que haya en el teléfono. Para traer sus datos: en la 1.0, Ajustes → Guardar una copia; en la nueva, Ajustes → Recuperar una copia.

### La llave de firma

Android solo instala una versión encima de otra si las dos están firmadas con la misma llave. Si la llave se pierde, hay que guardar una copia, desinstalar, instalar y recuperar la copia. Las notas del release dicen siempre cuál de los dos casos es.

- El lugar seguro es un secreto del repositorio: Settings → Secrets and variables → Actions → New repository secret, con el nombre `TYPEFLOW_FIRMA` y, como valor, el archivo `debug.keystore` en base64.
- Mientras el secreto no exista, la llave vive en la caché de Actions. GitHub la borra si pasa una semana sin usarse o si la caché del repositorio pasa de 10 GB.

## Compilar localmente

Requisitos: Android SDK con plataforma API 37, JDK 21, Python 3.12 y Gradle 9.5.0.

```bash
TYPEFLOW_WORKER_URL="https://tu-worker.workers.dev" gradle --no-daemon :app:testDebugUnitTest :app:assembleDebug
```

Las pruebas del motor no necesitan Android:

```bash
pip install numpy==1.26.2 Pillow==11.0.0 opencv-python-headless==4.10.0.84 fonttools==4.60.1
tools/compilar_nativo.sh
python tools/test_python_core.py && python tools/test_teclado.py && python tools/test_letras.py && python tools/test_fuente.py
```

La APK de prueba se genera en `app/build/outputs/apk/debug/app-debug.apk`.

## Privacidad y seguridad

- La clave de Gemini no se incluye en el APK ni en el repositorio.
- El Worker no guarda imágenes ni transcripciones; procesa la petición y devuelve el texto.
- La parte marcada de la fotografía se transmite a Google para su transcripción y no se guarda en el teléfono; solo queda el texto, en Escaneos recientes.
- Las letras, hojas, trabajos, notas, grabaciones y transcripciones no salen del teléfono. Las fotos para crear una tipografía se leen ahí mismo y no se guardan: solo quedan los trazos.
- Si la persona tiene activada la copia de seguridad de Android, el sistema guarda en su cuenta de Google las tipografías, los símbolos, las hojas propias y los ajustes, para que no se pierdan al cambiar de teléfono. Documentos, notas y grabaciones no entran en ella (`res/xml/respaldo.xml`).
- La app solo graba cuando la persona lo pide, y mientras el micrófono está abierto se ve en todas las pantallas y en una notificación.
- El paquete de voz se baja de Hugging Face, y el de escritura a mano, de Google, solo después de aceptarlo. Con ellos no se envía nada de lo que escribes o grabas. ML Kit puede mandar a Google datos de uso y diagnóstico de la biblioteca, sin contenido: https://developers.google.com/ml-kit/terms
- El endpoint del Worker es público y su límite por IP es aproximado. Antes de distribuir una aplicación con cuota compartida, añade autenticación, controles de uso por persona y supervisión de cuotas.
- El escáner necesita conexión a internet.
- El reconocimiento de escritura manuscrita y matemáticas puede cometer errores; revisa el resultado.

## Identidad de la aplicación

- Nombre: TypeFlow
- `applicationId`: `com.typeflow.app`; en los APK de prueba, `com.typeflow.app.prueba`, con el nombre «TypeFlow 2»
- Versión de prueba: `2.0.0-prueba`
- `minSdk`: 29
- ABI: `arm64-v8a`
