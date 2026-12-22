package studio.leaf.reader;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class Bridge {
    public static void main(String[] args) throws Exception {
        Path tmp = Path.of(args[1]);
        Path entry = tmp.resolve("73");
        if ("write".equals(args[0])) {
            Files.createDirectory(entry);
            Files.writeString(entry.resolve("meta"), "{\"title\":\"原文\",\"source\":\"拾页\"}");
            Files.writeString(entry.resolve("body"), "<p>测试正文</p><img src=\"i0\">");
            Files.write(entry.resolve("i0"), new byte[]{1, 3, 5, 7});
            Archive.backup(Files.newOutputStream(tmp.resolve("android.zip")),
                new File[]{entry.toFile()}, Map.of("73", "{\"tag\":\"保留标签\",\"marks\":\"[]\"}"));
        } else {
            File[] result = Archive.unpack(Files.newInputStream(tmp.resolve("desktop.zip")),
                tmp.resolve("read").toFile());
            if (result.length != 1) throw new AssertionError("wrong article count");
            Path article = result[0].toPath();
            for (String name : List.of("body","meta","i0")) {
                if (Files.mismatch(entry.resolve(name), article.resolve(name)) != -1)
                    throw new AssertionError(name);
            }
            String prefs = Files.readString(article.resolve("prefs"));
            if (!prefs.contains("保留标签") || !prefs.contains("电脑批注"))
                throw new AssertionError("missing edits");
        }
    }
}
