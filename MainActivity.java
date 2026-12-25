package con.unstable.ai;
import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.regex.*;
import org.json.*;

public class MainActivity extends Activity {
    private SharedPreferences prefs;
    private File project;
    private More.Db db;
    private String lastQ = "", lastReply = "";
    private int step = -1; // identity interview: 0 name, 1 package, 2 language
    private final String[] identity = new String[3];
    private final String[] questions = {"What should be your application name?", "What package name should I use?", "Which programming language should I use?"};
    interface Job { String run() throws Exception; }
    interface Done { void ok(String s) throws Exception; }

    @Override protected void attachBaseContext(Context base) {
        int mode = base.getSharedPreferences("p", 0).getInt("theme", 0); // 0 cream, 1 dark, 2 system
        if (mode != 2) {
            Configuration c = new Configuration(base.getResources().getConfiguration());
            c.uiMode = (c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | (mode == 1 ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
            base = base.createConfigurationContext(c);
        }
        super.attachBaseContext(base);
    }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); setContentView(R.layout.activity_main);
        prefs = getSharedPreferences("p", 0); db = new More.Db(this);
        String last = prefs.getString("project", null);
        if (last != null) project = new File(getFilesDir(), "projects/" + last);
        on(R.id.tHome, () -> show(R.id.home)); on(R.id.tChat, () -> show(R.id.chat)); on(R.id.tSet, () -> show(R.id.settings));
        on(R.id.newP, () -> { create(); interview(); });
        on(R.id.openP, this::openProject);
        on(R.id.importP, () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1));
        on(R.id.export, () -> { if (project != null) startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE, "project.zip"), 2); });
        on(R.id.files, this::files); on(R.id.store, this::store);
        on(R.id.sign, () -> need(() -> { try { More.signing(project); toast("release.yml added. Set the four GitHub secrets, then upload."); } catch (Exception e) { toast(e.getMessage()); } }));
        on(R.id.fire, () -> need(() -> { try { More.firebaseAuth(project, meta(project).getString("package")); toast("Firebase sign-in added."); } catch (Exception e) { toast(e.getMessage()); } }));
        on(R.id.events, () -> need(() -> new AlertDialog.Builder(this).setTitle("History").setMessage(db.history(project)).show()));
        on(R.id.apk, () -> need(this::apk)); on(R.id.gradle, () -> need(this::gradle)); on(R.id.search, () -> need(this::search)); on(R.id.move, () -> need(this::move));
        on(R.id.auth, () -> need(() -> { try { Extras.supabaseAuth(project, meta(project).getString("package")); toast("SupabaseAuth.java added."); } catch (Exception e) { toast(e.getMessage()); } }));
        on(R.id.copy, () -> ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("reply", lastReply)));
        on(R.id.again, () -> { if (!lastQ.isEmpty() && v(R.id.send).isEnabled()) { this.<EditText>v(R.id.input).setText(lastQ); send(); } });
        on(R.id.clear, () -> need(() -> new AlertDialog.Builder(this).setMessage("Clear this chat?").setPositiveButton("Clear", (d, w) -> { new File(project, ".chat.txt").delete(); select(project); }).setNegativeButton("Cancel", null).show()));
        on(R.id.folder, () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 3));
        on(R.id.firebase, () -> { if (project != null && meta(project) != null) startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 4); else toast("Open a project first."); });
        on(R.id.template, this::template); on(R.id.supabase, this::supabase); on(R.id.history, this::history);
        on(R.id.verify, this::verify); on(R.id.send, this::send);
        on(R.id.theme, () -> new AlertDialog.Builder(this).setItems(new String[]{"Cream", "Dark", "System"}, (d, i) -> { prefs.edit().putInt("theme", i).apply(); recreate(); }).show());
        spinner(R.id.provider, Arrays.asList(Ai.NAMES));
        this.<Spinner>v(R.id.provider).setSelection(prefs.getInt("provider", 0));
        this.<EditText>v(R.id.base).setText(prefs.getString("base", ""));
        String model = prefs.getString("model", null);
        if (model != null) spinner(R.id.model, Collections.singletonList(model));
        loadChat();
        status();
    }
    private <T extends View> T v(int id) { return findViewById(id); }
    private void on(int id, Runnable r) { v(id).setOnClickListener(x -> r.run()); }
    private String text(int id) { return this.<TextView>v(id).getText().toString().trim(); }
    private void say(String s) { this.<TextView>v(R.id.log).append("\n\n" + s); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
    private void show(int id) { for (int p : new int[]{R.id.home, R.id.chat, R.id.settings}) v(p).setVisibility(p == id ? View.VISIBLE : View.GONE); status(); }
    private void spinner(int id, List<String> items) { this.<Spinner>v(id).setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, items)); }
    private JSONObject meta(File dir) {
        try { return new JSONObject(Workspace.read(new File(dir, ".unstable.json"))); } catch (Exception e) { return null; }
    }
    private void status() {
        JSONObject m = project == null ? null : meta(project);
        this.<TextView>v(R.id.status).setText("Welcome\nProject: " + (m == null ? "none" : m.optString("name") + " (" + m.optString("package") + ")")
            + "\nProvider: " + Ai.NAMES[prefs.getInt("provider", 0)] + "\nModel: " + prefs.getString("model", "not verified"));
    }
    private void background(Job job, Done done) {
        new Thread(() -> {
            String result = null, error = null;
            try { result = job.run(); } catch (Exception e) { error = e.getMessage(); }
            String r = result, err = error;
            runOnUiThread(() -> {
                v(R.id.send).setEnabled(true); v(R.id.verify).setEnabled(true);
                if (isDestroyed()) return;
                try { if (err == null) done.ok(r); else { say(err); toast(err); } } catch (Exception e) { toast(e.getMessage()); }
            });
        }).start();
    }
    private void verify() {
        int p = this.<Spinner>v(R.id.provider).getSelectedItemPosition();
        String key = text(R.id.key), base = text(R.id.base);
        prefs.edit().remove("key").remove("model").apply(); spinner(R.id.model, new ArrayList<>()); status();
        v(R.id.verify).setEnabled(false);
        background(() -> String.join("\n", Ai.models(p, base, key)), r -> {
            SecureStore.save(this, key);
            prefs.edit().putInt("provider", p).putString("base", base).apply();
            this.<EditText>v(R.id.key).setText("");
            String[] models = r.split("\n");
            new AlertDialog.Builder(this).setTitle("Select a model").setItems(models, (d, i) -> {
                prefs.edit().putString("model", models[i]).apply(); spinner(R.id.model, Collections.singletonList(models[i])); status();
            }).show();
        });
    }
    private void create() {
        File d = new File(getFilesDir(), "projects/" + UUID.randomUUID()); d.mkdirs(); select(d);
    }
    private void select(File d) { project = d; step = -1; prefs.edit().putString("project", d.getName()).apply(); this.<TextView>v(R.id.log).setText("Project chat"); lastQ = ""; lastReply = ""; loadChat(); status(); }
    private void interview() { show(R.id.chat); step = 0; say("Before I start, I need some project information.\n" + questions[0]); }
    private void openProject() {
        File[] all = new File(getFilesDir(), "projects").listFiles();
        if (all == null || all.length == 0) { toast("No projects yet."); return; }
        String[] names = new String[all.length];
        for (int i = 0; i < all.length; i++) { JSONObject m = meta(all[i]); names[i] = m == null ? "Unnamed " + all[i].getName().substring(0, 8) : m.optString("name"); }
        new AlertDialog.Builder(this).setItems(names, (d, i) -> { select(all[i]); if (meta(project) == null) interview(); }).show();
    }
    private void answer(String a) throws Exception {
        if (step == 1 && !a.matches("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+")) { say("Invalid package name. Example: com.example.app"); return; }
        identity[step++] = a;
        if (step < 3) { say(questions[step]); return; }
        JSONObject m = new JSONObject().put("id", project.getName()).put("name", identity[0]).put("package", identity[1]).put("language", identity[2]);
        Workspace.put(new File(project, ".unstable.json"), m.toString().getBytes("UTF-8"));
        step = -1; status(); say("Project saved. What should we build?");
    }
    private void send() {
        String q = text(R.id.input); if (q.isEmpty()) return;
        try {
            if (step >= 0) { this.<EditText>v(R.id.input).setText(""); say("You: " + q); answer(q); return; }
            if (project == null) create();
            JSONObject m = meta(project);
            if (m == null) { interview(); return; }
            String key = SecureStore.load(this), model = prefs.getString("model", null);
            if (key.isEmpty() || model == null) { toast("Verify an API key and select a model first."); show(R.id.settings); return; }
            File root = project; int p = prefs.getInt("provider", 0); String base = prefs.getString("base", "");
            boolean share = this.<CheckBox>v(R.id.share).isChecked();
            List<String> names = Workspace.list(root);
            Set<String> seen = new HashSet<>();
            StringBuilder context = new StringBuilder("PROJECT CONTEXT: " + m + "\nFiles: " + names + "\n");
            if (share) {
                List<String> ordered = new ArrayList<>(names);
                ordered.sort(Comparator.comparing(n -> !q.contains(new File(n).getName()))); // mentioned files first
                for (String n : ordered) {
                    File f = new File(root, n);
                    if (!n.matches(".*\\.(java|kt|xml|gradle|json|html|css|js|py|md|txt|properties|dart)$") || n.equals("local.properties") || n.endsWith("google-services.json")) continue;
                    if (f.length() + context.length() > 60000) continue;
                    context.append("\n--- ").append(n).append('\n').append(Workspace.read(f)); seen.add(n);
                }
            }
            String system = "You are a coding agent. Follow the project context. Never edit a file whose contents you have not been given; ask for it. "
                + "Return each new or changed file complete, as:\n@@FILE relative/path\ncontent\n@@END\n" + context;
            this.<EditText>v(R.id.input).setText(""); lastQ = q; say("You: " + q); v(R.id.send).setEnabled(false);
            String past = Extras.history(root);
            String prompt = past.isEmpty() ? q : "Earlier conversation:\n" + past + "\n\nCurrent request:\n" + q;
            background(() -> Ai.ask(p, base, key, model, system, prompt), r -> {
                lastReply = r; Extras.remember(root, q, r);
                if (root.equals(project)) say("AI: " + r);
                Matcher f = Pattern.compile("(?ms)^@@FILE (.+?)\\r?\\n(.*?)^@@END").matcher(r);
                List<String[]> changes = new ArrayList<>();
                while (f.find()) changes.add(new String[]{f.group(1).trim(), f.group(2)});
                review(root, changes, seen, 0);
            });
        } catch (Exception e) { toast(e.getMessage()); }
    }
    /** Shows one change at a time; nothing is written without approval. */
    private void review(File root, List<String[]> changes, Set<String> seen, int i) {
        if (i >= changes.size()) return;
        String path = changes.get(i)[0], next = changes.get(i)[1];
        try {
            File f = Workspace.safe(root, path);
            if (f.exists() && !seen.contains(path)) { say("Blocked " + path + ": the AI did not see this file. Turn on file sharing and retry."); review(root, changes, seen, i + 1); return; }
            String old = Workspace.read(f);
            new AlertDialog.Builder(this).setTitle(path).setMessage(diff(old, next)).setCancelable(false)
                .setPositiveButton("Apply", (d, w) -> {
                    try {
                        if (!Workspace.read(f).equals(old)) say("Skipped " + path + ": it changed since the preview.");
                        else { Workspace.write(root, path, next.getBytes("UTF-8")); say("Saved " + path); db.log(root, "Saved " + path); }
                    } catch (Exception e) { toast(e.getMessage()); }
                    review(root, changes, seen, i + 1);
                })
                .setNegativeButton("Reject", (d, w) -> review(root, changes, seen, i + 1)).show();
        } catch (Exception e) { say(e.getMessage()); review(root, changes, seen, i + 1); }
    }
    private String diff(String old, String next) {
        String[] a = old.split("\n"), b = next.split("\n");
        int s = 0, e = 0;
        while (s < a.length && s < b.length && a[s].equals(b[s])) s++;
        while (e < a.length - s && e < b.length - s && a[a.length - 1 - e].equals(b[b.length - 1 - e])) e++;
        StringBuilder out = new StringBuilder("Changes from line " + (s + 1) + "\n");
        for (int i = s; i < a.length - e; i++) out.append("- ").append(a[i]).append('\n');
        for (int i = s; i < b.length - e; i++) out.append("+ ").append(b[i]).append('\n');
        return out.toString();
    }
    private void files() {
        if (project == null) return;
        List<String> names = Workspace.list(project); names.add(0, "+ New file");
        new AlertDialog.Builder(this).setItems(names.toArray(new String[0]), (d, i) -> {
            if (i > 0) { edit(names.get(i)); return; }
            EditText path = new EditText(this); path.setHint("src/Main.java");
            new AlertDialog.Builder(this).setView(path).setPositiveButton("Create", (x, w) -> edit(path.getText().toString().trim())).show();
        }).show();
    }
    private void edit(String path) {
        try {
            File root = project, f = Workspace.safe(root, path);
            if (f.length() > 200000 || path.matches(".*\\.(png|jpg|webp|jar|apk|so|keystore|jks|zip)$")) { toast("This file can't be edited as text."); return; }
            EditText box = new EditText(this); box.setText(Workspace.read(f)); box.setTypeface(android.graphics.Typeface.MONOSPACE);
            new AlertDialog.Builder(this).setTitle(path).setView(box).setNegativeButton("Close", null)
                .setPositiveButton("Save", (d, w) -> { try { Workspace.write(root, path, box.getText().toString().getBytes("UTF-8")); } catch (Exception e) { toast(e.getMessage()); } })
                .setNeutralButton("Delete", (d, w) -> new AlertDialog.Builder(this).setMessage("Delete " + path + "?").setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete", (x, y) -> { try { if (f.exists()) { Workspace.write(root, path, new byte[0]); f.delete(); } } catch (Exception e) { toast(e.getMessage()); } }).show()).show();
        } catch (Exception e) { toast(e.getMessage()); }
    }
    private void history() {
        if (project == null) return;
        File[] all = new File(project, ".history").listFiles();
        if (all == null) { toast("No saved versions yet."); return; }
        Arrays.sort(all, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
        String[] names = new String[all.length];
        for (int i = 0; i < all.length; i++) names[i] = all[i].getName().split("~")[0].replace("%", "/") + "\n" + new Date(all[i].lastModified());
        new AlertDialog.Builder(this).setTitle("Restore a version").setItems(names, (d, i) -> {
            try { Workspace.write(project, names[i].split("\n")[0], Workspace.bytes(new java.io.FileInputStream(all[i]))); toast("Restored."); }
            catch (Exception e) { toast(e.getMessage()); }
        }).show();
    }
    private void loadChat() {
        if (project != null) { String h = Extras.history(project); if (!h.isEmpty()) say(h); }
    }
    private void need(Runnable r) { if (project != null && meta(project) != null) r.run(); else toast("Open a project first."); }
    private void template() {
        need(() -> new AlertDialog.Builder(this).setItems(new String[]{"Android (Java + XML)", "Web", "Node.js", "Python", "Android (Kotlin + XML)", "Flutter", "Java backend"}, (d, i) -> {
            try {
                JSONObject m = meta(project);
                if (i == 0) Extras.template(project, m.getString("name"), m.getString("package")); else if (i < 4) Extras.simple(project, i); else More.template(project, i, m.getString("name"), m.getString("package"));
                toast("Template added. Existing files were kept.");
            } catch (Exception e) { toast(e.getMessage()); }
        }).show());
    }
    private EditText field(LinearLayout box, String hint, String value) {
        EditText e = new EditText(this); e.setHint(hint); e.setText(value); e.setSingleLine(); box.addView(e); return e;
    }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private void apk() {
        File root = project; LinearLayout box = column();
        EditText repo = field(box, "owner/repository (with a README)", prefs.getString("repo", "")), token = field(box, "GitHub token", "");
        token.setInputType(129);
        new AlertDialog.Builder(this).setTitle("Upload project and build").setMessage("This uploads your project files to the repository. Use a private one. The token needs Contents, Actions and Workflows write access and is not saved.")
            .setView(box).setNegativeButton("Cancel", null).setPositiveButton("Upload", (d, w) -> {
                String r = repo.getText().toString().trim(), t = token.getText().toString().trim();
                prefs.edit().putString("repo", r).apply(); toast("Uploading…");
                background(() -> { Extras.githubBuild(root, r, t); return r; }, done -> { db.log(root, "Build started: " + done); startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/" + done + "/actions"))); });
            }).show();
    }
    private void gradle() {
        try {
            File root = project; String old = Workspace.read(Workspace.safe(root, "app/build.gradle"));
            if (old.isEmpty()) { toast("No app/build.gradle in this project."); return; }
            String[] keys = {"versionCode", "versionName", "minSdk", "targetSdk"};
            LinearLayout box = column(); EditText[] in = new EditText[4];
            for (int i = 0; i < 4; i++) in[i] = field(box, keys[i] + " (blank = keep)", "");
            new AlertDialog.Builder(this).setView(box).setPositiveButton("Save", (d, w) -> {
                try {
                    String next = old;
                    for (int i = 0; i < 4; i++) {
                        String val = in[i].getText().toString().trim(); if (val.isEmpty()) continue;
                        if (!val.matches(i == 1 ? "[\\w.\\-]+" : "\\d+")) { toast("Invalid " + keys[i]); return; }
                        String pattern = "(\\b" + keys[i] + "\\s*=?\\s*" + (i == 1 ? "['\"])[^'\"]*" : ")\\d+");
                        if (!Pattern.compile(pattern).matcher(next).find()) { toast(keys[i] + " not found."); return; }
                        next = next.replaceFirst(pattern, "$1" + val);
                    }
                    List<String[]> c = new ArrayList<>(); c.add(new String[]{"app/build.gradle", next});
                    review(root, c, Collections.singleton("app/build.gradle"), 0);
                } catch (Exception e) { toast(e.getMessage()); }
            }).show();
        } catch (Exception e) { toast(e.getMessage()); }
    }
    private void search() {
        LinearLayout box = column(); EditText q = field(box, "Text or file name", "");
        new AlertDialog.Builder(this).setView(box).setPositiveButton("Search", (d, w) -> {
            String s = q.getText().toString(); List<String> hits = new ArrayList<>();
            for (String n : Workspace.list(project)) {
                File f = new File(project, n);
                try { if (n.contains(s) || (f.length() < 200000 && Workspace.read(f).contains(s))) hits.add(n); } catch (Exception ignored) { }
            }
            if (hits.isEmpty()) toast("No matches.");
            else new AlertDialog.Builder(this).setItems(hits.toArray(new String[0]), (x, i) -> edit(hits.get(i))).show();
        }).show();
    }
    private void move() {
        List<String> names = Workspace.list(project);
        new AlertDialog.Builder(this).setItems(names.toArray(new String[0]), (d, i) -> {
            LinearLayout box = column(); EditText to = field(box, "New path", names.get(i));
            DialogInterface.OnClickListener act = (x, which) -> {
                try {
                    File from = Workspace.safe(project, names.get(i)); String path = to.getText().toString().trim();
                    File target = Workspace.safe(project, path);
                    if (target.exists()) { toast("That file already exists."); return; }
                    Workspace.write(project, path, Workspace.bytes(new java.io.FileInputStream(from)));
                    if (which == DialogInterface.BUTTON_POSITIVE) { Workspace.write(project, names.get(i), new byte[0]); from.delete(); }
                } catch (Exception e) { toast(e.getMessage()); }
            };
            // the rename path keeps a backup of the original in history
            new AlertDialog.Builder(this).setView(box).setPositiveButton("Rename", act).setNeutralButton("Copy", act).show();
        }).show();
    }
    private void supabase() {
        if (project == null || meta(project) == null) { toast("Open a project first."); return; }
        File root = project;
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        EditText url = new EditText(this), key = new EditText(this);
        url.setHint("https://xyz.supabase.co"); key.setHint("Publishable key"); box.addView(url); box.addView(key);
        new AlertDialog.Builder(this).setView(box).setPositiveButton("Test and save", (d, w) -> {
            String u = url.getText().toString().trim(), k = key.getText().toString().trim();
            background(() -> { Extras.supabase(root, u, k); return ""; }, r -> toast("Connected and saved."));
        }).show();
    }
    private void store() {
        LinearLayout box = column();
        EditText url = field(box, "Catalog URL (https)", prefs.getString("catalog", "")), filter = field(box, "Search name or category", "");
        new AlertDialog.Builder(this).setTitle("Store").setView(box).setPositiveButton("Open", (d, w) -> {
            String u = url.getText().toString().trim(), q = filter.getText().toString().trim().toLowerCase();
            prefs.edit().putString("catalog", u).apply();
            background(() -> new String(More.download(u), "UTF-8"), r -> {
                JSONObject catalog = new JSONObject(r);
                List<JSONObject> items = new ArrayList<>(); List<String> labels = new ArrayList<>();
                for (String type : new String[]{"projects", "icons"}) {
                    JSONArray a = catalog.optJSONArray(type);
                    for (int i = 0; a != null && i < a.length(); i++) {
                        JSONObject o = a.getJSONObject(i).put("type", type);
                        String label = o.getString("name") + " · " + o.optString("category", type);
                        if (label.toLowerCase().contains(q)) { items.add(o); labels.add(label); }
                    }
                }
                if (items.isEmpty()) toast("Nothing found.");
                else new AlertDialog.Builder(this).setItems(labels.toArray(new String[0]), (x, i) -> get(items.get(i))).show();
            });
        }).show();
    }
    private void get(JSONObject o) {
        boolean icon = o.optString("type").equals("icons");
        if (icon && (project == null || meta(project) == null)) { toast("Open a project first."); return; }
        File root = icon ? project : new File(getFilesDir(), "projects/" + UUID.randomUUID());
        background(() -> {
            byte[] data = More.verified(o.getString("url"), o.getString("sha256"));
            if (icon) return More.icon(root, o.getString("name"), data);
            root.mkdirs(); Workspace.unzip(new java.io.ByteArrayInputStream(data), root); return "Project downloaded.";
        }, r -> { toast(r); if (!icon) { select(root); interview(); } });
    }
    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        Uri uri = data.getData(); File root = project;
        if (code == 2) background(() -> { Workspace.zip(root, getContentResolver().openOutputStream(uri)); return ""; }, r -> toast("Exported."));
        else if (code == 4) {
            JSONObject m = meta(root);
            background(() -> { Extras.firebase(root, getContentResolver().openInputStream(uri), m.getString("package")); return ""; }, r -> toast("Saved to app/google-services.json"));
        } else if (code == 3) {
            File d = new File(getFilesDir(), "projects/" + UUID.randomUUID()); d.mkdirs();
            background(() -> { Extras.copyTree(this, uri, d); return ""; }, r -> { select(d); interview(); });
        } else {
            File d = new File(getFilesDir(), "projects/" + UUID.randomUUID()); d.mkdirs();
            background(() -> { Workspace.unzip(getContentResolver().openInputStream(uri), d); return ""; }, r -> { select(d); interview(); });
        }
    }
}
