/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.cloud;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.telegram.messenger.FileLog;

import java.io.IOException;
import java.security.Key;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Guarda en el teléfono la clave de la copia, para no pedir la contraseña cada vez. Va cerrada con otra que vive en el almacén de claves
 * de Android, de donde nadie la puede sacar: si alguien copia los archivos de la app a otro teléfono, ahí no sirven.
 */
final class CloudKey {

    private static final String STORE = "AndroidKeyStore";
    private static final String NAME = "feraga_copia";
    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final int IV = 12;

    private CloudKey() {
    }

    static String lock(byte[] key) throws IOException {
        try {
            final KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
            generator.init(new KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
            final Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.ENCRYPT_MODE, generator.generateKey());
            final byte[] iv = cipher.getIV();
            final byte[] box = cipher.doFinal(key);
            final byte[] all = Arrays.copyOf(iv, iv.length + box.length);
            System.arraycopy(box, 0, all, iv.length, box.length);
            return Base64.encodeToString(all, Base64.NO_WRAP);
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    /** null si Android ya no tiene la suya: hay que volver a pedir la contraseña. */
    static byte[] unlock(String text) {
        try {
            final byte[] all = Base64.decode(text, Base64.NO_WRAP);
            final KeyStore store = KeyStore.getInstance(STORE);
            store.load(null);
            final Key key = store.getKey(NAME, null);
            if (key == null || all.length <= IV) {
                return null;
            }
            final Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, all, 0, IV));
            return cipher.doFinal(all, IV, all.length - IV);
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    static void forget() {
        try {
            final KeyStore store = KeyStore.getInstance(STORE);
            store.load(null);
            store.deleteEntry(NAME);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
}
