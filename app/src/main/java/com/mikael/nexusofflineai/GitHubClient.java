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
