package com.reicharch.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GalleryIndexTest {
    @TempDir
    Path temp;

    private static String runShell(String script) throws Exception {
        Process process = new ProcessBuilder("/bin/sh", "-c", script)
                .redirectErrorStream(true)
                .start();
        byte[] out = process.getInputStream().readAllBytes();
        int code = process.waitFor();
        assertEquals(0, code, new String(out, StandardCharsets.UTF_8));
        return new String(out, StandardCharsets.UTF_8);
    }

    private static void write(Path path, String text) throws Exception {
        Files.write(path, text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    @Test
    void recognizesSupportedImagesAndLegacyCacheNames() {
        assertTrue(GalleryIndex.isImageName("shot.png"));
        assertTrue(GalleryIndex.isImageName("SHOT.JPEG"));
        assertTrue(GalleryIndex.isImageName("a.webp"));
        assertTrue(GalleryIndex.isImageName("a.bmp"));
        assertTrue(GalleryIndex.isImageName("a.heic"));
        assertFalse(GalleryIndex.isImageName("notes.txt"));
        assertFalse(GalleryIndex.isImageName("g_abc.png.part"));
        assertFalse(GalleryIndex.isImageName(null));

        assertTrue(GalleryIndex.isLegacyCacheName("r1_old.png"));
        assertTrue(GalleryIndex.isLegacyCacheName("r0_shot.jpg"));
        assertFalse(GalleryIndex.isLegacyCacheName("g_0123456789ab.png"));
        assertFalse(GalleryIndex.isLegacyCacheName("r1.png"));
    }

    @Test
    void cacheNameIsStableAndDistinctForNestedSameBasenames() {
        String a = GalleryIndex.cacheNameFor("/root/a/shot.PNG");
        String aAgain = GalleryIndex.cacheNameFor("/root/a/shot.PNG");
        String b = GalleryIndex.cacheNameFor("/root/b/shot.PNG");
        assertEquals(a, aAgain);
        assertNotEquals(a, b);
        assertTrue(a.startsWith("g_"));
        assertTrue(a.endsWith(".png"));
        assertTrue(a.length() <= 3 + 24 + 5);
    }

    @Test
    void recursiveScanFindsImagesAtAnyDepthAndShallowStaysTopLevel()
            throws Exception {
        Path recursive = temp.resolve("tree");
        Path shallow = temp.resolve("flat");
        Files.createDirectories(recursive.resolve("one/two/three"));
        Files.createDirectories(shallow.resolve("nested"));
        Path top = recursive.resolve("top.png");
        Path deep = recursive.resolve("one/two/three/deep shot.JPG");
        Path deepOther = recursive.resolve("one/other.webp");
        Path ignored = recursive.resolve("one/notes.txt");
        Path shallowTop = shallow.resolve("root.png");
        Path shallowNested = shallow.resolve("nested/ignored.png");
        write(top, "top");
        write(deep, "deep");
        write(deepOther, "other");
        write(ignored, "text");
        write(shallowTop, "flat");
        write(shallowNested, "nested");
        Files.setLastModifiedTime(deep, FileTime.fromMillis(1_700_000_200_000L));
        Files.setLastModifiedTime(top, FileTime.fromMillis(1_700_000_100_000L));
        Files.setLastModifiedTime(deepOther,
                FileTime.fromMillis(1_700_000_050_000L));
        Files.setLastModifiedTime(shallowTop,
                FileTime.fromMillis(1_700_000_025_000L));

        List<GalleryIndex.Root> roots = Arrays.asList(
                new GalleryIndex.Root(recursive.toString(), true),
                new GalleryIndex.Root(shallow.toString(), false));
        List<GalleryIndex.Entry> entries =
                GalleryIndex.parseManifest(runShell(GalleryIndex.scanScript(roots)));
        GalleryIndex.sortNewestFirst(entries);

        List<String> sources = new ArrayList<>();
        for (GalleryIndex.Entry entry : entries) {
            sources.add(entry.source);
        }
        assertEquals(4, sources.size());
        assertTrue(sources.contains(top.toString()));
        assertTrue(sources.contains(deep.toString()));
        assertTrue(sources.contains(deepOther.toString()));
        assertTrue(sources.contains(shallowTop.toString()));
        assertFalse(sources.contains(ignored.toString()));
        assertFalse(sources.contains(shallowNested.toString()));
        assertEquals(deep.toString(), sources.get(0));
        assertTrue(entries.get(0).mtimeMs >= 1_700_000_200_000L);
    }

    @Test
    void parseManifestDeduplicatesAndSkipsMalformedRecords() {
        String manifest = "noise " + GalleryIndex.BEGIN + "\0"
                + "1700000000.5 /a/one.png\0"
                + "1700000001.25 /b/two shot.JPG\0"
                + "1700000000.5 /a/one.png\0"
                + "bad /c/nope.png\0"
                + "1700000002 /c/notes.txt\0"
                + GalleryIndex.END + "\n";
        List<GalleryIndex.Entry> entries = GalleryIndex.parseManifest(manifest);
        assertEquals(2, entries.size());
        assertEquals("/a/one.png", entries.get(0).source);
        assertEquals(1_700_000_000_500L, entries.get(0).mtimeMs);
        assertEquals("/b/two shot.JPG", entries.get(1).source);
        assertEquals(1_700_000_001_250L, entries.get(1).mtimeMs);
    }

    @Test
    void copyScriptCopiesNestedImagesAndHandlesSpacesAndQuotes()
            throws Exception {
        Path a = temp.resolve("src/a");
        Path b = temp.resolve("src/b");
        Files.createDirectories(a);
        Files.createDirectories(b);
        Path first = a.resolve("shot's pic.png");
        Path second = b.resolve("shot's pic.png");
        write(first, "first-image");
        write(second, "second-image");
        long mtime = 1_700_000_123_000L;
        Files.setLastModifiedTime(first, FileTime.fromMillis(mtime));

        Path cache = temp.resolve("cache dir");
        List<GalleryIndex.CopyOp> ops = Arrays.asList(
                new GalleryIndex.CopyOp(first.toString(),
                        GalleryIndex.cacheNameFor(first.toString())),
                new GalleryIndex.CopyOp(second.toString(),
                        GalleryIndex.cacheNameFor(second.toString())));
        runShell(GalleryIndex.copyScript(cache.toFile(), ops));

        File firstOut = cache.resolve(ops.get(0).cacheName).toFile();
        File secondOut = cache.resolve(ops.get(1).cacheName).toFile();
        assertTrue(firstOut.isFile());
        assertTrue(secondOut.isFile());
        assertNotEquals(firstOut.getName(), secondOut.getName());
        assertEquals("first-image", read(firstOut.toPath()));
        assertEquals("second-image", read(secondOut.toPath()));
        assertTrue(Math.abs(firstOut.lastModified() - mtime) < 2000);
        assertFalse(new File(cache.toFile(),
                ops.get(0).cacheName + ".part").exists());
    }

    @Test
    void copyScriptKeepsExistingCachedFile() throws Exception {
        Path src = temp.resolve("new.png");
        write(src, "new");
        Path cache = temp.resolve("cache");
        Files.createDirectories(cache);
        GalleryIndex.CopyOp op = new GalleryIndex.CopyOp(
                src.toString(), GalleryIndex.cacheNameFor(src.toString()));
        Path cached = cache.resolve(op.cacheName);
        write(cached, "old");
        runShell(GalleryIndex.copyScript(cache.toFile(),
                Collections.singletonList(op)));
        assertEquals("old", read(cached));
    }
}
