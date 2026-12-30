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

    private AiAnswer(String text, Map<String, String> collectedSources) {
        this(text);
        if (collectedSources != null) {
            sources.putAll(collectedSources);
        }
    }

    static AiAnswer withSources(String text, Map<String, String> collectedSources) {
        return new AiAnswer(text, collectedSources);
    }

    static AiAnswer chat(String text, JSONObject root, JSONObject message) {
        Map<String, String> collected = new LinkedHashMap<>();
        collectRootCitations(collected, root);
        collectMessageCitations(collected, message);
        return new AiAnswer(text, collected);
    }

    static void collectRootCitations(Map<String, String> target, JSONObject root) {
        if (target == null || root == null) return;
        collectInto(target, root.optJSONArray("citations"), null);
        JSONObject info = root.optJSONObject("search_info");
        if (info != null) collectInto(target, info.optJSONArray("search_results"), null);
        JSONArray output = root.optJSONArray("output");
        for (int i = 0; output != null && i < output.length(); i++) {
            JSONObject item = output.optJSONObject(i);
            if (item == null) continue;
            JSONArray content = item.optJSONArray("content");
            for (int j = 0; content != null && j < content.length(); j++) {
                JSONObject part = content.optJSONObject(j);
                if (part != null) collectAnnotations(target, part.optJSONArray("annotations"));
            }
        }
    }

    static void collectMessageCitations(Map<String, String> target, JSONObject message) {
        if (target == null || message == null) return;
        collectAnnotations(target, message.optJSONArray("annotations"));
        collectInto(target, message.optJSONArray("citations"), null);
        JSONArray tools = message.optJSONArray("executed_tools");
        for (int i = 0; tools != null && i < tools.length(); i++) {
            JSONObject tool = tools.optJSONObject(i);
            JSONObject search = tool == null ? null : tool.optJSONObject("search_results");
            if (search != null) collectInto(target, search.optJSONArray("results"), null);
        }
    }

    static AiAnswer gemini(String text, JSONObject candidate) {
        AiAnswer answer = new AiAnswer(text);
        JSONObject metadata = candidate == null ? null : candidate.optJSONObject("groundingMetadata");
        if (metadata != null) collectInto(answer.sources, metadata.optJSONArray("groundingChunks"), "web");
        return answer;
    }

    private static void collectAnnotations(Map<String, String> target, JSONArray list) {
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item == null) continue;
            JSONObject nested = item.optJSONObject("url_citation");
            if (nested != null) {
                addSource(target, nested);
            } else if ("url_citation".equals(safeString(item, "type"))) {
                addSource(target, item);
            }
        }
    }

    private static void collectInto(Map<String, String> target, JSONArray list, String key) {
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item != null && key != null) item = item.optJSONObject(key);
            if (item != null) {
                addSource(target, item);
            } else if (key == null && list.opt(i) instanceof String) {
                String url = list.optString(i, "");
                String host = host(url);
                if (!host.isEmpty()) target.put(url, host);
            }
        }
    }

    private static void addSource(Map<String, String> target, JSONObject item) {
        String url = safeString(item, "url");
        if (url.isEmpty()) url = safeString(item, "uri");
        String host = host(url);
        if (host.isEmpty()) return;
        // Gemini returns opaque redirect URLs and puts the publisher's domain in title.
        if (host.equals("vertexaisearch.cloud.google.com")) {
            host = safeString(item, "title").toLowerCase(Locale.ROOT);
        }
        target.put(url, host);
    }

    private static String safeString(JSONObject item, String key) {
        if (item == null || !item.has(key) || item.isNull(key)) return "";
        Object value = item.opt(key);
        return value instanceof String ? (String) value : "";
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
