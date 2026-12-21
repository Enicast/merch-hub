package ru.merchhub.prototype;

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

/** Keep private server credentials separate from the local shop and exported files. */
final class CloudSession {
    private static final String ALIAS="merch-hub-session-v1";
    private static final String PROVIDER="AndroidKeyStore";
    private final SharedPreferences prefs;

    private final String alias;
    CloudSession(Context context) { this(context,false); }
    CloudSession(Context context,boolean helper) {
        prefs=context.getSharedPreferences(helper ? "helper-session" : "cloud",0);
        alias=helper ? ALIAS+"-helper" : ALIAS;
    }

    boolean present() {return prefs.contains("session");}

    private SecretKey key(boolean create) throws Exception {
        KeyStore store=KeyStore.getInstance(PROVIDER);
        store.load(null);
        SecretKey existing=(SecretKey)store.getKey(alias,null);
        if (existing!=null || !create) return existing;
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,PROVIDER);
        generator.init(new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    void save(String token) throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key(true));
        byte[] encrypted=cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
        if (!prefs.edit().putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP))
                .putString("session",Base64.encodeToString(encrypted,Base64.NO_WRAP)).commit())
            throw new java.io.IOException();
    }

    String read() throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,
                Base64.decode(prefs.getString("iv",""),Base64.NO_WRAP)));
        return new String(cipher.doFinal(Base64.decode(prefs.getString("session",""),Base64.NO_WRAP)),
                StandardCharsets.UTF_8);
    }

    void clear() {prefs.edit().clear().apply();}
}
