/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.scan;

import android.net.Uri;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * La carpeta de los documentos escaneados. Está en el espacio de la app en el almacenamiento compartido y no en el
 * interno, porque Telegram se niega a enviar archivos de su carpeta interna (ver AndroidUtilities.isInternalUri).
 */
public final class ScanFiles {

    /** Un nombre de archivo admite 255 bytes; se deja lugar para la terminación y para el número de los repetidos. */
    private static final int MAX_NAME = 180;

    private ScanFiles() {
    }

    private static File getFolder() {
        final File root = ApplicationLoader.applicationContext.getExternalFilesDir(null);
        if (root == null) {
            return null; // almacenamiento no disponible en este momento
        }
        final File folder = new File(root, "escaneos");
        if (!folder.isDirectory() && !folder.mkdirs()) {
            return null;
        }
        return folder;
    }

    /** El archivo de un escaneo guardado, exista o no; null si no hay almacenamiento. */
    public static File get(String fileName) {
        final File folder = getFolder();
        return folder == null ? null : new File(folder, fileName);
    }

    /** Copia el PDF que entrega el escáner a la carpeta de escaneos. Devuelve null si no se pudo. */
    static File importPdf(Uri uri, String namePrefix) {
        final File folder = getFolder();
        if (folder == null || uri == null) {
            return null;
        }
        final File file = newFile(folder, namePrefix, new Date());
        try (InputStream in = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(file)) {
            if (in == null) {
                throw new IOException("sin datos");
            }
            final byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
        } catch (Exception e) {
            FileLog.e(e);
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            return null;
        }
        if (file.length() == 0) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            return null;
        }
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            // el escáner deja su propia copia en la caché de la app: sobra, y seguiría ahí aunque se borrara la nota
            //noinspection ResultOfMethodCallIgnored
            new File(uri.getPath()).delete();
        }
        return file;
    }

    /** Un archivo que todavía no existe, para un PDF nuevo; null si no hay almacenamiento. */
    public static File create(String namePrefix) {
        final File folder = getFolder();
        return folder == null ? null : newFile(folder, namePrefix, new Date());
    }

    /** Un archivo que todavía no existe, con ese nombre o con un número al final si ya había otro; null si no hay almacenamiento. */
    public static File createNamed(String name) {
        final File folder = getFolder();
        if (folder == null) {
            return null;
        }
        final String base = safeName(name);
        File file = new File(folder, base + ".pdf");
        for (int n = 2; file.exists(); n++) {
            file = new File(folder, base + " (" + n + ").pdf");
        }
        return file;
    }

    /** Copia a la carpeta un PDF que llegó por un chat, con su mismo nombre. Devuelve null si no es un PDF o no se pudo. */
    public static File copyPdf(File source, String name) {
        final File file = isPdf(source) ? createNamed(name) : null;
        if (file == null) {
            return null;
        }
        try (InputStream in = new FileInputStream(source); OutputStream out = new FileOutputStream(file)) {
            final byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return file;
        } catch (Exception e) {
            FileLog.e(e);
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            return null;
        }
    }

    /** Por lo que trae adentro: el nombre y el tipo los pone quien lo manda. La marca puede venir después de un poco de relleno. */
    private static boolean isPdf(File file) {
        final byte[] start = new byte[1024];
        try (InputStream in = new FileInputStream(file)) {
            int length = 0;
            for (int read; length < start.length && (read = in.read(start, length, start.length - length)) > 0; ) {
                length += read;
            }
            return new String(start, 0, length, StandardCharsets.ISO_8859_1).contains("%PDF-");
        } catch (Exception e) {
            return false;
        }
    }

    /** El nombre sin la terminación ni nada que pueda sacarlo de la carpeta. */
    static String safeName(String name) {
        String result = (name == null ? "" : name.length() > 1000 ? name.substring(0, 1000) : name)
            .replaceAll("[\\p{Cntrl}\u202A-\u202E\u2066-\u2069/\\\\:*?\"<>|\\s]+", " ")
            .replaceAll("(?i)\\.pdf\\s*$", "")
            .replaceAll("^[.\\s]+|\\s+$", "");
        while (result.getBytes(StandardCharsets.UTF_8).length > MAX_NAME) {
            result = result.substring(0, result.offsetByCodePoints(result.length(), -1)).trim(); // letra por letra, sin partir un emoji
        }
        return result.isEmpty() ? "PDF" : result;
    }

    static File newFile(File folder, String namePrefix, Date date) {
        final String name = namePrefix + " " + new SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(date);
        File file = new File(folder, name + ".pdf");
        for (int n = 2; file.exists(); n++) {
            file = new File(folder, name + " (" + n + ").pdf");
        }
        return file;
    }
}
