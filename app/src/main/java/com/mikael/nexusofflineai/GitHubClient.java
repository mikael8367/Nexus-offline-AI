package com.mikael.nexusofflineai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Read-only GitHub account and repository requests. */
final class GitHubClient {
    private static final String API = "https://api.github.com";
    private GitHubClient() { }

    static JSONObject loadAccount(String token) throws Exception {
        JSONObject user = getObject(API + "/user", token);
        String login = user.optString("login", "");
        if (login.isEmpty()) throw new IllegalStateException("O GitHub não retornou o nome da conta.");

        JSONArray repositories = getArray(
                API + "/user/repos?sort=updated&per_page=20&visibility=all",
                token);

        JSONObject result = new JSONObject();
        result.put("login", login);
        result.put("avatarUrl", user.optString("avatar_url", ""));
        result.put("htmlUrl", user.optString("html_url", ""));
        result.put("repositories", repositories);
        return result;
    }


    /**
     * Agent-facing REST bridge. GET may run during an agent cycle.
     * POST/PATCH/PUT/DELETE may only be invoked after separate user approval.
     * The connected token's scopes still determine which GitHub operations succeed.
     */
    static String agentRequest(String token, String method, String path,
                               JSONObject payload) throws Exception {
        if (token == null || token.trim().isEmpty()) {
            throw new IllegalStateException("Conecte uma conta GitHub primeiro.");
        }
        String verb = method == null ? "" : method.trim().toUpperCase();
        if (!"GET".equals(verb) && !"POST".equals(verb)
                && !"PATCH".equals(verb) && !"PUT".equals(verb)
                && !"DELETE".equals(verb)) {
            throw new IllegalArgumentException("Método GitHub não permitido para agentes.");
        }
        if (path == null || !path.startsWith("/") || path.startsWith("//")
                || path.contains("..") || path.contains("\\\\")
                || path.contains("\\r") || path.contains("\\n")
                || path.contains("://")) {
            throw new IllegalArgumentException("Caminho relativo da API GitHub inválido.");
        }

        URL url = new URL(API + path);
        if (!"api.github.com".equalsIgnoreCase(url.getHost())
                || !"https".equalsIgnoreCase(url.getProtocol())) {
            throw new IllegalArgumentException("A chamada precisa permanecer na API oficial do GitHub.");
        }

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod(verb);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("X-GitHub-Api-Version", "2026-03-10");
            connection.setRequestProperty("User-Agent", "Nexus-Offline-AI");
            if (!"GET".equals(verb) && payload != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] body = (payload == null ? new JSONObject() : payload)
                        .toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(body.length);
                try (java.io.OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                    output.flush();
                }
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String responseBody = readLimited(stream, 1024 * 1024);
            JSONObject result = new JSONObject();
            result.put("http_status", status);
            result.put("success", status >= 200 && status < 300);
            result.put("method", verb);
            result.put("path", path);
            result.put("body", responseBody);
            if (status == 401) {
                throw new IllegalStateException("Token GitHub inválido ou expirado.");
            }
            if (status == 403) {
                throw new IllegalStateException("GitHub negou a chamada: verifique permissões do token, políticas e limite da API. " + responseBody);
            }
            if (status < 200 || status >= 300) {
                throw new IllegalStateException("GitHub HTTP " + status + ": "
                        + (responseBody.length() > 500 ? responseBody.substring(0, 500) : responseBody));
            }
            return result.toString();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static JSONObject getObject(String url, String token) throws Exception {
        String body = request(url, token);
        return new JSONObject(body);
    }

    private static JSONArray getArray(String url, String token) throws Exception {
        String body = request(url, token);
        return new JSONArray(body);
    }

    private static String request(String address, String token) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(20000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("X-GitHub-Api-Version", "2026-03-10");
            connection.setRequestProperty("User-Agent", "Nexus-Offline-AI");

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String body = readLimited(stream, 1024 * 1024);
            if (status < 200 || status >= 300) {
                if (status == 401) throw new IllegalStateException("Token inválido ou expirado.");
                if (status == 403) throw new IllegalStateException(
                        "GitHub recusou a solicitação. Confira o limite da API e as permissões somente leitura.");
                throw new IllegalStateException("GitHub retornou HTTP " + status + ".");
            }
            return body;
        } finally {
            if (connection != null) connection.disconnect();
        }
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
                if (total > limit) throw new IllegalStateException("Resposta do GitHub muito grande.");
                output.write(buffer, 0, count);
            }
            return output.toString("UTF-8");
        }
    }
}
