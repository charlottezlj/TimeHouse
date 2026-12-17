package com.restartday.fitness.app;

import java.net.URI;
import java.util.Locale;

/** Presets are fixed destinations. A custom Chat Completions server gets a separate credential. */
enum AiService {
    GEMINI("Gemini", "", GeminiModelName.DEFAULT_MODEL, GeminiModelName.DEFAULT_MODEL),
    QWEN("通义千问 · 百炼", "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", "qwen-plus", "qwen-plus"),
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/chat/completions", "deepseek-flash", ""),
    OPENAI("OpenAI", "https://api.openai.com/v1/chat/completions", "gpt-4.1-mini", "gpt-5-search-api"),
    GROQ("Groq", GroqEndpoint.DEFAULT_ENDPOINT, "openai/gpt-oss-120b", GroqEndpoint.DEFAULT_MODEL),
    CUSTOM("自定义 · OpenAI 兼容", "", "", "");

    final String label, endpoint, model, webModel;
    AiService(String label, String endpoint, String model, String webModel) {
        this.label = label;
        this.endpoint = endpoint;
        this.model = model;
        this.webModel = webModel;
    }

    static AiService parse(String value, AiService fallback) {
        try { return valueOf(value.toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException ignored) { return fallback; }
    }

    boolean canSearch() { return this == CUSTOM || !webModel.isEmpty(); }

    String model(String value, boolean web) {
        if (this == GEMINI) return GeminiModelName.normalize(value);
        return value.trim().isEmpty() ? (web ? webModel : model) : value.trim();
    }

    String address(String value) {
        if (this != CUSTOM) return endpoint;
        String raw = value.trim().replaceFirst("/+$", "");
        try {
            URI uri = URI.create(raw);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getRawUserInfo() == null && uri.getRawFragment() == null && uri.getRawQuery() == null) {
                if (uri.getPath().isEmpty()) return raw + "/v1/chat/completions";
                return raw.endsWith("/chat/completions") ? raw : raw + "/chat/completions";
            }
        } catch (IllegalArgumentException ignored) { }
        throw new IllegalArgumentException("请填写 HTTPS 接口地址，不要包含密钥、参数或账号");
    }

    boolean canReuse(AiService other) { return other == this && this != CUSTOM; }
}
