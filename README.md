# Scribia para Android

Scribia conserva su generador de escritura y cálculo. El escáner usa Gemini para interpretar fotografías y transcribir escritura a mano; el modelo no se incluye en el APK y la clave de Google permanece en el servidor.

## Qué hace la aplicación

- Crear texto y cálculos con los motores Python originales.
- Elegir Ian o Jorge, tipo de hoja, fondo y tinta.
- Generar páginas, previsualizarlas y editarlas.
- Exportar páginas como PNG, ZIP multipágina o PDF.
- Tomar una foto, recortar el área que interesa y enviarla al backend de Scribia.
- Obtener una transcripción de texto o de expresiones matemáticas y revisarla antes de usarla.

## OCR con Gemini

El backend usa el modelo \`gemini-3.5-flash-lite\` de Gemini Developer API. La app envía la imagen recortada por HTTPS al servidor de Scribia. El servidor llama a Gemini y devuelve únicamente el texto de la respuesta.

El modo Texto pide una transcripción fiel, con saltos de línea, acentos y puntuación, sin autocorrección ni resúmenes. El modo Cálculo pide conservar signos, números, variables y estructura visible, sin resolver ni simplificar expresiones. La salida debe revisarse: ningún OCR garantiza interpretar perfectamente la letra manuscrita o la notación matemática.

## Seguridad de la clave

**No pongas la clave de Gemini en Kotlin, Gradle, el manifiesto Android, archivos incluidos en la APK, GitHub ni variables públicas del workflow.** Todo lo que se empaqueta en una APK puede inspeccionarse.

La clave se configura únicamente como secreto de entorno del servicio Cloud Run:

- Nombre de la variable: \`GEMINI_API_KEY\`.
- Nombre recomendado del secreto en Secret Manager: \`gemini-api-key\`.
- El servicio Node.js la lee desde \`process.env.GEMINI_API_KEY\`.
- El APK solo conoce la URL HTTPS de Scribia, que no es una credencial.

Si una clave se comparte, se publica o queda en el repositorio, revócala en Google AI Studio y crea otra. Nunca reutilices una clave expuesta.

## Preparar Google AI Studio

1. Abre [Google AI Studio](https://aistudio.google.com/app/apikey).
2. Crea una clave en el proyecto que utilizarás con Gemini.
3. No la pegues en el repositorio ni en el código Android.
4. Guarda la clave en Google Cloud Secret Manager y enlázala al servicio Cloud Run como \`GEMINI_API_KEY\`.

## Desplegar el backend en Cloud Run

Requisitos: proyecto de Google Cloud, Cloud Run, Cloud Build, Artifact Registry y Secret Manager habilitados. La API de Gemini Developer se administra desde Google AI Studio.

Habilita los servicios necesarios:

~~~bash
gcloud config set project TU_PROJECT_ID
gcloud services enable run.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com secretmanager.googleapis.com
~~~

Crea una cuenta de servicio para el backend:

~~~bash
PROJECT_ID="TU_PROJECT_ID"
SERVICE_ACCOUNT="scribia-gemini"

gcloud iam service-accounts create "$SERVICE_ACCOUNT" \
  --display-name="Scribia Gemini OCR"

~~~

En Google Cloud Console abre **Security → Secret Manager → Create Secret**. Crea un secreto llamado \`gemini-api-key\` y pega allí la clave nueva. No la guardes en GitHub.

Concede acceso únicamente a ese secreto para la cuenta de servicio:

~~~bash
gcloud secrets add-iam-policy-binding gemini-api-key \
  --member="serviceAccount:$SERVICE_ACCOUNT@$PROJECT_ID.iam.gserviceaccount.com" \
  --role="roles/secretmanager.secretAccessor"
~~~

Despliega desde la raíz del repositorio:

~~~bash
gcloud run deploy scribia-gemini \
  --source backend \
  --region us-central1 \
  --service-account="scribia-gemini@$PROJECT_ID.iam.gserviceaccount.com" \
  --allow-unauthenticated \
  --max-instances=2 \
  --memory=512Mi \
  --cpu=1 \
  --concurrency=10 \
  --set-secrets=GEMINI_API_KEY=gemini-api-key:latest \
  --set-env-vars=GEMINI_MODEL=gemini-3.5-flash-lite,MAX_REQUESTS_PER_MINUTE=20
~~~

Cloud Run mostrará una URL parecida a \`https://scribia-gemini-XXXXXXXXXX-uc.a.run.app\`. Comprueba \`/health\`; debe responder con \`ok: true\` y el proveedor Gemini.

## Conectar la app Android

En GitHub abre **Settings → Secrets and variables → Actions → Variables** y crea:

~~~text
SCRIBIA_OCR_ENDPOINT
~~~

Como valor utiliza la URL base de Cloud Run, sin añadir \`/ocr\` ni \`/health\`. El workflow **Build Scribia Android** inserta esa dirección en la APK. La URL no es una clave privada.

Para compilar localmente:

~~~bash
gradle --no-daemon :app:testDebugUnitTest
gradle --no-daemon :app:assembleDebug -PscribiaOcrEndpoint="https://TU_SERVICIO.run.app"
~~~

## Protección antes de Google Play

El backend actual tiene validación de tamaño, validación básica de formato, límite temporal por IP e intenta no registrar ni guardar imágenes o texto. Ese límite vive en memoria de cada instancia y **no es una protección suficiente para un lanzamiento público**.

Antes de publicar en Google Play, Scribia debe integrar Firebase App Check con Play Integrity y el backend debe verificar cada token recibido. También conviene establecer cuotas, alertas de facturación, límites de instancias y monitorización. App Check dificulta que programas ajenos imiten la app, pero no elimina por completo todo abuso.

No se debe activar la distribución pública de este backend hasta terminar esa protección y probarla con el paquete firmado de producción. App Check requiere registrar la app Android en Firebase y asociar su huella SHA-256 de firma.

## Privacidad

- La imagen recortada sale del teléfono y se envía por HTTPS al backend y después a Gemini para generar la transcripción.
- El backend no guarda fotografías ni transcripciones y no las incluye en los registros de aplicación.
- La app presenta el texto generado para que la persona pueda revisarlo y corregirlo.
- El escáner necesita conexión a internet.
- La calidad depende de la letra, el enfoque, la iluminación, el encuadre y la notación de la imagen.

## Arquitectura

- Kotlin + Jetpack Compose: interfaz Android.
- CameraX: captura y recorte.
- \`GeminiOcr.kt\`: prepara la imagen JPEG y envía la solicitud al backend.
- \`backend/index.js\`: valida la solicitud y llama a Gemini Developer API.
- Secret Manager: almacena la clave privada del servidor.
- Chaquopy 17.2, Python 3.12, NumPy y Pillow: motor original de generación de escritura.
- \`app/src/main/python/\`: módulos Python de generación.
- \`backup/Escritor_a_Mano_Windows_Calculo_v19.zip\`: copia de seguridad del proyecto original de Windows.

Se retiraron del OCR local los modelos ONNX, OpenCV, el reconocimiento de cálculo local, los diccionarios y el autocorrector contextual. La cámara limpia la caché de modelos locales de versiones anteriores.

## Compilar y descargar

Requisitos: Android SDK con plataforma API 37, JDK 21, Python 3.12 y Gradle 9.5.0.

La APK de prueba se genera en \`app/build/outputs/apk/debug/app-debug.apk\`. El workflow de GitHub Actions ejecuta pruebas y compila una APK de desarrollo al cambiar la app o el backend. Esta APK no es una versión lista para publicar en Google Play.

## Identidad de aplicación

- Nombre: Scribia
- \`applicationId\`: \`com.scribia.app\`
- Versión de prueba: \`0.2.0-test\`
- \`minSdk\`: 29
- ABI: \`arm64-v8a\`

Mantén el mismo \`applicationId\` para conservar la identidad de instalación de Scribia.
