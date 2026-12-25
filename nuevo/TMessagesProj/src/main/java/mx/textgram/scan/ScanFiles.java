/*
 * TextGram: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.scan;

import android.net.Uri;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * La carpeta de los documentos escaneados. Está en el espacio de la app en el almacenamiento compartido y no en el
 * interno, porque Telegram se niega a enviar archivos de su carpeta interna (ver AndroidUtilities.isInternalUri).
 */
public final class ScanFiles {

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

    static File newFile(File folder, String namePrefix, Date date) {
        final String name = namePrefix + " " + new SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(date);
        File file = new File(folder, name + ".pdf");
        for (int n = 2; file.exists(); n++) {
            file = new File(folder, name + " (" + n + ").pdf");
        }
        return file;
    }
}
