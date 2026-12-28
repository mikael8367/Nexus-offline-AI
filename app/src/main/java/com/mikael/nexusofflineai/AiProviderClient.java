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
                Object rawContent = message.opt("content");
                if (rawContent instanceof JSONArray) {
                    StringBuilder collected = new StringBuilder();
                    JSONArray parts = (JSONArray) rawContent;
                    for (int i = 0; i < parts.length(); i++) {
                        JSONObject part = parts.optJSONObject(i);
                        if (part != null && "text".equals(part.optString("type"))) {
                            if (collected.length() > 0) collected.append("\n");
                            collected.append(part.optString("text", ""));
                        }
                    }
                    content = collected.toString();
                }
            }
            if (content.isEmpty()) {
                throw new JSONException("A API retornou uma resposta vazia ou incompatível.");
            }
            return content;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }




    static JSONArray listModels(String providerType, String chatEndpoint,
                                String apiKey) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalArgumentException("Configure a chave do provedor primeiro.");
        }
        final String modelsEndpoint;
        if ("gemini".equals(providerType)) {
            modelsEndpoint = "https://generativelanguage.googleapis.com/v1beta/models";
        } else if ("claude".equals(providerType)) {
            modelsEndpoint = "https://api.anthropic.com/v1/models";
        } else {
            String suffix = "/chat/completions";
            if (chatEndpoint == null || !chatEndpoint.endsWith(suffix)) {
                throw new IllegalArgumentException(
                        "O endpoint personalizado não usa o formato /chat/completions.");
            }
            modelsEndpoint = chatEndpoint.substring(
                    0, chatEndpoint.length() - suffix.length()) + "/models";
        }

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(modelsEndpoint).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(25000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "Nexus-Offline-AI/0.3.0");
            if ("gemini".equals(providerType)) {
                connection.setRequestProperty("x-goog-api-key", apiKey);
            } else if ("claude".equals(providerType)) {
                connection.setRequestProperty("x-api-key", apiKey);
                connection.setRequestProperty("anthropic-version", "2026-10-21");
            } else {
                connection.setRequestProperty("Authorization", "Bearer " + apiKey);
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String response = readLimited(stream, 1024 * 1024);
            if (status < 200 || status >= 300) {
                throw new IllegalStateException(readApiError(response, status));
            }

            JSONObject root = new JSONObject(response);
            JSONArray data = root.optJSONArray("data");
            if (data == null) data = root.optJSONArray("models");
            JSONArray ids = new JSONArray();
            java.util.HashSet<String> unique = new java.util.HashSet<>();
            if (data == null) return ids;

            for (int i = 0; i < data.length() && ids.length() < 200; i++) {
                JSONObject item = data.optJSONObject(i);
                if (item == null) continue;
                String id = item.optString("id", item.optString("name", "")).trim();
                if ("gemini".equals(providerType) && id.startsWith("models/")) {
                    id = id.substring("models/".length());
                }
                if (!id.isEmpty() && unique.add(id)) ids.put(id);
            }
            return ids;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static String claudeChat(String endpoint, String model, String apiKey,
                              JSONArray messages) throws Exception {
        if (!"https://api.anthropic.com/v1/messages".equals(endpoint)) {
            throw new IllegalArgumentException("Endpoint da API Claude inválido.");
        }
        if (model == null || model.trim().isEmpty()) {
            throw new IllegalArgumentException("Informe o ID do modelo Claude.");
        }
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalArgumentException("Configure a chave Claude.");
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
            connection.setRequestProperty("x-api-key", apiKey);
            connection.setRequestProperty("anthropic-version", "2026-10-21");
            connection.setRequestProperty("User-Agent", "Nexus-Offline-AI/0.2.0");

            JSONObject payload = new JSONObject();
            payload.put("model", model.trim());
            payload.put("max_tokens", 2048);
            payload.put("messages", messages);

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
            JSONArray content = response.optJSONArray("content");
            if (content == null) throw new JSONException("Resposta Claude sem conteúdo.");
            StringBuilder answer = new StringBuilder();
            for (int i = 0; i < content.length(); i++) {
                JSONObject part = content.optJSONObject(i);
                if (part != null && "text".equals(part.optString("type"))) {
                    if (answer.length() > 0) answer.append("\n");
                    answer.append(part.optString("text", ""));
                }
            }
            if (answer.length() == 0) {
                throw new JSONException("A API Claude não retornou texto.");
            }
            return answer.toString();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static GeminiResult geminiChat(String endpoint, String model, String apiKey,
                                   String prompt, String previousInteractionId) throws Exception {
        if (!"https://generativelanguage.googleapis.com/v1beta/interactions".equals(endpoint)) {
            throw new IllegalArgumentException("Endpoint da Gemini Interactions API inválido.");
        }
        if (model == null || model.trim().isEmpty()) {
            throw new IllegalArgumentException("Informe o ID do modelo Gemini.");
        }
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalArgumentException("Configure a chave Gemini.");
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
            connection.setRequestProperty("x-goog-api-key", apiKey);
            connection.setRequestProperty("User-Agent", "Nexus-Offline-AI/0.2.0");

            JSONObject payload = new JSONObject();
            payload.put("model", model.trim());
            payload.put("input", prompt);
            if (previousInteractionId != null && !previousInteractionId.isEmpty()) {
                payload.put("previous_interaction_id", previousInteractionId);
            }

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
            String answer = response.optString("output_text", "");
            if (answer.isEmpty()) {
                JSONArray steps = response.optJSONArray("steps");
                if (steps != null) {
                    StringBuilder collected = new StringBuilder();
                    for (int i = 0; i < steps.length(); i++) {
                        JSONObject step = steps.optJSONObject(i);
                        if (step == null || !"model_output".equals(step.optString("type"))) continue;
                        JSONArray content = step.optJSONArray("content");
                        if (content == null) continue;
                        for (int j = 0; j < content.length(); j++) {
                            JSONObject part = content.optJSONObject(j);
                            if (part != null && "text".equals(part.optString("type"))) {
                                collected.append(part.optString("text", ""));
                            }
                        }
                    }
                    answer = collected.toString();
                }
            }
            if (answer.trim().isEmpty()) {
                throw new JSONException("A Gemini API não retornou texto.");
            }
            return new GeminiResult(answer, response.optString("id", ""));
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static final class GeminiResult {
        final String text;
        final String interactionId;

        GeminiResult(String text, String interactionId) {
            this.text = text;
            this.interactionId = interactionId;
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
