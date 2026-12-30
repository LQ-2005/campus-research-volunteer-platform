package org.yanyuan.volunteer.account;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

final class ProfilePhones {
    private static final SecretKey KEY = newKey();

    private static SecretKey newKey() {
        try {
            var generator = KeyGenerator.getInstance("AES");
            generator.init(256);
            return generator.generateKey();
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static String key() {
        return Base64.getEncoder().encodeToString(KEY.getEncoded());
    }

    static byte[] encrypt(UUID owner) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, KEY);
        cipher.updateAAD(owner.toString().getBytes(StandardCharsets.UTF_8));
        byte[] data = cipher.doFinal("13000000000".getBytes(StandardCharsets.UTF_8));
        return ByteBuffer.allocate(12 + data.length).put(cipher.getIV()).put(data).array();
    }
}
