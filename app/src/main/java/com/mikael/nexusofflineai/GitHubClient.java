package com.mikael.nexusofflineai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** GitHub account lookups plus a guarded REST bridge for approved agent actions. */
final class GitHubClient {
    private static final String API = "https://api.github.com";
    private static final OkHttpClient AGENT_HTTP = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build();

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
        if (!"GET".equals(verb) && !"HEAD".equals(verb)
                && !"OPTIONS".equals(verb) && !"POST".equals(verb)
                && !"PATCH".equals(verb) && !"PUT".equals(verb)
                && !"DELETE".equals(verb)) {
            throw new IllegalArgumentException("Método GitHub não permitido para agentes.");
        }
        if (path == null || !path.startsWith("/") || path.startsWith("//")
                || path.contains("..") || path.contains("\\")
                || path.indexOf('\r') >= 0 || path.indexOf('\n') >= 0
                || path.contains("://")) {
            throw new IllegalArgumentException("Caminho relativo da API GitHub inválido.");
        }

        URL url = new URL(API + path);
        if (!"api.github.com".equalsIgnoreCase(url.getHost())
                || !"https".equalsIgnoreCase(url.getProtocol())) {
            throw new IllegalArgumentException("A chamada precisa permanecer na API oficial do GitHub.");
        }

        RequestBody requestBody = null;
        if (payload != null) {
            requestBody = RequestBody.create(
                    payload.toString(),
                    MediaType.get("application/json; charset=utf-8"));
        }
        Request.Builder builder = new Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer " + token)
                .header("X-GitHub-Api-Version", "2026-03-10")
                .header("User-Agent", "Nexus-Offline-AI");

        if ("GET".equals(verb)) {
            builder.get();
        } else if ("HEAD".equals(verb)) {
            builder.head();
        } else if ("OPTIONS".equals(verb)) {
            builder.method("OPTIONS", null);
        } else if ("POST".equals(verb)) {
            builder.post(requestBody == null
                    ? RequestBody.create("{}", MediaType.get("application/json; charset=utf-8"))
                    : requestBody);
        } else if ("PUT".equals(verb)) {
            builder.put(requestBody == null
                    ? RequestBody.create("{}", MediaType.get("application/json; charset=utf-8"))
                    : requestBody);
        } else if ("PATCH".equals(verb)) {
            builder.patch(requestBody == null
                    ? RequestBody.create("{}", MediaType.get("application/json; charset=utf-8"))
                    : requestBody);
        } else if (requestBody == null) {
            builder.delete();
        } else {
            builder.delete(requestBody);
        }

        try (Response response = AGENT_HTTP.newCall(builder.build()).execute()) {
            String responseBody = response.body() == null
                    ? "" : readLimited(response.body().byteStream(), 1024 * 1024);
            int status = response.code();

            if (status == 401) {
                throw new IllegalStateException("Token GitHub inválido ou expirado.");
            }
            if (status == 403) {
                throw new IllegalStateException("GitHub negou a chamada: verifique permissões do token, políticas e limite da API. "
                        + (responseBody.length() > 500 ? responseBody.substring(0, 500) : responseBody));
            }
            if (!response.isSuccessful()) {
                throw new IllegalStateException("GitHub HTTP " + status + ": "
                        + (responseBody.length() > 500 ? responseBody.substring(0, 500) : responseBody));
            }

            JSONObject result = new JSONObject();
            result.put("http_status", status);
            result.put("success", true);
            result.put("method", verb);
            result.put("path", path);
            result.put("body", responseBody);
            return result.toString();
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
