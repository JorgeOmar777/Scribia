# Typeflow para Android

Typeflow es una aplicación Android para convertir texto y cálculos en escritura manuscrita y para transcribir hojas fotografiadas con Gemini.

## Escáner con Firebase AI Logic

Typeflow utiliza **Firebase AI Logic + Gemini Developer API**. La cámara toma y recorta la fotografía; el SDK oficial de Firebase AI Logic envía la imagen directamente a Gemini mediante el proxy de Firebase. No mantenemos un servidor propio para el OCR y no hay una clave privada de Gemini dentro de la APK.

El modo Texto solicita una transcripción fiel, sin autocorrección. El modo Cálculo pide conservar signos, números, variables y estructura visible, sin resolver ni simplificar. La respuesta se muestra para que la persona la revise antes de usarla.

## Costos para comenzar

- Usa el plan **Spark** de Firebase.
- En AI Logic elige **Gemini Developer API**, no Agent Platform / Vertex AI.
- El nivel gratuito de Gemini Developer API permite comenzar sin método de pago y ofrece cuotas limitadas para ciertos modelos.
- No vincules una cuenta de Cloud Billing ni cambies a Blaze mientras quieras mantenerte en el nivel gratuito. Todo uso de Gemini Developer API después de habilitar el plan pagado se cobra según consumo.
- Firebase AI Logic no tiene cargo por sí mismo; los costos del modelo dependen del proveedor y del nivel elegido.

Consulta los términos y cuotas vigentes antes de distribuir Typeflow a más personas: https://firebase.google.com/docs/ai-logic/pricing

## Configurar el proyecto Firebase

1. Entra a https://console.firebase.google.com/ y crea un proyecto llamado **Typeflow**. Google Analytics es opcional; no hace falta activarlo para AI Logic.
2. En el proyecto, abre **Servicios de IA → Lógica de IA (AI Logic)** y pulsa **Comenzar**.
3. Selecciona **Gemini Developer API**.
4. En el asistente registra una app Android con este identificador exacto: \`com.typeflow.app\`.
5. Descarga el archivo \`google-services.json\` y colócalo en \`app/google-services.json\` dentro de este repositorio.
6. Conserva el plan Spark. No crees una API key de Gemini manual ni la pegues en archivos de Typeflow.

El asistente de AI Logic configura los recursos necesarios y aplica App Check para proteger las llamadas al modelo. En desarrollo, Typeflow utiliza el proveedor Debug de App Check. Al abrir la app y ejecutar el primer escaneo, Firebase genera un token de depuración que debe registrarse en **Seguridad → App Check → Apps → Administrar tokens de depuración**. Mantén ese token privado: no lo subas a GitHub ni lo incluyas en una APK de producción.

Antes de lanzar Typeflow en Google Play, configura el proveedor de producción **Play Integrity** para la app registrada, con la huella SHA-256 de la firma que usarás para publicar. Si también distribuirás la aplicación fuera de Google Play, revisa las opciones de App Check para ambos canales.

## Compilar

Requisitos: Android SDK con plataforma API 37, JDK 21, Python 3.12 y Gradle 9.5.0.

La compilación de GitHub Actions sigue funcionando aunque todavía no exista \`app/google-services.json\`, pero en ese caso el escáner mostrará que Firebase aún no está configurado. Cuando agregues el archivo, el workflow aplicará el plugin de Google Services y conectará la APK al proyecto Firebase.

~~~bash
gradle --no-daemon :app:testDebugUnitTest
gradle --no-daemon :app:assembleDebug
~~~

La APK de prueba se genera en \`app/build/outputs/apk/debug/app-debug.apk\`. El workflow publica el artefacto \`typeflow-debug-apk\` y actualiza el release de prueba \`typeflow-latest\`.

## Arquitectura

- Kotlin + Jetpack Compose: interfaz Android.
- CameraX: captura, orientación EXIF y recorte de fotografía.
- \`GeminiOcr.kt\`: envía el mapa de bits a Firebase AI Logic con instrucciones específicas para texto o cálculo.
- Firebase AI Logic: proxy hacia Gemini Developer API.
- Firebase App Check: proveedor Debug en desarrollo; Play Integrity al preparar la versión de Google Play.
- Chaquopy 17.2, Python 3.12, NumPy y Pillow: motor original de generación de escritura.
- \`app/src/main/python/typeflow_api.py\`: motor Python de Typeflow.

## Privacidad y seguridad

- No se empaqueta una clave privada de Gemini en la APK ni se guarda en el repositorio.
- Firebase AI Logic usa su proxy para proteger la clave del proveedor. App Check verifica las solicitudes de la app.
- La fotografía recortada se transmite a Google para procesar la transcripción; no se envía a un servidor propio de Typeflow.
- El texto resultante se devuelve a la app para que la persona pueda revisarlo.
- El escáner necesita conexión a internet.
- Las transcripciones de escritura a mano y matemáticas pueden contener errores; revisa siempre el resultado.

## Identidad de la aplicación

- Nombre: Typeflow
- \`applicationId\`: \`com.typeflow.app\`
- Versión de prueba: \`0.3.0-test\`
- \`minSdk\`: 29
- ABI: \`arm64-v8a\`
