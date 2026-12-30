package com.restartday.fitness.domain;

import java.util.EnumMap;
import java.util.Map;

public final class DayFoodLogTest {
    public static void main(String[] args) {
        DayFoodLogTest test = new DayFoodLogTest();
        test.recordAccumulatesTotalsAndKeepsHistory();
        test.undoSubtractsExactlyWhatWasAdded();
        test.undoOnlyTouchesTheChosenEntry();
        test.undoClampsAtZeroAfterManualEdit();
        test.undoRemovesOneRecipeIdPerEntry();
        test.undoIgnoresOutOfRangeIndex();
        test.manualEditsStayOutOfHistory();
        test.recordRejectsBeyondMaxEntriesWithoutEvicting();
        test.restoreDoesNotDoubleCount();
        test.notesAreNotZeroCalorieEstimates();
        test.photoEstimateReplacesOnlyItsMeal();
        test.textAndLabelEstimates();
        test.editAndCopyKeepOrderAndProtectTotals();
        test.dayCountsAndZeroCalorieAliases();
        test.batchReplaceIsOrderIndependentAfterManualEdit();
        test.backfillDateValidationAndTimestamps();
        System.out.println("DayFoodLogTest: all tests passed");
    }

    private FoodLogEntry entry(String label, int kcal, int protein, int fiber,
            String recipeId, Object... groupPairs) {
        Map<FoodGroup, Integer> grams = new EnumMap<FoodGroup, Integer>(FoodGroup.class);
        for (int i = 0; i < groupPairs.length; i += 2) {
            grams.put((FoodGroup) groupPairs[i], (Integer) groupPairs[i + 1]);
        }
        return new FoodLogEntry(label, kcal, protein, fiber, grams, recipeId, 0L);
    }

    private void recordAccumulatesTotalsAndKeepsHistory() {
        DayFoodLog log = new DayFoodLog();
        log.record(entry("燕麦牛奶碗", 420, 22, 6, "oat_milk",
                FoodGroup.GRAIN, 60, FoodGroup.DAIRY, 250));
        assertTrue(log.kcal() == 420 && log.protein() == 22 && log.fiber() == 6,
                "记入应累加宏量，实际 " + log.kcal() + "/" + log.protein() + "/" + log.fiber());
        assertTrue(log.grams(FoodGroup.GRAIN) == 60 && log.grams(FoodGroup.DAIRY) == 250,
                "记入应累加宝塔克数");
        assertTrue(log.entries().size() == 1 && log.entries().get(0).label().equals("燕麦牛奶碗"),
                "记入应留下一条可撤销记录");
        assertTrue(log.recipeIds().size() == 1, "食谱 id 应记入");
    }

    private void undoSubtractsExactlyWhatWasAdded() {
        // 撤销必须让当日回到记入前，否则误点一次就会污染全天热量直到跨日。
        DayFoodLog log = new DayFoodLog();
        log.record(entry("黄焖鸡米饭", 750, 35, 4, "",
                FoodGroup.GRAIN, 100, FoodGroup.ANIMAL, 100, FoodGroup.OIL, 20));
        FoodLogEntry undone = log.undo(0);
        assertTrue(undone != null && undone.label().equals("黄焖鸡米饭"), "撤销应返回被撤的那笔");
        assertTrue(log.kcal() == 0 && log.protein() == 0 && log.fiber() == 0,
                "撤销后宏量应归零，实际 " + log.kcal() + "/" + log.protein() + "/" + log.fiber());
        assertTrue(log.grams(FoodGroup.GRAIN) == 0 && log.grams(FoodGroup.ANIMAL) == 0
                        && log.grams(FoodGroup.OIL) == 0, "撤销后克数应归零");
        assertTrue(log.entries().isEmpty(), "撤销后历史里不应再有这笔");
    }

    private void undoOnlyTouchesTheChosenEntry() {
        DayFoodLog log = new DayFoodLog();
        log.record(entry("早餐", 400, 20, 5, "", FoodGroup.GRAIN, 60));
        log.record(entry("误点的午餐", 800, 40, 8, "", FoodGroup.GRAIN, 100, FoodGroup.ANIMAL, 120));
        log.record(entry("加餐", 150, 5, 2, "", FoodGroup.FRUIT, 200));

        log.undo(1);
        assertTrue(log.kcal() == 550 && log.protein() == 25 && log.fiber() == 7,
                "只应减掉被撤的那笔，实际 " + log.kcal() + "/" + log.protein() + "/" + log.fiber());
        assertTrue(log.grams(FoodGroup.GRAIN) == 60, "另外两笔的谷类应原样保留");
        assertTrue(log.grams(FoodGroup.ANIMAL) == 0, "被撤那笔独有的类别应归零");
        assertTrue(log.grams(FoodGroup.FRUIT) == 200, "后一笔不应被牵连");
        assertTrue(log.entries().size() == 2
                        && log.entries().get(0).label().equals("早餐")
                        && log.entries().get(1).label().equals("加餐"),
                "剩余历史应保持原顺序");
    }

    private void undoClampsAtZeroAfterManualEdit() {
        // 记入后用户又手动把克数改小了，撤销不能把当日减成负数。
        DayFoodLog log = new DayFoodLog();
        log.record(entry("一份炒饭", 600, 15, 3, "", FoodGroup.GRAIN, 100));
        log.setGrams(FoodGroup.GRAIN, 20);
        log.undo(0);
        assertTrue(log.grams(FoodGroup.GRAIN) == 0,
                "减过头应停在 0，实际 " + log.grams(FoodGroup.GRAIN));

        DayFoodLog twice = new DayFoodLog();
        twice.record(entry("A", 300, 10, 2, "", FoodGroup.GRAIN, 50));
        twice.record(entry("B", 300, 10, 2, "", FoodGroup.GRAIN, 50));
        twice.undo(0);
        twice.undo(0);
        assertTrue(twice.kcal() == 0 && twice.protein() == 0 && twice.fiber() == 0
                        && twice.grams(FoodGroup.GRAIN) == 0,
                "全部撤销后应回到空白，实际 " + twice.kcal() + " kcal");
    }

    private void undoRemovesOneRecipeIdPerEntry() {
        DayFoodLog log = new DayFoodLog();
        log.record(entry("鸡胸沙拉", 350, 30, 6, "chicken_salad", FoodGroup.ANIMAL, 120));
        log.record(entry("鸡胸沙拉", 350, 30, 6, "chicken_salad", FoodGroup.ANIMAL, 120));
        log.undo(0);
        assertTrue(log.recipeIds().size() == 1 && log.recipeIds().get(0).equals("chicken_salad"),
                "吃两份撤一份应仍留一份，实际 " + log.recipeIds());
        assertTrue(log.grams(FoodGroup.ANIMAL) == 120, "另一份的克数应保留");
    }

    private void undoIgnoresOutOfRangeIndex() {
        DayFoodLog log = new DayFoodLog();
        log.record(entry("早餐", 400, 20, 5, "", FoodGroup.GRAIN, 60));
        assertTrue(log.undo(3) == null && log.undo(-1) == null, "越界撤销应返回 null");
        assertTrue(log.kcal() == 400 && log.entries().size() == 1, "越界撤销不应改动任何数据");
    }

    private void manualEditsStayOutOfHistory() {
        // ± 和「点数字设为」本身就能改回去，进历史只会把真正需要撤销的那几笔淹掉。
        DayFoodLog log = new DayFoodLog();
        log.addGrams(FoodGroup.VEGETABLE, 50);
        log.setGrams(FoodGroup.FRUIT, 200);
        log.addWaterMl(250);
        log.setWaterMl(330);
        assertTrue(log.entries().isEmpty(), "手动微调不应产生撤销记录");
        assertTrue(log.grams(FoodGroup.VEGETABLE) == 50 && log.grams(FoodGroup.FRUIT) == 200
                        && log.waterMl() == 330, "饮水应能设为任意毫升数");
        log.addGrams(FoodGroup.VEGETABLE, -500);
        assertTrue(log.grams(FoodGroup.VEGETABLE) == 0, "− 按钮减过头应停在 0");
        log.setWaterMl(-100);
        assertTrue(log.waterMl() == 0, "饮水不能被设为负数");
    }

    private void recordRejectsBeyondMaxEntriesWithoutEvicting() {
        DayFoodLog log = new DayFoodLog();
        for (int i = 0; i < DayFoodLog.MAX_ENTRIES; i++) {
            assertTrue(log.record(entry("第" + i + "笔", 10, 1, 1, "", FoodGroup.GRAIN, 1)),
                    "上限内应正常记入");
        }
        assertTrue(!log.record(entry("超限笔", 300, 10, 5, "", FoodGroup.GRAIN, 50)),
                "达到单日上限时应拒绝新增而非淘汰首笔");
        assertTrue(log.entries().size() == DayFoodLog.MAX_ENTRIES,
                "记录数应保持上限 " + DayFoodLog.MAX_ENTRIES + "，实际 " + log.entries().size());
        assertTrue(log.entries().get(0).label().equals("第0笔"), "首笔必须保留修改删除入口");
        assertTrue(log.kcal() == DayFoodLog.MAX_ENTRIES * 10, "被拒绝的记录不得污染合计");
        while (!log.entries().isEmpty()) log.undo(0);
        assertTrue(log.kcal() == 0 && log.grams(FoodGroup.GRAIN) == 0 && !log.hasRecords(),
                "删除全部可见记录后当日合计应精确归零");
    }

    private void restoreDoesNotDoubleCount() {
        // 读存档时总量已经存好了，历史只是放回去，不能再累加一遍。
        DayFoodLog log = new DayFoodLog();
        log.restoreTotals(700, 40, 9, 1000);
        log.setGrams(FoodGroup.GRAIN, 120);
        log.restoreRecipeId("oat_milk");
        log.restoreEntry(entry("燕麦牛奶碗", 420, 22, 6, "oat_milk", FoodGroup.GRAIN, 60));
        assertTrue(log.kcal() == 700 && log.protein() == 40 && log.fiber() == 9
                        && log.waterMl() == 1000, "恢复历史不应改动总量");
        assertTrue(log.grams(FoodGroup.GRAIN) == 120, "恢复历史不应改动克数");
        assertTrue(log.entries().size() == 1 && log.recipeIds().size() == 1,
                "恢复后应能继续撤销");

        log.undo(0);
        assertTrue(log.kcal() == 280 && log.grams(FoodGroup.GRAIN) == 60,
                "重启后撤销仍应精确减回，实际 " + log.kcal() + " kcal / "
                        + log.grams(FoodGroup.GRAIN) + "g");
    }

    private void notesAreNotZeroCalorieEstimates() {
        DayFoodLog log = new DayFoodLog();
        assertTrue(!log.hasRecords(), "刚打开页面不能算记过餐");
        FoodLogEntry note = FoodLogEntry.note("午餐", "番茄面", 11L);
        log.record(note);
        assertTrue(log.hasRecords() && !note.hasNutrition() && log.hasUnestimatedMeals(),
                "文字记录应在回顾中出现，不应视作已估算");
        assertTrue(note.mealSlot().equals("午餐") && note.summary().equals("未估算营养"),
                "不应把未知营养显示成 0");
        log.undo(0);
        assertTrue(!log.hasRecords(), "取消唯一一笔后不计入饮食记录天数");
        log.setGrams(FoodGroup.FRUIT, 100);
        assertTrue(log.hasRecords(), "旧版手调记录也应保留");
    }

    private void editAndCopyKeepOrderAndProtectTotals() {
        DayFoodLog log = new DayFoodLog();
        FoodLogEntry legacy = new FoodLogEntry("原菜", 500, 10, 5,
                java.util.Collections.singletonMap(FoodGroup.GRAIN, 60), "recipe", 22L);
        assertTrue(legacy.mealSlot().isEmpty() && legacy.hasNutrition(), "旧档案没有餐次也可读取");
        log.record(legacy);
        FoodLogEntry copy = legacy.copyForMeal("晚餐", 35L);
        log.record(copy);
        log.setGrams(FoodGroup.GRAIN, 45);
        assertTrue(log.edit(0, legacy, "早餐", "原菜"), "应可补记餐次");
        FoodLogEntry edited = log.entries().get(0);
        assertTrue(edited.epochMillis() == 22L && edited.mealSlot().equals("早餐")
                && copy.epochMillis() == 35L && log.entries().get(1) == copy, "编辑不改变原有时间与顺序");
        assertTrue(log.kcal() == 1000 && log.grams(FoodGroup.GRAIN) == 45 && log.recipeIds().size() == 2,
                "仅改餐次时保留估算与手调数据，复制餐食仅计入一次");
        assertTrue(!log.edit(0, legacy, "晚餐", "过期") && !log.edit(0, edited, "午餐", " "),
                "过期或空白修改应被拒绝");
        assertTrue(log.edit(0, edited, "午餐", "换一道") && log.kcal() == 500
                && log.grams(FoodGroup.GRAIN) == 0 && log.recipeIds().size() == 1
                && !log.entries().get(0).hasNutrition(), "改换食物不沿用原来的营养估算");
        log.undo(0);
        assertTrue(log.kcal() == 500 && log.entries().get(0) == copy, "再撤销不应重复扣减");
    }

    private void photoEstimateReplacesOnlyItsMeal() {
        DayFoodLog log = new DayFoodLog();
        FoodLogEntry first = FoodLogEntry.note("午餐", "饭", 12).withPhoto("a");
        log.record(first);
        log.record(entry("其他", 120, 4, 3, "", FoodGroup.FRUIT, 80));
        MealEnergy energy = new MealEnergy();
        energy.add("熟白米饭", 200, 0, 0, 0);
        energy.add("豆油", 10, 0, 0, 0);
        energy.add("自制酱", 5, 200, 3, 2);
        Map<FoodGroup, Integer> amounts = java.util.Collections.singletonMap(FoodGroup.GRAIN, 80);
        assertTrue(log.replaceEstimate(0, first, energy, amounts, "饭", "估算依据"), "写回照片估算");
        FoodLogEntry result = log.entries().get(0);
        assertTrue(result.kcal() == 358 && log.kcal() == 478 && result.epochMillis() == 12
                && result.mealSlot().equals("午餐") && result.photo().equals("a"), "本地折算，保留时间餐次");
        assertTrue(!log.replaceEstimate(0, first, energy, amounts, "饭", "重复"), "拒绝旧回调");
        assertTrue(log.replaceEstimate(0, result, energy, amounts, "饭", "重估")
                && log.entries().size() == 2 && log.kcal() == 478 && log.grams(FoodGroup.GRAIN) == 80, "重估不累加");
        result = log.entries().get(0);
        assertTrue(result.copyForMeal("早餐", 25).photo().isEmpty(), "快捷复制不能沿用照片");
        assertTrue(log.edit(0, result, "晚餐", "饭") && log.kcal() == 478
                && log.entries().get(0).photo().equals("a"), "调整餐次保留照片和估算");
        assertTrue(log.edit(0, log.entries().get(0), "晚餐", "饭", "b") && log.kcal() == 120
                && !log.entries().get(0).hasNutrition(), "换图清除旧估算");
        log.undo(0);
        assertTrue(log.kcal() == 120 && log.protein() == 4 && log.fiber() == 3, "撤销不多扣");
        for (double bad : new double[]{-1, 0, 50000, Double.NaN, Double.POSITIVE_INFINITY}) {
            try {
                new MealEnergy().add("米饭", bad, 120, 3, 1);
                throw new AssertionError("不合理分量应拒绝");
            } catch (IllegalArgumentException expected) { }
        }
    }

    private void textAndLabelEstimates() {
        MealEnergy label = new MealEnergy();
        label.addLabel("全脂牛奶", 250, "ml", 100, 284, "kJ", 3.4, null);
        assertTrue(label.kcal() == 170 && label.protein() == 9 && label.detail().contains("284 kJ")
                && !label.detail().contains("USDA"), "同名成品必须用标签并按毫升换算");
        DayFoodLog log = new DayFoodLog();
        FoodLogEntry milk = FoodLogEntry.note("早餐", "纯牛奶 250ml", 17);
        log.record(milk);
        Map<FoodGroup, Integer> amounts = java.util.Collections.singletonMap(FoodGroup.DAIRY, 250);
        assertTrue(milk.canEstimate() && log.replaceEstimate(0, milk, label, amounts, milk.label(), label.detail()),
                "文字记录可估算");
        FoodLogEntry next = log.entries().get(0);
        assertTrue(next.canEstimate() && next.epochMillis() == 17 && next.photo().isEmpty()
                && !log.hasUnestimatedMeals(), "保留原记录，允许重估");
        MealEnergy generic = new MealEnergy();
        generic.add("全脂牛奶", 250, 0, 0, 0);
        assertTrue(!log.replaceEstimate(0, milk, generic, amounts, milk.label(), "stale")
                && log.replaceEstimate(0, next, generic, amounts, milk.label(), generic.detail())
                && log.kcal() == 153 && log.grams(FoodGroup.DAIRY) == 250, "重估按差额更新");
        log.undo(0);
        assertTrue(!log.hasRecords(), "文字估算撤销后无残留");
        FoodLogEntry recipe = entry("早餐", 300, 10, 0, "recipe", FoodGroup.GRAIN, 50);
        log.record(recipe);
        assertTrue(!recipe.canEstimate() && !log.replaceEstimate(0, recipe, generic, amounts, milk.label(), "覆盖"),
                "原有食谱营养不由文字估算覆盖");

        MealDraft draft = new MealDraft();
        draft.setEstimate("牛奶", label, amounts, "配料表");
        FoodLogEntry saved = draft.toEntry("早餐", 25);
        assertTrue(saved.protein() == 9 && saved.estimateBasis().contains("配料表"), "快捷草稿保留标签依据");
        draft.clear();
        assertTrue(draft.isEmpty() && draft.toEntry("早餐", 26).estimateBasis().isEmpty(), "清空草稿不带入旧标签");
        MealEnergy snack = new MealEnergy();
        snack.addLabel("饼", 45, "g", 30, 120, "kcal", null, null);
        snack.addLabel("饮料", 330, "ml", 100, 0, "kJ", null, null);
        assertTrue(snack.kcal() == 180, "按每份折算，零热量标签有效");
        for (double bad : new double[]{-1, 0, Double.NaN, Double.POSITIVE_INFINITY}) {
            try {
                snack.addLabel("饼", 45, "g", bad, 120, "kcal", null, null);
                throw new AssertionError("无效标签基数应被拒绝");
            } catch (IllegalArgumentException expected) { }
        }
        assertTrue(snack.kcal() == 180, "无效标签不污染合计");
    }

    private void dayCountsAndZeroCalorieAliases() {
        DayFoodLog log = new DayFoodLog();
        FoodLogEntry unestimatedText = FoodLogEntry.note("早餐", "纯牛奶 250ml", 10L);
        FoodLogEntry unestimatedPhoto = FoodLogEntry.note("早餐", "西贝奶酪饼", 20L).withPhoto("p1.jpg");
        FoodLogEntry recipe = entry("鸡胸沙拉", 350, 30, 6, "chicken_salad", FoodGroup.ANIMAL, 120);
        log.record(unestimatedText);
        log.record(unestimatedPhoto);
        log.record(recipe);
        assertTrue(log.estimableCount() == 2 && log.unestimatedCount() == 2 && log.hasUnestimatedMeals(),
                "待估算与可估算计数应排除固定营养食谱");

        MealEnergy aliasMilk = new MealEnergy();
        aliasMilk.add("纯牛奶", 250, 0, 0, 0);
        assertTrue(aliasMilk.kcal() == 153 && aliasMilk.detail().contains("USDA 172217"),
                "纯牛奶应命中全脂牛奶 USDA 参考表");
        MealEnergy coffee = new MealEnergy();
        coffee.add("手冲咖啡", 250, 0, 0, 0);
        assertTrue(coffee.kcal() == 3 && coffee.detail().contains("USDA 171890"),
                "手冲咖啡应命中黑咖啡 USDA 参考表");
        MealEnergy zeroTea = new MealEnergy();
        zeroTea.add("自泡花茶", 300, 0, 0, 0);
        assertTrue(zeroTea.kcal() == 0, "表外零卡饮品不应抛出异常");

        Map<FoodGroup, Integer> dairy = java.util.Collections.singletonMap(FoodGroup.DAIRY, 250);
        assertTrue(log.replaceEstimate(0, unestimatedText, aliasMilk, dairy, "纯牛奶 250ml", aliasMilk.detail()),
                "更新第一笔估算");
        assertTrue(log.estimableCount() == 2 && log.unestimatedCount() == 1 && log.hasUnestimatedMeals(),
                "部分估算后剩余未估算应为 1");
        assertTrue(log.replaceEstimate(1, unestimatedPhoto, coffee,
                java.util.Collections.emptyMap(), "西贝奶酪饼", coffee.detail()), "更新第二笔估算");
        assertTrue(log.estimableCount() == 2 && log.unestimatedCount() == 0 && !log.hasUnestimatedMeals(),
                "全部估算后仍保留可重新估算计数");
    }

    private void batchReplaceIsOrderIndependentAfterManualEdit() {
        for (boolean reverse : new boolean[]{false, true}) {
            DayFoodLog log = new DayFoodLog();
            MealEnergy init = new MealEnergy();
            init.add("全脂牛奶", 100, 0, 0, 0);
            FoodLogEntry a = FoodLogEntry.note("早餐", "纯牛奶 100ml", 1L);
            FoodLogEntry b = FoodLogEntry.note("晚餐", "纯牛奶 100ml", 2L);
            log.record(a);
            log.record(b);
            Map<FoodGroup, Integer> d100 = java.util.Collections.singletonMap(FoodGroup.DAIRY, 100);
            log.replaceEstimate(0, a, init, d100, a.label(), init.detail());
            log.replaceEstimate(1, b, init, d100, b.label(), init.detail());
            log.setGrams(FoodGroup.DAIRY, 50); // 手动调低全天奶类至 50g
            FoodLogEntry curA = log.entries().get(0);
            FoodLogEntry curB = log.entries().get(1);
            MealEnergy e20 = new MealEnergy();
            e20.add("全脂牛奶", 20, 0, 0, 0);
            MealEnergy e180 = new MealEnergy();
            e180.add("全脂牛奶", 180, 0, 0, 0);
            DayFoodLog.EstimateUpdate uA = new DayFoodLog.EstimateUpdate(
                    0, curA, e20, java.util.Collections.singletonMap(FoodGroup.DAIRY, 20), curA.label(), e20.detail());
            DayFoodLog.EstimateUpdate uB = new DayFoodLog.EstimateUpdate(
                    1, curB, e180, java.util.Collections.singletonMap(FoodGroup.DAIRY, 180), curB.label(), e180.detail());
            java.util.List<DayFoodLog.EstimateUpdate> list = reverse
                    ? java.util.Arrays.asList(uB, uA) : java.util.Arrays.asList(uA, uB);
            assertTrue(log.replaceEstimates(list) == 2 && log.grams(FoodGroup.DAIRY) == 50,
                    "净变化为 0 的批量重估不得因处理顺序丢失手调克数，实际 " + log.grams(FoodGroup.DAIRY));
        }
    }

    private void backfillDateValidationAndTimestamps() {
        java.time.LocalDate today = java.time.LocalDate.of(2026, 12, 28);
        java.time.ZoneId zone = java.time.ZoneId.of("Asia/Shanghai");
        assertTrue(DayFoodLog.isValidDayKey("2026-12-28", today), "今天有效");
        assertTrue(DayFoodLog.isValidDayKey("2026-12-27", today), "昨天有效");
        assertTrue(DayFoodLog.isValidDayKey("2026-01-01", today), "当年更早日期有效");
        assertTrue(!DayFoodLog.isValidDayKey("2026-12-29", today), "未来日期必须拒绝");
        assertTrue(!DayFoodLog.isValidDayKey("1999-12-31", today), "2000 年之前日期应拒绝");
        assertTrue(!DayFoodLog.isValidDayKey("2026-2-5", today), "非标准 yyyy-MM-dd 格式应拒绝");
        assertTrue(!DayFoodLog.isValidDayKey("2026-02-30", today), "无效日历日期应拒绝");
        assertTrue(!DayFoodLog.isValidDayKey("", today) && !DayFoodLog.isValidDayKey(null, today), "空日期应拒绝");

        long now = today.atTime(9, 55).atZone(zone).toInstant().toEpochMilli();
        assertTrue(DayFoodLog.entryEpochMillis("2026-12-28", "早餐",
                java.util.Collections.<FoodLogEntry>emptyList(), today, now, zone) == now,
                "今日记录应使用当前时间戳");

        DayFoodLog yesterday = new DayFoodLog();
        long firstAt = DayFoodLog.entryEpochMillis("2026-12-27", "早餐", yesterday.entries(), today, now, zone);
        yesterday.record(FoodLogEntry.note("早餐", "豆浆 250ml", firstAt));
        long secondAt = DayFoodLog.entryEpochMillis("2026-12-27", "早餐", yesterday.entries(), today, now, zone);
        yesterday.record(FoodLogEntry.note("早餐", "包子 2 个", secondAt));
        long dinnerAt = DayFoodLog.entryEpochMillis("2026-12-27", "晚餐", yesterday.entries(), today, now, zone);
        assertTrue(firstAt < now && secondAt < now && dinnerAt < now, "补记时间戳必须早于今天");
        assertTrue(secondAt > firstAt && dinnerAt > secondAt, "同日多次补记应有不同且单调时间戳");
        java.time.LocalDate firstDate = java.time.Instant.ofEpochMilli(firstAt).atZone(zone).toLocalDate();
        java.time.LocalDate dinnerDate = java.time.Instant.ofEpochMilli(dinnerAt).atZone(zone).toLocalDate();
        assertTrue(java.time.LocalDate.of(2026, 12, 27).equals(firstDate)
                && java.time.LocalDate.of(2026, 12, 27).equals(dinnerDate), "补记时间戳应落在目标日期内");
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
