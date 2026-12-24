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

/**
 * Persists the login grant encrypted with an Android Keystore AES-GCM key.
 * The plaintext token never touches disk, logs or backups (allowBackup=false).
 */
public final class SessionStore {
    private static final String PREFS = "session_store";
    private static final String ALIAS = "ujing_session_key";
    private static final String KEY_BLOB = "blob";
    private final SharedPreferences prefs;

    public SessionStore(Context ctx) {
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public void save(String[] snapshot) {
        if (snapshot == null || snapshot.length < 4) return;
        try {
            String joined = snapshot[0] + "\n" + snapshot[1] + "\n" + snapshot[2] + "\n" + snapshot[3]
                    + "\n" + (snapshot.length > 4 ? snapshot[4] : "-1");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(joined.getBytes(StandardCharsets.UTF_8));
            String blob = Base64.encodeToString(iv, Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(ct, Base64.NO_WRAP);
            prefs.edit().putString(KEY_BLOB, blob).apply();
        } catch (Exception ignored) {
            // Memory-only session still works for this run.
        }
    }

    /** Returns {token, cutoffMillis, subject, summary} or null. */
    public String[] load() {
        String blob = prefs.getString(KEY_BLOB, null);
        if (blob == null) return null;
        try {
            int sep = blob.indexOf(':');
            if (sep <= 0) return null;
            byte[] iv = Base64.decode(blob.substring(0, sep), Base64.NO_WRAP);
            byte[] ct = Base64.decode(blob.substring(sep + 1), Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            String joined = new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
            String[] parts = joined.split("\n", 5);
            return parts.length >= 4 ? parts : null;
        } catch (Exception e) {
            clear();
            return null;
        }
    }

    public void clear() {
        prefs.edit().remove(KEY_BLOB).apply();
    }

    private SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        KeyStore.Entry entry = ks.getEntry(ALIAS, null);
        if (entry instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
        }
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return gen.generateKey();
    }
}
