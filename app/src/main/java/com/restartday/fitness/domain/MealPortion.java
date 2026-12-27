package com.restartday.fitness.domain;

import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Detects and normalizes portion expressions so text-only meal estimates stay grounded. */
public final class MealPortion {
    private static final String ASCII_UNITS = "(?:kg|ml|cc|g|l)(?![a-z])";
    private static final String CN_UNITS = "千克|公斤|毫升|升|克|斤|两|个|只|枚|根|杯|盒|包|袋|瓶|罐|碗|盘|份|块|片|条|张|勺|把|拳|颗|粒|串|口|成|分之|倍|匙|听|支|瓣|排|段|对|撮|卷|件|壶|锅|筒";
    private static final String ANY_UNIT = "(?:" + ASCII_UNITS + "|" + CN_UNITS + ")";
    private static final String WEIGHT_VOL_UNITS = "(?:(?:kg|ml|cc|g|l)(?![a-z])|千克|公斤|毫升|升|克)";
    // Nutrition label bases like "每100ml", "每100g", "每份35g", "/100ml" are not eaten quantities.
    private static final Pattern LABEL_BASIS = Pattern.compile(
            "(?:每(?:[0-9]+(?:\\.[0-9]+)?|百)" + WEIGHT_VOL_UNITS
                    + "|每份(?:[0-9]+(?:\\.[0-9]+)?" + WEIGHT_VOL_UNITS + ")?"
                    + "|/(?:100|百)" + WEIGHT_VOL_UNITS + ")");
    private static final Pattern PORTION = Pattern.compile(
            "(?<![0-9./])(?:(?:[0-9]+(?:[./][0-9]+)?|[半零一两二三四五六七八九十百千]+|整)(?:[大中小])?" + ANY_UNIT
                    + "|[大中小](?:杯|碗|份|盘|个|瓶|罐))");
    private static final Pattern NUMERIC_UNIT = Pattern.compile(
            "^([0-9]+(?:\\.[0-9]+)?)(kg|ml|cc|g|l|千克|公斤|毫升|升|克)$");
    private static final Pattern LEADING_NUMBER = Pattern.compile("^([0-9]+(?:\\.[0-9]+)?)(?:/([0-9]+(?:\\.[0-9]+)?))?");
    private static final Pattern SINGLE_CN_PREFIX = Pattern.compile(
            "^([一两二三四五六七八九])((?:[大中小])?(?:" + ANY_UNIT + "))$");
    private static final Pattern EXACT_MEASURE = Pattern.compile(
            "^([0-9]+(?:\\.[0-9]+)?)(g|ml)$");
    private static final Pattern MULTIPLIER = Pattern.compile("[×*]|(?<=[0-9a-z\\u4e00-\\u9fff])x(?=[0-9一两二三四五六七八九十])");

    private MealPortion() {}

    public static String compact(String text) {
        if (text == null) return "";
        return Normalizer.normalize(text, Normalizer.Form.NFKC)
                .replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    public static boolean hasPortion(String text) {
        return !tokens(text).isEmpty();
    }

    /** Extracts positive canonical portion tokens, ignoring nutrition label bases and zero declarations. */
    public static Set<String> tokens(String text) {
        Set<String> result = new LinkedHashSet<String>();
        String cleaned = LABEL_BASIS.matcher(compact(text)).replaceAll(" ");
        Matcher matcher = PORTION.matcher(cleaned);
        while (matcher.find()) {
            String raw = matcher.group();
            if (!isPositivePortion(raw)) continue;
            result.add(canonicalToken(raw));
        }
        return result;
    }

    private static boolean isPositivePortion(String raw) {
        if (raw.startsWith("零")) return false;
        Matcher num = LEADING_NUMBER.matcher(raw);
        if (num.find()) {
            double first = Double.parseDouble(num.group(1));
            if (!(first > 0)) return false;
            if (num.group(2) != null) {
                double denom = Double.parseDouble(num.group(2));
                if (!(denom > 0)) return false;
            }
        }
        return true;
    }

    static String canonicalToken(String raw) {
        String token = compact(raw);
        Matcher cn = SINGLE_CN_PREFIX.matcher(token);
        if (cn.matches()) {
            token = cnDigit(cn.group(1).charAt(0)) + cn.group(2);
        }
        Matcher num = NUMERIC_UNIT.matcher(token);
        if (num.matches()) {
            double amount = Double.parseDouble(num.group(1));
            String unit = num.group(2);
            if ("毫升".equals(unit) || "cc".equals(unit)) {
                unit = "ml";
            } else if ("克".equals(unit)) {
                unit = "g";
            } else if ("升".equals(unit) || "l".equals(unit)) {
                amount *= 1000.0;
                unit = "ml";
            } else if ("千克".equals(unit) || "公斤".equals(unit) || "kg".equals(unit)) {
                amount *= 1000.0;
                unit = "g";
            }
            return formatNumber(amount) + unit;
        }
        return token;
    }

    private static String cnDigit(char c) {
        switch (c) {
            case '一': return "1";
            case '两':
            case '二': return "2";
            case '三': return "3";
            case '四': return "4";
            case '五': return "5";
            case '六': return "6";
            case '七': return "7";
            case '八': return "8";
            case '九': return "9";
            default: return String.valueOf(c);
        }
    }

    private static String formatNumber(double value) {
        double rounded = Math.rint(value);
        if (Math.abs(value - rounded) < 1e-6) {
            return Long.toString((long) rounded);
        }
        String text = String.format(Locale.ROOT, "%.4f", value);
        while (text.endsWith("0")) text = text.substring(0, text.length() - 1);
        if (text.endsWith(".")) text = text.substring(0, text.length() - 1);
        return text;
    }

    /**
     * Checks that every portion token reported by the model is backed by the user's description.
     * Supports equivalent units (250ml <-> 250毫升 <-> 0.25L, 2个 <-> 两个) and extra non-conflicting
     * framing (e.g. 约250ml), while rejecting truncated numbers (50ml from 250ml), multipliers (250ml×3盒),
     * label bases (每100ml), and invented portions (一大杯).
     */
    public static boolean groundedIn(String description, String modelPortion) {
        Set<String> inputTokens = tokens(description);
        if (inputTokens.isEmpty()) return false;
        String compactPortion = compact(modelPortion);
        if (compactPortion.isEmpty()) return false;
        if (MULTIPLIER.matcher(compactPortion).find() && !MULTIPLIER.matcher(compact(description)).find()) {
            return false;
        }
        Set<String> modelTokens = tokens(modelPortion);
        if (modelTokens.isEmpty()) return false;
        for (String token : modelTokens) {
            if (!matchesAny(token, inputTokens)) return false;
        }
        return true;
    }

    private static boolean matchesAny(String token, Set<String> inputTokens) {
        if (inputTokens.contains(token)) return true;
        if (token.endsWith("g")
                && inputTokens.contains(token.substring(0, token.length() - 1) + "ml")) {
            return true;
        }
        if (token.endsWith("ml")
                && inputTokens.contains(token.substring(0, token.length() - 2) + "g")) {
            return true;
        }
        return false;
    }

    /** Parses an exact g/ml portion such as "250ml", "250 毫升", or "0.25L". */
    public static Measure exactMeasure(String text) {
        String canonical = canonicalToken(text);
        Matcher matcher = EXACT_MEASURE.matcher(canonical);
        if (!matcher.matches()) return null;
        double amount = Double.parseDouble(matcher.group(1));
        if (!(amount > 0)) return null;
        return new Measure(amount, matcher.group(2));
    }

    /** Returns the unique exact g/ml measure contained in text, or null if zero/multiple/non-exact. */
    public static Measure singleMeasure(String text) {
        Set<String> found = tokens(text);
        if (found.size() != 1) return null;
        return exactMeasure(found.iterator().next());
    }

    public static final class Measure {
        public final double amount;
        public final String unit;

        public Measure(double amount, String unit) {
            this.amount = amount;
            this.unit = unit;
        }
    }
}
