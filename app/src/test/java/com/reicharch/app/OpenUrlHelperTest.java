package com.reicharch.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OpenUrlHelperTest {
    @TempDir
    Path temp;

    private static final File SCRIPT = new File("src/main/assets/bootstrap/xdg-open");

    private int runScript(String url, Path queue) throws Exception {
        ProcessBuilder pb = new ProcessBuilder("/bin/sh", SCRIPT.getPath(), url)
                .redirectErrorStream(true);
        pb.environment().put("REICH_OPEN_URL_DIR", queue.toString());
        Process r = pb.start();
        r.getInputStream().readAllBytes();
        return r.waitFor();
    }

    @Test
    void xdgOpenQueuesAllowedUrlsAtomically() throws Exception {
        Path queue = temp.resolve("q");
        assertEquals(0, runScript("https://opencode.ai/docs?a=1&b=2", queue));
        File[] files = queue.toFile().listFiles();
        assertTrue(files != null && files.length == 1);
        String body = new String(Files.readAllBytes(files[0].toPath()),
                StandardCharsets.UTF_8);
        assertEquals("https://opencode.ai/docs?a=1&b=2\n", body);
        assertFalse(files[0].getName().startsWith("."));
    }

    @Test
    void xdgOpenRejectsUnsafeSchemesAndQueuesDistinctFiles() throws Exception {
        Path queue = temp.resolve("q");
        assertNotEquals(0, runScript("file:///etc/passwd", queue));
        assertFalse(queue.toFile().isDirectory());
        assertEquals(0, runScript("http://example.com/a", queue));
        assertEquals(0, runScript("mailto:someone@example.com", queue));
        File[] files = queue.toFile().listFiles();
        assertTrue(files != null && files.length == 2);
        List<String> names = Arrays.asList(files[0].getName(), files[1].getName());
        assertNotEquals(names.get(0), names.get(1));
    }

    @Test
    void rootAssetQuoteIsShellSafe() {
        assertEquals("'plain/path'", RootAsset.shq("plain/path"));
        assertEquals("'a'\\''b'", RootAsset.shq("a'b"));
        assertEquals("'$HOME `id`'", RootAsset.shq("$HOME `id`"));
    }
}
