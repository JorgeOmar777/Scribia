import express from "express";
import { ImageAnnotatorClient } from "@google-cloud/vision";

const app = express();
const vision = new ImageAnnotatorClient();

const PORT = Number(process.env.PORT || 8080);
const MAX_IMAGE_BYTES = 8 * 1024 * 1024;
const MAX_REQUESTS_PER_MINUTE = Number(process.env.MAX_REQUESTS_PER_MINUTE || 30);

app.disable("x-powered-by");
app.use(express.json({ limit: "12mb" }));

let windowStartedAt = Date.now();
let requestsInWindow = 0;

function allowRequest() {
  const now = Date.now();
  if (now - windowStartedAt >= 60_000) {
    windowStartedAt = now;
    requestsInWindow = 0;
  }
  requestsInWindow += 1;
  return requestsInWindow <= MAX_REQUESTS_PER_MINUTE;
}

app.get("/health", (_req, res) => {
  res.set("Cache-Control", "no-store").status(200).json({ ok: true });
});

app.post("/ocr", async (req, res) => {
  res.set("Cache-Control", "no-store");

  if (!allowRequest()) {
    return res.status(429).json({ error: "Demasiadas lecturas seguidas. Espera un minuto e inténtalo otra vez." });
  }

  const imageBase64 = req.body?.imageBase64;
  if (typeof imageBase64 !== "string" || imageBase64.length === 0) {
    return res.status(400).json({ error: "No se recibió una imagen válida." });
  }

  // Reject oversized payloads before allocating the decoded buffer.
  if (imageBase64.length > Math.ceil(MAX_IMAGE_BYTES * 4 / 3) + 8) {
    return res.status(413).json({ error: "La imagen es demasiado grande. Recorta una zona más pequeña." });
  }
  if (!/^[A-Za-z0-9+/]+={0,2}$/.test(imageBase64)) {
    return res.status(400).json({ error: "El contenido de la imagen no es válido." });
  }

  const imageBytes = Buffer.from(imageBase64, "base64");
  if (imageBytes.length === 0 || imageBytes.length > MAX_IMAGE_BYTES) {
    return res.status(413).json({ error: "La imagen es demasiado grande o está vacía." });
  }

  try {
    const [result] = await vision.documentTextDetection({
      image: { content: imageBytes },
      imageContext: { languageHints: ["es"] }
    });

    if (result.error?.message) {
      throw new Error(result.error.message);
    }

    const text =
      result.fullTextAnnotation?.text ||
      result.textAnnotations?.[0]?.description ||
      "";

    // Intentionally do not log images or recognized text.
    return res.status(200).json({ text: text.trim() });
  } catch (_error) {
    console.error("Google Cloud Vision OCR request failed.");
    return res.status(502).json({ error: "Google Cloud Vision no pudo procesar la imagen. Inténtalo de nuevo." });
  }
});

app.use((error, _req, res, _next) => {
  if (error?.type === "entity.too.large") {
    return res.status(413).json({ error: "La imagen es demasiado grande. Selecciona un área más pequeña." });
  }
  console.error("Unexpected OCR backend error.");
  return res.status(400).json({ error: "No se pudo procesar la solicitud." });
});

app.listen(PORT, "0.0.0.0", () => {
  console.log(`Scribia Vision API listening on port ${PORT}`);
});
