package ro.powerlink.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

final class PairingStore {
    private static final String ALIAS = "PowerLinkPairing";
    private final SharedPreferences preferences;

    PairingStore(Context context) {
        preferences = context.getSharedPreferences("powerlink", Context.MODE_PRIVATE);
    }

    String mac() { return preferences.getString("mac", ""); }
    String address() { return preferences.getString("address", ""); }
    boolean hasToken() { return preferences.contains("secret"); }

    void saveMac(String mac) {
        preferences.edit().putString("mac", mac).apply();
    }

    void save(String mac, String address, String token) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] ciphertext = cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
        byte[] iv = cipher.getIV();
        preferences.edit().putString("mac", mac).putString("address", address)
            .putString("secret", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            .putString("iv", Base64.encodeToString(iv, Base64.NO_WRAP)).apply();
    }

    String token() throws Exception {
        if (!hasToken()) throw new IllegalStateException("Enter and save the pairing code.");
        try {
            byte[] encrypted = Base64.decode(preferences.getString("secret", ""), Base64.NO_WRAP);
            byte[] iv = Base64.decode(preferences.getString("iv", ""), Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception error) {
            throw new IllegalStateException("The saved pairing code cannot be read. Pair your PC again.");
        }
    }

    private SecretKey key() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (keyStore.containsAlias(ALIAS)) {
            return (SecretKey) keyStore.getKey(ALIAS, null);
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
