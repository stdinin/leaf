package studio.leaf.reader;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.*;

public final class SearchAndExportTest {
    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    private static void checkEq(Object expected, Object actual, String msg) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(msg + "\n  expected: " + expected + "\n  actual:   " + actual);
        }
    }

    private static void writeUtf8(File file, String content) throws IOException {
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    public static void main(String[] args) throws Exception {
        testSearch();
        testShelfIndex();
        testMarkdownExport();
        System.out.println("ALL SearchAndExportTest PASSED");
    }

    private static void testSearch() {
        checkEq(Collections.emptyList(), Search.terms(null), "null query");
        checkEq(Collections.emptyList(), Search.terms("   \t\n "), "blank query");
        checkEq(Arrays.asList("java", "量子", "java8", "a"),
            Search.terms("  Java   量子\tJAVA8\njava  a "), "terms normalize and dedupe");

        List<String> multi = Search.terms("量子 Computing 算");
        check(Search.matchesAll("本文介绍 Quantum Computing 与量子计算", multi), "AND match mixed zh/en");
        check(!Search.matchesAll("本文只有量子计算", multi), "AND fails when one term missing");
        check(Search.matchesAll("anything", Collections.<String>emptyList()), "empty terms match all");
        check(!Search.matchesAll(null, multi), "null haystack fails non-empty terms");

        check(!Search.buildFtsQuery(Search.terms("量子 Computing")).isEmpty(), "fts query built for >=2 char tokens");
        checkEq("", Search.buildFtsQuery(Search.terms("a 标")), "single-char tokens skip fts query");
        check(Search.buildFtsQuery(Search.terms("abcdefghijklmnop qrstuvwxyz")).split(" ").length <= 12, "fts capped at 12");

        // Short text: no ellipsis
        checkEq("短文本测试", Search.snippet("<p>短文本测试</p>", "文本", 40), "short snippet has no ellipsis");

        // Middle hit: both ellipses, contains keyword
        String longText = "<p>开头是一段非常长的背景介绍说明文字，用于拉远距离，确保前面会被截断。</p>"
            + "<p>这里出现关键概念 <strong>Transformer &amp; Attention</strong> 架构详解。</p>"
            + "<p>后面还有大量关于训练细节与推理优化的补充材料，确保末尾也会被截断。</p>";
        String mid = Search.snippet(longText, "attention transformer", 36);
        check(mid.startsWith("…") && mid.endsWith("…"), "middle snippet has both ellipses: " + mid);
        check(mid.toLowerCase(Locale.ROOT).contains("transformer"), "middle snippet hits earliest token: " + mid);
        check(mid.contains("&"), "html entity decoded in snippet: " + mid);
        check(!mid.contains("<strong>"), "html tags stripped in snippet: " + mid);

        // Start hit: trailing ellipsis only
        String head = Search.snippet("Alpha beta gamma delta epsilon zeta eta theta iota kappa", "alpha", 20);
        check(!head.startsWith("…") && head.endsWith("…"), "start hit trailing ellipsis only: " + head);
        check(head.startsWith("Alpha"), "start hit begins with text: " + head);

        // End hit: leading ellipsis only
        String tail = Search.snippet("one two three four five six seven eight nine targetword", "targetword", 20);
        check(tail.startsWith("…") && !tail.endsWith("…"), "end hit leading ellipsis only: " + tail);
        check(tail.contains("targetword"), "end hit contains match: " + tail);

        // No match fallback
        String noHit = Search.snippet("abcdef ghijkl mnopqr stuvwx yz1234", "zzz", 15);
        check(!noHit.startsWith("…") && noHit.endsWith("…"), "no-hit falls back to prefix: " + noHit);

        // Plain text math comparison not eaten as HTML tag
        String mathPlain = "Check condition a < b && c > d when running filter";
        checkEq(mathPlain, Search.snippet(mathPlain, "condition", 100), "plain text < > preserved");

        // Surrogate pair safety
        String emojis = "前缀文字😀😀😀😀😀😀😀😀目标词😀😀😀😀😀😀😀😀后缀文字";
        String emojiSnip = Search.snippet(emojis, "目标词", 12);
        check(emojiSnip.contains("目标词"), "emoji snippet keeps keyword");
        for (int i = 0; i < emojiSnip.length(); i++) {
            char c = emojiSnip.charAt(i);
            if (Character.isHighSurrogate(c)) {
                check(i + 1 < emojiSnip.length() && Character.isLowSurrogate(emojiSnip.charAt(i + 1)), "no orphan high surrogate");
                i++;
            } else {
                check(!Character.isLowSurrogate(c), "no orphan low surrogate");
            }
        }
        System.out.println("PASS Search multi-keyword, FTS query, and snippet");
    }

    private static void testShelfIndex() throws Exception {
        File root = Files.createTempDirectory("leaf-shelf-index-test").toFile();
        try {
            File shelf = new File(root, "articles");
            check(shelf.mkdir(), "create shelf");
            File art = new File(shelf, "1001");
            check(art.mkdir(), "create article dir");
            File trash = new File(shelf, "trash-2002");
            check(trash.mkdir(), "create trash dir");

            // Fallback to legacy when state.json absent
            checkEq("legacy-marks", ShelfIndex.readState(shelf, "marks", "1001", "legacy-marks"), "fallback when missing");
            checkEq("legacy-tag", ShelfIndex.readState(shelf, "tag", "1001", "legacy-tag"), "non-heavy always fallback");
            check(!ShelfIndex.writeState(shelf, "tag", "1001", "x"), "reject non-heavy write");
            check(!ShelfIndex.writeState(shelf, "marks", "9999", "[]"), "reject missing article dir");
            check(!ShelfIndex.writeState(shelf, "marks", "../1001", "[]"), "reject path traversal id");

            // Atomic write round-trip preserving sibling fields
            String marksJson = "[{\"text\":\"摘录\",\"memo\":\"笔记\"}]";
            String outlineJson = "{\"items\":[{\"t\":\"一\"}]}";
            String spotJson = "{\"i\":3,\"fraction\":0.25}";
            check(ShelfIndex.writeState(shelf, "marks", "1001", marksJson), "write marks");
            check(ShelfIndex.writeState(shelf, "outline", "1001", outlineJson), "write outline");
            check(ShelfIndex.writeState(shelf, "spot", "1001", spotJson), "write spot");

            checkEq(marksJson, ShelfIndex.readState(shelf, "marks", "1001", "old"), "read marks from state.json");
            checkEq(outlineJson, ShelfIndex.readState(shelf, "outline", "1001", "old"), "read outline from state.json");
            checkEq(spotJson, ShelfIndex.readState(shelf, "spot", "1001", "old"), "read spot from state.json");

            // mergeStateInto for backup compatibility
            JSONObject backupProps = new JSONObject().put("tag", "技术").put("star", true).put("marks", "stale-prefs-marks");
            ShelfIndex.mergeStateInto(shelf, "1001", backupProps);
            checkEq(marksJson, backupProps.getString("marks"), "state.json overrides stale prefs marks");
            checkEq(outlineJson, backupProps.getString("outline"), "outline merged for backup");
            checkEq(spotJson, backupProps.getString("spot"), "spot merged for backup");
            checkEq("技术", backupProps.getString("tag"), "non-heavy tag preserved");
            check(backupProps.getBoolean("star"), "boolean flag preserved");

            // overlayAll covers live + trashed articles for ShelfMerge
            check(ShelfIndex.writeState(shelf, "marks", "trash-2002", "[{\"text\":\"回收站标注\"}]"), "write trash state");
            Map<String, Object> legacyPrefs = new HashMap<>();
            legacyPrefs.put("tag1001", "技术");
            legacyPrefs.put("marks1001", "stale");
            Map<String, Object> overlaid = ShelfIndex.overlayAll(shelf, legacyPrefs);
            checkEq(marksJson, overlaid.get("marks1001"), "overlay live marks");
            checkEq("[{\"text\":\"回收站标注\"}]", overlaid.get("marks2002"), "overlay trashed marks under bare id");
            checkEq("stale", legacyPrefs.get("marks1001"), "original prefs map untouched");

            // Removing one field preserves others; removing all deletes state.json
            check(ShelfIndex.writeState(shelf, "spot", "1001", null), "remove spot");
            checkEq("legacy-spot", ShelfIndex.readState(shelf, "spot", "1001", "legacy-spot"), "spot removed -> fallback");
            checkEq(marksJson, ShelfIndex.readState(shelf, "marks", "1001", ""), "marks intact after spot removal");

            ShelfIndex.removeState(shelf, "1001");
            check(!new File(art, ShelfIndex.STATE_FILE).exists(), "state.json deleted by removeState");
            checkEq("legacy-again", ShelfIndex.readState(shelf, "marks", "1001", "legacy-again"), "fallback after removeState");

            // writeAllState round-trip
            JSONObject merged = new JSONObject().put("marks", marksJson).put("tag", "ignored-here");
            check(ShelfIndex.writeAllState(shelf, "1001", merged), "writeAllState");
            JSONObject loaded = ShelfIndex.readAllState(shelf, "1001");
            checkEq(marksJson, loaded.getString("marks"), "writeAllState stored marks");
            check(!loaded.has("tag"), "writeAllState ignores non-heavy fields");

            // MetaCache hit, immutability, mtime invalidation, manual invalidation
            File metaFile = new File(art, "meta");
            File bodyFile = new File(art, "body");
            writeUtf8(metaFile, new JSONObject().put("title", "初始标题").put("source", "博客").toString());
            writeUtf8(bodyFile, "<p>第一段正文 <strong>重点</strong> &amp; 补充。</p>");

            ShelfIndex.MetaCache cache = new ShelfIndex.MetaCache();
            ShelfIndex.MetaCache.Entry e1 = cache.get(art);
            checkEq("初始标题", e1.meta().getString("title"), "initial meta title");
            checkEq("第一段正文 重点 & 补充。", e1.preview, "derived preview from body");

            ShelfIndex.MetaCache.Entry e2 = cache.get(art);
            check(e1 == e2, "cache hit returns identical Entry");

            // Defensive copy check
            JSONObject mutated = e1.meta();
            mutated.put("snippet", "transient");
            check(!e1.meta().has("snippet"), "mutating returned meta copy must not pollute cache");

            // Update meta mtime/content -> cache miss
            writeUtf8(metaFile, new JSONObject().put("title", "更新后的标题").put("source", "博客").toString());
            check(metaFile.setLastModified(metaFile.lastModified() + 5000L), "bump meta mtime");
            ShelfIndex.MetaCache.Entry e3 = cache.get(art);
            check(e3 != e1, "meta change invalidates cache");
            checkEq("更新后的标题", e3.meta().getString("title"), "updated title loaded");

            // Update body mtime/content -> cache miss & updated preview
            writeUtf8(bodyFile, "<p>全新的正文预览内容</p>");
            check(bodyFile.setLastModified(bodyFile.lastModified() + 5000L), "bump body mtime");
            ShelfIndex.MetaCache.Entry e4 = cache.get(art);
            check(e4 != e3, "body change invalidates cache");
            checkEq("全新的正文预览内容", e4.preview, "updated preview loaded");

            cache.invalidate("1001");
            checkEq(0, cache.size(), "invalidate removes entry");
            ShelfIndex.MetaCache.Entry e5 = cache.get(art);
            check(e5 != e4, "re-read after invalidate");
            cache.clear();
            checkEq(0, cache.size(), "clear empties cache");

            System.out.println("PASS ShelfIndex atomic state.json, merge/overlay, and MetaCache");
        } finally {
            Archive.deleteTree(root);
        }
    }

    private static void testMarkdownExport() throws Exception {
        JSONObject meta = new JSONObject()
            .put("title", "深度解析: \"注意力\"机制")
            .put("source", "知乎专栏")
            .put("url", "https://zhuanlan.zhihu.com/p/123456")
            .put("date", "2024-08-03")
            .put("category", "AI 研究")
            .put("tags", new JSONArray().put("Transformer").put("NLP"));

        String html = ""
            + "<h2>一、核心概念</h2>"
            + "<p>包含 <strong>粗体</strong>、<em>斜体</em>、<del>删除线</del>、行内代码 <code>x &lt; 10</code>、"
            + "含反引号代码 <code>a `b` c</code>、链接 <a href=\"https://example.com/doc\">文档</a> "
            + "以及图片 <img alt=\"结构图\" src=\"i0\">。</p>"
            + "<p>实体解码：&amp; &lt; &gt; &quot; &#39; &nbsp; &#123; &#x1F600;</p>"
            + "<p>行内公式 \\(E=mc^2\\) 与不等式 \\(a<b\\) 和 \\(c>d\\) 保持原样。</p>"
            + "<div class=\"formula\">\\[\\int_{-\\infty}^{+\\infty}e^{-x^2}\\,dx=\\sqrt{\\pi}\\]</div>"
            + "<p>$$\n\\begin{aligned}\ny &= ax + b \\\\\nz &= c\n\\end{aligned}\n$$</p>"
            + "<pre><code class=\"language-python\">def fib(n):\n    if n &lt;= 1:\n        return n\n    return fib(n - 1) + fib(n - 2)\n</code></pre>"
            + "<pre><code>echo ```fence```</code></pre>"
            + "<blockquote><p>读书有三到，</p><p>谓心到、眼到、口到。</p></blockquote>"
            + "<ul><li>一级项 A<ul><li>二级项 A1</li><li>二级项 A2</li></ul></li><li>一级项 B</li></ul>"
            + "<ol start=\"2\"><li>第二条</li><li>第三条</li></ol>"
            + "<table><thead><tr><th>模型</th><th>复杂度</th></tr></thead>"
            + "<tbody><tr><td>Self-Attention</td><td><code>O(n^2)</code> | 平方</td></tr>"
            + "<tr><td>Linear</td><td><code>O(n)</code></td></tr></tbody></table>";

        long ts1 = 1722668638000L; // 2024-08-03 15:03 Asia/Shanghai
        long ts2 = 1722669000000L; // 2024-08-03 15:10 Asia/Shanghai
        JSONArray notes = new JSONArray()
            .put(new JSONObject().put("text", "被删除的摘录").put("memo", "不应导出").put("deleted", true).put("color", 0).put("time", ts1))
            .put(new JSONObject().put("text", "读书有三到，\n谓心到、眼到、口到。").put("memo", "朱熹名言").put("color", 1).put("under", false).put("time", ts1))
            .put(new JSONObject().put("text", "注意力机制核心公式").put("memo", "").put("color", 2).put("under", true).put("time", ts2))
            .put(new JSONObject().put("text", "书签 · 一、核心概念").put("bookmark", true).put("time", ts2));

        String md = MarkdownExport.article(meta, html, notes);

        // Frontmatter checks
        check(md.startsWith("---\n"), "starts with YAML frontmatter");
        check(md.contains("title: \"深度解析: \\\"注意力\\\"机制\"\n"), "YAML title properly escaped:\n" + md);
        check(md.contains("source: 知乎专栏\n"), "YAML source");
        check(md.contains("url: https://zhuanlan.zhihu.com/p/123456\n"), "YAML url");
        check(md.contains("date: 2024-08-03\n"), "YAML date");
        check(md.contains("category: AI 研究\n"), "YAML category");
        check(md.contains("tags:\n  - Transformer\n  - NLP\n"), "YAML tags list");
        check(md.contains("\n# 深度解析: \"注意力\"机制\n"), "H1 article title emitted");

        // Body conversion checks
        check(md.contains("## 一、核心概念"), "H2 converted");
        check(md.contains("**粗体**"), "bold converted");
        check(md.contains("*斜体*"), "italic converted");
        check(md.contains("~~删除线~~"), "strikethrough converted");
        check(md.contains("`x < 10`"), "inline code unescaped");
        check(md.contains("``a `b` c``"), "inline code with backticks");
        check(md.contains("[文档](https://example.com/doc)"), "link converted");
        check(md.contains("![结构图](i0)"), "image converted");
        check(md.contains("& < > \" '"), "HTML entities decoded");
        check(md.contains("{ 😀"), "numeric & hex entities decoded");

        // MathJax preservation checks
        check(md.contains("\\(E=mc^2\\)"), "inline TeX preserved");
        check(md.contains("\\(a<b\\)"), "inline TeX with < not parsed as tag");
        check(md.contains("\\(c>d\\)"), "inline TeX with > preserved");
        check(md.contains("\\[\\int_{-\\infty}^{+\\infty}e^{-x^2}\\,dx=\\sqrt{\\pi}\\]"), "display \\[...\\] preserved");
        check(md.contains("$$\n\\begin{aligned}\ny &= ax + b \\\\\nz &= c\n\\end{aligned}\n$$"), "multiline $$...$$ preserved");

        // Fenced code blocks
        check(md.contains("```python\ndef fib(n):\n    if n <= 1:\n        return n\n    return fib(n - 1) + fib(n - 2)\n```"),
            "fenced python code preserved indentation & newlines");
        check(md.contains("````\necho ```fence```\n````"), "backtick-containing code uses 4-backtick fence");

        // Blockquote, lists, GFM table
        check(md.contains("> 读书有三到，\n>\n> 谓心到、眼到、口到。"), "multi-paragraph blockquote");
        check(md.contains("- 一级项 A\n  - 二级项 A1\n  - 二级项 A2\n- 一级项 B"), "nested unordered list");
        check(md.contains("2. 第二条\n3. 第三条"), "ordered list with start attribute");
        check(md.contains("| 模型 | 复杂度 |\n| --- | --- |\n| Self-Attention | `O(n^2)` \\| 平方 |\n| Linear | `O(n)` |"),
            "GFM pipe table with escaped pipe and inline code");

        // Structured annotations checks
        check(md.contains("## 标注\n\n"), "annotations section header");
        check(!md.contains("被删除的摘录") && !md.contains("不应导出"), "deleted tombstone skipped");
        check(md.contains("**绿色 · 高亮** · 2024-08-03 15:03\n\n> 读书有三到，\n> 谓心到、眼到、口到。\n\n朱熹名言"),
            "highlight with color, Asia/Shanghai time, multiline quote, and memo");
        check(md.contains("**蓝色 · 划线** · 2024-08-03 15:10\n\n> 注意力机制核心公式"),
            "underline badge formatted");
        check(md.contains("**书签** · 2024-08-03 15:10\n\n> 书签 · 一、核心概念"),
            "bookmark distinguished from highlight");

        // All-deleted notes omits ## 标注 section; string tags/cat fallback works
        JSONObject meta2 = new JSONObject().put("title", "简短测试").put("cat", "随笔").put("tag", "标签A，标签B");
        JSONArray deletedOnly = new JSONArray().put(new JSONObject().put("text", "gone").put("deleted", true));
        checkEq("", MarkdownExport.notes(deletedOnly), "all deleted yields empty string");
        String md2 = MarkdownExport.article(meta2, "<p>正文内容</p>", deletedOnly);
        check(!md2.contains("## 标注"), "no annotations heading when no active notes");
        check(md2.contains("category: 随笔\n") && md2.contains("tags:\n  - 标签A\n  - 标签B\n"), "cat/tag string fallback");

        // Smoke test against assets/sample.html if present
        File sample = new File("assets/sample.html");
        if (sample.isFile()) {
            String sampleHtml = new String(Files.readAllBytes(sample.toPath()), StandardCharsets.UTF_8);
            String sampleMd = MarkdownExport.article(new JSONObject().put("title", "初次见面，请多关照").put("source", "拾页"), sampleHtml, null);
            check(sampleMd.contains("## 一、收藏一篇文章") && sampleMd.contains("\\(E=mc^2\\)")
                && sampleMd.contains("```\ndef square(x):\n    return x ** 2\n```"), "sample.html conversion");
        }

        System.out.println("PASS MarkdownExport frontmatter, HTML->MD, MathJax, tables, and structured notes");
    }
}
