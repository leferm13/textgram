/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.cloud;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import mx.textgram.notes.BackupCrypto;

/**
 * Cierra todo lo que se sube a Google Drive. Sin dependencias de Android, para poder probarlo solo.
 *
 * Los datos van con una clave al azar que se crea la primera vez. Esa clave se guarda en Drive dentro de otra caja, que se abre con la
 * contraseña de la persona: así se puede cambiar la contraseña sin volver a subir todo. Google solo tiene cajas cerradas.
 *
 * Cada archivo empieza con 8 bytes de marca y 16 al azar, de los que sale su propia clave; lo demás son los bloques de
 * {@link BackupCrypto}. El nombre del archivo también se comprueba: uno no puede pasar por otro.
 */
final class Vault {

    private static final byte[] MARK = {'f', 'e', 'r', 'c', 'o', 'p', 'y', 1};
    private static final int SALT = 16;
    private static final int KEY_FILE_VERSION = 1;

    private final byte[] key;

    Vault(byte[] key) {
        this.key = key.clone();
    }

    /** Con una clave nueva. */
    static Vault create() {
        final byte[] key = new byte[BackupCrypto.KEY];
        new SecureRandom().nextBytes(key);
        return new Vault(key);
    }

    byte[] getKey() {
        return key.clone();
    }

    /** Reconoce la clave sin decirla: si alguien borra lo que hay en Drive y empieza de nuevo, ya no es la misma. */
    String getId() throws IOException {
        return hex(hmac("clave".getBytes(StandardCharsets.UTF_8), new byte[0])).substring(0, 16);
    }

    /* La clave, cerrada con la contraseña */

    byte[] lock(String password, BackupCrypto.KeyDerivation derivation) throws IOException {
        final byte[] salt = new byte[BackupCrypto.SALT];
        new SecureRandom().nextBytes(salt);
        final byte[] fromPassword = BackupCrypto.derive(password, salt, BackupCrypto.ITERATIONS, derivation);
        final ByteArrayOutputStream box = new ByteArrayOutputStream();
        try (OutputStream out = BackupCrypto.encrypt(box, fromPassword, salt)) {
            out.write(key);
        } finally {
            Arrays.fill(fromPassword, (byte) 0);
        }
        try {
            return new JSONObject().put("version", KEY_FILE_VERSION).put("id", getId()).put("rounds", BackupCrypto.ITERATIONS).put("salt", hex(salt)).put("key", hex(box.toByteArray()))
                .toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** De qué clave es la caja: ver {@link #getId}. */
    static String getId(byte[] file) throws IOException {
        return parse(file).optString("id");
    }

    private static JSONObject parse(byte[] file) throws IOException {
        try {
            final JSONObject json = new JSONObject(new String(file, StandardCharsets.UTF_8));
            if (json.getInt("version") != KEY_FILE_VERSION) {
                throw new IOException("clave de otra versión");
            }
            return json;
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** Falla con WrongPasswordException si la contraseña no es la que la cerró. */
    static Vault unlock(byte[] file, String password, BackupCrypto.KeyDerivation derivation) throws IOException {
        final byte[] salt;
        final byte[] box;
        final int rounds;
        try {
            final JSONObject json = parse(file);
            rounds = json.getInt("rounds");
            salt = fromHex(json.getString("salt"));
            box = fromHex(json.getString("key"));
        } catch (JSONException e) {
            throw new IOException(e);
        }
        final byte[] fromPassword = BackupCrypto.derive(password, salt, rounds, derivation);
        final ByteArrayOutputStream key = new ByteArrayOutputStream();
        try {
            BackupCrypto.decrypt(new ByteArrayInputStream(box), key, fromPassword, salt);
        } finally {
            Arrays.fill(fromPassword, (byte) 0);
        }
        if (key.size() != BackupCrypto.KEY) {
            throw new IOException("clave dañada");
        }
        return new Vault(key.toByteArray());
    }

    /* Los demás archivos */

    /** Lo que se escriba en el resultado llega cifrado a out. El archivo no está completo hasta que se cierra. */
    OutputStream encrypt(OutputStream out, String name) throws IOException {
        final byte[] header = new byte[MARK.length + SALT];
        new SecureRandom().nextBytes(header);
        System.arraycopy(MARK, 0, header, 0, MARK.length);
        out.write(header);
        return BackupCrypto.encrypt(out, getFileKey(header), getCheck(header, name));
    }

    /** Falla si no se cerró con esta clave, si no se llamaba así o si está dañado. Entonces lo que haya en out se descarta. */
    void decrypt(InputStream source, OutputStream out, String name) throws IOException {
        final InputStream in = new BufferedInputStream(source, 64 * 1024);
        final byte[] header = new byte[MARK.length + SALT];
        if (BackupCrypto.readFully(in, header, 0) < header.length || !Arrays.equals(Arrays.copyOf(header, MARK.length), MARK)) {
            throw new IOException("no es de la copia de FERAGA");
        }
        BackupCrypto.decrypt(in, out, getFileKey(header), getCheck(header, name));
    }

    private byte[] getFileKey(byte[] header) throws IOException {
        return hmac("archivo".getBytes(StandardCharsets.UTF_8), header);
    }

    private static byte[] getCheck(byte[] header, String name) {
        final byte[] text = name.getBytes(StandardCharsets.UTF_8);
        final byte[] check = Arrays.copyOf(header, header.length + text.length);
        System.arraycopy(text, 0, check, header.length, text.length);
        return check;
    }

    /** Cómo se llama en Drive un documento con esa huella. No es la huella misma, para que nadie pueda comprobar de qué documento se trata. */
    String getDocName(String hash) throws IOException {
        return hex(hmac("documento".getBytes(StandardCharsets.UTF_8), hash.getBytes(StandardCharsets.UTF_8))).substring(0, 40);
    }

    private byte[] hmac(byte[] use, byte[] data) throws IOException {
        try {
            final Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            mac.update(use);
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    /* Huellas */

    static String getHash(InputStream in) throws IOException {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            final byte[] buffer = new byte[64 * 1024];
            for (int read; (read = in.read(buffer)) != -1; ) {
                digest.update(buffer, 0, read);
            }
            return hex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    static String hex(byte[] data) {
        final StringBuilder text = new StringBuilder(data.length * 2);
        for (byte b : data) {
            text.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return text.toString();
    }

    private static byte[] fromHex(String text) throws IOException {
        final byte[] data = new byte[text.length() / 2];
        for (int i = 0; i < data.length; i++) {
            final int high = Character.digit(text.charAt(i * 2), 16), low = Character.digit(text.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) {
                throw new IOException("dato dañado");
            }
            data[i] = (byte) (high << 4 | low);
        }
        return data;
    }
}
