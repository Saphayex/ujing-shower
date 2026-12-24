package com.dot.ujingshower.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Short-lived widget water code, encrypted at rest with an Android Keystore key. */
public final class WidgetCodeStore {
    private static final String PREFS = "widget_state";
    private static final String ALIAS = "ujing_widget_code_key";
    private final SharedPreferences prefs;

    public WidgetCodeStore(Context ctx) {
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public void save(String code, long untilMillis) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            String blob = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(
                            cipher.doFinal(code.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
            prefs.edit().putString("revealedCodeEnc", blob)
                    .putLong("revealedUntil", untilMillis)
                    .remove("revealedCode").apply();
        } catch (Exception e) {
            clear();
        }
    }

    public String load() {
        if (prefs.getLong("revealedUntil", 0) <= System.currentTimeMillis()) {
            clear();
            return "";
        }
        String blob = prefs.getString("revealedCodeEnc", "");
        if (blob == null || !blob.contains(":")) return "";
        try {
            String[] parts = blob.split(":", 2);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(),
                    new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            clear();
            return "";
        }
    }

    public void clear() {
        prefs.edit().remove("revealedCodeEnc").remove("revealedCode")
                .remove("revealedUntil").apply();
    }

    private SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) return (SecretKey) ks.getKey(ALIAS, null);
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return gen.generateKey();
    }
}
