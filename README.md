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

## Publicar el Worker desde GitHub

El código del Worker está en `cloudflare-worker/`.

1. Entra a https://dash.cloudflare.com/ y abre **Workers & Pages**.
2. Elige **Create application → Connect to GitHub** y autoriza Cloudflare para acceder al repositorio `JorgeOmar777/TypeFlow`.
3. Crea el Worker usando la rama `main` y configura **Root directory** como `cloudflare-worker`. El nombre del Worker debe ser exactamente `typeflow-gemini-ocr`, igual que en `wrangler.jsonc`.
4. Deja el comando de despliegue como `npx wrangler deploy` y termina con **Save and Deploy**.
5. Ya creado el Worker, abre **Settings → Variables and Secrets** y agrega un secreto de tipo **Secret** llamado `GEMINI_API_KEY`. Pega ahí la clave creada en Google AI Studio. No la escribas en el repositorio ni en una variable pública.
6. Abre la URL `workers.dev` del Worker seguida de `/health`. Debe responder con `ok: true` y el modelo `gemini-3.1-flash-lite`.

La configuración de Wrangler define un límite aproximado de **30 solicitudes por minuto por IP y por ubicación de Cloudflare**. Cloudflare advierte que este límite es local a cada ubicación y eventual; no constituye una cuota global estricta. La ruta del Worker es pública, por lo que este límite reduce abuso casual, pero no reemplaza un sistema de autenticación de usuarios.

## Conectar la aplicación Android al Worker

Cuando tengas la URL base de Cloudflare (por ejemplo `https://typeflow-gemini-ocr.<tu-subdominio>.workers.dev`):

1. Abre el repositorio en GitHub.
2. Ve a **Settings → Secrets and variables → Actions → Variables**.
3. Crea una variable llamada `TYPEFLOW_WORKER_URL` con la URL base, sin `/health` ni barra final.
4. Abre **Actions → Build Typeflow Android** y ejecuta **Run workflow** en la rama `main` (o realiza un commit para iniciar la compilación).

Gradle inyecta esa URL en el APK como configuración pública. No es una clave ni un secreto. Si falta, la aplicación compila, pero el escáner avisa que falta configurar el Worker.

La APK de prueba se publica en el release `typeflow-latest`; también queda disponible como artefacto `typeflow-debug-apk` en GitHub Actions.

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
- El endpoint de Worker es público y su límite por IP es aproximado. No publiques una aplicación con cuota compartida sin añadir autenticación, controles de uso por persona y supervisión de cuotas.
- El escáner necesita conexión a internet.
- El reconocimiento de escritura manuscrita y matemáticas puede cometer errores; revisa el resultado.

## Identidad de la aplicación

- Nombre: Typeflow
- `applicationId`: `com.typeflow.app`
- Versión de prueba: `0.3.0-test`
- `minSdk`: 29
- ABI: `arm64-v8a`
