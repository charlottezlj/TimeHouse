package com.restartday.fitness.app;

import java.util.regex.Pattern;

/** Extracts the first complete JSON value from a model text response. */
final class GeminiResponseText {
    private static final Pattern THINK_BLOCKS = Pattern.compile(
            "(?is)<(think|thought|reasoning)>.*?</\\1>");

    private GeminiResponseText() {
    }

    static String normalizeJson(String text) {
        String clean = text == null ? "" : text.trim();
        String stripped = THINK_BLOCKS.matcher(clean).replaceAll("").trim();
        if (!stripped.isEmpty()) {
            clean = stripped;
        }

        String fenced = extractFencedJson(clean);
        if (fenced != null) {
            return fenced;
        }

        String direct = extractFirstJson(clean);
        return direct != null ? direct : clean;
    }

    private static String extractFencedJson(String clean) {
        int searchFrom = 0;
        while (searchFrom < clean.length()) {
            int fenceStart = clean.indexOf("```", searchFrom);
            if (fenceStart < 0) return null;
            if (!isLineStart(clean, fenceStart)) {
                searchFrom = fenceStart + 3;
                continue;
            }
            int firstLine = clean.indexOf('\n', fenceStart + 3);
            if (firstLine < 0) return null;
            int fenceEnd = findClosingFence(clean, firstLine + 1);
            if (fenceEnd < 0) return null;
            String block = clean.substring(firstLine + 1, fenceEnd).trim();
            String json = extractFirstJson(block);
            if (json != null) return json;
            searchFrom = fenceEnd + 3;
        }
        return null;
    }

    private static boolean isLineStart(String text, int index) {
        for (int i = index - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') return true;
            if (c != ' ' && c != '\t') return false;
        }
        return true;
    }

    private static int findClosingFence(String text, int from) {
        int pos = from;
        while (pos < text.length()) {
            int candidate = text.indexOf("```", pos);
            if (candidate < 0) break;
            if (isLineStart(text, candidate)) return candidate;
            pos = candidate + 3;
        }
        return text.indexOf("```", from);
    }

    private static String extractFirstJson(String clean) {
        for (int start = 0; start < clean.length(); start++) {
            char opening = clean.charAt(start);
            if (opening != '{' && opening != '[') {
                continue;
            }
            int end = findJsonEnd(clean, start);
            if (end > start) {
                return clean.substring(start, end + 1).trim();
            }
        }
        return null;
    }

    private static int findJsonEnd(String text, int start) {
        int objectDepth = 0;
        int arrayDepth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < text.length(); i++) {
            char current = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }
            if (current == '"') {
                inString = true;
            } else if (current == '{') {
                objectDepth++;
            } else if (current == '}') {
                objectDepth--;
            } else if (current == '[') {
                arrayDepth++;
            } else if (current == ']') {
                arrayDepth--;
            }
            if (objectDepth < 0 || arrayDepth < 0) {
                return -1;
            }
            if (objectDepth == 0 && arrayDepth == 0) {
                return i;
            }
        }
        return -1;
    }
}
