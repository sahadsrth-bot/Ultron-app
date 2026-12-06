import "dotenv/config";
import express from "express";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { GoogleGenAI } from "@google/genai";
import { createServer as createViteServer } from "vite";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

export interface GeminiVoiceInfo {
  name: string;
  tone: string;
  category: string;
}

export const ALL_GEMINI_VOICES: GeminiVoiceInfo[] = [
  { name: "Zephyr", tone: "Bright", category: "Bright & Lively" },
  { name: "Puck", tone: "Upbeat", category: "Bright & Lively" },
  { name: "Charon", tone: "Informative", category: "Firm & Clear" },
  { name: "Kore", tone: "Firm", category: "Firm & Clear" },
  { name: "Fenrir", tone: "Excitable", category: "Bright & Lively" },
  { name: "Leda", tone: "Youthful", category: "Bright & Lively" },
  { name: "Orus", tone: "Firm", category: "Firm & Clear" },
  { name: "Aoede", tone: "Breezy", category: "Warm & Smooth" },
  { name: "Callirrhoe", tone: "Easy-going", category: "Warm & Smooth" },
  { name: "Autonoe", tone: "Bright", category: "Bright & Lively" },
  { name: "Enceladus", tone: "Breathy", category: "Deep & Textured" },
  { name: "Iapetus", tone: "Clear", category: "Firm & Clear" },
  { name: "Umbriel", tone: "Easy-going", category: "Warm & Smooth" },
  { name: "Algieba", tone: "Smooth", category: "Warm & Smooth" },
  { name: "Despina", tone: "Smooth", category: "Warm & Smooth" },
  { name: "Erinome", tone: "Clear", category: "Firm & Clear" },
  { name: "Algenib", tone: "Gravelly", category: "Deep & Textured" },
  { name: "Rasalgethi", tone: "Informative", category: "Firm & Clear" },
  { name: "Laomedeia", tone: "Upbeat", category: "Bright & Lively" },
  { name: "Achernar", tone: "Soft", category: "Warm & Smooth" },
  { name: "Alnilam", tone: "Firm", category: "Firm & Clear" },
  { name: "Schedar", tone: "Even", category: "Deep & Textured" },
  { name: "Gacrux", tone: "Mature", category: "Deep & Textured" },
  { name: "Pulcherrima", tone: "Forward", category: "Firm & Clear" },
  { name: "Achird", tone: "Friendly", category: "Warm & Smooth" },
  { name: "Zubenelgenubi", tone: "Casual", category: "Deep & Textured" },
  { name: "Vindemiatrix", tone: "Gentle", category: "Warm & Smooth" },
  { name: "Sadachbia", tone: "Lively", category: "Bright & Lively" },
  { name: "Sadaltager", tone: "Knowledgeable", category: "Firm & Clear" },
  { name: "Sulafat", tone: "Warm", category: "Warm & Smooth" },
];

const VOICE_LOOKUP = new Map<string, string>(
  ALL_GEMINI_VOICES.map((v) => [v.name.toLowerCase(), v.name])
);

const ttsAi = new GoogleGenAI({
  apiKey: process.env.GEMINI_API_KEY,
  apiVersion: "v1beta",
  httpOptions: {
    headers: {
      "User-Agent": "aistudio-build",
    },
  },
});

function ensureWavBuffer(bytes: Buffer, mimeType: string): Buffer {
  const hasRiff =
    bytes.length >= 12 &&
    bytes[0] === 0x52 &&
    bytes[1] === 0x49 &&
    bytes[2] === 0x46 &&
    bytes[3] === 0x46;

  if (hasRiff || mimeType.toLowerCase().includes("wav")) {
    return bytes;
  }

  const rateMatch = /rate=(\d+)/i.exec(mimeType);
  const sampleRate = rateMatch ? Number(rateMatch[1]) : 24000;
  const channels = 1;
  const bitsPerSample = 16;
  const byteRate = sampleRate * channels * (bitsPerSample / 8);
  const blockAlign = channels * (bitsPerSample / 8);
  const header = Buffer.alloc(44);

  header.write("RIFF", 0, "ascii");
  header.writeUInt32LE(36 + bytes.length, 4);
  header.write("WAVE", 8, "ascii");
  header.write("fmt ", 12, "ascii");
  header.writeUInt32LE(16, 16);
  header.writeUInt16LE(1, 20);
  header.writeUInt16LE(channels, 22);
  header.writeUInt32LE(sampleRate, 24);
  header.writeUInt32LE(byteRate, 28);
  header.writeUInt16LE(blockAlign, 32);
  header.writeUInt16LE(bitsPerSample, 34);
  header.write("data", 36, "ascii");
  header.writeUInt32LE(bytes.length, 40);

  return Buffer.concat([header, bytes]);
}

async function startServer() {
  const app = express();
  app.use(express.json({ limit: "1mb" }));

  app.get("/api/voices", (_req, res) => {
    res.json({ voices: ALL_GEMINI_VOICES });
  });

  app.post("/api/tts", async (req, res) => {
    try {
      if (!process.env.GEMINI_API_KEY) {
        return res.status(500).json({
          error: "Gemini API key is not configured. Check the Settings > Secrets panel.",
        });
      }

      const rawText = typeof req.body?.text === "string" ? req.body.text.trim() : "";
      if (!rawText) {
        return res.status(400).json({ error: "Text is required for speech synthesis." });
      }
      const text = rawText.slice(0, 1200);

      const requestedVoice = typeof req.body?.voiceName === "string" ? req.body.voiceName.trim() : "Charon";
      const voiceName = VOICE_LOOKUP.get(requestedVoice.toLowerCase()) ?? "Charon";
      const style = typeof req.body?.style === "string" ? req.body.style.trim() : "";

      const part = style
        ? { text, speechMetadata: { style } }
        : { text };

      const response = await ttsAi.models.generateContent({
        model: "gemini-3.8-flash-lite-tts",
        contents: [
          {
            role: "user",
            parts: [part],
          },
        ],
        config: {
          responseModalities: ["AUDIO"],
          speechConfig: {
            voiceConfig: {
              prebuiltVoiceConfig: { voiceName },
            },
          },
        },
      });

      const inlineData = response.candidates?.[0]?.content?.parts?.[0]?.inlineData;
      const base64Audio = inlineData?.data;
      const mimeType = inlineData?.mimeType || "audio/wav";

      if (!base64Audio) {
        return res.status(502).json({ error: "Gemini TTS returned no audio payload." });
      }

      const audioBuffer = ensureWavBuffer(Buffer.from(base64Audio, "base64"), mimeType);
      return res.json({
        audioBase64: audioBuffer.toString("base64"),
        mimeType: "audio/wav",
        voiceName,
      });
    } catch (error: unknown) {
      const message = error instanceof Error ? error.message : "Failed to synthesize Gemini voice.";
      console.error("[/api/tts] Error:", error);
      return res.status(500).json({ error: message });
    }
  });

  if (process.env.NODE_ENV !== "production") {
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: "spa",
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(__dirname, "dist");
    app.use(express.static(distDir));
    app.get("*", (_req, res) => {
      res.sendFile(path.join(distDir, "index.html"));
    });
  }

  const PORT = 3000;
  app.listen(PORT, "0.0.0.0", () => {
    console.log(`Ultron server listening on http://0.0.0.0:${PORT}`);
  });
}

startServer();
