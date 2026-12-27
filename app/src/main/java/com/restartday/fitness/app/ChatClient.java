package com.restartday.fitness.app;

import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

/** Chat Completions transport. Only the selected web service receives search tools. */
final class ChatClient {
    private final Handler main = new Handler(Looper.getMainLooper());

    void generate(AiService service, String apiKey, String endpoint, String model, String prompt,
            byte[] image, String mime, boolean search, boolean visit, GeminiClient.Callback callback) {
        List<AiImage> images = image != null && image.length > 0
                ? Collections.singletonList(new AiImage("", image, mime))
                : Collections.<AiImage>emptyList();
        generate(service, apiKey, endpoint, model, prompt, images, search, visit, callback);
    }

    void generate(AiService service, String apiKey, String endpoint, String model, String prompt,
            List<AiImage> images, boolean search, boolean visit, GeminiClient.Callback callback) {
        new Thread(() -> {
            try {
                JSONObject body = payload(service, model, prompt, images, search, visit);
                boolean hasImages = images != null && !images.isEmpty();
                AiAnswer answer = request(service.address(endpoint), apiKey, body, hasImages ? 90000 : 60000);
                main.post(() -> callback.onAnswer(answer));
            } catch (Exception error) {
                // Never surface a URL, API key, request body or an untrusted server's raw error.
                String message = error instanceof ApiError ? error.getMessage() : "连接失败或返回格式异常，请检查接口和模型";
                main.post(() -> callback.onError(message));
            }
        }).start();
    }

    static JSONObject payload(AiService service, String model, String prompt,
            List<AiImage> images, boolean search, boolean visit) throws Exception {
        JSONObject user = new JSONObject().put("role", "user").put("content", prompt);
        JSONArray parts = new JSONArray();
        parts.put(new JSONObject().put("type", "text").put("text", prompt));
        int imageCount = 0;
        if (images != null) {
            for (AiImage image : images) {
                if (image == null || image.bytes == null || image.bytes.length == 0) continue;
                imageCount++;
                if (!image.caption.isEmpty()) {
                    parts.put(new JSONObject().put("type", "text").put("text", image.caption));
                }
                String uri = "data:" + image.mimeType + ";base64," + Base64.encodeToString(image.bytes, Base64.NO_WRAP);
                parts.put(new JSONObject().put("type", "image_url")
                        .put("image_url", new JSONObject().put("url", uri)));
            }
        }
        if (imageCount > 0) {
            user.put("content", parts);
        }
        JSONObject body = new JSONObject().put("model", model).put("messages", new JSONArray().put(user));
        if (search && service == AiService.GROQ) {
            JSONObject tools = new JSONObject().put("enabled_tools", new JSONArray().put(visit ? "visit_website" : "web_search"));
            body.put("compound_custom", new JSONObject().put("tools", tools));
        } else if (search && service == AiService.QWEN) {
            body.put("enable_search", true);
            body.put("search_options", new JSONObject().put("forced_search", true).put("enable_source", true));
        } else if (search && service == AiService.OPENAI) {
            body.put("web_search_options", new JSONObject());
        }
        return body;
    }

    private static final class ApiError extends Exception {
        ApiError(String message) { super(message); }
    }

    private AiAnswer request(String endpoint, String key, JSONObject body, int readTimeoutMs) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Authorization", "Bearer " + key.trim());
            if (body.has("compound_custom")) connection.setRequestProperty("Groq-Model-Version", "latest");
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(readTimeoutMs);
            connection.setDoOutput(true);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = connection.getResponseCode();
            if (code == 401 || code == 403) throw new ApiError("请检查密钥和模型权限（" + code + "）");
            if (code == 429) throw new ApiError("服务限流或额度不足（429）");
            if (code < 200 || code >= 300) throw new ApiError("接口返回 " + code + "，请检查地址、模型及所需能力");
            try (InputStream in = connection.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                    if (out.size() > 4 * 1024 * 1024) throw new ApiError("服务返回内容过长");
                }
                JSONObject root = new JSONObject(out.toString("UTF-8"));
                JSONObject message = root.getJSONArray("choices").getJSONObject(0).getJSONObject("message");
                String result = message.optString("content", "").trim();
                if (result.isEmpty()) throw new ApiError("所选模型没有返回文字");
                return AiAnswer.chat(result, root, message);
            }
        } finally { connection.disconnect(); }
    }
}
