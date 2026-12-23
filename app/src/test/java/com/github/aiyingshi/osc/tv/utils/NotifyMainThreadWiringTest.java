package com.github.aiyingshi.osc.tv.utils;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertTrue;

public class NotifyMainThreadWiringTest {

    @Test
    public void toastEntryPostsToMainThreadFromBackground() throws Exception {
        String notify = read("app/src/main/java/com/github/aiyingshi/osc/tv/utils/Notify.java");
        String show = section(notify, "public static void show(String text)", "public static void progress");
        assertTrue("background callers must be posted to the main thread",
                show.contains("Looper.myLooper() == Looper.getMainLooper()"));
        assertTrue(show.contains("App.post(() -> get().makeText(text))"));
    }

    private static String section(String source, String start, String end) {
        int begin = source.indexOf(start);
        return source.substring(begin, source.indexOf(end, begin));
    }

    private static Path root() {
        return Files.exists(Path.of("app")) ? Path.of("") : Path.of("..");
    }

    private static String read(String file) throws Exception {
        return Files.readString(root().resolve(file), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
