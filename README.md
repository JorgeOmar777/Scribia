# TypeFlow para Android

TypeFlow es una aplicación Android para convertir texto y cálculos en escritura manuscrita, con tu propia letra, y para transcribir apuntes fotografiados.

## Qué hace

- **Crear texto y matemáticas** con lápiz de grafito (HB, B, 2B, 4B y mecánico) o tinta negra, azul y roja.
- **Tipografías propias** de molde (260 muestras guiadas) y cursiva (posiciones, uniones, palabras y frases), dibujadas con el dedo o lápiz táctil. Vienen incluidas las de Ian y Jorge.
- **Símbolos matemáticos propios**, raíces que se adaptan a su contenido y respuesta normal, subrayada o en recuadro.
- **Editor** por renglón, palabra y letra, con un modo avanzado de precisión.
- **Mis fondos**: 15 hojas digitales modificables y plantillas hechas con fotos de tus libretas, con perspectiva.
- **Free Notes**, **Mis trabajos** y **Escaneos recientes**, guardados en el teléfono.
- **Exportar** a PNG (200 o 300 ppp), PDF y ZIP.

Todo funciona sin internet, salvo leer una foto con el escáner.

## Cómo está organizado

| Carpeta | Contenido |
| --- | --- |
| `app/src/main/python` | Motor de escritura: trazos vectoriales, grafito, cursiva, matemáticas, hojas y edición. `typeflow_api.py` es la única puerta hacia la app. |
| `app/src/main/java/.../motor` | Puente con Python en un hilo propio y generación en segundo plano. |
| `.../datos` | Tipografías y hojas en archivos, trabajos e historial en Room, exportación y copia de seguridad. |
| `.../lienzo`, `.../foto` | Dibujo con dedo o lápiz, vista de la hoja, cámara, recorte y escáner. |
| `.../pantallas`, `.../ui` | Pantallas, navegación, componentes, iconos y tema. |
| `tools` | Pruebas del motor, pruebas en emulador y las muestras originales de Ian y Jorge. |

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

- **Android:** Kotlin, Jetpack Compose, CameraX y Chaquopy.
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

La rama `rediseno-typeflow` tiene además `.github/workflows/typeflow-verificacion.yml`, que corre las pruebas del motor, las locales y un recorrido completo de la app en un emulador de Android 14 (`tools/pruebas_emulador.sh`).

El proceso ejecuta las pruebas y genera un APK de depuración. Si termina correctamente:
- El release de prueba se publica o actualiza con la etiqueta `typeflow-latest`.
- También queda disponible el artefacto `typeflow-debug-apk` en la ejecución de GitHub Actions.

El APK de depuración sirve para instalar y probar la aplicación; no es todavía una versión firmada de producción para Google Play.

La firma de pruebas se conserva entre compilaciones en la caché privada de Actions. Si GitHub la borra por falta de uso, la siguiente versión no se podrá instalar encima de la anterior: guarda antes una copia desde Ajustes → Guardar una copia, desinstala, instala y recupérala.

## Compilar localmente

Requisitos: Android SDK con plataforma API 37, JDK 21, Python 3.12 y Gradle 9.5.0.

```bash
TYPEFLOW_WORKER_URL="https://tu-worker.workers.dev" gradle --no-daemon :app:testDebugUnitTest :app:assembleDebug
```

La APK de prueba se genera en `app/build/outputs/apk/debug/app-debug.apk`.

## Privacidad y seguridad

- La clave de Gemini no se incluye en el APK ni en el repositorio.
- El Worker no guarda imágenes ni transcripciones; procesa la petición y devuelve el texto.
- La parte marcada de la fotografía se transmite a Google para su transcripción y no se guarda en el teléfono; solo queda el texto, en Escaneos recientes.
- Las letras, hojas, trabajos y notas no salen del teléfono.
- El endpoint del Worker es público y su límite por IP es aproximado. Antes de distribuir una aplicación con cuota compartida, añade autenticación, controles de uso por persona y supervisión de cuotas.
- El escáner necesita conexión a internet.
- El reconocimiento de escritura manuscrita y matemáticas puede cometer errores; revisa el resultado.

## Identidad de la aplicación

- Nombre: TypeFlow
- `applicationId`: `com.typeflow.app`
- Versión de prueba: `1.0.0-prueba`
- `minSdk`: 29
- ABI: `arm64-v8a`
