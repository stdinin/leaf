package studio.leaf.reader;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.*;

// FTS4 indexes UTF-16 bigrams as ASCII words. Every candidate is verified against all query tokens.
final class Search {
    private static final String DB_NAME = "search-v3.db";
    private static final int MAX_SQL_TERMS = 32;
    private static final Pattern COMMENTS = Pattern.compile("<!--[\\s\\S]*?-->");
    private static final Pattern SCRIPT_STYLE = Pattern.compile("(?is)<(script|style)\\b[^>]*>[\\s\\S]*?</\\1>");
    private static final Pattern BLOCK_TAG = Pattern.compile("(?i)</?(?:p|div|br|li|tr|td|th|h[1-6]|blockquote|pre|hr|section|article|figcaption|dt|dd)\\b[^>]*>");
    private static final Pattern ANY_TAG = Pattern.compile("</?[a-zA-Z][^>]*>");
    private static final Pattern ENTITY = Pattern.compile("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);");

    static String gram(String s, int i) {
        return "g" + Integer.toHexString((s.charAt(i) << 16) | s.charAt(i + 1));
    }

    static String tokens(String s, int count) {
        Set<String> values = new LinkedHashSet<>();
        for (int i = 0; i + 1 < s.length() && values.size() < count; i++) values.add(gram(s, i));
        return String.join(" ", values);
    }

    static List<String> terms(String query) {
        if (query == null) return Collections.emptyList();
        String trimmed = query.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty()) return Collections.emptyList();
        Set<String> seen = new LinkedHashSet<>();
        for (String part : trimmed.split("\\s+")) {
            if (!part.isEmpty()) seen.add(part);
        }
        return new ArrayList<>(seen);
    }

    static boolean matchesAll(String haystack, List<String> terms) {
        if (terms == null || terms.isEmpty()) return true;
        if (haystack == null) return false;
        String lower = haystack.toLowerCase(Locale.ROOT);
        for (String t : terms) {
            if (t != null && !t.isEmpty() && !lower.contains(t.toLowerCase(Locale.ROOT))) return false;
        }
        return true;
    }

    static String snippet(String text, String query, int maxLen) {
        if (text == null || maxLen <= 0) return "";
        String plain = stripHtml(text);
        if (plain.isEmpty()) return "";
        if (plain.length() <= maxLen) return plain;

        String lower = plain.toLowerCase(Locale.ROOT);
        List<String> q = terms(query);
        int hit = -1;
        int hitLen = 0;
        for (String t : q) {
            int idx = lower.indexOf(t);
            if (idx >= 0 && (hit < 0 || idx < hit)) {
                hit = idx;
                hitLen = t.length();
            }
        }
        if (hit < 0) {
            int end = clampEnd(plain, 0, Math.min(plain.length(), maxLen));
            return plain.substring(0, end).trim() + "…";
        }
        if (hit >= plain.length()) hit = plain.length() - 1;

        int lead = Math.min(hit, maxLen / 3);
        int start = hit - lead;
        int end = start + maxLen;
        if (end > plain.length()) {
            end = plain.length();
            start = Math.max(0, end - maxLen);
        }
        if (start > 0 && isAsciiWord(plain.charAt(start - 1)) && isAsciiWord(plain.charAt(start))) {
            int limit = Math.min(hit, start + 12);
            for (int i = start; i < limit; i++) {
                if (Character.isWhitespace(plain.charAt(i))) {
                    start = i + 1;
                    break;
                }
            }
        }
        int minEnd = Math.min(plain.length(), hit + hitLen);
        end = clampEnd(plain, minEnd, end);
        if (start < plain.length() && Character.isLowSurrogate(plain.charAt(start))) start++;
        if (end <= start) end = Math.min(plain.length(), start + maxLen);

        String window = plain.substring(start, end).trim();
        StringBuilder out = new StringBuilder(window.length() + 2);
        if (start > 0) out.append('…');
        out.append(window);
        if (end < plain.length()) out.append('…');
        return out.toString();
    }

    static synchronized Set<String> find(Context ctx, File[] dirs, String term) {
        Set<String> result = new HashSet<>();
        List<String> q = terms(term);
        if (q.isEmpty() || dirs == null || dirs.length == 0) return result;

        SQLiteDatabase db = null;
        try {
            db = ctx.openOrCreateDatabase(DB_NAME, 0, null);
            db.execSQL("CREATE TABLE IF NOT EXISTS content (id INTEGER PRIMARY KEY, stamp TEXT, body TEXT)");
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS grams USING fts4(words)");
            Map<String, String> old = new HashMap<>();
            Cursor stale = db.rawQuery("SELECT id,stamp FROM content", null);
            try {
                while (stale.moveToNext()) old.put(stale.getString(0), stale.getString(1));
            } finally {
                stale.close();
            }
            db.beginTransaction();
            try {
                for (File dir : dirs) {
                    String id = dir.getName();
                    File f = new File(dir, "body");
                    if (!f.isFile()) continue;
                    String stamp = f.length() + "-" + f.lastModified();
                    if (stamp.equals(old.remove(id))) continue;
                    String body = stripHtml(readUtf8(f)).toLowerCase(Locale.ROOT);
                    db.execSQL("INSERT OR REPLACE INTO content VALUES(?,?,?)", new Object[]{id, stamp, body});
                    db.execSQL("DELETE FROM grams WHERE docid=?", new Object[]{id});
                    db.execSQL("INSERT INTO grams(docid,words) VALUES(?,?)", new Object[]{id, tokens(body, Integer.MAX_VALUE)});
                }
                for (String id : old.keySet()) {
                    db.execSQL("DELETE FROM content WHERE id=?", new Object[]{id});
                    db.execSQL("DELETE FROM grams WHERE docid=?", new Object[]{id});
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }

            int sqlCount = Math.min(q.size(), MAX_SQL_TERMS);
            boolean checkRestInJava = q.size() > sqlCount;
            StringBuilder clause = new StringBuilder(checkRestInJava
                ? "SELECT id, body FROM content WHERE "
                : "SELECT id FROM content WHERE ");
            List<String> args = new ArrayList<>(sqlCount + 1);
            for (int i = 0; i < sqlCount; i++) {
                if (i > 0) clause.append(" AND ");
                clause.append("instr(body,?)>0");
                args.add(q.get(i));
            }
            String ftsQuery = buildFtsQuery(q);
            if (!ftsQuery.isEmpty()) {
                clause.append(" AND id IN (SELECT docid FROM grams WHERE words MATCH ?)");
                args.add(ftsQuery);
            }
            Cursor c = db.rawQuery(clause.toString(), args.toArray(new String[0]));
            try {
                while (c.moveToNext()) {
                    if (!checkRestInJava || matchesAll(c.getString(1), q.subList(sqlCount, q.size()))) {
                        result.add(c.getString(0));
                    }
                }
            } finally {
                c.close();
            }
        } catch (Exception ex) {
            for (File dir : dirs) {
                try {
                    File f = new File(dir, "body");
                    if (f.isFile() && matchesAll(stripHtml(readUtf8(f)), q)) result.add(dir.getName());
                } catch (Exception ignored) {}
            }
        } finally {
            if (db != null) db.close();
        }
        return result;
    }

    static synchronized void remove(Context ctx, String id) {
        if (ctx == null || id == null || id.isEmpty()) return;
        File dbFile = ctx.getDatabasePath(DB_NAME);
        if (dbFile == null || !dbFile.isFile()) return;
        SQLiteDatabase db = null;
        try {
            db = ctx.openOrCreateDatabase(DB_NAME, 0, null);
            db.beginTransaction();
            try {
                db.execSQL("DELETE FROM content WHERE id=?", new Object[]{id});
                db.execSQL("DELETE FROM grams WHERE docid=?", new Object[]{id});
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } catch (Exception ignored) {
        } finally {
            if (db != null) db.close();
        }
    }

    static String buildFtsQuery(List<String> terms) {
        List<String> multi = new ArrayList<>();
        for (String t : terms) {
            if (t.length() >= 2) multi.add(t);
        }
        if (multi.isEmpty()) return "";
        multi.sort((a, b) -> Integer.compare(b.length(), a.length()));
        Set<String> grams = new LinkedHashSet<>();
        for (String t : multi) {
            for (int i = 0; i + 1 < t.length() && grams.size() < 12; i++) {
                grams.add(gram(t, i));
            }
            if (grams.size() >= 12) break;
        }
        return String.join(" ", grams);
    }

    static String stripHtml(String html) {
        if (html == null || html.isEmpty()) return "";
        String s = html;
        if (s.indexOf('<') >= 0) {
            s = COMMENTS.matcher(s).replaceAll(" ");
            s = SCRIPT_STYLE.matcher(s).replaceAll(" ");
            s = BLOCK_TAG.matcher(s).replaceAll(" ");
            s = ANY_TAG.matcher(s).replaceAll("");
        }
        if (s.indexOf('&') >= 0) s = decodeEntities(s);
        return collapseSpace(s);
    }

    private static String decodeEntities(String s) {
        Matcher m = ENTITY.matcher(s);
        StringBuffer out = new StringBuffer(s.length());
        while (m.find()) {
            String ent = m.group(1);
            String repl = entityValue(ent);
            if (repl != null) m.appendReplacement(out, Matcher.quoteReplacement(repl));
        }
        m.appendTail(out);
        return out.toString();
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
            default: return null;
        }
    }

    private static String collapseSpace(String s) {
        StringBuilder b = new StringBuilder(s.length());
        boolean inSpace = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == '\u00A0') {
                if (!inSpace) {
                    b.append(' ');
                    inSpace = true;
                }
            } else {
                b.append(c);
                inSpace = false;
            }
        }
        int len = b.length();
        if (len > 0 && b.charAt(len - 1) == ' ') b.setLength(len - 1);
        return b.toString();
    }

    private static boolean isAsciiWord(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }

    private static int clampEnd(String s, int minEnd, int end) {
        if (end < s.length() && isAsciiWord(s.charAt(end)) && end > 0 && isAsciiWord(s.charAt(end - 1))) {
            int floor = Math.max(minEnd, end - 12);
            for (int i = end - 1; i >= floor; i--) {
                if (Character.isWhitespace(s.charAt(i))) {
                    end = i;
                    break;
                }
            }
        }
        if (end > 0 && end < s.length() && Character.isHighSurrogate(s.charAt(end - 1))) end--;
        return end;
    }

    private static String readUtf8(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }
}
