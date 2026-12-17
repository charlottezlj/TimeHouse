package com.restartday.fitness.app;

import android.content.SharedPreferences;
import java.util.Locale;

/** Main and web profiles are independent, including keys, even when they share a vendor. */
final class AiProfile {
    final AiService service;
    final String key, endpoint, model;

    AiProfile(AiService service, String key, String endpoint, String model, boolean web) {
        this.service = service;
        this.key = key.trim();
        this.endpoint = service == AiService.CUSTOM && endpoint.trim().isEmpty() ? "" : service.address(endpoint);
        this.model = service.model(model, web);
    }

    boolean ready() {
        return !key.isEmpty() && !model.isEmpty() && (service != AiService.CUSTOM || !endpoint.isEmpty());
    }

    private static String prefix(boolean web) { return web ? "web." : "main."; }

    static AiProfile read(SharedPreferences prefs, boolean web, AiService service) {
        String prefix = prefix(web) + service.name() + ".";
        return new AiProfile(service, prefs.getString(prefix + "key", ""), prefs.getString(prefix + "url", ""),
                prefs.getString(prefix + "model", ""), web);
    }

    void save(SharedPreferences.Editor editor, boolean web) {
        String prefix = prefix(web) + service.name() + ".";
        editor.putString(prefix(web) + "selected", service.name()).putString(prefix + "key", key)
                .putString(prefix + "url", endpoint).putString(prefix + "model", model);
    }

    static AiProfile load(SharedPreferences prefs, SharedPreferences legacy, boolean web) {
        String selected = prefs.getString(prefix(web) + "selected", "");
        if (!selected.isEmpty()) return read(prefs, web, AiService.parse(selected, AiService.GEMINI));
        if (!web) {
            String model = legacy.getString("aiModel", "");
            return new AiProfile(AiService.GEMINI, legacy.getString("aiApiKey", ""), "",
                    "gemini-2.0-flash".equals(model) ? "" : model, false);
        }
        String key = legacy.getString("aiSearchApiKey", "");
        String model = legacy.getString("aiSearchModel", "");
        String provider = legacy.getString("aiSearchProvider", "").toLowerCase(Locale.ROOT);
        boolean groq = "groq".equals(provider) || provider.isEmpty() && (model.startsWith("groq/") || key.startsWith("gsk_"));
        if (groq) {
            String url = GroqEndpoint.normalize(legacy.getString("aiSearchEndpoint", ""));
            if (!GroqEndpoint.DEFAULT_ENDPOINT.equals(url)) {
                try { return new AiProfile(AiService.CUSTOM, key, url, model, true); }
                catch (IllegalArgumentException invalid) {
                    return new AiProfile(AiService.CUSTOM, "", "", model, true);
                }
            }
        }
        return new AiProfile(groq ? AiService.GROQ : AiService.GEMINI, key, "", model, true);
    }
}
