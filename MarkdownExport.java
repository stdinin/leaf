package studio.leaf.reader;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Obsidian-ready HTML to Markdown converter and structured annotation exporter. */
final class MarkdownExport {
    private static final String[] COLOR_NAMES = {"黄色", "绿色", "蓝色", "粉色", "橙色", "青色"};
    private static final Set<String> VOID_TAGS = new HashSet<>(Arrays.asList(
        "br", "hr", "img", "input", "meta", "link", "area", "base", "col", "embed", "param", "source", "track", "wbr"));
    private static final Set<String> SKIP_TAGS = new HashSet<>(Arrays.asList("script", "style", "noscript"));
    private static final Pattern LANG_CLASS = Pattern.compile("(?:^|\\s)(?:language|lang)-([a-zA-Z0-9_+#.-]+)");
    private static final Pattern ENTITY = Pattern.compile("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);");
    private static final Pattern YAML_BOOL_NULL = Pattern.compile("(?i)true|false|yes|no|on|off|null|~");

    static String article(JSONObject meta, String html, JSONArray notes) {
        StringBuilder out = new StringBuilder();
        String title = meta == null ? "" : meta.optString("title").trim();
        if (meta != null) {
            String fm = frontmatter(meta);
            if (!fm.isEmpty()) out.append(fm).append('\n');
        }
        String body = html == null ? "" : htmlToMarkdown(html);
        if (!title.isEmpty() && !body.startsWith("# ")) {
            out.append("# ").append(title).append("\n\n");
        }
        if (!body.isEmpty()) {
            out.append(body);
        }
        String formattedNotes = notes(notes);
        if (!formattedNotes.isEmpty()) {
            if (out.length() > 0) {
                while (out.length() > 0 && out.charAt(out.length() - 1) == '\n') out.setLength(out.length() - 1);
                out.append("\n\n");
            }
            out.append("## 标注\n\n").append(formattedNotes);
        }
        String res = out.toString();
        return res.isEmpty() || res.endsWith("\n") ? res : res + "\n";
    }

    static String notes(JSONArray arr) {
        if (arr == null || arr.length() == 0) return "";
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA);
        fmt.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject n = arr.optJSONObject(i);
            if (n == null || n.optBoolean("deleted")) continue;
            String text = n.optString("text").replace("\r\n", "\n").replace('\r', '\n').trim();
            String memo = n.optString("memo").replace("\r\n", "\n").replace('\r', '\n').trim();
            if (text.isEmpty() && memo.isEmpty()) continue;
            if (out.length() > 0) out.append("\n\n");

            boolean bookmark = n.optBoolean("bookmark");
            boolean under = n.optBoolean("under");
            int colorIdx = Math.max(0, Math.min(COLOR_NAMES.length - 1, n.optInt("color", 0)));
            long time = n.optLong("time", 0L);

            out.append("**");
            if (bookmark) {
                out.append("书签");
            } else {
                out.append(COLOR_NAMES[colorIdx]).append(under ? " · 划线" : " · 高亮");
            }
            out.append("**");
            if (time > 0L) out.append(" · ").append(fmt.format(new Date(time)));

            if (!text.isEmpty()) {
                out.append("\n\n> ").append(text.replace("\n", "\n> "));
            }
            if (!memo.isEmpty()) {
                out.append("\n\n").append(memo);
            }
        }
        return out.toString();
    }

    static String htmlToMarkdown(String html) {
        if (html == null || html.isEmpty()) return "";
        Node root = parse(html);
        StringBuilder out = new StringBuilder();
        renderBlocks(root.children, out, 0);
        return trimNewlines(out.toString());
    }

    static String unescape(String s) {
        if (s == null || s.indexOf('&') < 0) return s == null ? "" : s;
        Matcher m = ENTITY.matcher(s);
        StringBuffer out = new StringBuffer(s.length());
        while (m.find()) {
            String repl = entityValue(m.group(1));
            if (repl != null) m.appendReplacement(out, Matcher.quoteReplacement(repl));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String frontmatter(JSONObject meta) {
        StringBuilder fm = new StringBuilder();
        appendYamlField(fm, "title", meta.optString("title"));
        appendYamlField(fm, "source", meta.optString("source"));
        appendYamlField(fm, "url", meta.optString("url"));
        appendYamlField(fm, "date", meta.optString("date"));
        String category = meta.optString("category");
        if (category.isEmpty()) category = meta.optString("cat");
        appendYamlField(fm, "category", category);

        List<String> tags = collectTags(meta);
        if (!tags.isEmpty()) {
            fm.append("tags:\n");
            for (String tag : tags) fm.append("  - ").append(yamlScalar(tag)).append('\n');
        }
        if (fm.length() == 0) return "";
        return "---\n" + fm + "---\n";
    }

    private static List<String> collectTags(JSONObject meta) {
        Set<String> seen = new LinkedHashSet<>();
        Object raw = meta.opt("tags");
        if (raw instanceof JSONArray) {
            JSONArray a = (JSONArray) raw;
            for (int i = 0; i < a.length(); i++) {
                String t = a.optString(i).trim();
                if (!t.isEmpty()) seen.add(t);
            }
        } else {
            String joined = raw instanceof String ? (String) raw : meta.optString("tag");
            if (joined != null && !joined.isEmpty()) {
                for (String t : joined.split("[,，]")) {
                    String s = t.trim();
                    if (!s.isEmpty()) seen.add(s);
                }
            }
        }
        return new ArrayList<>(seen);
    }

    private static void appendYamlField(StringBuilder fm, String key, String value) {
        if (value == null) return;
        String clean = value.replaceAll("[\\r\\n]+", " ").trim();
        if (clean.isEmpty()) return;
        fm.append(key).append(": ").append(yamlScalar(clean)).append('\n');
    }

    private static String yamlScalar(String raw) {
        String s = raw.replaceAll("[\\r\\n]+", " ").trim();
        boolean quote = s.isEmpty() || YAML_BOOL_NULL.matcher(s).matches() || s.endsWith(":")
            || s.contains(": ") || s.contains(" #") || s.indexOf('"') >= 0 || s.indexOf('\'') >= 0
            || s.indexOf('\\') >= 0 || s.indexOf('\t') >= 0;
        if (!quote) {
            char first = s.charAt(0);
            if ("-?:,[]{}#&*!|>%@`".indexOf(first) >= 0) quote = true;
        }
        if (!quote) return s;
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    // --- Lightweight HTML tokenizer & AST ---

    private static final class Node {
        final String tag;       // null for text / math node
        final String text;
        final boolean math;     // true for protected TeX/MathJax span
        final Map<String, String> attrs;
        final List<Node> children;

        Node(String tag, Map<String, String> attrs) {
            this.tag = tag;
            this.text = null;
            this.math = false;
            this.attrs = attrs;
            this.children = new ArrayList<>();
        }

        Node(String text, boolean math) {
            this.tag = null;
            this.text = text;
            this.math = math;
            this.attrs = Collections.emptyMap();
            this.children = Collections.emptyList();
        }

        String attr(String name) {
            String v = attrs.get(name);
            return v == null ? "" : v;
        }
    }

    private static Node parse(String html) {
        Node root = new Node("#root", Collections.<String, String>emptyMap());
        Deque<Node> stack = new ArrayDeque<>();
        stack.push(root);
        int n = html.length();
        int i = 0;
        StringBuilder textBuf = new StringBuilder();

        while (i < n) {
            boolean rawCode = inTag(stack, "pre") || inTag(stack, "code");
            if (!rawCode) {
                int mathEnd = matchMathSpan(html, i);
                if (mathEnd > i) {
                    flushText(stack.peek(), textBuf);
                    stack.peek().children.add(new Node(unescape(html.substring(i, mathEnd)), true));
                    i = mathEnd;
                    continue;
                }
            }
            char c = html.charAt(i);
            if (c == '<') {
                if (html.startsWith("<!--", i)) {
                    flushText(stack.peek(), textBuf);
                    int end = html.indexOf("-->", i + 4);
                    i = end < 0 ? n : end + 3;
                    continue;
                }
                if (i + 1 < n && (html.charAt(i + 1) == '!' || html.charAt(i + 1) == '?')) {
                    flushText(stack.peek(), textBuf);
                    int end = html.indexOf('>', i + 2);
                    i = end < 0 ? n : end + 1;
                    continue;
                }
                if (i + 1 < n && html.charAt(i + 1) == '/' && i + 2 < n && isAsciiLetter(html.charAt(i + 2))) {
                    int gt = html.indexOf('>', i + 2);
                    if (gt >= 0) {
                        flushText(stack.peek(), textBuf);
                        String closeTag = readTagName(html, i + 2, gt);
                        popTo(stack, closeTag);
                        i = gt + 1;
                        continue;
                    }
                } else if (i + 1 < n && isAsciiLetter(html.charAt(i + 1))) {
                    int gt = findTagEnd(html, i + 1);
                    if (gt >= 0) {
                        flushText(stack.peek(), textBuf);
                        boolean selfClosing = html.charAt(gt - 1) == '/';
                        int limit = selfClosing ? gt - 1 : gt;
                        int nameEnd = i + 1;
                        while (nameEnd < limit && isTagNameChar(html.charAt(nameEnd))) nameEnd++;
                        String tag = html.substring(i + 1, nameEnd).toLowerCase(Locale.ROOT);
                        Map<String, String> attrs = parseAttrs(html, nameEnd, limit);

                        if (SKIP_TAGS.contains(tag)) {
                            i = skipRawElement(html, gt + 1, tag);
                            continue;
                        }
                        autoClose(stack, tag);
                        Node node = new Node(tag, attrs);
                        stack.peek().children.add(node);
                        if (!selfClosing && !VOID_TAGS.contains(tag)) stack.push(node);
                        i = gt + 1;
                        continue;
                    }
                }
            }
            textBuf.append(c);
            i++;
        }
        flushText(stack.peek(), textBuf);
        return root;
    }

    private static int matchMathSpan(String html, int pos) {
        int n = html.length();
        String close = null;
        int start = pos + 2;
        if (pos + 1 < n && html.charAt(pos) == '\\') {
            char next = html.charAt(pos + 1);
            if (next == '(') close = "\\)";
            else if (next == '[') close = "\\]";
        } else if (pos + 1 < n && html.charAt(pos) == '$' && html.charAt(pos + 1) == '$') {
            if (pos == 0 || html.charAt(pos - 1) != '\\') close = "$$";
        }
        if (close == null) return -1;

        int end = html.indexOf(close, start);
        if (end < 0) return -1;
        // Guard against runaway delimiters across closed HTML blocks.
        String inside = html.substring(start, end);
        if (inside.contains("</p>") || inside.contains("</div>") || inside.contains("</li>") || inside.contains("</td>")) {
            return -1;
        }
        return end + close.length();
    }

    private static void flushText(Node parent, StringBuilder buf) {
        if (buf.length() == 0) return;
        parent.children.add(new Node(unescape(buf.toString()), false));
        buf.setLength(0);
    }

    private static boolean inTag(Deque<Node> stack, String tag) {
        for (Node n : stack) {
            if (tag.equals(n.tag)) return true;
        }
        return false;
    }

    private static void popTo(Deque<Node> stack, String tag) {
        boolean found = false;
        for (Node n : stack) {
            if (tag.equals(n.tag)) { found = true; break; }
        }
        if (!found) return;
        while (stack.size() > 1) {
            Node top = stack.pop();
            if (tag.equals(top.tag)) break;
        }
    }

    private static void autoClose(Deque<Node> stack, String nextTag) {
        if (stack.size() <= 1) return;
        String top = stack.peek().tag;
        if ("p".equals(nextTag) && "p".equals(top)) {
            stack.pop();
        } else if ("li".equals(nextTag) && "li".equals(top)) {
            stack.pop();
        } else if (("td".equals(nextTag) || "th".equals(nextTag)) && ("td".equals(top) || "th".equals(top))) {
            stack.pop();
        } else if ("tr".equals(nextTag)) {
            if ("td".equals(top) || "th".equals(top)) { stack.pop(); top = stack.peek().tag; }
            if ("tr".equals(top)) stack.pop();
        }
    }

    private static int findTagEnd(String html, int from) {
        char quote = 0;
        for (int i = from; i < html.length(); i++) {
            char c = html.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i;
            }
        }
        return -1;
    }

    private static int skipRawElement(String html, int from, String tag) {
        String lower = html.toLowerCase(Locale.ROOT);
        String needle = "</" + tag;
        int end = lower.indexOf(needle, from);
        if (end < 0) return html.length();
        int gt = html.indexOf('>', end + needle.length());
        return gt < 0 ? html.length() : gt + 1;
    }

    private static String readTagName(String html, int from, int to) {
        int i = from;
        while (i < to && isTagNameChar(html.charAt(i))) i++;
        return html.substring(from, i).toLowerCase(Locale.ROOT);
    }

    private static Map<String, String> parseAttrs(String html, int from, int to) {
        Map<String, String> attrs = Collections.emptyMap();
        int i = from;
        while (i < to) {
            while (i < to && Character.isWhitespace(html.charAt(i))) i++;
            if (i >= to) break;
            int keyStart = i;
            while (i < to && !Character.isWhitespace(html.charAt(i)) && html.charAt(i) != '=') i++;
            String key = html.substring(keyStart, i).toLowerCase(Locale.ROOT);
            while (i < to && Character.isWhitespace(html.charAt(i))) i++;
            String val = "";
            if (i < to && html.charAt(i) == '=') {
                i++;
                while (i < to && Character.isWhitespace(html.charAt(i))) i++;
                if (i < to && (html.charAt(i) == '"' || html.charAt(i) == '\'')) {
                    char q = html.charAt(i++);
                    int valStart = i;
                    while (i < to && html.charAt(i) != q) i++;
                    val = unescape(html.substring(valStart, i));
                    if (i < to) i++;
                } else {
                    int valStart = i;
                    while (i < to && !Character.isWhitespace(html.charAt(i))) i++;
                    val = unescape(html.substring(valStart, i));
                }
            }
            if (!key.isEmpty()) {
                if (attrs.isEmpty()) attrs = new HashMap<>();
                attrs.put(key, val);
            }
        }
        return attrs;
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private static boolean isTagNameChar(char c) {
        return isAsciiLetter(c) || (c >= '0' && c <= '9') || c == '-' || c == ':' || c == '_';
    }

    // --- AST to Markdown renderer ---

    private static boolean isBlockTag(String tag) {
        if (tag == null) return false;
        switch (tag) {
            case "p": case "div": case "section": case "article": case "header": case "footer":
            case "figure": case "figcaption": case "blockquote": case "pre": case "hr":
            case "ul": case "ol": case "table":
            case "h1": case "h2": case "h3": case "h4": case "h5": case "h6":
                return true;
            default:
                return false;
        }
    }

    private static void renderBlocks(List<Node> nodes, StringBuilder out, int listDepth) {
        StringBuilder inlineBuf = new StringBuilder();
        for (Node node : nodes) {
            if (node.tag != null && isBlockTag(node.tag)) {
                flushInlineBlock(inlineBuf, out);
                renderBlock(node, out, listDepth);
            } else {
                renderInlineNode(node, inlineBuf, false);
            }
        }
        flushInlineBlock(inlineBuf, out);
    }

    private static void flushInlineBlock(StringBuilder inlineBuf, StringBuilder out) {
        if (inlineBuf.length() == 0) return;
        String text = cleanInline(inlineBuf.toString());
        inlineBuf.setLength(0);
        if (!text.isEmpty()) {
            ensureBlankLine(out);
            out.append(text);
        }
    }

    private static void renderBlock(Node node, StringBuilder out, int listDepth) {
        String tag = node.tag;
        if (tag.length() == 2 && tag.charAt(0) == 'h' && tag.charAt(1) >= '1' && tag.charAt(1) <= '6') {
            int level = tag.charAt(1) - '0';
            String text = cleanInline(renderInlineChildren(node, false)).replace('\n', ' ').trim();
            if (!text.isEmpty()) {
                ensureBlankLine(out);
                for (int k = 0; k < level; k++) out.append('#');
                out.append(' ').append(text);
            }
            return;
        }
        if ("pre".equals(tag)) {
            renderPre(node, out);
            return;
        }
        if ("hr".equals(tag)) {
            ensureBlankLine(out);
            out.append("---");
            return;
        }
        if ("blockquote".equals(tag)) {
            StringBuilder inner = new StringBuilder();
            renderBlocks(node.children, inner, 0);
            String body = trimNewlines(inner.toString());
            if (!body.isEmpty()) {
                ensureBlankLine(out);
                String[] lines = body.split("\n", -1);
                for (int i = 0; i < lines.length; i++) {
                    if (i > 0) out.append('\n');
                    out.append(lines[i].isEmpty() ? ">" : "> " + lines[i]);
                }
            }
            return;
        }
        if ("ul".equals(tag) || "ol".equals(tag)) {
            renderList(node, out, listDepth);
            return;
        }
        if ("table".equals(tag)) {
            renderTable(node, out);
            return;
        }
        // Container blocks: p, div, section, article, figure, figcaption, etc.
        StringBuilder inner = new StringBuilder();
        renderBlocks(node.children, inner, listDepth);
        String body = trimNewlines(inner.toString());
        if (!body.isEmpty()) {
            ensureBlankLine(out);
            out.append(body);
        }
    }

    private static void renderPre(Node node, StringBuilder out) {
        String lang = extractLang(node.attr("class"));
        if (lang.isEmpty()) {
            for (Node child : node.children) {
                if ("code".equals(child.tag)) {
                    lang = extractLang(child.attr("class"));
                    if (!lang.isEmpty()) break;
                }
            }
        }
        StringBuilder raw = new StringBuilder();
        collectRawText(node, raw);
        String code = raw.toString().replace("\r\n", "\n").replace('\r', '\n');
        if (code.startsWith("\n")) code = code.substring(1);
        if (code.endsWith("\n")) code = code.substring(0, code.length() - 1);

        String fence = chooseFence(code);
        ensureBlankLine(out);
        out.append(fence).append(lang).append('\n').append(code).append('\n').append(fence);
    }

    private static String extractLang(String cls) {
        if (cls == null || cls.isEmpty()) return "";
        Matcher m = LANG_CLASS.matcher(cls);
        return m.find() ? m.group(1) : "";
    }

    private static String chooseFence(String code) {
        int maxRun = 0, run = 0;
        for (int i = 0; i < code.length(); i++) {
            if (code.charAt(i) == '`') {
                run++;
                if (run > maxRun) maxRun = run;
            } else {
                run = 0;
            }
        }
        int len = Math.max(3, maxRun + 1);
        StringBuilder f = new StringBuilder(len);
        for (int i = 0; i < len; i++) f.append('`');
        return f.toString();
    }

    private static void renderList(Node listNode, StringBuilder out, int depth) {
        boolean ordered = "ol".equals(listNode.tag);
        int num = 1;
        if (ordered && !listNode.attr("start").isEmpty()) {
            try { num = Integer.parseInt(listNode.attr("start").trim()); } catch (NumberFormatException ignored) {}
        }
        String indent = repeat("  ", depth);
        if (depth == 0) ensureBlankLine(out);
        boolean first = true;
        for (Node child : listNode.children) {
            if (!"li".equals(child.tag)) continue;
            String marker = ordered ? (num++) + ". " : "- ";
            StringBuilder itemBuf = new StringBuilder();
            List<Node> nestedLists = new ArrayList<>();
            StringBuilder inlineParts = new StringBuilder();
            for (Node sub : child.children) {
                if ("ul".equals(sub.tag) || "ol".equals(sub.tag)) {
                    flushInlineBlock(inlineParts, itemBuf);
                    nestedLists.add(sub);
                } else if (sub.tag != null && isBlockTag(sub.tag)) {
                    flushInlineBlock(inlineParts, itemBuf);
                    renderBlock(sub, itemBuf, depth + 1);
                } else {
                    renderInlineNode(sub, inlineParts, false);
                }
            }
            flushInlineBlock(inlineParts, itemBuf);
            String itemText = trimNewlines(itemBuf.toString());
            if (itemText.isEmpty() && nestedLists.isEmpty()) continue;

            if (!first || depth > 0) {
                if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
            }
            first = false;
            String contIndent = indent + repeat(" ", marker.length());
            out.append(indent).append(marker);
            if (!itemText.isEmpty()) {
                String[] lines = itemText.split("\n", -1);
                out.append(lines[0]);
                for (int k = 1; k < lines.length; k++) {
                    out.append('\n');
                    if (!lines[k].isEmpty()) out.append(contIndent).append(lines[k]);
                }
            }
            for (Node nested : nestedLists) {
                renderList(nested, out, depth + 1);
            }
        }
    }

    private static void renderTable(Node tableNode, StringBuilder out) {
        List<Node> rows = new ArrayList<>();
        collectTableRows(tableNode, rows);
        if (rows.isEmpty()) return;

        List<List<String>> grid = new ArrayList<>();
        int cols = 0;
        for (Node tr : rows) {
            List<String> cells = new ArrayList<>();
            for (Node cell : tr.children) {
                if ("th".equals(cell.tag) || "td".equals(cell.tag)) {
                    String text = cleanInline(renderInlineChildren(cell, true))
                        .replace('\n', ' ')
                        .replace("|", "\\|")
                        .trim();
                    cells.add(text);
                }
            }
            if (!cells.isEmpty()) {
                grid.add(cells);
                if (cells.size() > cols) cols = cells.size();
            }
        }
        if (grid.isEmpty() || cols == 0) return;

        ensureBlankLine(out);
        appendTableRow(out, grid.get(0), cols);
        out.append('\n').append('|');
        for (int c = 0; c < cols; c++) out.append(" --- |");
        for (int r = 1; r < grid.size(); r++) {
            out.append('\n');
            appendTableRow(out, grid.get(r), cols);
        }
    }

    private static void collectTableRows(Node node, List<Node> rows) {
        for (Node child : node.children) {
            if ("tr".equals(child.tag)) {
                rows.add(child);
            } else if ("thead".equals(child.tag) || "tbody".equals(child.tag) || "tfoot".equals(child.tag)) {
                collectTableRows(child, rows);
            }
        }
    }

    private static void appendTableRow(StringBuilder out, List<String> cells, int cols) {
        out.append('|');
        for (int c = 0; c < cols; c++) {
            String val = c < cells.size() ? cells.get(c) : "";
            out.append(' ').append(val).append(" |");
        }
    }

    private static String renderInlineChildren(Node node, boolean inTable) {
        StringBuilder buf = new StringBuilder();
        for (Node child : node.children) renderInlineNode(child, buf, inTable);
        return buf.toString();
    }

    private static void renderInlineNode(Node node, StringBuilder out, boolean inTable) {
        if (node.tag == null) {
            if (node.math) {
                out.append(node.text);
            } else {
                appendNormalizedText(node.text, out);
            }
            return;
        }
        switch (node.tag) {
            case "br":
                out.append(inTable ? " " : "  \n");
                return;
            case "code": {
                StringBuilder raw = new StringBuilder();
                collectRawText(node, raw);
                String code = raw.toString().replaceAll("[\\r\\n]+", " ");
                if (code.isEmpty()) return;
                out.append(wrapInlineCode(code));
                return;
            }
            case "strong":
            case "b":
                wrapEmphasis(renderInlineChildren(node, inTable), "**", out);
                return;
            case "em":
            case "i":
                wrapEmphasis(renderInlineChildren(node, inTable), "*", out);
                return;
            case "del":
            case "s":
            case "strike":
                wrapEmphasis(renderInlineChildren(node, inTable), "~~", out);
                return;
            case "a": {
                String href = node.attr("href").trim();
                String label = cleanInline(renderInlineChildren(node, inTable));
                if (href.isEmpty()) {
                    out.append(label);
                } else if (label.isEmpty()) {
                    out.append(href);
                } else {
                    out.append('[').append(label).append("](").append(href).append(')');
                }
                return;
            }
            case "img": {
                String src = node.attr("src").trim();
                String alt = node.attr("alt").replaceAll("[\\r\\n]+", " ").trim().replace("]", "\\]");
                if (!src.isEmpty()) out.append("![").append(alt).append("](").append(src).append(')');
                return;
            }
            default:
                for (Node child : node.children) renderInlineNode(child, out, inTable);
        }
    }

    private static void wrapEmphasis(String content, String marker, StringBuilder out) {
        if (content.trim().isEmpty()) {
            if (!content.isEmpty()) out.append(' ');
            return;
        }
        int start = 0, end = content.length();
        while (start < end && content.charAt(start) == ' ') start++;
        while (end > start && content.charAt(end - 1) == ' ') end--;
        if (start > 0) out.append(' ');
        out.append(marker).append(content, start, end).append(marker);
        if (end < content.length()) out.append(' ');
    }

    private static String wrapInlineCode(String code) {
        int maxRun = 0, run = 0;
        for (int i = 0; i < code.length(); i++) {
            if (code.charAt(i) == '`') {
                run++;
                if (run > maxRun) maxRun = run;
            } else {
                run = 0;
            }
        }
        String ticks = repeat("`", maxRun + 1);
        boolean pad = code.startsWith("`") || code.endsWith("`");
        return pad ? ticks + " " + code + " " + ticks : ticks + code + ticks;
    }

    private static void collectRawText(Node node, StringBuilder out) {
        if (node.tag == null) {
            out.append(node.text);
            return;
        }
        if ("br".equals(node.tag)) {
            out.append('\n');
            return;
        }
        for (Node child : node.children) collectRawText(child, out);
    }

    private static void appendNormalizedText(String text, StringBuilder out) {
        boolean prevSpace = out.length() > 0 && out.charAt(out.length() - 1) == ' ';
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c) || c == '\u00A0') {
                if (!prevSpace) {
                    out.append(' ');
                    prevSpace = true;
                }
            } else {
                out.append(c);
                prevSpace = false;
            }
        }
    }

    private static String cleanInline(String s) {
        if (s.isEmpty()) return "";
        String[] lines = s.split("\n", -1);
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) out.append('\n');
            String line = lines[i];
            boolean hardBreak = i + 1 < lines.length && line.endsWith("  ");
            line = line.trim();
            out.append(line);
            if (hardBreak && !line.isEmpty()) out.append("  ");
        }
        return trimNewlines(out.toString());
    }

    private static void ensureBlankLine(StringBuilder out) {
        int len = out.length();
        if (len == 0) return;
        int trailing = 0;
        while (len - 1 - trailing >= 0 && out.charAt(len - 1 - trailing) == '\n') trailing++;
        if (trailing == 0) out.append("\n\n");
        else if (trailing == 1) out.append('\n');
    }

    private static String trimNewlines(String s) {
        int start = 0, end = s.length();
        while (start < end && (s.charAt(start) == '\n' || s.charAt(start) == '\r')) start++;
        while (end > start && (s.charAt(end - 1) == '\n' || s.charAt(end - 1) == '\r')) end--;
        return s.substring(start, end);
    }

    private static String repeat(String s, int count) {
        StringBuilder b = new StringBuilder(s.length() * Math.max(0, count));
        for (int i = 0; i < count; i++) b.append(s);
        return b.toString();
    }

    private static String entityValue(String ent) {
        if (ent.startsWith("#")) {
            try {
                int cp = (ent.length() > 1 && (ent.charAt(1) == 'x' || ent.charAt(1) == 'X'))
                    ? Integer.parseInt(ent.substring(2), 16)
                    : Integer.parseInt(ent.substring(1), 10);
                if (cp > 0 && Character.isValidCodePoint(cp)) return new String(Character.toChars(cp));
            } catch (NumberFormatException ignored) {}
            return null;
        }
        switch (ent) {
            case "amp": return "&";
            case "lt": return "<";
            case "gt": return ">";
            case "quot": return "\"";
            case "apos": return "'";
            case "nbsp": return " ";
            case "mdash": return "—";
            case "ndash": return "–";
            case "hellip": return "…";
            case "ldquo": return "“";
            case "rdquo": return "”";
            case "lsquo": return "‘";
            case "rsquo": return "’";
            case "copy": return "©";
            case "reg": return "®";
            case "trade": return "™";
            case "times": return "×";
            case "divide": return "÷";
            case "plusmn": return "±";
            case "middot": return "·";
            case "laquo": return "«";
            case "raquo": return "»";
            case "larr": return "←";
            case "rarr": return "→";
            case "uarr": return "↑";
            case "darr": return "↓";
            case "bull": return "•";
            default: return null;
        }
    }
}
