package hooman.morphe.extension.swiftkey.gigaam;

import app.morphe.extension.swiftkey.I18n;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public final class CloudAsrClient {
    public static final int SAMPLE_RATE = 16000;

    private CloudAsrClient() {}

    public static byte[] encodeWav16kMono(byte[] pcm16le) {
        int dataSize = pcm16le == null ? 0 : (pcm16le.length & ~1);
        byte[] out = new byte[44 + dataSize];
        writeWavHeader(out, dataSize);
        if (dataSize > 0) {
            System.arraycopy(pcm16le, 0, out, 44, dataSize);
        }
        return out;
    }

    public static byte[] encodeWav16kMono(float[] pcm) {
        int n = pcm == null ? 0 : pcm.length;
        int dataSize = n * 2;
        byte[] out = new byte[44 + dataSize];
        writeWavHeader(out, dataSize);
        int off = 44;
        for (int i = 0; i < n; i++) {
            float v = pcm[i];
            if (v > 1.0f) v = 1.0f;
            if (v < -1.0f) v = -1.0f;
            int s = Math.round(v * 32767.0f);
            out[off++] = (byte) (s & 0xFF);
            out[off++] = (byte) ((s >> 8) & 0xFF);
        }
        return out;
    }

    public static final class PingResult {
        public final boolean ok;
        public final int httpCode;
        public final long latencyMs;
        public final String message;

        public PingResult(boolean ok, int httpCode, long latencyMs, String message) {
            this.ok = ok;
            this.httpCode = httpCode;
            this.latencyMs = latencyMs;
            this.message = message;
        }
    }

    public static PingResult ping(String engine, String apiKey) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            return new PingResult(false, 0, 0L, I18n.tr("Ключ не введён", "Key is empty", "Clave vacía"));
        }
        final String url;
        final String headerName;
        final String headerValue;
        final boolean accept403Scoped;
        if (GigaAmVoiceConfig.ENGINE_DEEPGRAM.equals(engine)) {
            url = "https://api.deepgram.com/v1/projects";
            headerName = "Authorization";
            headerValue = "Token " + apiKey.trim();
            accept403Scoped = true;
        } else if (GigaAmVoiceConfig.ENGINE_GROQ.equals(engine)) {
            url = "https://api.groq.com/openai/v1/models";
            headerName = "Authorization";
            headerValue = "Bearer " + apiKey.trim();
            accept403Scoped = false;
        } else if (GigaAmVoiceConfig.ENGINE_ELEVENLABS.equals(engine)) {
            url = "https://api.elevenlabs.io/v1/user";
            headerName = "xi-api-key";
            headerValue = apiKey.trim();
            accept403Scoped = true;
        } else {
            return new PingResult(false, 0, 0L, "Unsupported cloud engine: " + engine);
        }

        long t0 = System.currentTimeMillis();
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty(headerName, headerValue);
            int code = conn.getResponseCode();
            long elapsed = Math.max(1L, System.currentTimeMillis() - t0);
            return classifyPingStatus(code, elapsed, accept403Scoped);
        } catch (Throwable t) {
            long elapsed = Math.max(1L, System.currentTimeMillis() - t0);
            String err = t.getMessage();
            if (err == null || err.trim().isEmpty()) err = t.getClass().getSimpleName();
            if (err.length() > 80) err = err.substring(0, 80) + "…";
            return new PingResult(false, 0, elapsed,
                    I18n.tr("Ошибка сети: ", "Network error: ", "Error de red: ") + err);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static PingResult classifyPingStatus(int code, long latencyMs, boolean accept403Scoped) {
        if (code >= 200 && code < 300) {
            return new PingResult(true, code, latencyMs,
                    I18n.tr("OK · " + latencyMs + " мс", "OK · " + latencyMs + " ms", "OK · " + latencyMs + " ms"));
        }
        if (code == 403 && accept403Scoped) {
            return new PingResult(true, code, latencyMs,
                    I18n.tr("Ключ принят (огр. права) · " + latencyMs + " мс",
                            "Key valid (scoped) · " + latencyMs + " ms",
                            "Clave válida (limitada) · " + latencyMs + " ms"));
        }
        if (code == 401) {
            return new PingResult(false, code, latencyMs,
                    I18n.tr("Неверный ключ (HTTP 401) · " + latencyMs + " мс",
                            "Invalid key (HTTP 401) · " + latencyMs + " ms",
                            "Clave inválida (HTTP 401) · " + latencyMs + " ms"));
        }
        if (code == 429) {
            return new PingResult(false, code, latencyMs,
                    I18n.tr("Лимит запросов (HTTP 429) · " + latencyMs + " мс",
                            "Rate limited (HTTP 429) · " + latencyMs + " ms",
                            "Límite excedido (HTTP 429) · " + latencyMs + " ms"));
        }
        return new PingResult(false, code, latencyMs, "HTTP " + code + " · " + latencyMs + " ms");
    }

    public static String transcribe(String engine, String apiKey, byte[] pcm16le, String lang) throws Exception {
        if (GigaAmVoiceConfig.ENGINE_DEEPGRAM.equals(engine)) {
            return transcribeDeepgram(apiKey, pcm16le, lang);
        }
        if (GigaAmVoiceConfig.ENGINE_GROQ.equals(engine)) {
            return transcribeGroq(apiKey, pcm16le, lang);
        }
        if (GigaAmVoiceConfig.ENGINE_ELEVENLABS.equals(engine)) {
            return transcribeElevenLabs(apiKey, pcm16le, lang);
        }
        throw new IllegalArgumentException("Unsupported cloud engine: " + engine);
    }

    public static String transcribeElevenLabs(String apiKey, byte[] pcm16le, String lang) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalStateException(I18n.tr(
                    "Не задан API-ключ ElevenLabs",
                    "ElevenLabs API key is not set",
                    "Falta la clave API de ElevenLabs"));
        }
        byte[] wav = encodeWav16kMono(pcm16le);
        String boundary = "----SwiftKeyVoice" + System.currentTimeMillis();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        appendFormField(body, boundary, "model_id", "scribe_v2");
        if (lang != null && !lang.isEmpty() && !"auto".equals(lang)) {
            appendFormField(body, boundary, "language_code", lang);
        }
        appendFormFile(body, boundary, "file", "audio.wav", "audio/wav", wav);
        body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpURLConnection conn = (HttpURLConnection) new URL("https://api.elevenlabs.io/v1/speech-to-text").openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(45000);
            conn.setRequestProperty("xi-api-key", apiKey.trim());
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            byte[] payload = body.toByteArray();
            conn.setFixedLengthStreamingMode(payload.length);
            try (OutputStream os = conn.getOutputStream()) { os.write(payload); }
            String resp = readResponse(conn, "ElevenLabs");
            return new JSONObject(resp).optString("text", "").trim();
        } finally {
            conn.disconnect();
        }
    }

    public static String transcribeDeepgram(String apiKey, byte[] pcm16le, String lang) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalStateException(I18n.tr(
                    "Не задан API-ключ Deepgram",
                    "Deepgram API key is not set",
                    "Falta la clave API de Deepgram"));
        }
        byte[] wav = encodeWav16kMono(pcm16le);
        String langParam = (lang == null || lang.isEmpty() || "auto".equals(lang))
                ? "multi"
                : URLEncoder.encode(lang, "UTF-8");
        String url = "https://api.deepgram.com/v1/listen?model=nova-3&smart_format=true&punctuate=true&language=" + langParam;
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(45000);
            conn.setRequestProperty("Authorization", "Token " + apiKey.trim());
            conn.setRequestProperty("Content-Type", "audio/wav");
            conn.setFixedLengthStreamingMode(wav.length);
            try (OutputStream os = conn.getOutputStream()) { os.write(wav); }
            String resp = readResponse(conn, "Deepgram");
            return parseDeepgramTranscript(resp);
        } finally {
            conn.disconnect();
        }
    }

    public static String transcribeGroq(String apiKey, byte[] pcm16le, String lang) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalStateException(I18n.tr(
                    "Не задан API-ключ Groq",
                    "Groq API key is not set",
                    "Falta la clave API de Groq"));
        }
        byte[] wav = encodeWav16kMono(pcm16le);
        String boundary = "----SwiftKeyVoice" + System.currentTimeMillis();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        appendFormField(body, boundary, "model", "whisper-large-v3-turbo");
        appendFormField(body, boundary, "response_format", "json");
        if (lang != null && !lang.isEmpty() && !"auto".equals(lang)) {
            appendFormField(body, boundary, "language", lang);
        }
        appendFormFile(body, boundary, "file", "audio.wav", "audio/wav", wav);
        body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpURLConnection conn = (HttpURLConnection) new URL("https://api.groq.com/openai/v1/audio/transcriptions").openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(45000);
            conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            byte[] payload = body.toByteArray();
            conn.setFixedLengthStreamingMode(payload.length);
            try (OutputStream os = conn.getOutputStream()) { os.write(payload); }
            String resp = readResponse(conn, "Groq");
            return new JSONObject(resp).optString("text", "").trim();
        } finally {
            conn.disconnect();
        }
    }

    static String parseDeepgramTranscript(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONObject results = root.optJSONObject("results");
        JSONArray channels = results != null ? results.optJSONArray("channels") : null;
        if (channels != null && channels.length() > 0) {
            JSONArray alts = channels.getJSONObject(0).optJSONArray("alternatives");
            if (alts != null && alts.length() > 0) {
                return alts.getJSONObject(0).optString("transcript", "").trim();
            }
        }
        return "";
    }

    private static void writeWavHeader(byte[] out, int dataSize) {
        writeAscii(out, 0, "RIFF");
        writeIntLE(out, 4, 36 + dataSize);
        writeAscii(out, 8, "WAVE");
        writeAscii(out, 12, "fmt ");
        writeIntLE(out, 16, 16);
        writeShortLE(out, 20, 1);
        writeShortLE(out, 22, 1);
        writeIntLE(out, 24, SAMPLE_RATE);
        writeIntLE(out, 28, SAMPLE_RATE * 2);
        writeShortLE(out, 32, 2);
        writeShortLE(out, 34, 16);
        writeAscii(out, 36, "data");
        writeIntLE(out, 40, dataSize);
    }

    private static void appendFormField(ByteArrayOutputStream out, String boundary, String name, String value) throws Exception {
        String s = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n";
        out.write(s.getBytes(StandardCharsets.UTF_8));
    }

    private static void appendFormFile(ByteArrayOutputStream out, String boundary, String name, String fileName, String mime, byte[] data) throws Exception {
        String header = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"; filename=\"" + fileName + "\"\r\nContent-Type: " + mime + "\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        out.write(data);
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Fast AI text cleanup via Groq Chat Completions (llama-3.1-8b-instant, ~150-300ms).
     * Fixes ASR typos, punctuation, capitalization, and removes filler words while
     * preserving the original language and meaning.
     */
    public static String refineTextWithGroq(String apiKey, String rawText) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalStateException(I18n.tr(
                    "Не указан API-ключ Groq",
                    "Groq API key is missing",
                    "Falta la clave API de Groq"));
        }
        String input = rawText == null ? "" : rawText.trim();
        if (input.isEmpty()) return "";

        JSONObject sysMsg = new JSONObject()
                .put("role", "system")
                .put("content",
                        "You are a fast voice-dictation post-processor. "
                                + "Fix ASR typos, grammar, capitalization, and punctuation in the user's text, "
                                + "and remove obvious speech fillers. "
                                + "Preserve the exact language, tone, and meaning. "
                                + "Return ONLY the corrected text without quotes, explanations, or commentary.");
        JSONObject userMsg = new JSONObject()
                .put("role", "user")
                .put("content", input);
        JSONArray messages = new JSONArray().put(sysMsg).put(userMsg);
        JSONObject payload = new JSONObject()
                .put("model", "llama-3.1-8b-instant")
                .put("temperature", 0.1)
                .put("max_tokens", Math.max(128, Math.min(2048, input.length() * 2)))
                .put("messages", messages);

        byte[] bodyBytes = payload.toString().getBytes(StandardCharsets.UTF_8);
        HttpURLConnection conn = (HttpURLConnection) new URL("https://api.groq.com/openai/v1/chat/completions").openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(15000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        try (OutputStream os = conn.getOutputStream()) {
            os.write(bodyBytes);
        }
        String resp = readResponse(conn, "Groq AI");
        return parseGroqChatCompletion(resp);
    }

    public static String parseGroqChatCompletion(String jsonBody) throws Exception {
        if (jsonBody == null || jsonBody.trim().isEmpty()) return "";
        JSONObject root = new JSONObject(jsonBody);
        JSONArray choices = root.optJSONArray("choices");
        if (choices == null || choices.length() == 0) return "";
        JSONObject first = choices.optJSONObject(0);
        if (first == null) return "";
        JSONObject msg = first.optJSONObject("message");
        if (msg == null) return "";
        return msg.optString("content", "").trim();
    }

    private static String readResponse(HttpURLConnection conn, String provider) throws Exception {
        int code = conn.getResponseCode();
        InputStream stream = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        String body = "";
        if (stream != null) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = stream.read(buf)) > 0) bos.write(buf, 0, r);
            stream.close();
            body = new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
        if (code < 200 || code >= 300) {
            String snippet = body.length() > 160 ? body.substring(0, 160) : body;
            throw new IllegalStateException(provider + " HTTP " + code + ": " + snippet);
        }
        return body;
    }

    private static void writeAscii(byte[] b, int off, String s) {
        for (int i = 0; i < s.length(); i++) b[off + i] = (byte) s.charAt(i);
    }

    private static void writeIntLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
        b[off + 2] = (byte) ((v >> 16) & 0xFF);
        b[off + 3] = (byte) ((v >> 24) & 0xFF);
    }

    private static void writeShortLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
    }
}
