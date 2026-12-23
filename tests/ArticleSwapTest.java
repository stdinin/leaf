package studio.leaf.reader;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/** Filesystem-level checks of publication, rollback and startup recovery. */
public final class ArticleSwapTest {
    private static final byte[] ORIGINAL_IMAGE = {0, 42, -1, -107, 2, 7};
    private static final String ORIGINAL_META = "{\"title\":\"原文\",\"missing\":1}";
    private static final String STATE = "{\"marks\":\"[{\\\"text\\\":\\\"摘录\\\"}]\",\"spot\":\"42\"}";

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void write(File dir, String key, String value) throws IOException {
        Files.write(new File(dir, key).toPath(), value.getBytes(StandardCharsets.UTF_8));
    }

    private static void expect(File dir, String key, String expected) throws IOException {
        byte[] bytes = Files.readAllBytes(new File(dir, key).toPath());
        check(Arrays.equals(bytes, expected.getBytes(StandardCharsets.UTF_8)), dir + "/" + key);
    }

    private interface Operation { void run() throws IOException; }

    private static void mustFail(Operation operation, String reason) throws IOException {
        try {
            operation.run();
            throw new AssertionError("Should reject " + reason);
        } catch (IOException expected) {
            // Verify the actual on-disk state after the failed operation at the call site.
        }
    }

    private static File original(File shelf, String id) throws IOException {
        File dir = Files.createDirectory(new File(shelf, id).toPath()).toFile();
        write(dir, "body", "<p>原文</p><img src=\"i0\">");
        write(dir, "meta", ORIGINAL_META);
        Files.write(new File(dir, "i0").toPath(), ORIGINAL_IMAGE);
        write(dir, "i12", "second image");
        write(dir, "auto-images", "1");
        write(dir, "links", "[\"image-url\"]");
        write(dir, "state.json", STATE);
        write(dir, "index", "old search cache");
        write(dir, ".fetch", "partial image");
        return dir;
    }

    private static File staged(File shelf, int version) throws IOException {
        File stage = ArticleSwap.stage(shelf);
        write(stage, "body", "article-" + version);
        write(stage, "meta", "{\"version\":" + version + "}");
        write(stage, "i0", "image-" + version);
        write(stage, "i1", "additional-" + version);
        return stage;
    }

    private static void expectOriginal(File dir, String state) throws IOException {
        expect(dir, "body", "<p>原文</p><img src=\"i0\">");
        expect(dir, "meta", ORIGINAL_META);
        check(Arrays.equals(ORIGINAL_IMAGE, Files.readAllBytes(new File(dir, "i0").toPath())), "original i0");
        expect(dir, "i12", "second image");
        expect(dir, "auto-images", "1");
        expect(dir, "links", "[\"image-url\"]");
        expect(dir, "state.json", state);
        check(!new File(dir, "i1").exists(), "new media leaked into original");
    }

    private static void repeatedReplace(File shelf) throws IOException {
        File dir = original(shelf, "101");
        check(!ArticleSwap.hasMediaHistory(dir), "unexpected media history");
        mustFail(() -> ArticleSwap.prepareRestore(dir), "missing original");
        check(shelf.list().length == 1, "failed preparation left a staging directory");
        String state = STATE;
        for (int version = 1; version <= 3; version++) {
            File next = staged(shelf, version);
            ArticleSwap.replace(dir, next);
            check(!next.exists() && shelf.list().length == 1, "leftover swaps");
            expect(dir, "body", "article-" + version);
            expect(dir, "meta", "{\"version\":" + version + "}");
            expect(dir, "i0", "image-" + version);
            expect(dir, "i1", "additional-" + version);
            expect(dir, "state.json", state);
            for (String obsolete : new String[]{"i12", "links", "auto-images", "index", ".fetch"})
                check(!new File(dir, obsolete).exists(), "obsolete " + obsolete);
            check(ArticleSwap.hasMediaHistory(dir), "missing media history");
            // Simulate progress changes after each replacement, including before restore.
            state = STATE.replace("42", Integer.toString(42 + version));
            write(dir, "state.json", state);
        }
        File restore = ArticleSwap.prepareRestore(dir);
        expect(dir, "body", "article-3");
        ArticleSwap.replace(dir, restore);
        expectOriginal(dir, state);

        // An edit made before the first replacement already has an original body.
        File edited = original(shelf, "102");
        write(edited, "original", "before local edit");
        ArticleSwap.replace(edited, staged(shelf, 4));
        ArticleSwap.replace(edited, ArticleSwap.prepareRestore(edited));
        expect(edited, "body", "before local edit");
        expect(edited, "state.json", STATE);
    }

    private static void rejectedChanges(File shelf) throws IOException {
        File dir = original(shelf, "201");
        for (String missing : new String[]{"body", "meta", "empty-meta", "state-collision"}) {
            File stage = staged(shelf, 1);
            if ("empty-meta".equals(missing)) write(stage, "meta", "");
            else if ("state-collision".equals(missing)) write(stage, "state.json", "unexpected");
            else Files.delete(new File(stage, missing).toPath());
            mustFail(() -> ArticleSwap.replace(dir, stage), missing);
            expectOriginal(dir, STATE);
            check(!ArticleSwap.hasMediaHistory(dir), "old article changed on rejection");
            Archive.deleteTree(stage);
        }

        File saved = original(shelf, ".previous-201");
        write(saved, "body", "retain until recovery");
        File waiting = staged(shelf, 2);
        mustFail(() -> ArticleSwap.replace(dir, waiting), "previous directory collision");
        expectOriginal(dir, STATE);
        expect(saved, "body", "retain until recovery");
        Archive.deleteTree(saved);
        Archive.deleteTree(waiting);

        // Inject a deterministic publication failure after the first rename.
        // All staging, copying, rollback and read-back use the actual filesystem.
        boolean[] attempted = {false};
        File failing = new File(staged(shelf, 3).getPath()) {
            @Override public boolean renameTo(File dest) {
                check(!dir.exists() && saved.isDirectory(), "did not reach publication");
                attempted[0] = true;
                return false;
            }
        };
        mustFail(() -> ArticleSwap.replace(dir, failing), "failed publication");
        check(attempted[0] && !saved.exists(), "rollback not completed");
        expectOriginal(dir, STATE);
        expect(dir, "index", "old search cache");
        Archive.deleteTree(failing);
    }

    private static void restart(File shelf) throws IOException {
        // Process interrupted between the two renames, after publication, or
        // with an incomplete destination. Recovery must keep a usable version.
        File lost = original(shelf, "301");
        File previous = new File(shelf, ".previous-301");
        Files.move(lost.toPath(), previous.toPath());
        File published = original(shelf, "302");
        write(published, "body", "published version");
        File completed = original(shelf, ".previous-302");
        File incomplete = original(shelf, "303");
        Files.delete(new File(incomplete, "meta").toPath());
        File retained = original(shelf, ".previous-303");
        File fresh = staged(shelf, 1);
        File stale = staged(shelf, 2);
        check(stale.setLastModified(System.currentTimeMillis() - 2 * 86400000L), "age stale stage");
        ArticleSwap.recover(shelf);
        ArticleSwap.recover(shelf); // a second startup must be harmless
        expectOriginal(lost, STATE);
        check(!previous.exists(), "lost version not returned");
        expect(published, "body", "published version");
        check(!completed.exists(), "obsolete backup not reclaimed");
        expectOriginal(retained, STATE);
        check(fresh.isDirectory() && !stale.exists(), "incorrect staging cleanup");
    }

    public static void main(String[] args) throws Exception {
        File shelf = Files.createTempDirectory("leaf-swap-").toFile();
        try {
            repeatedReplace(shelf);
            rejectedChanges(shelf);
            restart(shelf);
            System.out.println("PASS ArticleSwap: repeated replacement, media/state restore, missing inputs, collisions, rollback, recovery");
        } finally {
            Archive.deleteTree(shelf);
        }
    }
}
