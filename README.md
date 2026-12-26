# Scribia para Android

Scribia conserva su generador de escritura y cálculo. El escáner ahora usa Google Cloud Vision desde un pequeño servicio de backend; ya no descarga modelos OCR en el teléfono ni ejecuta el autocorrector local.

## Qué hace la aplicación

- Crear texto y cálculos con los motores Python originales.
- Elegir Ian o Jorge, tipo de hoja, fondo y tinta.
- Generar páginas, previsualizarlas y editarlas.
- Exportar páginas como PNG, ZIP multipágina o PDF.
- Tomar una foto, recortar el área que interesa y enviarla a Google Cloud Vision.
- Revisar y editar la transcripción antes de pasarla al modo Texto o Cálculo.

El escáner devuelve el texto detectado sin autocorrección. En el modo Cálculo, Vision también devuelve texto, pero no reconstruye de forma fiable el diseño matemático de fracciones, raíces o exponentes; hay que revisar esos símbolos manualmente.

## OCR con Google Cloud Vision

La app utiliza la función DOCUMENT_TEXT_DETECTION, orientada a documentos con mucho texto y compatible con reconocimiento de escritura a mano. La imagen recortada se envía por HTTPS al servicio de Scribia y el backend la pasa a Google Cloud Vision. No se guarda la imagen ni el texto en el backend y no se registra su contenido en los logs.

Google requiere un proyecto de Cloud con facturación habilitada y la API de Vision activada. El uso puede generar cargos según el volumen de solicitudes y las tarifas vigentes de Google.

### 1. Crear un proyecto y habilitar Vision

En Google Cloud Console crea o elige un proyecto, vincula una cuenta de facturación y activa Cloud Vision API. También puedes ejecutar desde Cloud Shell:

~~~bash
gcloud config set project TU_PROJECT_ID
gcloud services enable vision.googleapis.com run.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com
~~~

### 2. Crear la identidad del backend

En Cloud Shell:

~~~bash
PROJECT_ID="TU_PROJECT_ID"
SERVICE_ACCOUNT="scribia-vision"

gcloud iam service-accounts create "$SERVICE_ACCOUNT" \
  --display-name="Scribia Cloud Vision"

gcloud projects add-iam-policy-binding "$PROJECT_ID" \
  --member="serviceAccount:$SERVICE_ACCOUNT@$PROJECT_ID.iam.gserviceaccount.com" \
  --role="roles/serviceusage.serviceUsageConsumer"
~~~

No descargues ni copies una llave JSON de cuenta de servicio a Android. Cloud Run utilizará la identidad asignada al servicio para autenticarse con Google.

### 3. Publicar el backend en Cloud Run

Desde la raíz del repositorio, ejecuta:

~~~bash
gcloud run deploy scribia-vision \
  --source backend \
  --region us-central1 \
  --service-account="scribia-vision@$PROJECT_ID.iam.gserviceaccount.com" \
  --allow-unauthenticated \
  --max-instances=2 \
  --memory=512Mi \
  --cpu=1
~~~

Al terminar, Google mostrará una URL parecida a:

~~~text
https://scribia-vision-XXXXXXXXXX-uc.a.run.app
~~~

Comprueba el servicio abriendo esa URL seguida de /health. Debe responder:

~~~json
{"ok":true}
~~~

El endpoint es público para que la app Android pueda llamarlo. El backend limita el tamaño de imagen y las solicitudes por instancia, pero esa limitación básica no sustituye la autenticación ni App Check. Antes de distribuir Scribia ampliamente, añade Firebase App Check o autenticación de usuario, configura cuotas y alertas de facturación en Google Cloud y revisa el límite de solicitudes.

### 4. Conectar la app al backend

En GitHub abre Settings → Secrets and variables → Actions → Variables y crea una variable de repositorio llamada:

~~~text
SCRIBIA_OCR_ENDPOINT
~~~

Pon como valor la URL base de Cloud Run, sin añadir /ocr ni /health. Después entra a Actions y ejecuta el workflow **Build Scribia Android**. El workflow compilará la app con esa dirección.

Para compilar localmente, pasa la misma URL como propiedad de Gradle:

~~~bash
gradle --no-daemon :app:assembleDebug -PscribiaOcrEndpoint="https://TU_SERVICIO.run.app"
~~~

Si la URL no está configurada, la app mostrará un mensaje indicando que falta el endpoint. La URL no es una clave privada; las credenciales de Google permanecen en Cloud Run.

## Privacidad y límites

- Al escanear, la imagen recortada sale del teléfono y se envía a Google Cloud Vision a través del backend.
- El backend no guarda las fotografías ni el texto y evita incluirlos en sus logs.
- La app no aplica autocorrección al resultado: la transcripción se muestra para que la persona la revise.
- El escáner necesita conexión a internet.
- La precisión depende de la letra, enfoque, iluminación, inclinación y calidad de la imagen.
- La modalidad de cálculo entrega texto lineal; no garantiza conservar la disposición visual de fórmulas.

## Arquitectura

- Kotlin + Jetpack Compose: interfaz Android.
- CameraX: captura de fotografías.
- GoogleVisionOcr.kt: envía la imagen recortada al backend.
- backend/index.js: recibe la imagen y llama a Google Cloud Vision.
- Chaquopy 17.2, Python 3.12, NumPy y Pillow: siguen siendo necesarios para el motor de generación de escritura.
- app/src/main/python/: módulos originales de generación.
- backup/Escritor_a_Mano_Windows_Calculo_v19.zip: copia de seguridad del proyecto original de Windows.

Se retiraron del OCR local los modelos ONNX, OpenCV, el reconocimiento de cálculo local, los diccionarios y el autocorrector contextual. Al abrir el escáner después de actualizar, Scribia también elimina de su almacenamiento privado la caché de los modelos descargados por versiones anteriores.

## Compilar y descargar

Requisitos: Android SDK con plataforma API 37, JDK 21, Python 3.12 y Gradle 9.5.0.

~~~bash
gradle --no-daemon :app:testDebugUnitTest
gradle --no-daemon :app:assembleDebug -PscribiaOcrEndpoint="https://TU_SERVICIO.run.app"
~~~

La APK de prueba se genera en app/build/outputs/apk/debug/app-debug.apk. El workflow de GitHub Actions compila el proyecto cuando cambian los archivos de la app o del backend y publica la APK de prueba en el Release scribia-latest.

## Identidad de aplicación

- Nombre: Scribia
- applicationId: com.scribia.app
- Versión de prueba: 0.2.0-test
- minSdk: 29
- ABI: arm64-v8a

Mantén el mismo applicationId para conservar la identidad de instalación de Scribia.
