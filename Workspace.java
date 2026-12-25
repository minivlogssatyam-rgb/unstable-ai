package con.unstable.ai;
import java.io.*;
import java.util.*;
import java.util.zip.*;

final class Workspace {
    static byte[] bytes(InputStream in) throws IOException {
        try (InputStream i = in; ByteArrayOutputStream o = new ByteArrayOutputStream()) {
            byte[] b = new byte[8192]; int n;
            while ((n = i.read(b)) > 0) o.write(b, 0, n);
            return o.toByteArray();
        }
    }
    static String read(File f) throws IOException { return f.exists() ? new String(bytes(new FileInputStream(f)), "UTF-8") : ""; }
    static File safe(File root, String path) throws IOException {
        File f = new File(root, path).getCanonicalFile();
        String r = root.getCanonicalPath() + File.separator;
        if (!f.getPath().startsWith(r) || path.startsWith(".history") || path.equals(".unstable.json") || path.equals(".chat.txt")) throw new IOException("Unsafe path: " + path);
        return f;
    }
    static void put(File f, byte[] data) throws IOException {
        f.getParentFile().mkdirs();
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
    }
    /** Backs up the current version, then writes. */
    static void write(File root, String path, byte[] data) throws IOException {
        File f = safe(root, path);
        if (f.exists()) put(new File(root, ".history/" + path.replace("/", "%") + "~" + System.currentTimeMillis()), bytes(new FileInputStream(f)));
        put(f, data);
    }
    static List<String> list(File root) { List<String> out = new ArrayList<>(); walk(root, "", out); Collections.sort(out); return out; }
    private static void walk(File dir, String prefix, List<String> out) {
        File[] all = dir.listFiles(); if (all == null) return;
        for (File f : all) {
            String p = prefix + f.getName();
            if (p.equals(".history") || p.equals(".unstable.json") || p.equals(".chat.txt")) continue;
            if (f.isDirectory()) walk(f, p + "/", out); else out.add(p);
        }
    }
    static void unzip(InputStream in, File root) throws IOException {
        long total = 0; int count = 0;
        try (ZipInputStream z = new ZipInputStream(in)) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                if (e.isDirectory() || e.getName().startsWith(".history") || e.getName().equals(".unstable.json") || e.getName().equals(".chat.txt")) continue;
                File f = safe(root, e.getName()); f.getParentFile().mkdirs();
                if (++count > 5000) throw new IOException("Too many files in ZIP.");
                try (FileOutputStream o = new FileOutputStream(f)) {
                    byte[] b = new byte[8192]; int n;
                    while ((n = z.read(b)) > 0) {
                        if ((total += n) > 200_000_000L) throw new IOException("ZIP is too large.");
                        o.write(b, 0, n);
                    }
                }
            }
        }
        if (count == 0) throw new IOException("ZIP is empty or invalid.");
    }
    static void zip(File root, OutputStream out) throws IOException {
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (String p : list(root)) { z.putNextEntry(new ZipEntry(p)); z.write(bytes(new FileInputStream(new File(root, p)))); }
        }
    }
}
