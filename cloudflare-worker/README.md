# TypeFlow Gemini OCR — Cloudflare Worker

Este Worker protege la clave de Gemini y recibe fotografías desde la aplicación Android. La clave **nunca** debe guardarse en TypeFlow ni en GitHub.

## Qué hace

- Acepta `POST /v1/transcribe` con `imageBase64`, `mimeType` y `math`.
- Envía la imagen a Gemini Developer API usando `gemini-3.5-flash-lite`.
- Devuelve la transcripción en `{ "text": "..." }`.
- Aplica un límite aproximado de 30 solicitudes por minuto y por IP, por ubicación de Cloudflare.
- Rechaza imágenes demasiado grandes.

## Publicar desde GitHub (recomendado)

1. En Cloudflare Dashboard, abre **Workers & Pages → Create application → Connect to GitHub**.
2. Autoriza Cloudflare para acceder a `JorgeOmar777/TypeFlow`.
3. Selecciona rama `main`.
4. Usa `cloudflare-worker` como **Root directory**.
5. El nombre debe ser `typeflow-gemini-ocr`, tal como aparece en `wrangler.jsonc`.
6. Deja **Deploy command** como `npx wrangler deploy` y selecciona **Save and Deploy`.
7. En el Worker, abre **Settings → Variables and Secrets → Add** y crea un secreto llamado `GEMINI_API_KEY`. Pega la clave de Google AI Studio y guarda.

Cloudflare Workers Builds permite conectar un repositorio y desplegar con Wrangler en cada push a `main`. Consulta https://developers.cloudflare.com/workers/ci-cd/builds/.

## Publicar con Wrangler desde una terminal

```bash
cd cloudflare-worker
npm install
npx wrangler login
npx wrangler deploy
npx wrangler secret put GEMINI_API_KEY
```

Cuando Wrangler pida el valor, pega la clave de Google AI Studio. No la compartas en chats, commits, archivos ni capturas.

## Comprobación

Después de publicar, Cloudflare mostrará una URL parecida a:

```
https://typeflow-gemini-ocr.<tu-subdominio>.workers.dev
```

Abre la URL seguida de `/health`. Debe responder `ok: true` y mostrar el modelo.

Luego configura la variable de repositorio de GitHub:

- Repositorio → Settings → Secrets and variables → Actions → Variables.
- Crea `TYPEFLOW_WORKER_URL` con la URL base del Worker, sin `/health` ni barra final.

GitHub Actions la inyecta en la compilación de Android. Sin esa variable, la aplicación compila pero el escáner avisará que falta la URL.

## Límites y seguridad

El plan gratuito de Workers tiene 100,000 solicitudes al día y 10 ms de CPU por invocación; consulta los límites actuales. El límite por IP definido en `wrangler.jsonc` es aproximado y local a cada ubicación de Cloudflare, no una cuota global estricta. La ruta del Worker es pública: el límite por IP reduce abuso casual, pero no sustituye autenticación robusta de usuarios.

La cuota de Gemini se aplica por proyecto y puede responder 429 cuando se agote. El nivel gratuito de Gemini puede usar las entradas y salidas para mejorar productos de Google. No uses esta modalidad con apuntes que contengan información confidencial.
