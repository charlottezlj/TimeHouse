package com.restartday.fitness.domain;

public final class MealPortionTest {
    public static void main(String[] args) {
        MealPortionTest test = new MealPortionTest();
        test.detectsPortionEvidence();
        test.matchesEquivalentUnitsAndFraming();
        test.rejectsMissingInventedTruncatedOrLabelBasisPortions();
        test.parsesExactMeasures();
        System.out.println("MealPortionTest: all tests passed");
    }

    private void detectsPortionEvidence() {
        assertTrue(MealPortion.hasPortion("纯牛奶 250ml"), "250ml");
        assertTrue(MealPortion.hasPortion("纯牛奶 250 mL"), "250 mL");
        assertTrue(MealPortion.hasPortion("纯牛奶 250毫升"), "250毫升");
        assertTrue(MealPortion.hasPortion("半碗米饭"), "半碗");
        assertTrue(MealPortion.hasPortion("一大杯茶"), "一大杯");
        assertTrue(MealPortion.hasPortion("大杯拿铁"), "大杯");
        assertTrue(MealPortion.hasPortion("1/2个苹果"), "分数份量");
        assertTrue(MealPortion.hasPortion("全麦面包 2片"), "2片");
        assertTrue(MealPortion.hasPortion("2瓶 每瓶250ml"), "含食用瓶数时仍有效");
        assertTrue(!MealPortion.hasPortion("纯牛奶"), "无份量纯牛奶");
        assertTrue(!MealPortion.hasPortion("少量牛奶"), "模糊少量");
        assertTrue(!MealPortion.hasPortion("烤羊腿"), "无份量烤羊腿");
        assertTrue(!MealPortion.hasPortion("1latte"), "英文单词不误判为升");
        assertTrue(!MealPortion.hasPortion("纯牛奶 每100ml 61千卡"), "标签每100ml基数不是食用份量");
        assertTrue(!MealPortion.hasPortion("饼干 每份35g"), "标签每份基数不是食用份量");
        assertTrue(!MealPortion.hasPortion("可乐 200kJ/100ml"), "斜杠每100ml基数不是食用份量");
        assertTrue(!MealPortion.hasPortion("0克糖可乐"), "零克糖声明不是食用份量");
        assertTrue(!MealPortion.hasPortion("零克脂肪酸奶"), "零克脂肪声明不是食用份量");
    }

    private void matchesEquivalentUnitsAndFraming() {
        assertTrue(MealPortion.groundedIn("纯牛奶 250ml", "250ml"), "精确匹配");
        assertTrue(MealPortion.groundedIn("纯牛奶 250ml", "250 ml"), "带空格匹配");
        assertTrue(MealPortion.groundedIn("纯牛奶 250ml", "250毫升"), "ml 与毫升等价");
        assertTrue(MealPortion.groundedIn("纯牛奶 250ml", "250cc"), "ml 与 cc 等价");
        assertTrue(MealPortion.groundedIn("纯牛奶 250ml", "0.25L"), "ml 与 L 等价");
        assertTrue(MealPortion.groundedIn("纯牛奶 250ml", "约250ml"), "带约字匹配");
        assertTrue(MealPortion.groundedIn("纯牛奶 250ml", "250ml 纯牛奶"), "语序颠倒匹配");
        assertTrue(MealPortion.groundedIn("纯牛奶 250ml", "250g"), "同数值 ml/g 等价");
        assertTrue(MealPortion.groundedIn("纯牛奶 250ml", "250.0ml"), "小数零尾匹配");
        assertTrue(MealPortion.groundedIn("水煮蛋 2个", "两个"), "阿拉伯数字与中文数字等价");
        assertTrue(MealPortion.groundedIn("星巴克拿铁 350ml", "350毫升"), "商品名中的克不受影响");
    }

    private void rejectsMissingInventedTruncatedOrLabelBasisPortions() {
        assertTrue(!MealPortion.groundedIn("纯牛奶", "250ml"), "原文无份量不得通过");
        assertTrue(!MealPortion.groundedIn("午餐备注 测试牌纯牛奶 250mL", "一大杯"), "拒绝模型编造一大杯");
        assertTrue(!MealPortion.groundedIn("纯牛奶 250ml", "50ml"), "拒绝截取后缀数字 50ml");
        assertTrue(!MealPortion.groundedIn("1/2个苹果", "2个"), "拒绝截断分数 1/2 为 2");
        assertTrue(!MealPortion.groundedIn("纯牛奶 250ml", "250ml×3盒"), "拒绝模型追加倍数与盒数");
        assertTrue(!MealPortion.groundedIn("纯牛奶 250ml", "250ml（1盒）"), "拒绝未出现的额外容器量词");
        assertTrue(!MealPortion.groundedIn("纯牛奶 250ml", "500ml"), "拒绝模型篡改数值");
        assertTrue(!MealPortion.groundedIn("纯牛奶 250ml", "一盒"), "拒绝无依据的单位");
        assertTrue(!MealPortion.groundedIn("纯牛奶 每100ml 61千卡", "100ml"), "拒绝标签基数冒充食用份量");
        assertTrue(!MealPortion.groundedIn("0克糖可乐", "330ml"), "拒绝零糖声明冒充份量");
        assertTrue(!MealPortion.groundedIn("纯牛奶 250ml", ""), "空份量不直接通过 groundedIn");
    }

    private void parsesExactMeasures() {
        MealPortion.Measure ml = MealPortion.exactMeasure("250 毫升");
        assertTrue(ml != null && ml.amount == 250.0 && "ml".equals(ml.unit), "解析 250 毫升");
        MealPortion.Measure liter = MealPortion.exactMeasure("0.25L");
        assertTrue(liter != null && liter.amount == 250.0 && "ml".equals(liter.unit), "解析 0.25L");
        MealPortion.Measure kg = MealPortion.exactMeasure("0.5千克");
        assertTrue(kg != null && kg.amount == 500.0 && "g".equals(kg.unit), "解析 0.5 千克");
        MealPortion.Measure single = MealPortion.singleMeasure("约 250 毫升");
        assertTrue(single != null && single.amount == 250.0 && "ml".equals(single.unit), "提取单份量精确数值");
        assertTrue(MealPortion.exactMeasure("半碗") == null, "非 g/ml 返回 null");
        assertTrue(MealPortion.singleMeasure("250ml 和 100g") == null, "多份量返回 null");
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
