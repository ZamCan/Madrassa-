package com.zamcan.madrassa.cloud;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Android Keystore protects session cookies and cached school data; no password is persisted. */
final class CloudVault {
    private final Context context;
    private static final Object KEY_LOCK=new Object();
    private static final String ALIAS="edunoor-school-session-v1";
    CloudVault(Context context) { this.context=context.getApplicationContext(); }
    private SecretKey key() throws Exception { synchronized(KEY_LOCK) {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore"); store.load(null);
        if (!store.containsAlias(ALIAS)) {
            KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
            generator.generateKey();
        }
        return (SecretKey)store.getKey(ALIAS,null);
    }}
    synchronized void put(String name,String value) throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());
        cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        byte[] encrypted=cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        byte[] packet=Arrays.copyOf(cipher.getIV(),12+encrypted.length);System.arraycopy(encrypted,0,packet,12,encrypted.length);
        if (!context.getSharedPreferences("school_cloud_vault",0).edit().putString(name,Base64.encodeToString(packet,Base64.NO_WRAP)).commit()) throw new java.io.IOException("Storage unavailable");
    }
    synchronized String get(String name) throws Exception {
        String encoded=context.getSharedPreferences("school_cloud_vault",0).getString(name,null);if(encoded==null)return null;
        byte[] packet=Base64.decode(encoded,Base64.NO_WRAP);if(packet.length<28)throw new java.io.IOException("Invalid cache");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Arrays.copyOf(packet,12)));
        cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));return new String(cipher.doFinal(packet,12,packet.length-12),StandardCharsets.UTF_8);
    }
    void clear() { context.getSharedPreferences("school_cloud_vault",0).edit().clear().commit(); }
}
