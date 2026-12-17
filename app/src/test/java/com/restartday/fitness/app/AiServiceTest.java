package com.restartday.fitness.app;

public final class AiServiceTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }

    public static void main(String[] args) {
        AiService custom = AiService.CUSTOM;
        for (String suffix : new String[]{"", "/", "/v1", "/v1/", "/v1/chat/completions/"}) {
            check(custom.address("https://api.example.org" + suffix).equals("https://api.example.org/v1/chat/completions"));
        }
        for (String url : new String[]{"http://api.example.org", "https://a@b", "https://a?secret=x", "https://bad host", "https://a#key", ""}) {
            try {
                custom.address(url);
                throw new AssertionError("Accepted invalid endpoint");
            } catch (IllegalArgumentException expected) { }
        }
        for (AiService service : AiService.values()) {
            check(!custom.canReuse(service));
            if (service == custom) continue;
            check(service.address("https://unrelated.invalid").equals(service.endpoint));
            check(service.canReuse(service) && !service.model("", false).isEmpty());
            if (service.canSearch()) check(!service.model("", true).isEmpty());
        }
        check(!AiService.GROQ.canReuse(AiService.GEMINI));
        check(!AiService.DEEPSEEK.canSearch());
        check(AiService.OPENAI.model("custom/model", false).equals("custom/model"));
        check(AiService.GROQ.model("", true).equals(GroqEndpoint.DEFAULT_MODEL));
        System.out.println("AiServiceTest: all tests passed");
    }
}
