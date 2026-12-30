package com.restartday.fitness.app;

import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLException;

/** Chat Completions transport. Only the selected web service receives search tools. */
final class ChatClient {
    private static final String TAG = "ChatClient";
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int STREAM_READ_TIMEOUT_MS = 90000;
    private static final int NON_STREAM_READ_TIMEOUT_MS = 120000;
    private static final long MAX_STREAM_DURATION_MS = 180000L;
    private static final int MAX_RESPONSE_CHARS = 4 * 1024 * 1024;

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
                boolean streaming = body.optBoolean("stream", false);
                int readTimeoutMs = streaming ? STREAM_READ_TIMEOUT_MS : NON_STREAM_READ_TIMEOUT_MS;
                AiAnswer answer = request(service.address(endpoint), apiKey, body, readTimeoutMs);
                main.post(() -> callback.onAnswer(answer));
            } catch (Exception error) {
                Log.w(TAG, "request failed: service=" + service.name() + " error=" + error.getClass().getSimpleName());
                // Never surface a URL, API key, request body or an untrusted server's raw error.
                String message = classifyError(error);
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
        if (service == AiService.CUSTOM) {
            // Custom OpenAI-compatible proxies and thinking routers keep connections alive via SSE chunks.
            body.put("stream", true);
        }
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

    static final class ApiError extends Exception {
        ApiError(String message) { super(message); }
    }

    static String validateApiKey(String key) throws ApiError {
        String trimmed = key == null ? "" : key.trim();
        if (trimmed.isEmpty()) throw new ApiError("请填写 API 密钥");
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < 0x20 || c >= 0x7F) {
                throw new ApiError("密钥包含非法字符或换行，请重新粘贴");
            }
        }
        return trimmed;
    }

    static String classifyError(Exception error) {
        if (error instanceof ApiError) return error.getMessage();
        if (error instanceof SocketTimeoutException) {
            return "请求超时，模型响应过慢，请重试或换用更快的模型";
        }
        if (error instanceof UnknownHostException) {
            return "无法解析接口域名，请检查网络或接口地址";
        }
        if (error instanceof SSLException) {
            return "安全连接（HTTPS/TLS）失败，请检查网络、代理或接口地址";
        }
        if (error instanceof ConnectException || error instanceof NoRouteToHostException) {
            return "无法连接接口服务器，请检查网络或接口地址";
        }
        if (error instanceof EOFException || error instanceof IOException) {
            return "网络连接中断，请重试";
        }
        if (error instanceof JSONException) {
            return "接口返回格式不兼容，请检查接口地址和模型";
        }
        if (error instanceof IllegalArgumentException) {
            return "接口地址或请求参数无效，请检查 AI 设置";
        }
        String type = error == null ? "Unknown" : error.getClass().getSimpleName();
        return "连接失败或返回格式异常（" + type + "），请检查接口和模型";
    }

    private AiAnswer request(String endpoint, String key, JSONObject body, int readTimeoutMs) throws Exception {
        String cleanKey = validateApiKey(key);
        byte[] payloadBytes = body.toString().getBytes(StandardCharsets.UTF_8);
        boolean streaming = body.optBoolean("stream", false);
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", streaming ? "text/event-stream, application/json" : "application/json");
            if (streaming) {
                connection.setRequestProperty("Accept-Encoding", "identity");
            }
            connection.setRequestProperty("Authorization", "Bearer " + cleanKey);
            if (body.has("compound_custom")) connection.setRequestProperty("Groq-Model-Version", "latest");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(readTimeoutMs);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(payloadBytes.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(payloadBytes);
            }
            int code = connection.getResponseCode();
            if (code == 401 || code == 403) throw new ApiError("请检查密钥和模型权限（" + code + "）");
            if (code == 429) throw new ApiError("服务限流或额度不足（429）");
            if (code < 200 || code >= 300) throw new ApiError("接口返回 " + code + "，请检查地址、模型及所需能力");
            if (code == 204) throw new ApiError("所选模型没有返回文字");
            long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(MAX_STREAM_DURATION_MS);
            try (InputStream in = connection.getInputStream()) {
                return parseResponse(in, connection.getContentType(), deadlineNanos);
            }
        } finally { connection.disconnect(); }
    }

    static AiAnswer parseResponse(InputStream in, String contentType, long deadlineNanos) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String firstLine = null;
        int totalChars = 0;
        String line;
        boolean strippedBom = false;
        while ((line = reader.readLine()) != null) {
            checkDeadline(deadlineNanos);
            if (!strippedBom) {
                strippedBom = true;
                if (line.startsWith("\uFEFF")) line = line.substring(1);
            }
            totalChars = addChars(totalChars, line.length() + 1);
            if (!line.trim().isEmpty()) {
                firstLine = line;
                break;
            }
        }
        if (firstLine == null) throw new ApiError("所选模型没有返回文字");

        String trimmedFirst = firstLine.trim();
        boolean isEventStream = isSseLine(trimmedFirst)
                || (!trimmedFirst.startsWith("{") && !trimmedFirst.startsWith("[") && !trimmedFirst.startsWith("<")
                && contentType != null && contentType.toLowerCase(Locale.ROOT).contains("text/event-stream"));
        if (isEventStream) {
            return parseSse(firstLine, reader, totalChars, deadlineNanos);
        }

        StringBuilder body = new StringBuilder(firstLine);
        while ((line = reader.readLine()) != null) {
            checkDeadline(deadlineNanos);
            totalChars = addChars(totalChars, line.length() + 1);
            body.append('\n').append(line);
        }
        return parseJson(body.toString());
    }

    private static void checkDeadline(long deadlineNanos) throws SocketTimeoutException {
        if (deadlineNanos > 0 && System.nanoTime() > deadlineNanos) {
            throw new SocketTimeoutException("Response read timed out");
        }
    }

    private static int addChars(int totalChars, int delta) throws ApiError {
        int next = totalChars + delta;
        if (next > MAX_RESPONSE_CHARS) throw new ApiError("服务返回内容过长");
        return next;
    }

    private static boolean isSseLine(String trimmed) {
        return trimmed.startsWith("data:") || trimmed.startsWith("event:")
                || trimmed.startsWith(":") || trimmed.startsWith("id:") || trimmed.startsWith("retry:");
    }

    private static final class StreamState {
        final StringBuilder text = new StringBuilder();
        final Map<String, String> sources = new LinkedHashMap<>();
        boolean sawDeltaText;
        boolean sawReasoning;
        String finishReason = "";
        ApiError streamError;
    }

    private static AiAnswer parseSse(String firstLine, BufferedReader reader, int initialChars,
            long deadlineNanos) throws Exception {
        StreamState state = new StreamState();
        StringBuilder pendingData = new StringBuilder();
        int totalChars = initialChars;
        boolean done = processSseLine(firstLine, pendingData, state);
        String line;
        while (!done && (line = reader.readLine()) != null) {
            checkDeadline(deadlineNanos);
            totalChars = addChars(totalChars, line.length() + 1);
            done = processSseLine(line, pendingData, state);
        }
        flushPendingSse(pendingData, state);

        if (state.streamError != null) {
            throw state.streamError;
        }
        String result = state.text.toString().trim();
        if (result.isEmpty()) {
            if (state.sawReasoning) {
                throw new ApiError("模型仅返回了思考过程，未输出最终结果，请重试或换用普通/少思考模型");
            }
            if ("content_filter".equalsIgnoreCase(state.finishReason)) {
                throw new ApiError("所选模型拦截了此次回复，请调整描述后重试");
            }
            throw new ApiError("所选模型没有返回文字");
        }
        return AiAnswer.withSources(result, state.sources);
    }

    private static boolean processSseLine(String line, StringBuilder pendingData, StreamState state) {
        String trimmed = line.trim();
        if (trimmed.isEmpty()) {
            flushPendingSse(pendingData, state);
            return false;
        }
        if (trimmed.startsWith(":") || trimmed.startsWith("event:")
                || trimmed.startsWith("id:") || trimmed.startsWith("retry:")) {
            return false;
        }
        if (trimmed.startsWith("data:")) {
            String data = trimmed.substring(5).trim();
            if ("[DONE]".equals(data)) {
                flushPendingSse(pendingData, state);
                return true;
            }
            if (data.isEmpty()) return false;
            if (pendingData.length() == 0 && data.startsWith("{")) {
                JSONObject single = tryParseObject(data);
                if (single != null) {
                    consumeSseChunk(single, state);
                    return false;
                }
            }
            if (pendingData.length() > 0) pendingData.append('\n');
            pendingData.append(data);
            return false;
        }
        if (pendingData.length() == 0 && trimmed.startsWith("{")) {
            JSONObject ndjson = tryParseObject(trimmed);
            if (ndjson != null) {
                consumeSseChunk(ndjson, state);
            }
        }
        return false;
    }

    private static void flushPendingSse(StringBuilder pendingData, StreamState state) {
        if (pendingData.length() == 0) return;
        String raw = pendingData.toString().trim();
        pendingData.setLength(0);
        if (raw.isEmpty() || "[DONE]".equals(raw)) return;
        JSONObject chunk = tryParseObject(raw);
        if (chunk != null) consumeSseChunk(chunk, state);
    }

    private static JSONObject tryParseObject(String raw) {
        try {
            return new JSONObject(raw);
        } catch (JSONException ignored) {
            return null;
        }
    }

    private static void consumeSseChunk(JSONObject chunk, StreamState state) {
        JSONObject payload = unwrapData(chunk);
        AiAnswer.collectRootCitations(state.sources, chunk);
        if (payload != chunk) AiAnswer.collectRootCitations(state.sources, payload);

        ApiError error = extractError(payload);
        if (error == null && payload != chunk) error = extractError(chunk);
        if (error != null) state.streamError = error;

        JSONArray choices = payload.optJSONArray("choices");
        if (choices != null && choices.length() > 0) {
            JSONObject choice = choices.optJSONObject(0);
            if (choice != null) {
                String finish = safeString(choice, "finish_reason");
                if (!finish.isEmpty()) state.finishReason = finish;
                JSONObject delta = choice.optJSONObject("delta");
                JSONObject message = choice.optJSONObject("message");
                AiAnswer.collectMessageCitations(state.sources, choice);
                AiAnswer.collectMessageCitations(state.sources, delta);
                AiAnswer.collectMessageCitations(state.sources, message);
                String deltaText = extractContentText(delta);
                if (!deltaText.isEmpty()) {
                    state.sawDeltaText = true;
                    state.text.append(deltaText);
                } else if (!state.sawDeltaText) {
                    String msgText = extractContentText(message);
                    if (!msgText.isEmpty()) {
                        state.text.append(msgText);
                    } else {
                        String legacyText = safeString(choice, "text");
                        if (!legacyText.isEmpty()) {
                            state.sawDeltaText = true;
                            state.text.append(legacyText);
                        }
                    }
                }
                if (hasReasoning(delta) || hasReasoning(message)) {
                    state.sawReasoning = true;
                }
            }
            return;
        }

        String type = safeString(payload, "type");
        if ("response.output_text.delta".equals(type)) {
            String delta = safeString(payload, "delta");
            if (!delta.isEmpty()) {
                state.sawDeltaText = true;
                state.text.append(delta);
            }
        } else if ("response.completed".equals(type)) {
            JSONObject response = payload.optJSONObject("response");
            AiAnswer.collectRootCitations(state.sources, response);
            if (state.text.length() == 0 && response != null) {
                String completed = extractResponsesText(response);
                if (!completed.isEmpty()) state.text.append(completed);
            }
        } else if ("response.failed".equals(type) || "error".equals(type)) {
            JSONObject response = payload.optJSONObject("response");
            ApiError responseError = extractError(response);
            state.streamError = responseError != null ? responseError
                    : new ApiError("接口返回了错误响应，请检查模型名称、余额或稍后重试");
        }
    }

    static AiAnswer parseJson(String raw) throws Exception {
        String clean = raw == null ? "" : raw.trim();
        if (clean.startsWith("\uFEFF")) clean = clean.substring(1).trim();
        if (clean.isEmpty()) throw new ApiError("所选模型没有返回文字");
        if (clean.startsWith("<")) {
            throw new ApiError("接口返回了网页而非 JSON，请检查接口地址");
        }
        JSONObject root = new JSONObject(clean);
        JSONObject body = unwrapData(root);
        Map<String, String> sources = new LinkedHashMap<>();
        AiAnswer.collectRootCitations(sources, root);
        if (body != root) AiAnswer.collectRootCitations(sources, body);

        JSONArray choices = body.optJSONArray("choices");
        if (choices != null && choices.length() > 0) {
            JSONObject choice = choices.optJSONObject(0);
            JSONObject message = choice == null ? null : choice.optJSONObject("message");
            JSONObject delta = choice == null ? null : choice.optJSONObject("delta");
            AiAnswer.collectMessageCitations(sources, message);
            AiAnswer.collectMessageCitations(sources, delta);

            String result = extractContentText(message);
            if (result.isEmpty()) result = extractContentText(delta);
            if (result.isEmpty() && choice != null) result = safeString(choice, "text");
            result = result.trim();
            if (!result.isEmpty()) {
                return AiAnswer.withSources(result, sources);
            }
            ApiError error = extractError(body);
            if (error == null && body != root) error = extractError(root);
            if (error != null) throw error;
            if (hasReasoning(message) || hasReasoning(delta)) {
                throw new ApiError("模型仅返回了思考过程，未输出最终结果，请重试或换用普通/少思考模型");
            }
            String finish = safeString(choice, "finish_reason");
            if ("content_filter".equalsIgnoreCase(finish)) {
                throw new ApiError("所选模型拦截了此次回复，请调整描述后重试");
            }
            throw new ApiError("所选模型没有返回文字");
        }

        String responsesText = extractResponsesText(body).trim();
        if (!responsesText.isEmpty()) {
            return AiAnswer.withSources(responsesText, sources);
        }

        ApiError error = extractError(body);
        if (error == null && body != root) error = extractError(root);
        if (error != null) throw error;
        throw new ApiError("接口返回格式不兼容，请检查接口地址和模型");
    }

    private static JSONObject unwrapData(JSONObject root) {
        if (root == null) return new JSONObject();
        if (root.has("choices") || root.has("output") || root.has("output_text")) return root;
        JSONObject data = root.optJSONObject("data");
        if (data != null && (data.has("choices") || data.has("output") || data.has("output_text") || data.has("error"))) {
            return data;
        }
        return root;
    }

    private static String extractContentText(JSONObject container) {
        if (container == null || !container.has("content") || container.isNull("content")) return "";
        Object content = container.opt("content");
        if (content instanceof String) return (String) content;
        if (content instanceof JSONArray) {
            JSONArray parts = (JSONArray) content;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) {
                Object part = parts.opt(i);
                if (part instanceof String) {
                    sb.append((String) part);
                } else if (part instanceof JSONObject) {
                    JSONObject obj = (JSONObject) part;
                    String type = safeString(obj, "type").toLowerCase(Locale.ROOT);
                    if ("thinking".equals(type) || "reasoning".equals(type)
                            || "thought".equals(type) || obj.optBoolean("thought", false)) {
                        continue;
                    }
                    Object textObj = obj.isNull("text") ? null : obj.opt("text");
                    if (textObj instanceof String) {
                        sb.append((String) textObj);
                    } else if (textObj instanceof JSONObject) {
                        sb.append(safeString((JSONObject) textObj, "value"));
                    } else if ("output_text".equals(type)) {
                        sb.append(safeString(obj, "output_text"));
                    }
                }
            }
            return sb.toString();
        }
        return "";
    }

    private static String extractResponsesText(JSONObject body) {
        if (body == null) return "";
        String direct = safeString(body, "output_text");
        if (!direct.isEmpty()) return direct;
        JSONArray output = body.optJSONArray("output");
        if (output == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < output.length(); i++) {
            JSONObject item = output.optJSONObject(i);
            if (item == null) continue;
            String itemType = safeString(item, "type").toLowerCase(Locale.ROOT);
            if ("reasoning".equals(itemType) || "thinking".equals(itemType)) continue;
            String contentText = extractContentText(item);
            if (!contentText.isEmpty()) {
                sb.append(contentText);
            } else {
                String text = safeString(item, "text");
                if (!text.isEmpty()) sb.append(text);
            }
        }
        return sb.toString();
    }

    private static boolean hasReasoning(JSONObject container) {
        if (container == null) return false;
        if (!safeString(container, "reasoning_content").isEmpty()
                || !safeString(container, "reasoning").isEmpty()
                || !safeString(container, "thinking").isEmpty()) {
            return true;
        }
        Object content = container.opt("content");
        if (content instanceof JSONArray) {
            JSONArray parts = (JSONArray) content;
            for (int i = 0; i < parts.length(); i++) {
                JSONObject obj = parts.optJSONObject(i);
                if (obj == null) continue;
                String type = safeString(obj, "type").toLowerCase(Locale.ROOT);
                if ("thinking".equals(type) || "reasoning".equals(type)
                        || "thought".equals(type) || obj.optBoolean("thought", false)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static ApiError extractError(JSONObject obj) {
        if (obj == null) return null;
        if (obj.has("error") && !obj.isNull("error")) {
            Object err = obj.opt("error");
            int code = 0;
            if (err instanceof JSONObject) {
                JSONObject errObj = (JSONObject) err;
                code = readErrorCode(errObj);
            }
            return mapHttpLikeError(code);
        }
        if (!obj.has("choices") && !obj.has("output") && !obj.has("output_text")) {
            int code = readErrorCode(obj);
            if ((code >= 400 && code <= 599)
                    || (code != 0 && (obj.has("msg") || obj.has("message")))
                    || Boolean.FALSE.equals(obj.opt("success"))) {
                return mapHttpLikeError(code);
            }
        }
        return null;
    }

    private static int readErrorCode(JSONObject obj) {
        for (String key : new String[]{"code", "status", "http_code"}) {
            if (!obj.has(key) || obj.isNull(key)) continue;
            Object value = obj.opt(key);
            if (value instanceof Number) return ((Number) value).intValue();
            if (value instanceof String) {
                try { return Integer.parseInt(((String) value).trim()); }
                catch (NumberFormatException ignored) { }
            }
        }
        return 0;
    }

    private static ApiError mapHttpLikeError(int code) {
        if (code == 401 || code == 403) return new ApiError("请检查密钥和模型权限（" + code + "）");
        if (code == 429) return new ApiError("服务限流或额度不足（429）");
        if (code >= 400 && code <= 599) {
            return new ApiError("接口返回错误（" + code + "），请检查模型名称或稍后重试");
        }
        return new ApiError("接口返回了错误响应，请检查模型名称、余额或稍后重试");
    }

    private static String safeString(JSONObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return "";
        Object value = obj.opt(key);
        return value instanceof String ? (String) value : "";
    }
}
