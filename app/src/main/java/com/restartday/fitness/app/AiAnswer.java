package com.restartday.fitness.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Keep provider-supplied citations separate from URLs generated in the answer. */
final class AiAnswer {
    final String text;
    private final Map<String, String> sources = new LinkedHashMap<>();

    AiAnswer(String text) { this.text = GeminiResponseText.normalizeJson(text); }

    static AiAnswer chat(String text, JSONObject root, JSONObject message) {
        AiAnswer answer = new AiAnswer(text);
        answer.collect(message.optJSONArray("annotations"), "url_citation");
        answer.collect(root.optJSONArray("citations"), null);
        answer.collect(message.optJSONArray("citations"), null);
        JSONObject info = root.optJSONObject("search_info");
        if (info != null) answer.collect(info.optJSONArray("search_results"), null);
        JSONArray tools = message.optJSONArray("executed_tools");
        for (int i = 0; tools != null && i < tools.length(); i++) {
            JSONObject tool = tools.optJSONObject(i);
            JSONObject search = tool == null ? null : tool.optJSONObject("search_results");
            if (search != null) answer.collect(search.optJSONArray("results"), null);
        }
        return answer;
    }

    static AiAnswer gemini(String text, JSONObject candidate) {
        AiAnswer answer = new AiAnswer(text);
        JSONObject metadata = candidate.optJSONObject("groundingMetadata");
        if (metadata != null) answer.collect(metadata.optJSONArray("groundingChunks"), "web");
        return answer;
    }

    private void collect(JSONArray list, String key) {
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item != null && key != null) item = item.optJSONObject(key);
            String url = item != null ? item.optString("url", item.optString("uri", ""))
                    : list.opt(i) instanceof String ? list.optString(i) : "";
            String host = host(url);
            if (host.isEmpty()) continue;
            // Gemini returns opaque redirect URLs and puts the publisher's domain in title.
            if (host.equals("vertexaisearch.cloud.google.com") && item != null) {
                host = item.optString("title", "").toLowerCase(Locale.ROOT);
            }
            sources.put(url, host);
        }
    }

    static String host(String url) {
        if (url.length() > 2048) return "";
        try {
            URI uri = URI.create(url);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getRawUserInfo() == null
                    && uri.getHost() != null && uri.getHost().contains(".")) {
                return uri.getHost().toLowerCase(Locale.ROOT);
            }
        } catch (IllegalArgumentException ignored) { }
        return "";
    }

    String citation(String url) {
        return sources.containsKey(url) ? url : "";
    }
}
