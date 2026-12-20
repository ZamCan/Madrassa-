package com.zamcan.madrassa.backup;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Versioned authenticated encryption; no plaintext file or reusable encryption key is stored. */
public final class BackupCipher {
    public static final int MAXIMUM = 16 * 1024 * 1024;
    private static final byte[] MAGIC = "EDNBACK1".getBytes(StandardCharsets.US_ASCII);
    private static final int HEADER = 36;
    private BackupCipher() { }
    public static byte[] encrypt(byte[] plaintext, char[] password) throws GeneralSecurityException {
        if (plaintext.length > MAXIMUM || password.length < 12) throw new GeneralSecurityException("Backup limits");
        byte[] header = new byte[HEADER]; System.arraycopy(MAGIC,0,header,0,MAGIC.length);
        byte[] salt = new byte[16], iv = new byte[12]; SecureRandom random = new SecureRandom();
        random.nextBytes(salt); random.nextBytes(iv);
        System.arraycopy(salt,0,header,8,16); System.arraycopy(iv,0,header,24,12);
        byte[] ciphertext = cipher(Cipher.ENCRYPT_MODE,password,salt,iv,header).doFinal(plaintext);
        byte[] packet = Arrays.copyOf(header,header.length+ciphertext.length);
        System.arraycopy(ciphertext,0,packet,header.length,ciphertext.length); return packet;
    }
    public static byte[] decrypt(byte[] packet, char[] password) throws GeneralSecurityException {
        if (packet.length < HEADER+16 || packet.length > MAXIMUM+HEADER+16 || password.length < 12
                || !MessageDigest.isEqual(MAGIC,Arrays.copyOf(packet,MAGIC.length))) throw new GeneralSecurityException("Invalid backup");
        byte[] header = Arrays.copyOf(packet,HEADER);
        return cipher(Cipher.DECRYPT_MODE,password,Arrays.copyOfRange(header,8,24),Arrays.copyOfRange(header,24,36),header)
                .doFinal(packet,HEADER,packet.length-HEADER);
    }
    private static Cipher cipher(int mode,char[] password,byte[] salt,byte[] iv,byte[] header) throws GeneralSecurityException {
        PBEKeySpec specification = new PBEKeySpec(password,salt,210000,256);
        byte[] derived;
        try { derived=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(specification).getEncoded(); }
        finally { specification.clearPassword(); }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode,new SecretKeySpec(derived,"AES"),new GCMParameterSpec(128,iv));
            cipher.updateAAD(header); return cipher;
        } finally { Arrays.fill(derived,(byte)0); }
    }
}
