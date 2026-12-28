package com.mikael.nexusofflineai;

import android.net.Uri;
import android.text.Html;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bounded HTTPS page reader for agent browsing.
 * It rejects local/private hosts, non-HTTPS URLs, credentials, unusual ports,
 * redirects outside the same policy, and oversized/non-text responses.
 */
final class WebPageReader {
    private static final int MAX_BYTES = 1024 * 1024;
    private static final int MAX_TEXT = 14000;
    private static final int MAX_REDIRECTS = 3;
    private static final Pattern TITLE = Pattern.compile(
            "(?is)<title[^>]*>(.*?)</title>");
    private static final Pattern SCRIPT_STYLE = Pattern.compile(
            "(?is)<(script|style|noscript|svg|iframe|form)[^>]*>.*?</\\1>");
    private static final Pattern COMMENTS = Pattern.compile("(?is)<!--.*?-->");
    private static final Pattern TAGS = Pattern.compile("(?is)<[^>]+>");

    private WebPageReader() { }

    static JSONObject read(String address) throws Exception {
        String current = address == null ? "" : address.trim();
        String contentType = "";
        String html = "";

        for (int redirects = 0; redirects <= MAX_REDIRECTS; redirects++) {
            validatePublicHttps(current);
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(current).openConnection();
                connection.setInstanceFollowRedirects(false);
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(12000);
                connection.setReadTimeout(18000);
                connection.setUseCaches(false);
                connection.setRequestProperty("Accept",
                        "text/html,application/xhtml+xml,text/plain;q=0.9");
                connection.setRequestProperty("User-Agent", "Nexus-Offline-AI/0.3.0");
                connection.setRequestProperty("Accept-Encoding", "identity");

                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303
                        || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null || redirects == MAX_REDIRECTS) {
                        throw new IllegalStateException("Redirecionamento excessivo ou inválido.");
                    }
                    current = new URL(new URL(current), location).toString();
                    continue;
                }
                if (status < 200 || status >= 300) {
                    throw new IllegalStateException("A página retornou HTTP " + status + ".");
                }

                contentType = connection.getContentType();
                String normalizedType = contentType == null
                        ? "" : contentType.toLowerCase(Locale.ROOT);
                if (!normalizedType.contains("text/html")
                        && !normalizedType.contains("application/xhtml+xml")
                        && !normalizedType.contains("text/plain")) {
                    throw new IllegalStateException(
                            "Tipo de página não suportado. O leitor aceita HTML e texto simples.");
                }
                html = readLimited(connection.getInputStream(), MAX_BYTES);
                break;
            } finally {
                if (connection != null) connection.disconnect();
            }
        }

        String title = extractTitle(html);
        String text = normalizedText(html, contentType);
        if (text.length() > MAX_TEXT) text = text.substring(0, MAX_TEXT);

        JSONObject result = new JSONObject();
        result.put("title", title);
        result.put("url", current);
        result.put("content_type", contentType == null ? "" : contentType);
        result.put("content", text);
        return result;
    }

    private static void validatePublicHttps(String address) throws Exception {
        URI uri = new URI(address);
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null
                || uri.getUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)) {
            throw new IllegalArgumentException(
                    "O navegador aceita somente URLs HTTPS públicas na porta padrão.");
        }

        String host = uri.getHost();
        if (host.equalsIgnoreCase("localhost")
                || host.endsWith(".localhost")
                || host.endsWith(".local")) {
            throw new IllegalArgumentException("Endereços locais não são permitidos.");
        }

        // Reject IP literals that could bypass the host policy.
        if (host.matches("[0-9.]+") || host.contains(":")) {
            throw new IllegalArgumentException("Informe um domínio HTTPS público, não um IP direto.");
        }

        InetAddress[] resolved = InetAddress.getAllByName(host);
        if (resolved == null || resolved.length == 0) {
            throw new IllegalArgumentException("O domínio não pôde ser resolvido.");
        }
        for (InetAddress ip : resolved) {
            if (ip.isAnyLocalAddress() || ip.isLoopbackAddress()
                    || ip.isLinkLocalAddress() || ip.isSiteLocalAddress()
                    || ip.isMulticastAddress()) {
                throw new IllegalArgumentException(
                        "O URL aponta para uma rede privada ou reservada.");
            }
        }
    }

    private static String extractTitle(String html) {
        Matcher matcher = TITLE.matcher(html == null ? "" : html);
        if (!matcher.find()) return "Página sem título";
        String raw = TAGS.matcher(matcher.group(1)).replaceAll(" ");
        String value = Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim();
        return value.isEmpty() ? "Página sem título" : value;
    }

    private static String normalizedText(String input, String contentType) {
        if (input == null) return "";
        if (contentType != null && contentType.toLowerCase(Locale.ROOT).contains("text/plain")) {
            return input.trim();
        }
        String clean = COMMENTS.matcher(input).replaceAll(" ");
        clean = SCRIPT_STYLE.matcher(clean).replaceAll(" ");
        clean = clean.replaceAll("(?i)</(p|div|li|h[1-6]|tr|section|article|br|td|th)>", "\\n");
        clean = TAGS.matcher(clean).replaceAll(" ");
        clean = Html.fromHtml(clean, Html.FROM_HTML_MODE_LEGACY).toString();
        clean = clean.replace('\u00a0', ' ');
        clean = clean.replaceAll("[ \\t]+", " ");
        clean = clean.replaceAll(" *\\n *", "\\n");
        clean = clean.replaceAll("\\n{3,}", "\\n\\n");
        return clean.trim();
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
                if (total > limit) {
                    throw new IllegalStateException("A página excede o limite de leitura de 1 MB.");
                }
                output.write(buffer, 0, count);
            }
            return output.toString("UTF-8");
        }
    }
}
