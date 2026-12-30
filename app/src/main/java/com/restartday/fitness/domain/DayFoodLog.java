package com.restartday.fitness.domain;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 一天的饮食记录：宝塔各类克数 + 已记录食谱的宏量估算 + 饮水，
 * 外加一份「今天记入了哪几笔」的历史，用于撤销点错的那一笔。
 *
 * <p>两种写法分得很清楚：
 * <ul>
 *   <li>{@link #record} —— 一次性确认记入（食谱 / 记一餐），增量进历史，可 {@link #undo}；</li>
 *   <li>{@link #setGrams}、{@link #addGrams}、{@link #addWaterMl} —— 手动微调，
 *       本身就能改回去，不进历史，否则历史会被 ± 按钮刷屏。</li>
 * </ul>
 *
 * <p>所有累计量都夹在 0 以上：撤销时用户可能已经手动把某类改小了，
 * 这时按增量减会减成负数，负的克数和热量对用户没有任何意义。
 */
public final class DayFoodLog {

    /** 一天最多留多少笔可撤销记录：正常一天 3-8 笔，留 30 笔够用又不会撑大存档。 */
    public static final int MAX_ENTRIES = 30;

    private final int[] groups = new int[FoodGroup.values().length];
    private int kcal;
    private int protein;
    private int fiber;
    private int waterMl;
    private final List<String> recipeIds = new ArrayList<String>();
    private final List<FoodLogEntry> entries = new ArrayList<FoodLogEntry>();

    public int grams(FoodGroup group) {
        return groups[group.ordinal()];
    }

    /** 直接设为精确克数（点数字输入用）。 */
    public void setGrams(FoodGroup group, int value) {
        groups[group.ordinal()] = Math.max(0, value);
    }

    /** 加减克数（± 按钮用），减到 0 为止。 */
    public void addGrams(FoodGroup group, int delta) {
        setGrams(group, groups[group.ordinal()] + delta);
    }

    /** 按 {@link FoodGroup#ordinal()} 排列的克数快照，给 {@link RecipeScorer} 打分用。 */
    public int[] gramsByGroup() {
        return groups.clone();
    }

    public int kcal() {
        return kcal;
    }

    public int protein() {
        return protein;
    }

    public int fiber() {
        return fiber;
    }

    public int waterMl() {
        return waterMl;
    }

    /** 直接设为精确毫升数（点饮水数字输入用）。 */
    public void setWaterMl(int ml) {
        waterMl = Math.max(0, ml);
    }

    public void addWaterMl(int ml) {
        setWaterMl(waterMl + ml);
    }

    /** 今天记入过的内置食谱 id（同一份吃两次会出现两次）。 */
    public List<String> recipeIds() {
        return Collections.unmodifiableList(recipeIds);
    }

    /** 今天的记入历史，按记入先后排列。 */
    public List<FoodLogEntry> entries() {
        return Collections.unmodifiableList(entries);
    }

    public boolean hasRecords() {
        if (!entries.isEmpty() || !recipeIds.isEmpty()
                || kcal > 0 || protein > 0 || fiber > 0 || waterMl > 0) return true;
        for (int grams : groups) if (grams > 0) return true;
        return false;
    }

    public boolean hasUnestimatedMeals() {
        return unestimatedCount() > 0;
    }

    public int estimableCount() {
        int count = 0;
        for (FoodLogEntry entry : entries) if (entry.canEstimate()) count++;
        return count;
    }

    public int unestimatedCount() {
        int count = 0;
        for (FoodLogEntry entry : entries) if (entry.canEstimate() && !entry.hasNutrition()) count++;
        return count;
    }

    /** 仅调整餐次时保留原增量，更换食物则移除该笔旧估算并按文字记录保存。 */
    public boolean edit(int index, FoodLogEntry expected, String slot, String label) {
        return edit(index, expected, slot, label, expected.photo());
    }

    public boolean edit(int index, FoodLogEntry expected, String slot, String label, String photo) {
        if (index < 0 || index >= entries.size() || entries.get(index) != expected
                || label == null || label.trim().isEmpty()) return false;
        String safePhoto = photo == null ? "" : photo;
        String name = label.trim();
        boolean changedPhotoEstimate = !expected.estimateBasis().isEmpty() && !safePhoto.equals(expected.photo());
        if (name.equals(expected.label()) && !changedPhotoEstimate) {
            entries.set(index, expected.copyForMeal(slot, expected.epochMillis()).withPhoto(safePhoto));
        } else {
            undo(index);
            entries.add(index, FoodLogEntry.note(slot, name, expected.epochMillis()).withPhoto(safePhoto));
        }
        return true;
    }

    public static final class EstimateUpdate {
        public final int index;
        public final FoodLogEntry expected;
        public final MealEnergy energy;
        public final Map<FoodGroup, Integer> amounts;
        public final String name;
        public final String basis;

        public EstimateUpdate(int index, FoodLogEntry expected, MealEnergy energy,
                Map<FoodGroup, Integer> amounts, String name, String basis) {
            this.index = index;
            this.expected = expected;
            this.energy = energy;
            this.amounts = amounts;
            this.name = name;
            this.basis = basis;
        }
    }

    public boolean replaceEstimate(int index, FoodLogEntry expected, MealEnergy energy,
            Map<FoodGroup, Integer> amounts, String name, String basis) {
        return replaceEstimates(Collections.singletonList(
                new EstimateUpdate(index, expected, energy, amounts, name, basis))) == 1;
    }

    /** 批量写回时汇总所有有效餐食的净差额后统一更新合计，避免中间负数截断依赖顺序。 */
    public int replaceEstimates(List<EstimateUpdate> updates) {
        if (updates == null || updates.isEmpty()) return 0;
        List<EstimateUpdate> valid = new ArrayList<EstimateUpdate>();
        boolean[] seen = new boolean[entries.size()];
        for (EstimateUpdate u : updates) {
            if (u == null || u.index < 0 || u.index >= entries.size() || seen[u.index]) continue;
            if (entries.get(u.index) != u.expected || !u.expected.canEstimate()
                    || u.energy == null || u.energy.detail().isEmpty()
                    || u.basis == null || u.basis.isEmpty()) continue;
            seen[u.index] = true;
            valid.add(u);
        }
        if (valid.isEmpty()) return 0;
        int deltaKcal = 0, deltaProtein = 0, deltaFiber = 0;
        int[] deltaGroups = new int[FoodGroup.values().length];
        for (EstimateUpdate u : valid) {
            FoodLogEntry updated = new FoodLogEntry(u.name, u.energy.kcal(), u.energy.protein(), u.energy.fiber(),
                    u.amounts, u.expected.recipeId(), u.expected.epochMillis(), u.expected.mealSlot(),
                    u.expected.photo(), u.basis);
            deltaKcal += updated.kcal() - u.expected.kcal();
            deltaProtein += updated.protein() - u.expected.protein();
            deltaFiber += updated.fiber() - u.expected.fiber();
            for (FoodGroup group : FoodGroup.values()) {
                deltaGroups[group.ordinal()] += updated.grams().getOrDefault(group, 0)
                        - u.expected.grams().getOrDefault(group, 0);
            }
            entries.set(u.index, updated);
        }
        kcal = Math.max(0, kcal + deltaKcal);
        protein = Math.max(0, protein + deltaProtein);
        fiber = Math.max(0, fiber + deltaFiber);
        for (FoodGroup group : FoodGroup.values()) {
            addGrams(group, deltaGroups[group.ordinal()]);
        }
        return valid.size();
    }

    /**
     * 确认记入一笔：累加到当日总量，并留一份增量以便修改和删除。
     * 达到 {@link #MAX_ENTRIES} 上限时拒绝新增，不静默淘汰已有记录。
     */
    public boolean record(FoodLogEntry entry) {
        if (entry == null || entries.size() >= MAX_ENTRIES) {
            return false;
        }
        kcal += entry.kcal();
        protein += entry.protein();
        fiber += entry.fiber();
        for (Map.Entry<FoodGroup, Integer> part : entry.grams().entrySet()) {
            addGrams(part.getKey(), part.getValue());
        }
        if (entry.recipeId().length() > 0) {
            recipeIds.add(entry.recipeId());
        }
        entries.add(entry);
        return true;
    }

    /**
     * 撤销第 index 笔记录：把它的增量从当日总量里减回去（不减到负数），
     * 并从历史和已吃食谱里移除。
     *
     * @return 被撤销的那笔；下标越界返回 null
     */
    public FoodLogEntry undo(int index) {
        if (index < 0 || index >= entries.size()) {
            return null;
        }
        FoodLogEntry entry = entries.remove(index);
        kcal = Math.max(0, kcal - entry.kcal());
        protein = Math.max(0, protein - entry.protein());
        fiber = Math.max(0, fiber - entry.fiber());
        for (Map.Entry<FoodGroup, Integer> part : entry.grams().entrySet()) {
            addGrams(part.getKey(), -part.getValue());
        }
        if (entry.recipeId().length() > 0) {
            recipeIds.remove(entry.recipeId());   // 只移除一次出现，吃两份撤一份仍留一份
        }
        return entry;
    }

    /** 从存档恢复当日总量（不产生历史，历史用 {@link #restoreEntry} 逐条放回）。 */
    public void restoreTotals(int kcal, int protein, int fiber, int waterMl) {
        this.kcal = Math.max(0, kcal);
        this.protein = Math.max(0, protein);
        this.fiber = Math.max(0, fiber);
        this.waterMl = Math.max(0, waterMl);
    }

    /** 从存档恢复一条已吃食谱 id（总量已在 {@link #restoreTotals} 里，不再累加）。 */
    public void restoreRecipeId(String id) {
        if (id != null && id.length() > 0) {
            recipeIds.add(id);
        }
    }

    /** 校验可记餐的日期键（yyyy-MM-dd，不能晚于今天，也不能早于 2000 年）。 */
    public static boolean isValidDayKey(String dayKey, LocalDate today) {
        if (dayKey == null || today == null || dayKey.length() != 10) return false;
        try {
            LocalDate parsed = LocalDate.parse(dayKey);
            return parsed.toString().equals(dayKey)
                    && parsed.getYear() >= 2000
                    && !parsed.isAfter(today);
        } catch (DateTimeParseException invalid) {
            return false;
        }
    }

    /** 为当日或补记的历史日期生成唯一时间戳；补记落在目标日期对应餐次时段，避免把旧餐排到「最近一餐」前面。 */
    public static long entryEpochMillis(String dayKey, String mealSlot, List<FoodLogEntry> existing,
            LocalDate today, long nowMillis, ZoneId zone) {
        if (today != null && today.toString().equals(dayKey)) {
            return nowMillis;
        }
        LocalDate date = LocalDate.parse(dayKey);
        LocalTime baseTime;
        if ("早餐".equals(mealSlot)) {
            baseTime = LocalTime.of(8, 0);
        } else if ("午餐".equals(mealSlot)) {
            baseTime = LocalTime.of(12, 30);
        } else if ("加餐".equals(mealSlot)) {
            baseTime = LocalTime.of(15, 30);
        } else if ("晚餐".equals(mealSlot)) {
            baseTime = LocalTime.of(19, 0);
        } else {
            baseTime = LocalTime.of(12, 0);
        }
        ZoneId safeZone = zone == null ? ZoneId.systemDefault() : zone;
        long candidate = date.atTime(baseTime).atZone(safeZone).toInstant().toEpochMilli();
        long dayEnd = date.plusDays(1).atStartOfDay(safeZone).toInstant().toEpochMilli() - 1000L;
        while (hasEpoch(existing, candidate) && candidate + 60_000L <= dayEnd) {
            candidate += 60_000L;
        }
        while (hasEpoch(existing, candidate) && candidate + 1_000L <= dayEnd) {
            candidate += 1_000L;
        }
        return candidate;
    }

    private static boolean hasEpoch(List<FoodLogEntry> existing, long epochMillis) {
        if (existing == null) return false;
        for (FoodLogEntry entry : existing) {
            if (entry != null && entry.epochMillis() == epochMillis) return true;
        }
        return false;
    }

    /** 从存档恢复一笔历史（只放回历史，不重复累加总量）。 */
    public void restoreEntry(FoodLogEntry entry) {
        if (entry != null && entries.size() < MAX_ENTRIES) {
            entries.add(entry);
        }
    }
}
