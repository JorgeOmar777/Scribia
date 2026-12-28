# TypeFlow Gemini OCR — Cloudflare Worker

Este Worker protege la clave de Gemini y recibe fotografías desde la aplicación Android. La clave **nunca** debe guardarse en TypeFlow ni en GitHub.

## Qué hace

- Acepta `POST /v1/transcribe` con `imageBase64`, `mimeType` y `math`.
- Envía la imagen a Gemini Developer API usando `gemini-3.5-flash-lite`.
- Devuelve exclusivamente la transcripción en `{ "text": "..." }`.
- Aplica un límite aproximado de 30 solicitudes por minuto y por IP, por ubicación de Cloudflare.
- Rechaza imágenes demasiado grandes.

## Publicación

Puedes publicar este directorio desde Wrangler:

```bash
cd cloudflare-worker
npx wrangler login
npx wrangler deploy
npx wrangler secret put GEMINI_API_KEY
```

Cuando Wrangler pida el valor, pega tu clave de Google AI Studio. No la compartas en chats, commits, archivos ni capturas.

También puedes conectar el repositorio a Cloudflare Workers Builds y seleccionar `cloudflare-worker` como directorio raíz. La configuración de Wrangler define el Worker y su límite de solicitudes.

## URL del Worker

Después de publicar, Cloudflare mostrará una URL parecida a:

```
https://typeflow-gemini-ocr.<tu-subdominio>.workers.dev
```

Abre `/health` para comprobar el servicio. Debe responder `ok: true`.

Después configura la variable de repositorio de GitHub:

- Repositorio → Settings → Secrets and variables → Actions → Variables.
- Crea `TYPEFLOW_WORKER_URL` con la URL base del Worker, sin `/health` ni barra final.

GitHub Actions la inyecta en la compilación de Android. Sin esa variable, la aplicación compila pero el escáner avisará que falta la URL.

## Límites y seguridad

El plan gratuito de Workers tiene una cuota diaria y 10 ms de CPU por solicitud. El límite de solicitudes definido aquí es aproximado y local a cada ubicación de Cloudflare, no una cuota global estricta. La ruta del Worker es pública: el límite por IP reduce abuso casual, pero no sustituye autenticación robusta de usuarios. La cuota de Gemini sigue aplicándose por proyecto y puede responder 429 cuando se agote.

Gemini Developer API ofrece un nivel gratuito para determinados modelos y cuotas. Google puede utilizar contenido enviado mediante el nivel gratuito para mejorar sus productos. No uses esta modalidad con apuntes que contengan información confidencial.
