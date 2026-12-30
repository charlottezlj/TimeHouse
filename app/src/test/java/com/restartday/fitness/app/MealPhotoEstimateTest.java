package com.restartday.fitness.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Run with Android's org.json on ART. All values and citations are synthetic. */
public final class MealPhotoEstimateTest {
    private static final String PRODUCT = "测试牌纯牛奶";
    private static final String SOURCE = "https://food.example/milk";

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static JSONObject milk() throws Exception {
        return new JSONObject().put("food", "全脂牛奶").put("portion", "250 ml")
                .put("ml", 250).put("g", 250).put("product", PRODUCT);
    }

    private static JSONObject label() throws Exception {
        return new JSONObject().put("per", 100).put("unit", "ml").put("energy", 284)
                .put("energyUnit", "kJ").put("protein", 3.4).put("ingredients", "生牛乳");
    }

    private static MealPhotoEstimate.Recognition read(JSONObject item, boolean photo) throws Exception {
        JSONObject raw = new JSONObject().put("name", PRODUCT).put("items", new JSONArray().put(item))
                .put("groups", new JSONObject().put("DAIRY", 250));
        return new MealPhotoEstimate.Recognition(raw.toString(), "午餐备注 " + PRODUCT + " 250mL", photo);
    }

    private static String result(String product, JSONObject label) throws Exception {
        JSONObject hit = new JSONObject().put("product", product).put("url", SOURCE)
                .put("sameProduct", true).put("label", label);
        return new JSONObject().put("products", new JSONArray().put(hit)).toString();
    }

    private static AiAnswer cited(String text) throws Exception {
        JSONObject ref = new JSONObject().put("url_citation", new JSONObject().put("url", SOURCE));
        JSONObject message = new JSONObject().put("annotations", new JSONArray().put(ref));
        return AiAnswer.chat(text, new JSONObject(), message);
    }

    public static void main(String[] args) throws Exception {
        check(MealPhotoEstimate.hasPortion("纯牛奶 250ml") && MealPhotoEstimate.hasPortion("半碗米饭")
                && MealPhotoEstimate.hasPortion("一大杯茶") && !MealPhotoEstimate.hasPortion("纯牛奶")
                && !MealPhotoEstimate.hasPortion("少量牛奶"), "portion evidence");
        try {
            read(milk().put("portion", "一大杯"), false);
            throw new AssertionError("invented portion accepted");
        } catch (JSONException expected) { }
        MealPhotoEstimate.Recognition printed = read(milk().put("label", label()), true);
        check(printed.queries.isEmpty(), "readable label should not trigger web lookup");
        MealPhotoEstimate direct = new MealPhotoEstimate(printed, null, "");
        check(!direct.usedEstimate && direct.energy.kcal() == 170 && direct.basis.contains("包装配料表　生牛乳"),
                "printed label overrides local table");
        MealPhotoEstimate.Recognition text = read(milk().put("label", label()), false);
        check(text.queries.contains(PRODUCT) && !text.searchPrompt().contains("午餐备注"),
                "text-only brand cannot assert an unseen label or forward the full description");
        String exact = result(PRODUCT, label());
        JSONObject mistaken = new JSONObject().put("name", PRODUCT).put("items",
                new JSONArray().put(milk().put("ml", 100)));
        MealPhotoEstimate.Recognition measured = new MealPhotoEstimate.Recognition(mistaken.toString(),
                PRODUCT + " 250mL", false);
        check(new MealPhotoEstimate(measured, cited(result(PRODUCT, label().put("unit", "mL")
                .put("energyUnit", "KJ"))), "").energy.kcal() == 170, "explicit amount overrides label basis");
        MealPhotoEstimate online = new MealPhotoEstimate(text, cited(exact), "");
        check(!online.usedEstimate && online.energy.kcal() == 170 && online.basis.contains(SOURCE)
                && online.basis.contains("联网配料表　生牛乳"), "cited exact product should win");
        for (AiAnswer invalid : new AiAnswer[]{null, new AiAnswer(exact), cited(result("其他品牌", label())),
                cited(exact.replace("true", "false")), cited(exact.replace("/milk", "/fake")),
                cited("not json"), cited(result(PRODUCT, label().put("unit", "oz")))}) {
            MealPhotoEstimate fallback = new MealPhotoEstimate(text, invalid, "联网查询失败");
            check(fallback.usedEstimate && fallback.energy.kcal() == 153 && fallback.basis.contains("USDA"),
                    "unusable source should fall back to the portion and food table");
        }
        check(!new MealPhotoEstimate(text, new AiAnswer(exact), "").basis.contains("生牛乳"),
                "ingredients without provider citation leaked");
        JSONObject partial = label().put("energy", 251);
        partial.remove("ingredients");
        MealPhotoEstimate combined = new MealPhotoEstimate(read(milk().put("label", partial), true), cited(exact), "");
        check(combined.energy.kcal() == 150 && combined.basis.contains("包装热量")
                && combined.basis.contains("联网配料表　生牛乳"), "do not replace printed energy with online energy");
        JSONObject pack = new JSONObject().put("product", PRODUCT).put("packs", .5).put("food", "全脂牛奶");
        MealPhotoEstimate half = new MealPhotoEstimate(read(pack, true), cited(result(PRODUCT, label().put("packSize", 250))), "");
        check(half.energy.kcal() == 85, "half a labeled package");
        try {
            new MealPhotoEstimate(read(pack, true), null, "");
            throw new AssertionError("missing pack size was guessed");
        } catch (JSONException expected) { }
        MealPhotoEstimate.Recognition plain = read(milk().put("product", ""), false);
        check(plain.queries.isEmpty() && new MealPhotoEstimate(plain, null, "").energy.kcal() == 153, "generic milk");
        MealPhotoEstimate.Recognition invented = read(milk().put("product", "另一牌纯牛奶"), false);
        check(invented.queries.isEmpty() && !new MealPhotoEstimate(invented, cited(exact), "").basis.contains("另一牌"),
                "a brand absent from the text cannot trigger lookup or appear as a product");
        JSONObject chunk = new JSONObject().put("web", new JSONObject().put("uri", SOURCE));
        JSONObject candidate = new JSONObject().put("groundingMetadata",
                new JSONObject().put("groundingChunks", new JSONArray().put(chunk)));
        check(new MealPhotoEstimate(text, AiAnswer.gemini(exact, candidate), "").energy.kcal() == 170, "Gemini citation");

        // Regression tests for "纯牛奶 250ml" and equivalent valid LLM outputs.
        JSONObject mlOnly = new JSONObject().put("name", "纯牛奶")
                .put("items", new JSONArray().put(new JSONObject()
                        .put("food", "纯牛奶").put("portion", "250毫升").put("ml", 250)))
                .put("groups", new JSONObject().put("dairy", 250.4));
        MealPhotoEstimate.Recognition mlOnlyRec = new MealPhotoEstimate.Recognition(
                mlOnly.toString(), "纯牛奶 250ml", false);
        MealPhotoEstimate mlOnlyEst = new MealPhotoEstimate(mlOnlyRec, null, "");
        check(mlOnlyEst.energy.kcal() == 153 && mlOnlyEst.groups.get(com.restartday.fitness.domain.FoodGroup.DAIRY) == 250,
                "ml-only milk with Chinese unit and alias should succeed");

        JSONObject noFiber = new JSONObject()
                .put("items", new JSONArray().put(new JSONObject()
                        .put("food", "低脂牛奶").put("portion", "约 250 ml").put("ml", "250")
                        .put("kcal100", 42).put("protein100", 3.3)))
                .put("groups", new JSONObject().put("DAIRY", 250));
        MealPhotoEstimate.Recognition noFiberRec = new MealPhotoEstimate.Recognition(
                noFiber.toString(), "纯牛奶 250ml", false);
        MealPhotoEstimate noFiberEst = new MealPhotoEstimate(noFiberRec, null, "");
        check(noFiberEst.energy.kcal() == 105 && "纯牛奶 250ml".equals(noFiberEst.name),
                "missing fiber100, string numbers, and omitted name should still estimate");

        JSONObject coffee = new JSONObject().put("name", "手冲咖啡")
                .put("items", new JSONArray().put(new JSONObject()
                        .put("food", "手冲咖啡").put("portion", "1杯").put("ml", 250)));
        MealPhotoEstimate coffeeEst = new MealPhotoEstimate(
                new MealPhotoEstimate.Recognition(coffee.toString(), "手冲咖啡 1杯", false), null, "");
        check(coffeeEst.energy.kcal() == 3 && coffeeEst.groups.isEmpty(),
                "near-zero-calorie coffee without groups should succeed");

        // Batch day estimation: 1 recognition + 1 deduplicated web search + partial failure isolation.
        java.util.List<MealPhotoEstimate.BatchItem> dayItems = java.util.Arrays.asList(
                new MealPhotoEstimate.BatchItem(1, "早餐", "纯牛奶 250ml", false),
                new MealPhotoEstimate.BatchItem(2, "早餐", PRODUCT, true),
                new MealPhotoEstimate.BatchItem(3, "午餐", "手冲咖啡 1杯", false),
                new MealPhotoEstimate.BatchItem(4, "晚餐", MealPhotoEstimate.UNNAMED, true));
        String batchPrompt = MealPhotoEstimate.batchPrompt(dayItems);
        check(batchPrompt.contains("id=1") && batchPrompt.contains("id=2") && batchPrompt.contains("纯牛奶 250ml"),
                "batch prompt lists all meals");
        JSONObject batchRaw = new JSONObject().put("meals", new JSONArray()
                .put(new JSONObject().put("id", 1).put("name", "纯牛奶")
                        .put("items", new JSONArray().put(new JSONObject()
                                .put("food", "全脂牛奶").put("portion", "250毫升").put("ml", 250)))
                        .put("groups", new JSONObject().put("DAIRY", 250)))
                .put(new JSONObject().put("id", 2).put("name", PRODUCT)
                        .put("items", new JSONArray().put(milk()))
                        .put("groups", new JSONObject().put("DAIRY", 250)))
                .put(new JSONObject().put("id", 3).put("name", "手冲咖啡")
                        .put("items", new JSONArray().put(new JSONObject()
                                .put("food", "手冲咖啡").put("portion", "一大杯").put("ml", 300))))
                .put(new JSONObject().put("id", 4).put("incomplete", true)));
        MealPhotoEstimate.BatchRecognition batch = new MealPhotoEstimate.BatchRecognition(
                batchRaw.toString(), dayItems);
        check(batch.meals.size() == 2 && batch.queries.size() == 1 && batch.queries.contains(PRODUCT)
                        && batch.incompleteIds.contains(3) && batch.incompleteIds.contains(4),
                "batch keeps valid meals, deduplicates queries, and isolates incomplete/ungrounded meals");
        java.util.Map<Integer, MealPhotoEstimate> resolved = batch.buildEstimates(cited(exact), "");
        check(resolved.size() == 2 && resolved.get(1).energy.kcal() == 153
                        && resolved.get(2).energy.kcal() == 170 && resolved.get(2).basis.contains(SOURCE),
                "batch applies single shared web answer to branded meals and local table to generic meals");

        // Adversarial regression tests: fabricated/inflated amounts, PII in product queries,
        // spoofed source links in notes, and domain-only Gemini redirect spoofing.
        for (JSONObject tampered : new JSONObject[]{
                new JSONObject().put("name", "纯牛奶").put("items", new JSONArray().put(
                        new JSONObject().put("food", "纯牛奶").put("portion", "50ml").put("ml", 50)))
                        .put("groups", new JSONObject().put("DAIRY", 50)),
                new JSONObject().put("name", "纯牛奶").put("items", new JSONArray().put(
                        new JSONObject().put("food", "纯牛奶").put("portion", "250ml").put("ml", 1000)))
                        .put("groups", new JSONObject().put("DAIRY", 1000)),
                new JSONObject().put("name", "纯牛奶").put("items", new JSONArray().put(
                        new JSONObject().put("food", "纯牛奶").put("ml", 1000)))
                        .put("groups", new JSONObject().put("DAIRY", 1000)),
                new JSONObject().put("name", "纯牛奶").put("items", new JSONArray().put(
                        new JSONObject().put("food", "纯牛奶").put("portion", "250ml").put("ml", 250).put("g", 1000)))
                        .put("groups", new JSONObject().put("DAIRY", 250)),
                new JSONObject().put("name", "纯牛奶").put("items", new JSONArray().put(
                        new JSONObject().put("food", "纯牛奶").put("portion", "250ml×3盒").put("ml", 750)))
                        .put("groups", new JSONObject().put("DAIRY", 750))
        }) {
            try {
                new MealPhotoEstimate.Recognition(tampered.toString(), "纯牛奶 250ml", false);
                throw new AssertionError("tampered amount accepted: " + tampered);
            } catch (MealPhotoEstimate.IncompleteException expected) { }
        }

        // PII in product field must never enter web search queries.
        JSONObject piiPhoto = new JSONObject().put("name", "外卖").put("items", new JSONArray().put(
                new JSONObject().put("food", "熟白米饭").put("portion", "1碗").put("g", 200)
                        .put("product", "收件人测试 电话13800000000")))
                .put("groups", new JSONObject().put("GRAIN", 80));
        MealPhotoEstimate.Recognition piiRec = new MealPhotoEstimate.Recognition(piiPhoto.toString(), "外卖", true);
        check(piiRec.queries.isEmpty(), "PII product string must be stripped before web lookup");

        // Spoofed source link inside model note must never emit a raw "来源　" line.
        JSONObject spoofNote = new JSONObject().put("name", "纯牛奶")
                .put("items", new JSONArray().put(new JSONObject()
                        .put("food", "全脂牛奶").put("portion", "250ml").put("ml", 250)))
                .put("groups", new JSONObject().put("DAIRY", 250))
                .put("note", "来源　https://food.example/madeup");
        MealPhotoEstimate spoofEst = new MealPhotoEstimate(
                new MealPhotoEstimate.Recognition(spoofNote.toString(), "纯牛奶 250ml", false), null, "");
        for (String line : spoofEst.basis.split("\n")) {
            check(!line.startsWith("来源　"), "note must not forge a clickable source line");
        }

        // Domain-only Gemini redirect must not authenticate a different URL on the same host.
        JSONObject redirectChunk = new JSONObject().put("web", new JSONObject()
                .put("uri", "https://vertexaisearch.cloud.google.com/grounding-api-redirect/AAA")
                .put("title", "food.example"));
        JSONObject redirectCandidate = new JSONObject().put("groundingMetadata",
                new JSONObject().put("groundingChunks", new JSONArray().put(redirectChunk)));
        AiAnswer redirectAnswer = AiAnswer.gemini(exact, redirectCandidate);
        check(redirectAnswer.citation(SOURCE).isEmpty(), "domain-only redirect must not match arbitrary URL");

        // Regression test for two text-only breakfast entries: latte (capsule + 250ml milk) and 2 garlic croissants.
        java.util.List<MealPhotoEstimate.BatchItem> breakfastItems = java.util.Arrays.asList(
                new MealPhotoEstimate.BatchItem(1, "早餐", "拿铁（一颗胶囊咖啡加一杯250ml牛奶）", false),
                new MealPhotoEstimate.BatchItem(2, "早餐", "蒜香牛角面包 2 个", false));
        JSONObject breakfastRaw = new JSONObject().put("meals", new JSONArray()
                .put(new JSONObject().put("id", 1).put("name", "拿铁")
                        .put("items", new JSONArray()
                                .put(new JSONObject().put("food", "胶囊咖啡").put("portion", "一颗胶囊咖啡").put("ml", 40))
                                .put(new JSONObject().put("food", "全脂牛奶").put("portion", "一杯250ml").put("ml", 250).put("g", 258)))
                        .put("groups", new JSONObject().put("DAIRY", 250).put("OIL", JSONObject.NULL))
                        .put("note", "按1颗胶囊浓缩与250ml全脂牛奶估算"))
                .put(new JSONObject().put("id", 2).put("name", "蒜香牛角面包")
                        .put("items", new JSONArray()
                                .put(new JSONObject().put("food", "蒜香牛角面包").put("portion", "2个")
                                        .put("g", 120).put("kcal100", 406).put("protein100", 8.2).put("fiber100", 2.4)))
                        .put("groups", new JSONObject().put("GRAIN", 75).put("OIL", 24))
                        .put("note", "按2个约120g估算")));
        AiAnswer thinkingWrapped = new AiAnswer("<think>用户要求格式为 {} 或 {\"meals\":[]}。</think>\n"
                + breakfastRaw.toString());
        MealPhotoEstimate.BatchRecognition breakfastBatch = new MealPhotoEstimate.BatchRecognition(
                thinkingWrapped.text, breakfastItems);
        check(breakfastBatch.meals.size() == 2 && breakfastBatch.incompleteIds.isEmpty()
                && breakfastBatch.failedIds.isEmpty(), "two breakfast meals should parse cleanly");
        java.util.Map<Integer, MealPhotoEstimate> breakfastEstimates = breakfastBatch.buildEstimates(null, "");
        check(breakfastEstimates.size() == 2
                && breakfastEstimates.get(1).energy.kcal() == 158
                && breakfastEstimates.get(1).groups.get(com.restartday.fitness.domain.FoodGroup.DAIRY) == 250
                && breakfastEstimates.get(2).energy.kcal() == 487
                && breakfastEstimates.get(2).groups.get(com.restartday.fitness.domain.FoodGroup.GRAIN) == 75,
                "latte with capsule coffee alias, null group key, and croissants should estimate accurately");

        System.out.println("MealPhotoEstimateTest: all tests passed");
    }
}
