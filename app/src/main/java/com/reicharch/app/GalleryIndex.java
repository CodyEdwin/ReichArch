package com.reicharch.app;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure helpers for the image gallery: recursive manifest scanning, stable
 * cache keys and copy scripts. No Android classes, so it is unit-testable on
 * the host JVM.
 */
public final class GalleryIndex {
    /** Extensions BitmapFactory can decode (first frame for animated images). */
    static final String[] EXTENSIONS = {
            ".png", ".jpg", ".jpeg", ".webp", ".gif", ".bmp", ".heic", ".heif"
    };
    static final String BEGIN = "__REICH_GALLERY_BEGIN__";
    static final String END = "__REICH_GALLERY_END__";

    /** A directory searched for images; recursive roots include all subfolders. */
    static final class Root {
        final String path;
        final boolean recursive;

        Root(String path, boolean recursive) {
            this.path = path;
            this.recursive = recursive;
        }
    }

    /** One image found by the root shell manifest scan. */
    static final class Entry {
        final String source;
        final long mtimeMs;
        final String cacheName;

        Entry(String source, long mtimeMs, String cacheName) {
            this.source = source;
            this.mtimeMs = mtimeMs;
            this.cacheName = cacheName;
        }
    }

    /** One copy/hardlink-free cache fill operation for the root shell. */
    static final class CopyOp {
        final String source;
        final String cacheName;

        CopyOp(String source, String cacheName) {
            this.source = source;
            this.cacheName = cacheName;
        }
    }

    private GalleryIndex() {
    }

    static boolean isImageName(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        for (String ext : EXTENSIONS) {
            if (lower.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    /** Old gallery cache names were r&lt;rootIndex&gt;_&lt;basename&gt;. */
    static boolean isLegacyCacheName(String name) {
        return name != null && name.matches("r[0-9]+_.+");
    }

    private static String extensionOf(String path) {
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        if (dot <= slash || dot < 0) {
            return "";
        }
        return path.substring(dot).toLowerCase(Locale.ROOT);
    }

    /**
     * Stable, collision-resistant cache filename derived from the canonical
     * source path, so same-named files in different folders never overwrite
     * each other.
     */
    static String cacheNameFor(String source) {
        String ext = extensionOf(source);
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256")
                    .digest(source.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
        char[] hex = new char[24];
        final char[] digits = "0123456789abcdef".toCharArray();
        for (int i = 0; i < 12; i++) {
            int value = digest[i] & 0xff;
            hex[i * 2] = digits[value >>> 4];
            hex[i * 2 + 1] = digits[value & 0x0f];
        }
        return "g_" + new String(hex) + ext;
    }

    /** POSIX single-quote escaping for embedding in a shell script. */
    static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static String findNameExpression() {
        StringBuilder expr = new StringBuilder();
        for (int i = 0; i < EXTENSIONS.length; i++) {
            if (i > 0) {
                expr.append(" -o ");
            }
            expr.append("-iname '*").append(EXTENSIONS[i]).append("'");
        }
        return expr.toString();
    }

    /**
     * Build a shell script that emits a NUL-delimited manifest of image files
     * and their source mtimes between the BEGIN and END markers.
     */
    static String scanScript(List<Root> roots) {
        StringBuilder script = new StringBuilder();
        script.append("printf '").append(BEGIN).append("\\000'\n");
        String names = findNameExpression();
        for (Root root : roots) {
            script.append("d=").append(quote(root.path)).append("\n");
            script.append("if [ -d \"$d\" ]; then find \"$d\" ");
            if (!root.recursive) {
                script.append("-maxdepth 1 ");
            }
            script.append("-type f \\( ").append(names)
                    .append(" \\) -printf '%T@ %p\\000' 2>/dev/null; fi\n");
        }
        script.append("printf '").append(END).append("\\n'\n");
        return script.toString();
    }

    /** Parse the root shell output, deduplicating by canonical source path. */
    static List<Entry> parseManifest(String output) {
        List<Entry> entries = new ArrayList<>();
        if (output == null) {
            return entries;
        }
        int begin = output.indexOf(BEGIN);
        if (begin < 0) {
            return entries;
        }
        int from = begin + BEGIN.length();
        if (from < output.length() && output.charAt(from) == '\0') {
            from++;
        }
        int end = output.lastIndexOf(END);
        String body = end >= 0 ? output.substring(from, end)
                : output.substring(from);
        Map<String, Entry> bySource = new LinkedHashMap<>();
        for (String record : body.split("\0", -1)) {
            if (record.isEmpty()) {
                continue;
            }
            int space = record.indexOf(' ');
            if (space <= 0 || space + 1 >= record.length()) {
                continue;
            }
            long mtimeMs;
            try {
                mtimeMs = Math.round(Double.parseDouble(record.substring(0, space))
                        * 1000.0);
            } catch (NumberFormatException e) {
                continue;
            }
            String path = record.substring(space + 1);
            if (!path.startsWith("/") || !isImageName(path)) {
                continue;
            }
            bySource.put(path, new Entry(path, mtimeMs, cacheNameFor(path)));
        }
        entries.addAll(bySource.values());
        return entries;
    }

    static void sortNewestFirst(List<Entry> entries) {
        Collections.sort(entries, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                int byTime = Long.compare(b.mtimeMs, a.mtimeMs);
                return byTime != 0 ? byTime : a.source.compareTo(b.source);
            }
        });
    }

    /**
     * Build a script that copies each missing source into the app cache via a
     * .part file and atomic rename, so the UI never decodes a half-copied
     * image.
     */
    static String copyScript(File cacheDir, List<CopyOp> ops) {
        StringBuilder script = new StringBuilder();
        script.append("mkdir -p ").append(quote(cacheDir.getAbsolutePath()))
                .append(" 2>/dev/null\n");
        for (CopyOp op : ops) {
            String dst = new File(cacheDir, op.cacheName).getAbsolutePath();
            String part = dst + ".part";
            script.append("if [ ! -f ").append(quote(dst)).append(" ]; then ")
                    .append("cp -p ").append(quote(op.source)).append(' ')
                    .append(quote(part)).append(" 2>/dev/null && ")
                    .append("mv -f ").append(quote(part)).append(' ')
                    .append(quote(dst)).append(" 2>/dev/null || ")
                    .append("rm -f ").append(quote(part)).append(" 2>/dev/null; fi\n");
        }
        return script.toString();
    }
}
