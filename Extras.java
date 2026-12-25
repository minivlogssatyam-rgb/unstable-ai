package con.unstable.ai;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.util.Base64;
import java.io.*;
import java.net.*;
import org.json.*;

final class Extras {
    static String history(File root) {
        try { String s = Workspace.read(new File(root, ".chat.txt")); return s.substring(Math.max(0, s.length() - 8000)); }
        catch (IOException e) { return ""; }
    }
    static void remember(File root, String q, String reply) throws IOException {
        String clean = reply.replaceAll("(?ms)^@@FILE (.+?)$.*?^@@END", "[proposed file: $1]");
        Workspace.put(new File(root, ".chat.txt"), (Workspace.read(new File(root, ".chat.txt")) + "\n\nYou: " + q + "\nAI: " + clean).getBytes("UTF-8"));
    }
    /** Copies a picked folder into a new project; the original is never changed. */
    static void copyTree(Context c, Uri tree, File dest) throws Exception {
        walk(c, tree, DocumentsContract.getTreeDocumentId(tree), "", dest, new long[]{0});
    }
    private static void walk(Context c, Uri tree, String id, String prefix, File dest, long[] total) throws Exception {
        String[] cols = {"document_id", "_display_name", "mime_type"};
        try (Cursor q = c.getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), cols, null, null, null)) {
            while (q != null && q.moveToNext()) {
                String name = q.getString(1), path = prefix + name;
                if (name.matches("build|\\.gradle|\\.git|\\.history|\\.unstable\\.json|\\.chat\\.txt")) continue;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(q.getString(2))) { walk(c, tree, q.getString(0), path + "/", dest, total); continue; }
                byte[] data = Workspace.bytes(c.getContentResolver().openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, q.getString(0))));
                if ((total[0] += data.length) > 200_000_000L) throw new IOException("Folder is too large.");
                Workspace.put(Workspace.safe(dest, path), data);
            }
        }
    }
    static void firebase(File root, InputStream in, String pkg) throws Exception {
        byte[] data = Workspace.bytes(in);
        JSONArray clients = new JSONObject(new String(data, "UTF-8")).getJSONArray("client");
        for (int i = 0; i < clients.length(); i++)
            if (pkg.equals(clients.getJSONObject(i).getJSONObject("client_info").getJSONObject("android_client_info").getString("package_name"))) {
                Workspace.write(root, "app/google-services.json", data); return;
            }
        throw new IOException("This Firebase file is for a different package name.");
    }
    static void supabase(File root, String url, String key) throws Exception {
        if (!url.startsWith("https://")) throw new IOException("The URL must start with https://");
        String[] jwt = key.split("\\.");
        if (key.startsWith("sb_secret_") || (jwt.length == 3 && new String(Base64.decode(jwt[1], Base64.URL_SAFE), "UTF-8").contains("service_role")))
            throw new IOException("That is a secret key. Use the publishable key.");
        HttpURLConnection c = (HttpURLConnection) new URL(url + "/auth/v1/health").openConnection();
        c.setConnectTimeout(20000); c.setReadTimeout(20000); c.setRequestProperty("apikey", key);
        if (c.getResponseCode() != 200) throw new IOException("Supabase connection failed: " + c.getResponseCode());
        Workspace.write(root, "supabase.json", new JSONObject().put("url", url).put("publishableKey", key).toString(2).getBytes("UTF-8"));
    }
    private static String api(String method, String url, String token, JSONObject body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method); c.setConnectTimeout(30000); c.setReadTimeout(60000);
        c.setRequestProperty("Authorization", "Bearer " + token); c.setRequestProperty("Accept", "application/vnd.github+json");
        if (body != null) { c.setDoOutput(true); try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); } }
        int code = c.getResponseCode();
        if (code == 404 && method.equals("GET") && url.contains("/contents/")) return null;
        if (code >= 300) throw new IOException("GitHub error " + code + ". Check the repository and token access.");
        return code == 204 ? "" : new String(Workspace.bytes(c.getInputStream()), "UTF-8");
    }
    static void githubBuild(File root, String repo, String token) throws Exception {
        if (!repo.matches("[\\w.-]+/[\\w.-]+")) throw new IOException("Enter the repository as owner/name.");
        if (!new File(root, "app/build.gradle").exists()) throw new IOException("This is not an Android project with app/build.gradle.");
        add(root, ".github/workflows/build.yml", WORKFLOW);
        String base = "https://api.github.com/repos/" + repo;
        String branch = new JSONObject(api("GET", base, token, null)).getString("default_branch");
        for (String path : Workspace.list(root)) {
            if (path.matches("(.*/)?(local\\.properties|\\.env.*|.*\\.jks|.*\\.keystore)|(.*/)?build/.*")) continue;
            String url = base + "/contents/" + Uri.encode(path, "/");
            String old = api("GET", url, token, null);
            byte[] data = Workspace.bytes(new FileInputStream(new File(root, path)));
            JSONObject body = new JSONObject().put("message", "Update " + path).put("content", Base64.encodeToString(data, Base64.NO_WRAP));
            if (old != null) body.put("sha", new JSONObject(old).getString("sha"));
            api("PUT", url, token, body);
        }
        api("POST", base + "/actions/workflows/build.yml/dispatches", token, new JSONObject().put("ref", branch));
    }
    static void simple(File root, int kind) throws IOException {
        if (kind == 1) {
            add(root, "index.html", "<!doctype html>\n<meta name=\"viewport\" content=\"width=device-width\">\n<link rel=\"stylesheet\" href=\"style.css\">\n<h1>Hello</h1>\n<script src=\"app.js\"></script>\n");
            add(root, "style.css", "body { font-family: sans-serif; margin: 2rem; }\n"); add(root, "app.js", "console.log('ready');\n");
        } else if (kind == 2) {
            add(root, "package.json", "{ \"name\": \"server\", \"version\": \"1.0.0\", \"scripts\": { \"start\": \"node server.js\" } }\n");
            add(root, "server.js", "require('http').createServer((q, r) => r.end('ok')).listen(process.env.PORT || 3000);\n");
        } else add(root, "server.py", "from http.server import SimpleHTTPRequestHandler, HTTPServer\n\nHTTPServer(('127.0.0.1', 8000), SimpleHTTPRequestHandler).serve_forever()\n".replace("SimpleHTTPRequestHandler)", "SimpleHTTPRequestHandler)"));
    }
    static void supabaseAuth(File root, String pkg) throws Exception {
        String cfg = Workspace.read(new File(root, "supabase.json"));
        if (cfg.isEmpty()) throw new IOException("Connect Supabase first.");
        JSONObject j = new JSONObject(cfg);
        add(root, "app/src/main/java/" + pkg.replace('.', '/') + "/SupabaseAuth.java", "package " + pkg + ";\n\nimport java.io.*;\nimport java.net.*;\nimport org.json.JSONObject;\n\n/** Call from a background thread. */\npublic final class SupabaseAuth {\n"
            + "    private static final String URL_BASE = " + JSONObject.quote(j.getString("url")) + ";\n    private static final String KEY = " + JSONObject.quote(j.getString("publishableKey")) + ";\n"
            + "    public static int signUp(String email, String password) throws Exception { return post(\"/auth/v1/signup\", email, password); }\n"
            + "    public static int signIn(String email, String password) throws Exception { return post(\"/auth/v1/token?grant_type=password\", email, password); }\n"
            + "    private static int post(String path, String email, String password) throws Exception {\n        HttpURLConnection c = (HttpURLConnection) new URL(URL_BASE + path).openConnection();\n"
            + "        c.setDoOutput(true);\n        c.setRequestProperty(\"apikey\", KEY);\n        c.setRequestProperty(\"Content-Type\", \"application/json\");\n"
            + "        try (OutputStream o = c.getOutputStream()) { o.write(new JSONObject().put(\"email\", email).put(\"password\", password).toString().getBytes(\"UTF-8\")); }\n"
            + "        return c.getResponseCode();\n    }\n}\n");
    }
    private static void add(File root, String path, String body) throws IOException {
        if (!Workspace.safe(root, path).exists()) Workspace.write(root, path, body.getBytes("UTF-8"));
    }
    static void template(File root, String name, String pkg) throws IOException {
        String label = name.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;");
        add(root, "settings.gradle", "pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\ndependencyResolutionManagement { repositories { google(); mavenCentral() } }\ninclude ':app'\n");
        add(root, "build.gradle", "plugins { id 'com.android.application' version '8.7.3' apply false }\n");
        add(root, "app/build.gradle", "plugins { id 'com.android.application' }\nandroid {\n    namespace '" + pkg + "'\n    compileSdk 35\n    defaultConfig { applicationId '" + pkg + "'; minSdk 23; targetSdk 34; versionCode 1; versionName '1.0' }\n}\n");
        add(root, "app/src/main/AndroidManifest.xml", "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">\n  <uses-permission android:name=\"android.permission.INTERNET\"/>\n  <application android:label=\"" + label + "\">\n    <activity android:name=\".MainActivity\" android:exported=\"true\">\n      <intent-filter><action android:name=\"android.intent.action.MAIN\"/><category android:name=\"android.intent.category.LAUNCHER\"/></intent-filter>\n    </activity>\n  </application>\n</manifest>\n");
        add(root, "app/src/main/java/" + pkg.replace('.', '/') + "/MainActivity.java", "package " + pkg + ";\n\npublic class MainActivity extends android.app.Activity {\n    @Override protected void onCreate(android.os.Bundle b) {\n        super.onCreate(b);\n        setContentView(R.layout.activity_main);\n    }\n}\n");
        add(root, "app/src/main/res/layout/activity_main.xml", "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:layout_width=\"match_parent\" android:layout_height=\"match_parent\"\n    android:gravity=\"center\" android:text=\"Hello\"/>\n");
        add(root, ".github/workflows/build.yml", WORKFLOW);
    }
    private static final String WORKFLOW = "name: APK\non: [workflow_dispatch]\njobs:\n  build:\n    runs-on: ubuntu-latest\n    steps:\n      - uses: actions/checkout@v4\n      - uses: actions/setup-java@v4\n        with: { distribution: temurin, java-version: 17 }\n      - uses: gradle/actions/setup-gradle@v4\n        with: { gradle-version: '8.9' }\n      - run: gradle assembleDebug\n      - uses: actions/upload-artifact@v4\n        with: { name: apk, path: app/build/outputs/apk/debug/*.apk }\n";
}
