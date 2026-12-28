# TypeFlow para Android

TypeFlow es una aplicación Android para convertir texto y cálculos en escritura manuscrita y para transcribir apuntes fotografiados.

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

El proceso ejecuta las pruebas y genera un APK de depuración. Si termina correctamente:
- El release de prueba se publica o actualiza con la etiqueta `typeflow-latest`.
- También queda disponible el artefacto `typeflow-debug-apk` en la ejecución de GitHub Actions.

El APK de depuración sirve para instalar y probar la aplicación; no es todavía una versión firmada de producción para Google Play.

## Compilar localmente

Requisitos: Android SDK con plataforma API 37, JDK 21, Python 3.12 y Gradle 9.5.0.

```bash
TYPEFLOW_WORKER_URL="https://tu-worker.workers.dev" gradle --no-daemon :app:testDebugUnitTest :app:assembleDebug
```

La APK de prueba se genera en `app/build/outputs/apk/debug/app-debug.apk`.

## Privacidad y seguridad

- La clave de Gemini no se incluye en el APK ni en el repositorio.
- El Worker no guarda imágenes ni transcripciones; procesa la petición y devuelve el texto.
- Las fotografías se transmiten a Google para su transcripción.
- El endpoint del Worker es público y su límite por IP es aproximado. Antes de distribuir una aplicación con cuota compartida, añade autenticación, controles de uso por persona y supervisión de cuotas.
- El escáner necesita conexión a internet.
- El reconocimiento de escritura manuscrita y matemáticas puede cometer errores; revisa el resultado.

## Identidad de la aplicación

- Nombre: Typeflow
- `applicationId`: `com.typeflow.app`
- Versión de prueba: `0.3.0-test`
- `minSdk`: 29
- ABI: `arm64-v8a`
