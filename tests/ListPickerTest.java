package studio.leaf.reader;

import java.util.*;

/** JVM unit checks for ListPicker data, merge, rename, filter, color, and active-mark helpers. */
public final class ListPickerTest {
    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    public static void main(String[] args) {
        // 1. splitTerms & joinTerms (Chinese/English commas, trim, dedup)
        List<String> terms = ListPicker.splitTerms(" 课业， 生活 , 课业 , , 保研 ");
        check(terms.equals(Arrays.asList("课业", "生活", "保研")), "splitTerms dedup: " + terms);
        check("课业,生活,保研".equals(ListPicker.joinTerms(terms)), "joinTerms");

        // 2. renameTerm (rename, merge duplicate, delete)
        check("学习,生活".equals(ListPicker.renameTerm("课业，生活", "课业", "学习")), "renameTerm basic");
        check("生活".equals(ListPicker.renameTerm("课业,生活", "课业", "生活")), "renameTerm merge dup");
        check("生活".equals(ListPicker.renameTerm("课业,生活", "课业", "")), "renameTerm delete");
        check("".equals(ListPicker.renameTerm("课业", "课业", "")), "renameTerm delete sole");

        // 3. custom list & colors JSON roundtrip
        String enc = ListPicker.encodeList(Arrays.asList("课业", "生活", "课业", " "));
        check(ListPicker.parseList(enc).equals(Arrays.asList("课业", "生活")), "list roundtrip");
        Map<String, Integer> colors = new HashMap<>();
        colors.put("课业", 0);
        colors.put("效率", 4);
        Map<String, Integer> parsedColors = ListPicker.parseColors(ListPicker.encodeColors(colors));
        check(Integer.valueOf(0).equals(parsedColors.get("课业")), "color 0");
        check(Integer.valueOf(4).equals(parsedColors.get("效率")), "color 4");
        check(ListPicker.colorFor("效率", parsedColors, 0) == ListPicker.PALETTE[4], "override color");
        check(ListPicker.colorFor("其他", parsedColors, 3) == ListPicker.PALETTE[3], "fallback color");

        // 4. mergeCounts preserves 0-count custom entries in order & sorts extra article terms by count desc
        Map<String, Integer> fromArticles = new HashMap<>();
        fromArticles.put("保研", 10);
        fromArticles.put("课业", 4);
        fromArticles.put("比赛", 5);
        LinkedHashMap<String, Integer> merged = ListPicker.mergeCounts(fromArticles, Arrays.asList("课业", "生活"));
        List<String> keys = new ArrayList<>(merged.keySet());
        check(keys.equals(Arrays.asList("课业", "生活", "保研", "比赛")), "mergeCounts order: " + keys);
        check(merged.get("生活") == 0 && merged.get("课业") == 4 && merged.get("保研") == 10, "mergeCounts values");

        // 5. matchesQuery case-insensitive
        check(ListPicker.matchesQuery("知乎收藏", ""), "empty query");
        check(ListPicker.matchesQuery("知乎收藏", "知乎"), "zh query");
        check(ListPicker.matchesQuery("AlphaNote", "alphan"), "case-insensitive query");
        check(!ListPicker.matchesQuery("保研", "生活"), "non-match query");

        // 6. hasActiveMarks ignores empty and tombstone-only arrays
        check(!ListPicker.hasActiveMarks(""), "empty marks");
        check(!ListPicker.hasActiveMarks("[]"), "empty array marks");
        check(!ListPicker.hasActiveMarks("[{\"text\":\"a\",\"deleted\":true}]"), "tombstone only");
        check(ListPicker.hasActiveMarks("[{\"text\":\"a\",\"deleted\":true},{\"text\":\"b\"}]"), "mixed active");

        System.out.println("PASS ListPickerTest (18 checks)");
    }
}
