package com.restartday.fitness.domain;

import java.util.LinkedHashMap;
import java.util.Map;

/** Weigh generic foods in grams. Scale product labels in their original unit. */
public final class MealEnergy {
    // USDA FoodData Central SR Legacy, April 2018. FDC id, nutrients 1008, 1003, 1079.
    // https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_sr_legacy_food_csv_2018-04.zip
    private static final Map<String, Reference> TABLE = new LinkedHashMap<>();
    private static final Map<String, String> ALIASES = new LinkedHashMap<>();
    private static final class Reference {
        final int id;
        final double kcal, protein, fiber;
        Reference(int id, double kcal, double protein, double fiber) {
            this.id = id;
            this.kcal = kcal;
            this.protein = protein;
            this.fiber = fiber;
        }
    }

    private static void ref(String name, int id, double kcal, double protein, double fiber) {
        TABLE.put(name, new Reference(id, kcal, protein, fiber));
    }

    static {
        ref("熟白米饭", 168935, 130, 2.69, 0.4);
        ref("熟鸡蛋面", 169762, 138, 4.54, 1.2);
        ref("白面包", 174924, 266, 8.85, 2.7);
        ref("干燕麦片", 173904, 379, 13.15, 10.1);
        ref("水煮土豆", 170438, 87, 1.87, 1.8);
        ref("水煮蛋", 173424, 155, 12.58, 0);
        ref("烤去皮鸡胸", 171477, 165, 31.02, 0);
        ref("烤羊腿肥瘦", 172548, 217, 26.73, 0);
        ref("烤羊腿瘦肉", 172487, 180, 28.17, 0);
        ref("烤猪里脊瘦肉", 168250, 143, 26.17, 0);
        ref("熟三文鱼", 175168, 206, 22.1, 0);
        ref("水煮虾仁", 171971, 119, 22.78, 0);
        ref("硬豆腐", 172475, 144, 17.27, 2.3);
        ref("生大白菜", 169979, 16, 1.2, 1.2);
        ref("生小白菜", 170390, 13, 1.5, 1);
        ref("生西兰花", 170379, 34, 2.82, 2.6);
        ref("生番茄", 170457, 18, 0.88, 1.2);
        ref("带皮苹果", 171688, 52, 0.26, 2.4);
        ref("香蕉", 173944, 89, 1.09, 2.6);
        ref("全脂牛奶", 172217, 61, 3.15, 0);
        ref("全脂原味酸奶", 171284, 61, 3.47, 0);
        ref("黑咖啡", 171890, 1, 0.12, 0);
        ref("无糖红茶", 173227, 1, 0, 0);
        ref("水", 173647, 0, 0, 0);
        ref("白糖", 169655, 387, 0, 0);
        ref("豆油", 171411, 884, 0, 0);

        ALIASES.put("纯牛奶", "全脂牛奶");
        ALIASES.put("牛奶", "全脂牛奶");
        ALIASES.put("鲜牛奶", "全脂牛奶");
        ALIASES.put("纯鲜牛奶", "全脂牛奶");
        ALIASES.put("原味酸奶", "全脂原味酸奶");
        ALIASES.put("手冲咖啡", "黑咖啡");
        ALIASES.put("美式咖啡", "黑咖啡");
        ALIASES.put("美式", "黑咖啡");
        ALIASES.put("冰美式", "黑咖啡");
        ALIASES.put("热美式", "黑咖啡");
        ALIASES.put("清咖", "黑咖啡");
        ALIASES.put("黑咖", "黑咖啡");
        ALIASES.put("浓缩咖啡", "黑咖啡");
        ALIASES.put("意式浓缩", "黑咖啡");
        ALIASES.put("胶囊咖啡", "黑咖啡");
        ALIASES.put("咖啡液", "黑咖啡");
        ALIASES.put("白米饭", "熟白米饭");
        ALIASES.put("米饭", "熟白米饭");
        ALIASES.put("煮鸡蛋", "水煮蛋");
        ALIASES.put("白煮蛋", "水煮蛋");
        ALIASES.put("水煮鸡蛋", "水煮蛋");
        ALIASES.put("白开水", "水");
        ALIASES.put("纯水", "水");
        ALIASES.put("矿泉水", "水");
        ALIASES.put("无糖茶", "无糖红茶");
        ALIASES.put("无糖绿茶", "无糖红茶");
        ALIASES.put("无糖乌龙茶", "无糖红茶");
    }

    private double kcal, protein, fiber, weight;
    private final StringBuilder detail = new StringBuilder();

    public static String foods() { return String.join("、", TABLE.keySet()); }

    public static String resolveKnown(String name) {
        if (name == null) return null;
        String clean = name.trim();
        if (TABLE.containsKey(clean)) return clean;
        return ALIASES.get(clean);
    }

    public static boolean known(String name) { return resolveKnown(name) != null; }

    public void add(String name, double grams, double kcal100, double protein100, double fiber100) {
        String key = resolveKnown(name);
        Reference ref = key == null ? null : TABLE.get(key);
        if (ref == null) {
            if (!(kcal100 >= 0 && kcal100 <= 900 && protein100 >= 0 && fiber100 >= 0
                    && protein100 + fiber100 <= 100 && protein100 * 3 <= kcal100 + 1)) {
                throw new IllegalArgumentException("Invalid nutrient density");
            }
            ref = new Reference(0, kcal100, protein100, fiber100);
        }
        String label = key == null ? name : key;
        accumulate(label, grams, grams / 100, ref.kcal, ref.protein, ref.fiber);
        detail.append(label).append("  ").append(format(grams)).append(" g × ").append(format(ref.kcal))
                .append(" kcal/100 g").append(ref.id == 0 ? "（AI 估值）" : "（USDA " + ref.id + "）").append("\n");
    }

    // A product named e.g. 全脂牛奶 must never be replaced by TABLE's generic value.
    public void addLabel(String name, double amount, String unit, double per, double energy,
            String energyUnit, Double protein, Double fiber) {
        if (!("g".equals(unit) || "ml".equals(unit)) || !(per > 0 && per <= 5000)
                || !("kJ".equals(energyUnit) || "kcal".equals(energyUnit))) {
            throw new IllegalArgumentException("Invalid label units");
        }
        double calories = "kJ".equals(energyUnit) ? energy / 4.184 : energy;
        double p = protein == null ? 0 : protein, f = fiber == null ? 0 : fiber;
        if (!(calories >= 0 && calories <= 9.1 * per && p >= 0 && f >= 0 && p + f <= per
                && p * 3 <= calories + 1)) throw new IllegalArgumentException("Invalid label nutrients");
        accumulate(name, amount, amount / per, calories, p, f);
        detail.append(name).append("  ").append(format(amount)).append(" ").append(unit)
                .append(" × ").append(format(energy)).append(" ").append(energyUnit)
                .append(" / ").append(format(per)).append(" ").append(unit)
                .append(" ≈ ").append(Math.round(calories * amount / per)).append(" kcal\n");
        if (protein == null || fiber == null) {
            detail.append(protein == null ? (fiber == null ? "蛋白质、纤维" : "蛋白质") : "纤维")
                    .append("未标明，未计入\n");
        }
    }

    private static String format(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }

    private void accumulate(String name, double amount, double factor, double calories, double p, double f) {
        if (name.trim().isEmpty() || name.length() > 100 || !(amount > 0 && weight + amount <= 5000)
                || !(kcal + factor * calories <= 10000)) throw new IllegalArgumentException("Invalid portion");
        weight += amount;
        kcal += factor * calories;
        protein += factor * p;
        fiber += factor * f;
    }

    /** Only for rough plausibility checks against the food groups, never for unit conversion. */
    public double portionSize() { return weight; }
    public int kcal() { return (int) Math.round(kcal); }
    public int protein() { return (int) Math.round(protein); }
    public int fiber() { return (int) Math.round(fiber); }
    public String detail() { return detail.toString(); }
}
