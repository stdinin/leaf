package studio.leaf.reader;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.FileTime;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Synthetic filesystem regression for the production ShelfIndex on a host JVM.
 * Timings include assertions and OS page caching. They are not Android UI timings.
 */
public final class ShelfScaleTest {
    private static final int ARTICLES = 10_000, MARKS_PER_ARTICLE = 5;

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void write(File dir, String name, String value) throws IOException {
        Files.write(new File(dir, name).toPath(), value.getBytes(StandardCharsets.UTF_8));
    }

    private static String outline(String id) {
        return "[{\"text\":\"目录 " + id + "\",\"index\":0}]";
    }

    private static String spot(String id) {
        return "{\"i\":1,\"fraction\":0.25,\"quote\":\"正文 " + id + "\"}";
    }

    private static void populate(File shelf) throws Exception {
        for (int i = 1; i <= ARTICLES; i++) {
            String id = Integer.toString(i);
            File dir = Files.createDirectory(new File(shelf, id).toPath()).toFile();
            JSONObject meta = new JSONObject().put("title", "文章 " + id).put("source", "测试来源");
            meta.put("url","https://www.zhihu.com/question/3/answer/"+id);
            if(i%10==0)meta.put("manduExcerpts",true);
            // Exercise both stored previews and extraction from HTML.
            if (i % 2 == 0) meta.put("preview", "摘要 " + id);
            write(dir, "meta", meta.toString());
            write(dir, "body", "<p>正文 " + id + " &amp; 内容</p><!-- comment --><script>ignored</script>");
            JSONArray marks = new JSONArray();
            for (int k = 0; k < MARKS_PER_ARTICLE; k++) {
                String key = id + "-" + k;
                marks.put(new JSONObject().put("id", key).put("text", "摘录 " + key)
                    .put("memo", "批注 " + key).put("color", k).put("time", 1700000000000L + i * 10 + k));
            }
            JSONObject state = new JSONObject().put("marks", marks.toString())
                .put("outline", outline(id)).put("spot", spot(id));
            check(ShelfIndex.writeAllState(shelf, id, state), "write state " + id);
        }
    }

    private static long scan(File[] docs, ShelfIndex.MetaCache cache,
                             ShelfIndex.MetaCache.Entry[] entries, boolean reuse) throws Exception {
        long start = System.nanoTime();
        for (int i = 0; i < docs.length; i++) {
            String id = docs[i].getName();
            ShelfIndex.MetaCache.Entry entry = cache.get(docs[i]);
            if (reuse) check(entries[i] == entry, "unexpected cache miss " + id);
            else entries[i] = entry;
            JSONObject meta = entry.meta();
            check(("文章 " + id).equals(meta.getString("title")), "wrong title " + id);
            String expected = Integer.parseInt(id) % 2 == 0 ? "摘要 " + id : "正文 " + id + " & 内容";
            check(expected.equals(entry.preview), "wrong preview " + id);
            check(!meta.has("snippet"), "transient metadata leaked " + id);
            meta.put("snippet", "仅本次搜索可见");
        }
        check(cache.size() == ARTICLES, "cache size " + cache.size());
        return System.nanoTime() - start;
    }

    private static void verifyState(File shelf, File[] docs) throws Exception {
        int count = 0;
        for (File doc : docs) {
            String id = doc.getName();
            JSONObject state = ShelfIndex.readAllState(shelf, id);
            check(spot(id).equals(state.getString("spot")), "reading position " + id);
            check(outline(id).equals(state.getString("outline")), "outline " + id);
            JSONArray marks = new JSONArray(state.getString("marks"));
            check(marks.length() == MARKS_PER_ARTICLE, "mark count " + id);
            for (int k = 0; k < marks.length(); k++) {
                JSONObject mark = marks.getJSONObject(k);
                String key = id + "-" + k;
                check(key.equals(mark.getString("id")) && ("摘录 " + key).equals(mark.getString("text"))
                    && ("批注 " + key).equals(mark.getString("memo")) && k == mark.getInt("color"),
                    "incorrect mark " + key);
                count++;
            }
        }
        check(count == ARTICLES * MARKS_PER_ARTICLE, "total marks " + count);
    }

    private static void verifyMutations(File shelf, ShelfIndex.MetaCache cache) throws Exception {
        File first = new File(shelf, "1");
        ShelfIndex.MetaCache.Entry before = cache.get(first);
        String marks = ShelfIndex.readState(shelf, "marks", "1", "");
        check(!marks.isEmpty(), "missing marks before update");
        check(ShelfIndex.writeState(shelf, "spot", "1", "{\"top\":true}"), "update spot");
        check(cache.get(first) == before, "state-only update invalidated metadata");
        Map<String, Object> overlay = ShelfIndex.overlayAll(shelf, Collections.singletonMap("spot1", "old"));
        check(overlay.size() == ARTICLES * 3, "incomplete snapshot");
        check("{\"top\":true}".equals(overlay.get("spot1")) && marks.equals(overlay.get("marks1"))
            && outline("1").equals(overlay.get("outline1")), "state update lost sibling fields");

        // Change length but force the old timestamp. Then change only the
        // timestamp of same-length metadata, avoiding dependence on FS precision.
        write(first, "body", "<p>更新后的正文</p>");
        Files.setLastModifiedTime(new File(first, "body").toPath(), FileTime.fromMillis(before.bodyModified));
        ShelfIndex.MetaCache.Entry body = cache.get(first);
        check("更新后的正文".equals(body.preview), "stale body preview");
        File meta = new File(first, "meta");
        String raw = new String(Files.readAllBytes(meta.toPath()), StandardCharsets.UTF_8);
        write(first, "meta", raw.replace("文章 1", "新文 1"));
        Files.setLastModifiedTime(meta.toPath(), FileTime.fromMillis(body.metaModified + 5000));
        check(meta.length() == body.metaLength, "metadata fixture size");
        check("新文 1".equals(cache.metadataOnly(first).getString("title")), "stale import metadata");
        check("新文 1".equals(cache.get(first).meta().getString("title")), "stale title");
        cache.invalidate("1");
        check(cache.size() == ARTICLES - 1, "single invalidation");
        cache.clear();
        check(cache.size() == 0, "cache clear");
        check("更新后的正文".equals(cache.get(first).preview), "rebuild after clear");
    }

    public static void main(String[] args) throws Exception {
        File shelf = Files.createTempDirectory("leaf-shelf-scale-").toFile();
        try {
            long start = System.nanoTime();
            populate(shelf);
            File[] docs = shelf.listFiles(f -> f.isDirectory() && f.getName().matches("[0-9]+"));
            check(docs != null && docs.length == ARTICLES, "article count");
            long write = System.nanoTime() - start;
            ShelfIndex.MetaCache cache = new ShelfIndex.MetaCache();
            ShelfIndex.MetaCache.Entry[] entries = new ShelfIndex.MetaCache.Entry[ARTICLES];
            long first = scan(docs, cache, entries, false);
            long second = scan(docs, cache, entries, true);
            start = System.nanoTime();
            verifyState(shelf, docs);
            long read = System.nanoTime() - start;
            long begin=System.nanoTime();
            int baseline=0;
            for(File doc:docs){
                JSONObject meta=cache.metadataOnly(doc);
                if(!meta.optBoolean("manduExcerpts")&&ZhLinks.canonical(meta.optString("url"))!=null)baseline++;
            }
            long old=System.nanoTime()-begin;
            for(int pass=0;pass<2;pass++){
                begin=System.nanoTime();
                int hits=0;
                for(File doc:docs)if(cache.importLink(doc,"manduExcerpts")!=null)hits++;
                check(hits==9000&&hits==baseline,"import lookup");
                System.out.printf(Locale.ROOT,"Import lookup %d %.1f ms vs metadata copy %.1f ms%n",pass,(System.nanoTime()-begin)/1e6,old/1e6);
            }
            verifyMutations(shelf, cache);
            File sample=new File(shelf,"1");
            write(sample,"meta","{\"url\":\"https://zhihu.com/p/789\"}");
            check("https://zhuanlan.zhihu.com/p/789".equals(cache.importLink(sample,"manduExcerpts")),"changed URL");
            write(sample,"meta","{\"url\":\"https://zhihu.com/p/789\",\"manduExcerpts\":true}");
            check(cache.importLink(sample,"manduExcerpts")==null,"stale excerpt");
            System.out.printf(Locale.ROOT,
                "PASS ShelfIndex JVM only (synthetic data, not Android): %d articles, %d marks%n" +
                "Create + enumerate %.1f ms | metadata first %.1f ms, reused %.1f ms (%.1f%% of first) | read + validate state %.1f ms%n",
                ARTICLES, ARTICLES * MARKS_PER_ARTICLE, write / 1e6, first / 1e6,
                second / 1e6, 100.0 * second / first, read / 1e6);
        } finally {
            Archive.deleteTree(shelf);
        }
    }
}
