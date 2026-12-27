/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Junta en un PDF las fotos de una nota, que es lo que las notas de la app saben llevar. */
final class NoteImages {

    interface Source {
        /** null si la foto no se puede leer. */
        byte[] read(int index) throws IOException;
    }

    /** Las fotos que no son JPEG se convierten; con esto se lee bien hasta una hoja completa. */
    private static final int MAX_IMAGE_SIDE = 2560;

    private NoteImages() {
    }

    /** Escribe el PDF, con una foto por página, y devuelve cuántas quedaron. Si no quedó ninguna, o algo falla, no deja archivo. */
    static int write(File target, int count, Source source) throws IOException {
        int pages = 0;
        boolean ok = false;
        try (ImagesPdf pdf = new ImagesPdf(new BufferedOutputStream(new FileOutputStream(target)))) {
            for (int i = 0; i < count; i++) {
                final byte[] data = source.read(i);
                if (data != null && !pdf.add(data, getRotation(data))) {
                    final byte[] jpeg = toJpeg(data);
                    if (jpeg != null) {
                        pdf.add(jpeg, 0);
                    }
                }
            }
            pages = pdf.getPages();
            ok = true;
        } finally {
            if (!ok || pages == 0) {
                NotesBackupUi.delete(target, true);
            }
        }
        return pages;
    }

    private static int getRotation(byte[] jpeg) {
        try {
            return AndroidUtilities.getImageOrientation(new ByteArrayInputStream(jpeg)).first;
        } catch (Throwable e) {
            return 0;
        }
    }

    /** Una imagen PNG, GIF o WEBP pasada a JPEG, con lo transparente en blanco. null si no se puede leer. */
    private static byte[] toJpeg(byte[] data) {
        Bitmap source = null;
        Bitmap page = null;
        try {
            final BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            options.inJustDecodeBounds = false;
            options.inSampleSize = 1;
            while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > MAX_IMAGE_SIDE) {
                options.inSampleSize *= 2;
            }
            source = BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (source == null) {
                return null;
            }
            page = Bitmap.createBitmap(source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
            final Canvas canvas = new Canvas(page);
            canvas.drawColor(Color.WHITE);
            canvas.drawBitmap(source, 0, 0, null);
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            return page.compress(Bitmap.CompressFormat.JPEG, 90, out) ? out.toByteArray() : null;
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        } finally {
            if (source != null) {
                source.recycle();
            }
            if (page != null) {
                page.recycle();
            }
        }
    }
}
