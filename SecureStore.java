package con.unstable.ai;
import android.content.Context;
import android.security.keystore.*;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class SecureStore {
    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
        if (!ks.containsAlias("ai")) {
            KeyGenerator g = KeyGenerator.getInstance("AES", "AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder("ai", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
            g.generateKey();
        }
        return (SecretKey) ks.getKey("ai", null);
    }
    static void save(Context c, String value) throws Exception {
        Cipher x = Cipher.getInstance("AES/GCM/NoPadding"); x.init(Cipher.ENCRYPT_MODE, key());
        String data = Base64.encodeToString(x.getIV(), 2) + ":" + Base64.encodeToString(x.doFinal(value.getBytes("UTF-8")), 2);
        c.getSharedPreferences("p", 0).edit().putString("key", data).apply();
    }
    static String load(Context c) throws Exception {
        String[] d = c.getSharedPreferences("p", 0).getString("key", "").split(":");
        if (d.length != 2) return "";
        Cipher x = Cipher.getInstance("AES/GCM/NoPadding");
        x.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(d[0], 2)));
        return new String(x.doFinal(Base64.decode(d[1], 2)), "UTF-8");
    }
}
