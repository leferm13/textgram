/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Arrays;

import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Cierra el respaldo con una contraseña y lo vuelve a abrir. Sin dependencias de Android, para poder probarlo solo.
 *
 * Así queda el archivo; los números empiezan por su byte mayor:
 *
 *    8 bytes   la marca, que termina con la versión de este formato
 *    4 bytes   las vueltas que da PBKDF2-HMAC-SHA512 para convertir la contraseña en una clave de 32 bytes
 *   16 bytes   la sal, al azar en cada respaldo: aunque se repita la contraseña, la clave nunca es la misma
 *   16 bytes   la comprobación, para distinguir una contraseña equivocada de un archivo dañado
 *   el resto   el .zip de {@link NotesBackup}, en bloques de 64 KB cifrados con AES-256-GCM; cada uno crece 16 bytes
 *
 * El nonce lleva el número del bloque y si es el último, así que no se puede quitar, repetir ni mover ninguno sin que se note.
 * Para abrirlo en una computadora, sin la app, está herramientas/abrir_respaldo.py.
 */
final class BackupCrypto {

    /** La contraseña no es la de ese archivo. */
    static final class WrongPasswordException extends IOException {
    }

    /** PBKDF2-HMAC-SHA512. Llena la clave y devuelve true si lo logró. */
    interface KeyDerivation {
        boolean derive(byte[] password, byte[] salt, byte[] key, int iterations);
    }

    static final int MIN_PASSWORD_LENGTH = 8;

    private static final byte[] MARK = {'n', 'o', 't', 'e', 's', 'b', 'k', 1};
    /** Al dueño lo hacen esperar un momento. A quien quisiera adivinar la contraseña, lo mismo por cada intento. */
    private static final int ITERATIONS = 600_000;
    /** Un archivo ajeno podría pedir tantas que la app no terminara nunca. */
    private static final int MAX_ITERATIONS = 5_000_000;
    private static final int SALT = 16;
    private static final int HEADER = MARK.length + 4 + SALT;
    private static final int KEY = 32;
    private static final int TAG = 16;
    private static final int BLOCK = 64 * 1024;

    /** Lo que es cada parte cifrada. Va en el nonce, así ninguna puede pasar por otra. */
    private static final byte MIDDLE = 0;
    private static final byte LAST = 1;
    private static final byte CHECK = 2;

    private BackupCrypto() {
    }

    /** true si el archivo es un respaldo con contraseña. Solo mira cómo empieza. */
    static boolean isEncrypted(File file) {
        try (InputStream in = new FileInputStream(file)) {
            final byte[] start = new byte[MARK.length];
            return readFully(in, start, 0) == start.length && Arrays.equals(start, MARK);
        } catch (IOException e) {
            return false;
        }
    }

    /** La contraseña como se usa: unos teclados escriben «á» como una letra y otros como dos, y algunos agregan espacios al final. */
    static String clean(CharSequence password) {
        return Normalizer.normalize(password, Normalizer.Form.NFC).trim();
    }

    /** Lo que se escriba en el resultado llega cifrado a out. El archivo no está completo hasta que se cierra. */
    static OutputStream encrypt(OutputStream out, String password, KeyDerivation derivation) throws IOException {
        final byte[] salt = new byte[SALT];
        new SecureRandom().nextBytes(salt);
        final byte[] header = ByteBuffer.allocate(HEADER).put(MARK).putInt(ITERATIONS).put(salt).array();
        try {
            final Box box = new Box(header, password, derivation);
            out.write(header);
            out.write(box.run(Cipher.ENCRYPT_MODE, 0, CHECK, header, new byte[0], 0));
            return new EncryptedStream(out, box);
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
    }

    /**
     * Deja en out el .zip que viene en source. Con una contraseña equivocada falla antes de escribir nada. Si el archivo está
     * incompleto o alterado también falla, pero en out puede quedar una parte: hay que descartarla.
     */
    static void decrypt(InputStream source, OutputStream out, String password, KeyDerivation derivation) throws IOException {
        final InputStream in = new BufferedInputStream(source, BLOCK);
        final byte[] header = new byte[HEADER];
        final byte[] check = new byte[TAG];
        if (readFully(in, header, 0) < HEADER || readFully(in, check, 0) < TAG || !Arrays.equals(Arrays.copyOf(header, MARK.length), MARK)) {
            throw new IOException("no es un respaldo con contraseña");
        }
        try {
            final Box box = new Box(header, password, derivation);
            try {
                box.run(Cipher.DECRYPT_MODE, 0, CHECK, header, check, TAG);
            } catch (BadPaddingException e) {
                throw new WrongPasswordException();
            }
            final byte[] block = new byte[BLOCK + TAG];
            int length = readFully(in, block, 0);
            for (long number = 0; ; number++) {
                if (length < TAG) {
                    throw new IOException("respaldo incompleto");
                }
                final int next = in.read(); // si después de este ya no hay nada, tiene que ser el último
                out.write(box.run(Cipher.DECRYPT_MODE, number, next == -1 ? LAST : MIDDLE, null, block, length));
                if (next == -1) {
                    return;
                }
                block[0] = (byte) next;
                length = readFully(in, block, 1);
            }
        } catch (GeneralSecurityException e) {
            throw new IOException("respaldo dañado", e);
        }
    }

    /** AES-256-GCM con la clave que sale de la contraseña y de lo que dice el encabezado. */
    private static final class Box {
        private final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        private final SecretKey key;

        Box(byte[] header, String password, KeyDerivation derivation) throws GeneralSecurityException {
            final int iterations = ByteBuffer.wrap(header).getInt(MARK.length);
            if (iterations < 1 || iterations > MAX_ITERATIONS) {
                throw new GeneralSecurityException("vueltas fuera de rango: " + iterations);
            }
            final byte[] bytes = clean(password).getBytes(StandardCharsets.UTF_8);
            final byte[] raw = new byte[KEY];
            try {
                if (!derivation.derive(bytes, Arrays.copyOfRange(header, HEADER - SALT, HEADER), raw, iterations)) {
                    throw new GeneralSecurityException("no se pudo calcular la clave");
                }
                key = new SecretKeySpec(raw, "AES");
            } finally {
                Arrays.fill(bytes, (byte) 0);
                Arrays.fill(raw, (byte) 0);
            }
        }

        /** La clave es distinta en cada archivo y dentro de él ningún número se repite con el mismo tipo: el nonce es único. */
        byte[] run(int mode, long number, byte kind, byte[] alsoCheck, byte[] data, int length) throws GeneralSecurityException {
            final byte[] nonce = new byte[12];
            ByteBuffer.wrap(nonce).putLong(3, number);
            nonce[11] = kind;
            cipher.init(mode, key, new GCMParameterSpec(TAG * 8, nonce));
            if (alsoCheck != null) {
                cipher.updateAAD(alsoCheck);
            }
            return cipher.doFinal(data, 0, length);
        }
    }

    private static final class EncryptedStream extends OutputStream {
        private final OutputStream out;
        private final Box box;
        private final byte[] block = new byte[BLOCK];
        private int length;
        private long number;
        private boolean closed;

        EncryptedStream(OutputStream out, Box box) {
            this.out = out;
            this.box = box;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] data, int offset, int count) throws IOException {
            while (count > 0) {
                if (length == BLOCK) { // hasta que llega algo más no se sabe si este era el último
                    writeBlock(MIDDLE);
                }
                final int part = Math.min(count, BLOCK - length);
                System.arraycopy(data, offset, block, length, part);
                length += part;
                offset += part;
                count -= part;
            }
        }

        private void writeBlock(byte kind) throws IOException {
            try {
                out.write(box.run(Cipher.ENCRYPT_MODE, number++, kind, null, block, length));
            } catch (GeneralSecurityException e) {
                throw new IOException(e);
            }
            length = 0;
        }

        @Override
        public void close() throws IOException {
            if (closed) {
                return;
            }
            closed = true;
            try {
                writeBlock(LAST);
            } finally {
                out.close();
            }
        }
    }

    /** Lee hasta llenar el arreglo o acabar el archivo. Devuelve cuántos bytes tiene al final. */
    private static int readFully(InputStream in, byte[] target, int from) throws IOException {
        int length = from;
        while (length < target.length) {
            final int read = in.read(target, length, target.length - length);
            if (read == -1) {
                break;
            }
            length += read;
        }
        return length;
    }
}
