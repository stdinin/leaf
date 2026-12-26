package studio.leaf.reader;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.*;
import org.json.*;

/** Per-article heavy state storage (state.json) and mtime-validated shelf metadata cache. */
final class ShelfIndex {
    static final String STATE_FILE = "state.json";
    static final Set<String> HEAVY = Collections.unmodifiableSet(
        new HashSet<>(Arrays.asList("marks", "outline", "spot")));

    private static final Object STATE_LOCK = new Object();
    private static final int PREVIEW_LIMIT = 240;
    private static final Pattern COMMENTS = Pattern.compile("<!--[\\s\\S]*?-->");
    private static final Pattern SCRIPT_STYLE = Pattern.compile("(?is)<(script|style)\\b[^>]*>[\\s\\S]*?</\\1>");
    private static final Pattern BLOCK_TAG = Pattern.compile("(?i)</?(?:p|div|br|li|tr|td|th|h[1-6]|blockquote|pre|hr|section|article|figcaption)\\b[^>]*>");
    private static final Pattern ANY_TAG = Pattern.compile("</?[a-zA-Z][^>]*>");
    private static final Pattern ENTITY = Pattern.compile("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);");

    static String readState(File shelf, String field, String id, String legacyFallback) {
        if (shelf == null || field == null || !HEAVY.contains(field) || !validId(id)) return legacyFallback;
        File file = new File(new File(shelf, id), STATE_FILE);
        if (!file.isFile()) return legacyFallback;
        try {
            JSONObject obj = new JSONObject(readUtf8(file));
            if (obj.has(field) && !obj.isNull(field)) return obj.getString(field);
        } catch (Exception ignored) {}
        return legacyFallback;
    }

    static boolean writeState(File shelf, String field, String id, String value) {
        if (shelf == null || field == null || !HEAVY.contains(field) || !validId(id)) return false;
        File dir = new File(shelf, id);
        if (!dir.isDirectory()) return false;
        synchronized (STATE_LOCK) {
            File file = new File(dir, STATE_FILE);
            JSONObject obj = loadStateLocked(file);
            try {
                if (value == null) {
                    obj.remove(field);
                    if (obj.length() == 0) {
                        if (file.exists()) Files.deleteIfExists(file.toPath());
                        return true;
                    }
                } else {
                    obj.put(field, value);
                }
                atomicWrite(file, obj.toString().getBytes(StandardCharsets.UTF_8));
                return true;
            } catch (Exception ex) {
                return false;
            }
        }
    }

    static JSONObject readAllState(File shelf, String id) {
        JSONObject out = new JSONObject();
        if (shelf == null || !validId(id)) return out;
        File file = new File(new File(shelf, id), STATE_FILE);
        if (!file.isFile()) return out;
        try {
            JSONObject raw = new JSONObject(readUtf8(file));
            for (String key : HEAVY) {
                if (raw.has(key) && !raw.isNull(key)) out.put(key, raw.getString(key));
            }
        } catch (Exception ignored) {}
        return out;
    }

    static boolean writeAllState(File shelf, String id, JSONObject src) {
        if (shelf == null || !validId(id)) return false;
        File dir = new File(shelf, id);
        if (!dir.isDirectory()) return false;
        synchronized (STATE_LOCK) {
            File file = new File(dir, STATE_FILE);
            JSONObject next = new JSONObject();
            try {
                if (src != null) {
                    for (String key : HEAVY) {
                        if (src.has(key) && !src.isNull(key)) next.put(key, src.getString(key));
                    }
                }
                if (next.length() == 0) {
                    if (file.exists()) Files.deleteIfExists(file.toPath());
                    return true;
                }
                atomicWrite(file, next.toString().getBytes(StandardCharsets.UTF_8));
                return true;
            } catch (Exception ex) {
                return false;
            }
        }
    }

    static void mergeStateInto(File shelf, String id, JSONObject dest) {
        if (dest == null) return;
        JSONObject state = readAllState(shelf, id);
        for (String key : HEAVY) {
            if (state.has(key)) {
                try { dest.put(key, state.getString(key)); } catch (JSONException ignored) {}
            }
        }
    }

    /** Overlays state.json heavy fields (for live and trashed articles) onto a copy of prefs.getAll(). */
    static Map<String, Object> overlayAll(File shelf, Map<String, ?> prefsAll) {
        Map<String, Object> merged = new HashMap<>();
        if (prefsAll != null) merged.putAll(prefsAll);
        if (shelf == null || !shelf.isDirectory()) return merged;
        File[] dirs = shelf.listFiles(f -> f.isDirectory() && f.getName().matches("(trash-)?[0-9]+"));
        if (dirs == null) return merged;
        for (File dir : dirs) {
            String dirName = dir.getName();
            String id = dirName.startsWith("trash-") ? dirName.substring(6) : dirName;
            JSONObject state = readAllState(shelf, dirName);
            for (String key : HEAVY) {
                if (state.has(key)) merged.put(key + id, state.optString(key));
            }
        }
        return merged;
    }

    static void removeState(File shelf, String id) {
        if (shelf == null || !validId(id)) return;
        synchronized (STATE_LOCK) {
            File file = new File(new File(shelf, id), STATE_FILE);
            if (file.exists()) file.delete();
        }
    }

    static final class MetaCache {
        static final class Entry {
            final String preview;
            final long metaModified;
            final long metaLength;
            final long bodyModified;
            final long bodyLength;
            private final JSONObject raw;

            Entry(JSONObject raw, String preview, long metaModified, long metaLength, long bodyModified, long bodyLength) {
                this.raw = raw;
                this.preview = preview;
                this.metaModified = metaModified;
                this.metaLength = metaLength;
                this.bodyModified = bodyModified;
                this.bodyLength = bodyLength;
            }

            /** Returns a defensive shallow copy so callers can attach transient fields (e.g. snippet). */
            JSONObject meta() {
                JSONObject copy = new JSONObject();
                Iterator<String> keys = raw.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    try { copy.put(k, raw.get(k)); } catch (JSONException ignored) {}
                }
                return copy;
            }

            boolean matches(long mMod, long mLen, long bMod, long bLen) {
                return metaModified == mMod && metaLength == mLen
                    && bodyModified == bMod && bodyLength == bLen;
            }
        }

        private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();

        // Keep a small lookup for articles without a loaded preview, including trash.
        private static final class ImportEntry {
            final long modified,length;
            final String link;
            ImportEntry(long modified,long length,String link){
                this.modified=modified;this.length=length;this.link=link;
            }
        }
        private final ConcurrentHashMap<String,ImportEntry> imports=new ConcurrentHashMap<>();
        String importLink(File dir,String excerptFlag)throws IOException,JSONException{
            String id=dir.getName();
            File file=new File(dir,"meta");
            long modified=file.lastModified(),length=file.length();
            ImportEntry old=imports.get(id);
            if(old!=null&&modified!=0&&modified==old.modified&&length==old.length)return old.link;
            Entry cached=entries.get(id);
            JSONObject raw=cached!=null&&modified!=0&&cached.metaModified==modified&&cached.metaLength==length
                ?cached.raw:new JSONObject(readUtf8(file));
            String link=raw.optBoolean(excerptFlag)?null:ZhLinks.canonical(raw.optString("url"));
            imports.put(id,new ImportEntry(modified,length,link));
            return link;
        }

        // Imports need URL and excerpt flags only. Never load a body on a cache miss.
        JSONObject metadataOnly(File dir) throws IOException, JSONException {
            Entry cached = entries.get(dir.getName());
            File file = new File(dir, "meta");
            if (cached != null && cached.metaModified == file.lastModified() && cached.metaLength == file.length())
                return cached.meta();
            return new JSONObject(readUtf8(file));
        }

        Entry get(File dir) throws IOException, JSONException {
            String id = dir.getName();
            File metaFile = new File(dir, "meta");
            File bodyFile = new File(dir, "body");
            long mMod = metaFile.lastModified();
            long mLen = metaFile.length();
            long bMod = bodyFile.isFile() ? bodyFile.lastModified() : 0L;
            long bLen = bodyFile.isFile() ? bodyFile.length() : 0L;

            Entry cached = entries.get(id);
            if (cached != null && cached.matches(mMod, mLen, bMod, bLen)) return cached;

            JSONObject raw = new JSONObject(readUtf8(metaFile));
            String preview = raw.optString("preview");
            if (preview.isEmpty() && bodyFile.isFile()) {
                preview = extractPreview(readUtf8(bodyFile));
            }
            Entry fresh = new Entry(raw, preview, mMod, mLen, bMod, bLen);
            entries.put(id, fresh);
            return fresh;
        }

        void invalidate(String id) {
            if (id != null) { entries.remove(id); imports.remove(id); imports.remove("trash-"+id); }
        }

        void clear() {
            imports.clear();
            entries.clear();
        }

        int size() {
            return entries.size();
        }
    }

    private static boolean validId(String id) {
        return id != null && !id.isEmpty()
            && id.indexOf('/') < 0 && id.indexOf('\\') < 0
            && !id.equals(".") && !id.equals("..");
    }

    private static JSONObject loadStateLocked(File file) {
        if (!file.isFile()) return new JSONObject();
        try {
            return new JSONObject(readUtf8(file));
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    private static void atomicWrite(File dest, byte[] data) throws IOException {
        Path parent = dest.getParentFile().toPath();
        Path temp = Files.createTempFile(parent, ".state-", ".tmp");
        try {
            Files.write(temp, data);
            try {
                Files.move(temp, dest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temp, dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static String extractPreview(String html) {
        String s = COMMENTS.matcher(html).replaceAll(" ");
        s = SCRIPT_STYLE.matcher(s).replaceAll(" ");
        s = BLOCK_TAG.matcher(s).replaceAll(" ");
        s = ANY_TAG.matcher(s).replaceAll("");
        if (s.indexOf('&') >= 0) s = decodeEntities(s);
        StringBuilder out = new StringBuilder(Math.min(s.length(), PREVIEW_LIMIT));
        boolean inSpace = true;
        for (int i = 0; i < s.length() && out.length() < PREVIEW_LIMIT; i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == '\u00A0') {
                if (!inSpace) {
                    out.append(' ');
                    inSpace = true;
                }
            } else {
                out.append(c);
                inSpace = false;
            }
        }
        int len = out.length();
        if (len > 0 && out.charAt(len - 1) == ' ') out.setLength(len - 1);
        if (out.length() > 0 && Character.isHighSurrogate(out.charAt(out.length() - 1))) {
            out.setLength(out.length() - 1);
        }
        return out.toString();
    }

    private static String decodeEntities(String s) {
        Matcher m = ENTITY.matcher(s);
        StringBuffer out = new StringBuffer(s.length());
        while (m.find()) {
            String ent = m.group(1);
            String repl = null;
            if (ent.startsWith("#")) {
                try {
                    int cp = (ent.length() > 1 && (ent.charAt(1) == 'x' || ent.charAt(1) == 'X'))
                        ? Integer.parseInt(ent.substring(2), 16)
                        : Integer.parseInt(ent.substring(1), 10);
                    if (cp > 0 && Character.isValidCodePoint(cp)) repl = new String(Character.toChars(cp));
                } catch (NumberFormatException ignored) {}
            } else {
                switch (ent) {
                    case "amp": repl = "&"; break;
                    case "lt": repl = "<"; break;
                    case "gt": repl = ">"; break;
                    case "quot": repl = "\""; break;
                    case "apos": repl = "'"; break;
                    case "nbsp": repl = " "; break;
                    default: break;
                }
            }
            if (repl != null) m.appendReplacement(out, Matcher.quoteReplacement(repl));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String readUtf8(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }
}
