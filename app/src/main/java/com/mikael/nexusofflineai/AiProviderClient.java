package com.mikael.nexusofflineai;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Non-streaming chat client for OpenAI-compatible provider endpoints. */
final class AiProviderClient {
    private AiProviderClient() { }

    static String chat(String endpoint, String model, String apiKey,
                       JSONArray messages) throws Exception {
        if (endpoint == null || !endpoint.startsWith("https://")) {
            throw new IllegalArgumentException("O endpoint precisa usar HTTPS.");
        }
        if (model == null || model.trim().isEmpty()) {
            throw new IllegalArgumentException("Informe o ID do modelo.");
        }
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalArgumentException("Configure a chave de API do provedor.");
        }

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(endpoint).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(90000);
            connection.setDoOutput(true);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Authorization", "Bearer " + apiKey);
            connection.setRequestProperty("User-Agent", "Nexus-Offline-AI/0.2.0");

            JSONObject payload = new JSONObject();
            payload.put("model", model.trim());
            payload.put("messages", messages);
            payload.put("stream", false);

            byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(body.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(body);
                output.flush();
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String responseText = readLimited(stream, 1024 * 1024);
            if (status < 200 || status >= 300) {
                throw new IllegalStateException(readApiError(responseText, status));
            }

            JSONObject response = new JSONObject(responseText);
            JSONArray choices = response.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                throw new JSONException("A API não retornou choices.");
            }
            JSONObject message = choices.getJSONObject(0).optJSONObject("message");
            if (message == null) throw new JSONException("Resposta sem message.");
            String content = message.optString("content", "");
            if (content.isEmpty()) {
                throw new JSONException("A API retornou uma resposta vazia ou incompatível.");
            }
            return content;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String readApiError(String body, int status) {
        try {
            JSONObject json = new JSONObject(body);
            JSONObject error = json.optJSONObject("error");
            if (error != null) {
                String message = error.optString("message", "");
                if (!message.isEmpty()) return "Erro HTTP " + status + ": " + message;
            }
            String detail = json.optString("detail", "");
            if (!detail.isEmpty()) return "Erro HTTP " + status + ": " + detail;
        } catch (Exception ignored) { }
        return "Erro HTTP " + status + ". Verifique a chave, o modelo e os limites do provedor.";
    }

    private static String readLimited(InputStream input, int limit) throws Exception {
        if (input == null) return "";
        try (InputStream stream = input;
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int count;
            while ((count = stream.read(buffer)) != -1) {
                total += count;
                if (total > limit) throw new IllegalStateException("Resposta da API muito grande.");
                output.write(buffer, 0, count);
            }
            return output.toString("UTF-8");
        }
    }
}
