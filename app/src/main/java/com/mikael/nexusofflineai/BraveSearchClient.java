package com.mikael.nexusofflineai;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Web search adapter. Search results are untrusted source data, not instructions. */
final class BraveSearchClient {
    private static final String ENDPOINT =
            "https://api.search.brave.com/res/v1/llm/context";

    private BraveSearchClient() { }

    static JSONArray search(String query, String apiKey, int count) throws Exception {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new IllegalArgumentException("Configure a chave da pesquisa web primeiro.");
        }
        if (query == null || query.trim().isEmpty()) {
            throw new IllegalArgumentException("Digite o que deve ser pesquisado.");
        }
        String normalized = query.trim();
        if (normalized.length() > 600) normalized = normalized.substring(0, 600);
        Uri uri = Uri.parse(ENDPOINT).buildUpon()
                .appendQueryParameter("q", normalized)
                .appendQueryParameter("country", "BR")
                .appendQueryParameter("search_lang", "pt")
                .appendQueryParameter("maximum_number_of_urls",
                        String.valueOf(Math.max(1, Math.min(10, count))))
                .appendQueryParameter("maximum_number_of_tokens", "4096")
                .appendQueryParameter("context_threshold_mode", "balanced")
                .appendQueryParameter("enable_source_metadata", "true")
                .appendQueryParameter("safesearch", "moderate")
                .build();

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(uri.toString()).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(25000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("X-Subscription-Token", apiKey);
            connection.setRequestProperty("User-Agent", "Nexus-Offline-AI/0.3.0");

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String response = readLimited(stream, 1024 * 1024);
            if (status < 200 || status >= 300) {
                throw new IllegalStateException("Pesquisa web retornou HTTP " + status
                        + ". Verifique a chave e os limites do serviço.");
            }

            JSONObject root = new JSONObject(response);
            JSONObject grounding = root.optJSONObject("grounding");
            JSONArray raw = grounding == null ? null : grounding.optJSONArray("generic");
            JSONArray clean = new JSONArray();
            if (raw == null) return clean;

            for (int i = 0; i < raw.length() && i < count; i++) {
                JSONObject item = raw.optJSONObject(i);
                if (item == null) continue;
                String address = item.optString("url", "");
                Uri link = Uri.parse(address);
                if (!"https".equalsIgnoreCase(link.getScheme()) || link.getHost() == null) {
                    continue;
                }
                JSONArray snippets = item.optJSONArray("snippets");
                StringBuilder extracted = new StringBuilder();
                if (snippets != null) {
                    for (int j = 0; j < snippets.length(); j++) {
                        String part = snippets.optString(j, "").trim();
                        if (part.isEmpty()) continue;
                        if (extracted.length() > 0) extracted.append("\\n");
                        extracted.append(part);
                        if (extracted.length() >= 6000) break;
                    }
                }
                JSONObject result = new JSONObject();
                result.put("title", item.optString("title", ""));
                result.put("url", address);
                result.put("description", extracted.toString());
                clean.put(result);
            }
            return clean;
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
                if (total > limit) throw new IllegalStateException("Resposta da pesquisa muito grande.");
                output.write(buffer, 0, count);
            }
            return output.toString("UTF-8");
        }
    }
}
