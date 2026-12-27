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

/**
 * Minimal client for Google's Gemini generateContent REST endpoint.
 *
 * The request runs on a background thread; the callback is delivered on the main thread.
 * Any failure (no network, bad key, rate limit, blocked/empty response) is surfaced through
 * {@link Callback#onError} so the caller can fall back to the local recommender.
 */
final class GeminiClient {

    interface Callback {
        void onResult(String text);

        void onError(String message);

        default void onAnswer(AiAnswer answer) { onResult(answer.text); }

        default void onModelFallback(String requestedModel, String fallbackModel) {
            // Callers that persist model settings can override this hook.
        }
    }

    private static final class RequestResult {
        final AiAnswer answer;
        final String requestedModel;
        final String fallbackModel;

        RequestResult(AiAnswer answer, String requestedModel, String fallbackModel) {
            this.answer = answer;
            this.requestedModel = requestedModel;
            this.fallbackModel = fallbackModel;
        }

        boolean usedFallback() {
            return fallbackModel != null && fallbackModel.length() > 0;
        }
    }

    private static final class ApiException extends RuntimeException {
        final int statusCode;

        ApiException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());

    void generate(final String apiKey, final String model, final String prompt, final Callback callback) {
        generate(apiKey, model, prompt, null, null, callback);
    }

    void generate(final String apiKey, final String model, final String prompt,
            final byte[] imageBytes, final String imageMimeType, final Callback callback) {
        List<AiImage> images = imageBytes != null && imageBytes.length > 0
                ? Collections.singletonList(new AiImage("", imageBytes, imageMimeType))
                : Collections.<AiImage>emptyList();
        generate(apiKey, model, prompt, images, false, false, true, callback);
    }

    void generate(final String apiKey, final String model, final String prompt,
            final List<AiImage> images, final Callback callback) {
        generate(apiKey, model, prompt, images == null ? Collections.<AiImage>emptyList() : images,
                false, false, true, callback);
    }

    void generateNoFallback(final String apiKey, final String model, final String prompt,
            final List<AiImage> images, final Callback callback) {
        generate(apiKey, model, prompt, images == null ? Collections.<AiImage>emptyList() : images,
                false, false, false, callback);
    }

    void generateWithGoogleSearch(final String apiKey, final String model, final String prompt,
            final Callback callback) {
        generate(apiKey, model, prompt, Collections.<AiImage>emptyList(), true, false, true, callback);
    }

    void generateWithGoogleSearchNoFallback(final String apiKey, final String model, final String prompt,
            final Callback callback) {
        generate(apiKey, model, prompt, Collections.<AiImage>emptyList(), true, false, false, callback);
    }

    void generateWithUrlContext(final String apiKey, final String model, final String prompt,
            final Callback callback) {
        generate(apiKey, model, prompt, Collections.<AiImage>emptyList(), false, true, true, callback);
    }

    private void generate(final String apiKey, final String model, final String prompt,
            final List<AiImage> images,
            final boolean googleSearch, final boolean urlContext, final boolean allowFallback,
            final Callback callback) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final RequestResult result = request(apiKey, model, prompt, images,
                            googleSearch, urlContext, allowFallback);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (result.usedFallback()) {
                                callback.onModelFallback(result.requestedModel, result.fallbackModel);
                            }
                            callback.onAnswer(result.answer);
                        }
                    });
                } catch (Exception e) {
                    final String message = e.getMessage() == null ? "网络错误" : e.getMessage();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onError(message);
                        }
                    });
                }
            }
        }).start();
    }

    private RequestResult request(String apiKey, String model, String prompt,
            List<AiImage> images, boolean googleSearch, boolean urlContext, boolean allowFallback) throws Exception {
        String cleanModel = GeminiModelName.normalize(model);
        try {
            return new RequestResult(requestOnce(apiKey, cleanModel, prompt, images,
                    googleSearch, urlContext), cleanModel, null);
        } catch (ApiException error) {
            boolean canFallback = allowFallback && error.statusCode == 404
                    && !GeminiModelName.DEFAULT_MODEL.equals(cleanModel);
            if (!canFallback) {
                throw error;
            }
            AiAnswer answer = requestOnce(apiKey, GeminiModelName.DEFAULT_MODEL, prompt, images,
                    googleSearch, urlContext);
            return new RequestResult(answer, cleanModel, GeminiModelName.DEFAULT_MODEL);
        }
    }

    private AiAnswer requestOnce(String apiKey, String cleanModel, String prompt,
            List<AiImage> images, boolean googleSearch, boolean urlContext) throws Exception {
        String endpoint = "https://generativelanguage.googleapis.com/v1beta/models/"
                + cleanModel + ":generateContent";

        JSONArray parts = new JSONArray();
        JSONObject textPart = new JSONObject();
        textPart.put("text", prompt);
        parts.put(textPart);
        int imageCount = 0;
        if (images != null) {
            for (AiImage image : images) {
                if (image == null || image.bytes == null || image.bytes.length == 0) continue;
                imageCount++;
                if (!image.caption.isEmpty()) {
                    JSONObject captionPart = new JSONObject();
                    captionPart.put("text", image.caption);
                    parts.put(captionPart);
                }
                JSONObject inlineData = new JSONObject();
                inlineData.put("mimeType", image.mimeType);
                inlineData.put("data", Base64.encodeToString(image.bytes, Base64.NO_WRAP));
                JSONObject imagePart = new JSONObject();
                imagePart.put("inlineData", inlineData);
                parts.put(imagePart);
            }
        }
        JSONObject content = new JSONObject();
        content.put("parts", parts);
        JSONArray contents = new JSONArray();
        contents.put(content);
        JSONObject generationConfig = new JSONObject();
        generationConfig.put("temperature", 0.7);
        // Gemini 2.x search grounding cannot always be combined with structured output.
        // Tool prompts still explicitly request JSON, and extractText() normalizes fences/prose.
        if (!googleSearch && !urlContext) {
            generationConfig.put("responseMimeType", "application/json");
        }
        JSONObject body = new JSONObject();
        body.put("contents", contents);
        body.put("generationConfig", generationConfig);
        if (googleSearch || urlContext) {
            JSONArray tools = new JSONArray();
            if (googleSearch) {
                JSONObject search = new JSONObject();
                search.put("google_search", new JSONObject());
                tools.put(search);
            }
            if (urlContext) {
                JSONObject context = new JSONObject();
                context.put("url_context", new JSONObject());
                tools.put(context);
            }
            body.put("tools", tools);
        }

        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("x-goog-api-key", apiKey.trim());
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(imageCount > 1 ? 90000 : imageCount == 1 ? 45000 : 45000);
            conn.setDoOutput(true);
            OutputStream out = conn.getOutputStream();
            try {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            } finally {
                out.close();
            }
            int code = conn.getResponseCode();
            boolean ok = code >= 200 && code < 300;
            InputStream is = ok ? conn.getInputStream() : conn.getErrorStream();
            String response = is == null ? "" : readAll(is);
            if (!ok) {
                throw new ApiException(code, describeError(code, response, cleanModel, googleSearch));
            }
            return extractText(response);
        } finally {
            conn.disconnect();
        }
    }

    private AiAnswer extractText(String response) throws Exception {
        JSONObject root = new JSONObject(response);
        JSONArray candidates = root.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0) {
            JSONObject feedback = root.optJSONObject("promptFeedback");
            String blockReason = feedback == null ? "" : feedback.optString("blockReason", "");
            throw new RuntimeException(blockReason.length() > 0 ? "内容被拦截：" + blockReason : "模型没有返回内容");
        }
        JSONObject content = candidates.getJSONObject(0).optJSONObject("content");
        if (content == null) {
            throw new RuntimeException("模型返回为空");
        }
        JSONArray parts = content.optJSONArray("parts");
        StringBuilder answer = new StringBuilder();
        StringBuilder allText = new StringBuilder();
        if (parts != null) {
            for (int i = 0; i < parts.length(); i++) {
                JSONObject part = parts.getJSONObject(i);
                String partText = part.optString("text");
                allText.append(partText);
                if (!part.optBoolean("thought", false)) {
                    answer.append(partText);
                }
            }
        }
        String text = (answer.length() > 0 ? answer : allText).toString().trim();
        if (text.length() == 0) {
            throw new RuntimeException("模型返回为空");
        }
        return AiAnswer.gemini(text, candidates.getJSONObject(0));
    }

    private String describeError(int code, String response, String model, boolean googleSearch) {
        if (code == 401 || code == 403) {
            return "API Key 无效或无权限（" + code + "）";
        }
        if (code == 429) {
            if (googleSearch) {
                return "Google Search 当前无可用额度，请检查或启用该 Key 所属项目的结算（429）";
            }
            return "服务限流或额度不足，请稍后再试（429）";
        }
        if (code == 404) {
            return "模型不可用（404）：" + model + "。请改用 " + GeminiModelName.DEFAULT_MODEL;
        }
        return "接口错误 " + code;
    }

    private String readAll(InputStream is) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int read;
        while ((read = is.read(chunk)) != -1) {
            buffer.write(chunk, 0, read);
        }
        is.close();
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }
}
