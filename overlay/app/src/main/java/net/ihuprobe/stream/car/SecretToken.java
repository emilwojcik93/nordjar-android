// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.concurrent.Callable;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * The token of the log server, encrypted with a key that does not leave the Android Keystore. A token that an older
 * version stored as plain text is encrypted at its first use. A value that cannot be read counts as none.
 */
final class SecretToken {
    private static final String SECRET = "remoteLogSecret", PLAIN = "remoteLogToken";
    private static final String ALIAS = "nordjar_log_token", TRANSFORM = "AES/GCM/NoPadding";
    private static final int IV = 12;
    /** Replaced in tests, which have no Android Keystore. */
    static Callable<SecretKey> key = SecretToken::keystoreKey;

    private SecretToken() {
    }

    static String read(SharedPreferences p) {
        String plain = p.getString(PLAIN, null);
        if (plain != null) {
            write(p, plain);
            return plain;
        }
        String secret = p.getString(SECRET, "");
        if (secret.isEmpty()) {
            return "";
        }
        try {
            byte[] bytes = Base64.decode(secret, Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance(TRANSFORM);
            cipher.init(Cipher.DECRYPT_MODE, key.call(), new GCMParameterSpec(128, bytes, 0, IV));
            return new String(cipher.doFinal(bytes, IV, bytes.length - IV), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    /** Empty: the token is deleted. */
    static void write(SharedPreferences p, String token) {
        if (token.isEmpty()) {
            p.edit().remove(PLAIN).remove(SECRET).apply();
            return;
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORM);
            cipher.init(Cipher.ENCRYPT_MODE, key.call());
            byte[] sealed = cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
            byte[] bytes = new byte[IV + sealed.length];
            System.arraycopy(cipher.getIV(), 0, bytes, 0, IV);
            System.arraycopy(sealed, 0, bytes, IV, sealed.length);
            p.edit().remove(PLAIN).putString(SECRET, Base64.encodeToString(bytes, Base64.NO_WRAP)).apply();
        } catch (Exception e) {
            p.edit().remove(PLAIN).remove(SECRET).apply();      // never keep it as plain text
        }
    }

    private static SecretKey keystoreKey() throws GeneralSecurityException, java.io.IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey found = (SecretKey) store.getKey(ALIAS, null);
        if (found != null) {
            return found;
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }
}
