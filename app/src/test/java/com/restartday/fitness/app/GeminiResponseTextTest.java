package com.restartday.fitness.app;

public final class GeminiResponseTextTest {
    public static void main(String[] args) {
        assertEquals("{\"ids\":[\"a\"]}", GeminiResponseText.normalizeJson(
                "```json\n{\"ids\":[\"a\"]}\n```"));
        assertEquals("{\"ids\":[\"a\"]}", GeminiResponseText.normalizeJson(
                "{\"ids\":[\"a\"]}{\"ids\":[\"b\"]}"));
        assertEquals("{\"reason\":\"保留字符串里的 } 和 [ 字符\"}", GeminiResponseText.normalizeJson(
                "说明：{\"reason\":\"保留字符串里的 } 和 [ 字符\"} 尾注"));
        assertEquals("{\"meals\":[{\"id\":1}]}", GeminiResponseText.normalizeJson(
                "<think>规则说无份量时才返回 {}，示例 {\"meals\":[]}</think>\n{\"meals\":[{\"id\":1}]}"));
        assertEquals("{\"meals\":[{\"id\":2}]}", GeminiResponseText.normalizeJson(
                "<thought>思考中 {}</thought>\n说明（不要返回 {}）：\n```json\n{\"meals\":[{\"id\":2}]}\n```"));
        assertEquals("{\"meals\":[{\"id\":3}]}", GeminiResponseText.normalizeJson(
                "```json\n{\"meals\":[{\"id\":3}]}``` 完成"));
        assertEquals("{\"reason\":\"保留 ```json\\n{}\\n``` 文本\"}", GeminiResponseText.normalizeJson(
                "{\"reason\":\"保留 ```json\\n{}\\n``` 文本\"}"));
        assertEquals("plain text", GeminiResponseText.normalizeJson(" plain text "));
        System.out.println("GeminiResponseTextTest: all tests passed");
    }

    private static void assertEquals(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + " but was " + actual);
        }
    }
}
