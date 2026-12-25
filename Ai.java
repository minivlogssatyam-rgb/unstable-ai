package con.unstable.ai;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;

final class Ai {
    static final String MISMATCH = "error occurred:- api key did not matched please check api key or ai provider then try again";
    static final String[] NAMES = {"OpenAI","Anthropic Claude","Google Gemini","Cohere","DeepSeek","OpenRouter","Groq","Mistral","Together AI","Custom (OpenAI-compatible)"};
    private static final String[] BASES = {"https://api.openai.com/v1","https://api.anthropic.com/v1","https://generativelanguage.googleapis.com/v1beta",
        "https://api.cohere.ai/compatibility/v1","https://api.deepseek.com","https://openrouter.ai/api/v1","https://api.groq.com/openai/v1",
        "https://api.mistral.ai/v1","https://api.together.xyz/v1",""};

    private static String http(int p, String url, String key, JSONObject body) throws Exception {
        if (!url.startsWith("https://")) throw new IOException("Only HTTPS endpoints are allowed.");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false); c.setConnectTimeout(30000); c.setReadTimeout(180000);
        if (p == 1) { c.setRequestProperty("x-api-key", key); c.setRequestProperty("anthropic-version", "2023-06-01"); }
        else if (p == 2) c.setRequestProperty("x-goog-api-key", key);
        else c.setRequestProperty("Authorization", "Bearer " + key);
        if (body != null) {
            c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
        }
        int code = c.getResponseCode();
        InputStream in = code < 300 ? c.getInputStream() : c.getErrorStream();
        String text = in == null ? "" : new String(Workspace.bytes(in), "UTF-8");
        if (code == 401 || code == 403 || (p == 2 && text.contains("API_KEY_INVALID"))) throw new IOException(MISMATCH);
        if (code == 429) throw new IOException("Rate limit or quota reached. Try again later.");
        if (code >= 300) throw new IOException("Provider error " + code + ". Check the model and endpoint.");
        return text;
    }
    static List<String> models(int p, String custom, String key) throws Exception {
        String base = p == 9 ? custom : BASES[p];
        // OpenRouter's model list is public, so the key is checked separately
        if (p == 5) http(p, base + "/key", key, null);
        String url = p == 3 ? "https://api.cohere.com/v1/models?page_size=1000" : base + "/models" + (p == 1 ? "?limit=1000" : p == 2 ? "?pageSize=1000" : "");
        String s = http(p, url, key, null).trim();
        JSONArray a = s.startsWith("[") ? new JSONArray(s) : new JSONObject(s).getJSONArray(p == 2 || p == 3 ? "models" : "data");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject m = a.getJSONObject(i);
            if (p == 2 && !String.valueOf(m.optJSONArray("supportedGenerationMethods")).contains("generateContent")) continue;
            out.add(m.optString("id", m.optString("name")).replace("models/", ""));
        }
        if (out.isEmpty()) throw new IOException("No accessible models were returned.");
        return out;
    }
    static String ask(int p, String custom, String key, String model, String system, String user) throws Exception {
        String base = p == 9 ? custom : BASES[p];
        JSONObject msg = new JSONObject().put("role", "user").put("content", user), body = new JSONObject();
        if (p == 2) {
            body.put("systemInstruction", parts(system)).put("contents", new JSONArray().put(parts(user).put("role", "user")));
            JSONObject c = new JSONObject(http(p, base + "/models/" + model + ":generateContent", key, body)).getJSONArray("candidates").getJSONObject(0);
            if ("MAX_TOKENS".equals(c.optString("finishReason"))) throw new IOException("Reply was cut off. Ask for fewer files.");
            return join(c.getJSONObject("content").getJSONArray("parts"));
        }
        body.put("model", model);
        if (p == 1) {
            body.put("max_tokens", 4096).put("system", system).put("messages", new JSONArray().put(msg));
            JSONObject r = new JSONObject(http(p, base + "/messages", key, body));
            if ("max_tokens".equals(r.optString("stop_reason"))) throw new IOException("Reply was cut off. Ask for fewer files.");
            return join(r.getJSONArray("content"));
        }
        body.put("messages", new JSONArray().put(new JSONObject().put("role", "system").put("content", system)).put(msg));
        JSONObject c = new JSONObject(http(p, base + "/chat/completions", key, body)).getJSONArray("choices").getJSONObject(0);
        if ("length".equals(c.optString("finish_reason"))) throw new IOException("Reply was cut off. Ask for fewer files.");
        return c.getJSONObject("message").getString("content");
    }
    private static JSONObject parts(String t) throws JSONException { return new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", t))); }
    private static String join(JSONArray a) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < a.length(); i++) s.append(a.optJSONObject(i).optString("text"));
        return s.toString();
    }
}
