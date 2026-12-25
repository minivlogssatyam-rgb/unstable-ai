package con.unstable.ai;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.regex.*;

final class More {
    static final class Db extends SQLiteOpenHelper {
        Db(Context c) { super(c, "studio.db", null, 1); }
        @Override public void onCreate(SQLiteDatabase d) { d.execSQL("CREATE TABLE events(project TEXT, detail TEXT, time INTEGER)"); }
        @Override public void onUpgrade(SQLiteDatabase d, int a, int b) { }
        void log(File project, String detail) {
            ContentValues v = new ContentValues(); v.put("project", project.getName()); v.put("detail", detail); v.put("time", System.currentTimeMillis());
            getWritableDatabase().insert("events", null, v);
        }
        String history(File project) {
            StringBuilder s = new StringBuilder();
            try (Cursor c = getReadableDatabase().rawQuery("SELECT detail,time FROM events WHERE project=? ORDER BY time DESC LIMIT 100", new String[]{project.getName()})) {
                while (c.moveToNext()) s.append(new java.util.Date(c.getLong(1))).append('\n').append(c.getString(0)).append("\n\n");
            }
            return s.toString();
        }
    }
    static byte[] download(String url) throws Exception {
        if (!url.startsWith("https://")) throw new IOException("Only HTTPS links are allowed.");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(30000); c.setReadTimeout(60000);
        if (c.getResponseCode() != 200) throw new IOException("Download failed: " + c.getResponseCode());
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream o = new ByteArrayOutputStream()) {
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) { o.write(b, 0, n); if (o.size() > 20_000_000) throw new IOException("Download is too large."); }
            return o.toByteArray();
        }
    }
    static byte[] verified(String url, String sha256) throws Exception {
        byte[] data = download(url);
        StringBuilder h = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(data)) h.append(String.format("%02x", b & 255));
        if (!h.toString().equalsIgnoreCase(sha256)) throw new IOException("Checksum mismatch. Download rejected.");
        return data;
    }
    /** Saves the SVG, plus a vector drawable when it only uses plain paths. */
    static String icon(File root, String name, byte[] data) throws Exception {
        String svg = new String(data, "UTF-8");
        if (Pattern.compile("(?i)<script|<!DOCTYPE|<!ENTITY|foreignObject|javascript:|\\son\\w+\\s*=").matcher(svg).find()) throw new IOException("Unsafe SVG rejected.");
        String id = "ic_" + name.toLowerCase().replaceAll("[^a-z0-9]+", "_");
        Workspace.write(root, "assets/icons/" + id + ".svg", data);
        Matcher box = Pattern.compile("viewBox=\"0 0 ([\\d.]+) ([\\d.]+)\"").matcher(svg);
        if (!box.find() || Pattern.compile("<(circle|rect|line|poly|ellipse|g[\\s>])|transform=|stroke=").matcher(svg).find()) return "SVG saved. It is too complex to convert.";
        StringBuilder x = new StringBuilder("<vector xmlns:android=\"http://schemas.android.com/apk/res/android\" android:width=\"24dp\" android:height=\"24dp\" android:viewportWidth=\"" + box.group(1) + "\" android:viewportHeight=\"" + box.group(2) + "\">\n");
        Matcher p = Pattern.compile("<path[^>]*?\\sd=\"([MmLlHhVvCcSsQqTtAaZz0-9eE ,.+\\-\\s]+)\"").matcher(svg);
        int count = 0;
        while (p.find()) { x.append("  <path android:fillColor=\"#242321\" android:pathData=\"").append(p.group(1)).append("\"/>\n"); count++; }
        if (count == 0) return "SVG saved. No paths to convert.";
        Workspace.write(root, "app/src/main/res/drawable/" + id + ".xml", x.append("</vector>\n").toString().getBytes("UTF-8"));
        return "SVG and vector drawable saved.";
    }
    private static void add(File root, String path, String body) throws IOException {
        if (!Workspace.safe(root, path).exists()) Workspace.write(root, path, body.getBytes("UTF-8"));
    }
    static void template(File root, int kind, String name, String pkg) throws Exception {
        if (kind == 4) { // Kotlin + XML
            if (new File(root, "app/build.gradle").exists()) throw new IOException("Use an empty project for Kotlin.");
            String dir = "app/src/main/java/" + pkg.replace('.', '/') + "/";
            boolean hadJava = new File(root, dir + "MainActivity.java").exists();
            if (hadJava) throw new IOException("Use an empty project for Kotlin.");
            Extras.template(root, name, pkg);
            new File(root, dir + "MainActivity.java").delete();
            Workspace.write(root, "build.gradle", "plugins {\n    id 'com.android.application' version '8.7.3' apply false\n    id 'org.jetbrains.kotlin.android' version '2.0.21' apply false\n}\n".getBytes("UTF-8"));
            Workspace.write(root, "app/build.gradle", ("plugins { id 'com.android.application'; id 'org.jetbrains.kotlin.android' }\nandroid {\n    namespace '" + pkg + "'\n    compileSdk 35\n    defaultConfig { applicationId '" + pkg + "'; minSdk 23; targetSdk 34; versionCode 1; versionName '1.0' }\n    compileOptions { sourceCompatibility JavaVersion.VERSION_17; targetCompatibility JavaVersion.VERSION_17 }\n    kotlinOptions { jvmTarget = '17' }\n}\n").getBytes("UTF-8"));
            add(root, "gradle.properties", "android.useAndroidX=true\n");
            add(root, dir + "MainActivity.kt", "package " + pkg + "\n\nclass MainActivity : android.app.Activity() {\n    override fun onCreate(b: android.os.Bundle?) {\n        super.onCreate(b)\n        setContentView(R.layout.activity_main)\n    }\n}\n");
        } else if (kind == 5) { // Flutter
            add(root, "pubspec.yaml", "name: app\npublish_to: none\nenvironment:\n  sdk: '>=3.0.0 <4.0.0'\ndependencies:\n  flutter:\n    sdk: flutter\nflutter:\n  uses-material-design: true\n");
            add(root, "lib/main.dart", "import 'package:flutter/material.dart';\n\nvoid main() => runApp(const MaterialApp(home: Scaffold(body: Center(child: Text('Hello')))));\n");
            add(root, ".github/workflows/flutter.yml", "name: Flutter APK\non: [workflow_dispatch]\njobs:\n  build:\n    runs-on: ubuntu-latest\n    steps:\n      - uses: actions/checkout@v4\n      - uses: actions/setup-java@v4\n        with: { distribution: temurin, java-version: 17 }\n      - uses: subosito/flutter-action@v2\n        with: { channel: stable }\n      - run: flutter create . --platforms=android\n      - run: flutter build apk --debug\n      - uses: actions/upload-artifact@v4\n        with: { name: apk, path: build/app/outputs/flutter-apk/*.apk }\n");
        } else add(root, "Server.java", "import com.sun.net.httpserver.HttpServer;\nimport java.net.InetSocketAddress;\n\npublic class Server {\n    public static void main(String[] args) throws Exception {\n        HttpServer s = HttpServer.create(new InetSocketAddress(8080), 0);\n        s.createContext(\"/\", x -> { x.sendResponseHeaders(200, 2); x.getResponseBody().write(\"ok\".getBytes()); x.close(); });\n        s.start();\n    }\n}\n");
    }
    static void firebaseAuth(File root, String pkg) throws Exception {
        File g = new File(root, "app/build.gradle"), top = new File(root, "build.gradle");
        if (!new File(root, "app/google-services.json").exists()) throw new IOException("Import google-services.json first.");
        String app = Workspace.read(g), base = Workspace.read(top), plugin = "id 'com.android.application'";
        if (!app.contains("google-services")) {
            if (!app.contains(plugin) || !base.contains(plugin + " version")) throw new IOException("Gradle layout not recognised. Ask the AI to add Firebase.");
            Workspace.write(root, "app/build.gradle", (app.replace(plugin, plugin + "; id 'com.google.gms.google-services'") + "\ndependencies {\n    implementation platform('com.google.firebase:firebase-bom:33.7.0')\n    implementation 'com.google.firebase:firebase-auth'\n}\n").getBytes("UTF-8"));
            Workspace.write(root, "build.gradle", base.replace(plugin + " version", "id 'com.google.gms.google-services' version '4.4.2' apply false\n    " + plugin + " version").getBytes("UTF-8"));
        }
        add(root, "gradle.properties", "android.useAndroidX=true\n");
        add(root, "app/src/main/java/" + pkg.replace('.', '/') + "/AuthHelper.java", "package " + pkg + ";\n\nimport com.google.android.gms.tasks.Task;\nimport com.google.firebase.auth.AuthResult;\nimport com.google.firebase.auth.FirebaseAuth;\n\npublic final class AuthHelper {\n    public static Task<AuthResult> signUp(String email, String password) { return FirebaseAuth.getInstance().createUserWithEmailAndPassword(email, password); }\n    public static Task<AuthResult> signIn(String email, String password) { return FirebaseAuth.getInstance().signInWithEmailAndPassword(email, password); }\n}\n");
    }
    static void signing(File root) throws IOException {
        add(root, ".github/workflows/release.yml", "name: Signed APK\non: [workflow_dispatch]\njobs:\n  release:\n    runs-on: ubuntu-latest\n    env:\n      KS: ${{ secrets.KEYSTORE_BASE64 }}\n      KS_PASS: ${{ secrets.KEYSTORE_PASSWORD }}\n      KEY_ALIAS: ${{ secrets.KEY_ALIAS }}\n      KEY_PASS: ${{ secrets.KEY_PASSWORD }}\n    steps:\n      - uses: actions/checkout@v4\n      - uses: actions/setup-java@v4\n        with: { distribution: temurin, java-version: 17 }\n      - uses: gradle/actions/setup-gradle@v4\n        with: { gradle-version: '8.9' }\n      - run: gradle assembleRelease\n      - run: |\n          echo \"$KS\" | base64 -d > \"$RUNNER_TEMP/release.jks\"\n          TOOLS=$(ls -d $ANDROID_HOME/build-tools/* | sort -V | tail -1)\n          $TOOLS/apksigner sign --ks \"$RUNNER_TEMP/release.jks\" --ks-pass env:KS_PASS --ks-key-alias \"$KEY_ALIAS\" --key-pass env:KEY_PASS --out signed.apk app/build/outputs/apk/release/*-unsigned.apk\n      - uses: actions/upload-artifact@v4\n        with: { name: signed-apk, path: signed.apk }\n");
    }
}
