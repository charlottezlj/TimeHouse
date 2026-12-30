package com.restartday.fitness.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import javax.net.ssl.SSLHandshakeException;

/** Run with Android's org.json on ART. Verifies SSE, JSON variants, citations, and safe error classification. */
public final class ChatClientTest {
    private static int checks;

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }

    private static InputStream utf8(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static ChatClient.ApiError expectApiError(String body, String contentType) throws Exception {
        try {
            ChatClient.parseResponse(utf8(body), contentType, 0);
        } catch (ChatClient.ApiError expected) {
            return expected;
        }
        throw new AssertionError("Expected ApiError for body: " + body);
    }

    public static void main(String[] args) throws Exception {
        // 1. Payload streaming policy: CUSTOM enables SSE stream; presets keep non-streaming + search tools.
        JSONObject customPayload = ChatClient.payload(AiService.CUSTOM, "TM · Auto", "test",
                Collections.<AiImage>emptyList(), false, false);
        check(customPayload.optBoolean("stream", false), "CUSTOM requests should enable SSE streaming");
        check("TM · Auto".equals(customPayload.getString("model")), "Preserve custom model ID verbatim");

        JSONObject qwenSearch = ChatClient.payload(AiService.QWEN, "qwen-plus", "test",
                Collections.<AiImage>emptyList(), true, false);
        check(!qwenSearch.has("stream") && qwenSearch.optBoolean("enable_search", false),
                "QWEN preset search stays non-streaming with enable_search");

        // 2. API key validation prevents HttpURLConnection IllegalArgumentException on bad header chars.
        check("sk-abc123".equals(ChatClient.validateApiKey("  sk-abc123 \n")), "Trim outer whitespace");
        for (String bad : new String[]{"", "   ", "sk-abc\ndef", "sk-密钥"}) {
            boolean rejected = false;
            try {
                ChatClient.validateApiKey(bad);
            } catch (ChatClient.ApiError expected) {
                rejected = true;
            }
            check(rejected, "Reject invalid header key: " + bad);
        }

        // 3. Standard SSE stream with reasoning_content, keepalive comments, Chinese UTF-8, spaces,
        //    empty usage chunk, citations, and immediate stop on [DONE] even if stream never closes.
        String sseWithThinking =
                ": keepalive\n"
                + "\n"
                + "data: {\"id\":\"1\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"\"}}]}\n\n"
                + "data: {\"id\":\"1\",\"choices\":[{\"index\":0,\"delta\":{\"content\":null,\"reasoning_content\":\"正在分析两笔早餐…\"}}]}\n\n"
                + "data: {\"id\":\"1\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"{\\\"meals\\\":[{\\\"id\\\":1,\\\"name\\\":\\\"拿铁\\\",\"}}]}\n"
                + "data: {\"id\":\"1\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"\\\"items\\\":[{\\\"food\\\":\\\"胶囊咖啡\\\",\\\"portion\\\":\\\"一颗\\\",\\\"ml\\\":40},{\\\"food\\\":\\\"全脂牛奶\\\",\\\"portion\\\":\\\"250ml\\\",\\\"ml\\\":250}],\\\"groups\\\":{\\\"DAIRY\\\":250}},\"}}]}\n"
                + "data: {\"id\":\"1\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"{\\\"id\\\":2,\\\"name\\\":\\\"蒜香牛角面包 2 个\\\",\\\"items\\\":[{\\\"food\\\":\\\"蒜香牛角面包\\\",\\\"portion\\\":\\\"2个\\\",\\\"g\\\":120,\\\"kcal100\\\":406,\\\"protein100\\\":8.2,\\\"fiber100\\\":2.4}],\\\"groups\\\":{\\\"GRAIN\\\":75,\\\"OIL\\\":24}}]}\"}}]}\n"
                + "data: {\"id\":\"1\",\"choices\":[{\"index\":0,\"delta\":{\"annotations\":[{\"url_citation\":{\"url\":\"https://food.example/milk\"}}]},\"finish_reason\":\"stop\"}]}\n"
                + "data: {\"id\":\"1\",\"choices\":[],\"usage\":{\"total_tokens\":120}}\n"
                + "data: [DONE]\n";
        // Wrap in a stream that throws if anything reads past [DONE].
        InputStream stopAtDoneStream = new InputStream() {
            private final byte[] data = sseWithThinking.getBytes(StandardCharsets.UTF_8);
            private int idx = 0;

            @Override
            public int read() throws IOException {
                if (idx >= data.length) {
                    throw new IOException("Read past [DONE]");
                }
                return data[idx++] & 0xFF;
            }
        };
        AiAnswer sseAnswer = ChatClient.parseResponse(stopAtDoneStream, "text/event-stream; charset=utf-8", 0);
        check("https://food.example/milk".equals(sseAnswer.citation("https://food.example/milk")),
                "SSE citations should be collected");
        List<MealPhotoEstimate.BatchItem> breakfast = Arrays.asList(
                new MealPhotoEstimate.BatchItem(1, "早餐", "拿铁（一颗胶囊咖啡加一杯250ml牛奶）", false),
                new MealPhotoEstimate.BatchItem(2, "早餐", "蒜香牛角面包 2 个", false));
        MealPhotoEstimate.BatchRecognition batch = new MealPhotoEstimate.BatchRecognition(sseAnswer.text, breakfast);
        Map<Integer, MealPhotoEstimate> resolved = batch.buildEstimates(null, "");
        check(resolved.size() == 2 && resolved.get(1).energy.kcal() == 153 && resolved.get(2).energy.kcal() == 487,
                "End-to-end SSE -> BatchRecognition -> MealPhotoEstimate for both breakfast items");

        // 4. SSE without text/event-stream Content-Type (misconfigured proxy returning application/json for SSE).
        String mislabeledSse = "data: {\"choices\":[{\"delta\":{\"content\":\"{\\\"ok\\\":true}\"}}]}\ndata: [DONE]\n";
        AiAnswer mislabeled = ChatClient.parseResponse(utf8(mislabeledSse), "application/json", 0);
        check("{\"ok\":true}".equals(mislabeled.text), "Detect SSE lines even when Content-Type says application/json");

        // 5. SSE with final message summary chunk must not duplicate delta content.
        String sseWithSummary =
                "data: {\"choices\":[{\"delta\":{\"content\":\"{\\\"a\\\":1}\"}}]}\n\n"
                + "data: {\"choices\":[{\"message\":{\"content\":\"{\\\"a\\\":1}\"},\"finish_reason\":\"stop\"}]}\n\n"
                + "data: [DONE]\n";
        AiAnswer noDup = ChatClient.parseResponse(utf8(sseWithSummary), "text/event-stream", 0);
        check("{\"a\":1}".equals(noDup.text), "Do not duplicate delta text when final summary message is sent");

        // 6. Multi-line JSON in SSE event + JSONArray content parts.
        String multiLineSse =
                "data: {\n"
                + "data:   \"choices\": [{\"delta\": {\"content\": [{\"type\":\"thinking\",\"text\":\"skip\"},{\"type\":\"text\",\"text\":\"{\\\"b\\\":2}\"}]}}]\n"
                + "data: }\n\n"
                + "data: [DONE]\n";
        AiAnswer multi = ChatClient.parseResponse(utf8(multiLineSse), "text/event-stream", 0);
        check("{\"b\":2}".equals(multi.text), "Parse multi-line SSE JSON and array content skipping thinking parts");

        // 7. Non-streaming JSON with UTF-8 BOM, array content, wrapped data envelope, and Responses API.
        String bomArrayJson = "\uFEFF{\"data\":{\"choices\":[{\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"c\\\":3}\"}]}}]}}";
        AiAnswer bomAns = ChatClient.parseResponse(utf8(bomArrayJson), "application/json", 0);
        check("{\"c\":3}".equals(bomAns.text), "Handle BOM, data wrapper, and array content");

        String responsesJson = "{\"output\":[{\"type\":\"reasoning\",\"text\":\"skip\"},{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"{\\\"d\\\":4}\",\"annotations\":[{\"type\":\"url_citation\",\"url\":\"https://food.example/r\"}]}]}]}";
        AiAnswer respAns = ChatClient.parseResponse(utf8(responsesJson), "application/json", 0);
        check("{\"d\":4}".equals(respAns.text) && "https://food.example/r".equals(respAns.citation("https://food.example/r")),
                "Handle Responses API output and flat url_citation");

        String responsesSse =
                "event: response.output_text.delta\n"
                + "data: {\"type\":\"response.output_text.delta\",\"delta\":\"{\\\"e\\\":\"}\n\n"
                + "event: response.output_text.delta\n"
                + "data: {\"type\":\"response.output_text.delta\",\"delta\":\"5}\"}\n\n"
                + "data: [DONE]\n";
        AiAnswer respSseAns = ChatClient.parseResponse(utf8(responsesSse), "text/event-stream", 0);
        check("{\"e\":5}".equals(respSseAns.text), "Handle Responses API SSE deltas");

        // 8. Android org.json null trap: content:null + reasoning_content must NEVER become literal "null".
        ChatClient.ApiError reasoningOnly = expectApiError(
                "{\"choices\":[{\"message\":{\"content\":null,\"reasoning_content\":\"thinking...\"}}]}",
                "application/json");
        check(reasoningOnly.getMessage().contains("思考过程"), "Explain reasoning-only response clearly");

        ChatClient.ApiError sseReasoningOnly = expectApiError(
                "data: {\"choices\":[{\"delta\":{\"content\":null,\"reasoning_content\":\"thinking\"}}]}\n\ndata: [DONE]\n",
                "text/event-stream");
        check(sseReasoningOnly.getMessage().contains("思考过程"), "Explain SSE reasoning-only response clearly");

        // 9. HTTP 200 error envelopes & mid-stream SSE errors: clear safe message, NEVER leak raw untrusted text.
        ChatClient.ApiError http200Err = expectApiError(
                "{\"error\":{\"message\":\"RAW_UPSTREAM_SECRET_DETAIL\",\"code\":502}}",
                "application/json");
        check(http200Err.getMessage().contains("502") && !http200Err.getMessage().contains("RAW_UPSTREAM_SECRET_DETAIL"),
                "Map HTTP 200 error code without leaking raw server text");

        ChatClient.ApiError sseMidErr = expectApiError(
                "data: {\"choices\":[{\"delta\":{\"content\":\"{\\\"partial\":1\"}}]}\n\n"
                + "data: {\"error\":{\"message\":\"LEAK_ME\",\"code\":429}}\n\n",
                "text/event-stream");
        check(sseMidErr.getMessage().contains("429") && !sseMidErr.getMessage().contains("LEAK_ME"),
                "Mid-stream SSE error must fail cleanly without leaking raw message");

        ChatClient.ApiError cnGatewayErr = expectApiError(
                "{\"code\":401,\"msg\":\"DO_NOT_LEAK\"}",
                "application/json");
        check(cnGatewayErr.getMessage().contains("401") && !cnGatewayErr.getMessage().contains("DO_NOT_LEAK"),
                "Handle Chinese gateway HTTP 200 error envelope");

        ChatClient.ApiError htmlPage = expectApiError("<!doctype html><html><body>hi</body></html>", "text/html");
        check(htmlPage.getMessage().contains("网页"), "Detect HTTP 200 HTML response");

        // 10. Deadline enforcement throws SocketTimeoutException.
        boolean timedOut = false;
        try {
            ChatClient.parseResponse(utf8("data: {\"choices\":[]}\n"), "text/event-stream", System.nanoTime() - 1);
        } catch (SocketTimeoutException expected) {
            timedOut = true;
        }
        check(timedOut, "Enforce overall stream read deadline");

        // 11. Exception classification gives distinct, safe Chinese messages.
        check(ChatClient.classifyError(new SocketTimeoutException("secret.host")).contains("超时"), "Timeout message");
        check(!ChatClient.classifyError(new SocketTimeoutException("secret.host")).contains("secret.host"),
                "Never leak host in timeout message");
        check(ChatClient.classifyError(new UnknownHostException("secret.host")).contains("域名"), "DNS message");
        check(ChatClient.classifyError(new SSLHandshakeException("cert")).contains("HTTPS/TLS"), "TLS message");
        check(ChatClient.classifyError(new ConnectException("refused")).contains("无法连接"), "Connect message");
        check(ChatClient.classifyError(new EOFException("eof")).contains("中断"), "EOF message");
        check(ChatClient.classifyError(new JSONException("bad")).contains("格式不兼容"), "JSON message");
        check(ChatClient.classifyError(new IllegalArgumentException("bad")).contains("参数无效"), "Arg message");
        check(ChatClient.classifyError(new NullPointerException("secret")).contains("NullPointerException")
                && !ChatClient.classifyError(new NullPointerException("secret")).contains("secret"),
                "Unexpected exception fallback reports safe class name without raw message");

        System.out.println("ChatClientTest: " + checks + " checks passed");
    }
}
