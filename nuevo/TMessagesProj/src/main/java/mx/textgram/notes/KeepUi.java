/*
 * Ferraga: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.LocaleController.formatPluralString;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.net.Uri;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.Components.BulletinFactory;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipFile;

import mx.textgram.OtherApps;
import mx.textgram.scan.ScanFiles;

/**
 * El paso de notas entre la app y Google Keep. Google solo abre Keep a las cuentas de empresa, así que no se puede
 * sincronizar: se traen todas de una vez con el archivo de Google Takeout ({@link KeepImport}), y de una en una se mandan
 * con {@link #send} o se reciben con {@link NotesShare}.
 */
final class KeepUi {

    /** Sigue a los códigos de {@link NotesBackupUi}, que recibe los resultados. */
    static final int REQUEST_OPEN = 7413;

    private static final String TAKEOUT = "https://takeout.google.com/settings/takeout";
    /** Lo más que acepta una nota de Keep. */
    private static final int KEEP_LIMIT = 19_999;
    /** Las fotos que no son JPEG se convierten; con esto se lee bien hasta una hoja completa. */
    private static final int MAX_IMAGE_SIDE = 2560;

    private KeepUi() {
    }

    /* Mandar una nota */

    static void send(BaseFragment fragment, Note note) {
        final Activity activity = fragment.getParentActivity();
        final String title = note.title.trim();
        final String body = note.body.trim();
        if (activity == null || title.isEmpty() && body.isEmpty()) {
            return;
        }
        if (!OtherApps.isInstalled(activity, OtherApps.KEEP)) {
            OtherApps.askInstall(fragment, OtherApps.KEEP, "Google Keep");
            return;
        }
        if (body.length() > KEEP_LIMIT) {
            BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.TextGramKeepTooLong)).show();
            return;
        }
        final Intent intent = new Intent(Intent.ACTION_SEND).setPackage(OtherApps.KEEP).setType("text/plain");
        if (body.isEmpty()) {
            intent.putExtra(Intent.EXTRA_TEXT, title);
        } else {
            intent.putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, body);
        }
        try {
            activity.startActivity(intent);
        } catch (Exception e) {
            FileLog.e(e);
            BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.TextGramKeepError)).show();
        }
    }

    /* Traer todas */

    /** Explica cómo pedirle el archivo a Google y deja elegirlo. */
    static void showImport(BaseFragment fragment) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        fragment.showDialog(new BottomSheet.Builder(activity, false, fragment.getResourceProvider())
            .setTitle(getString(R.string.TextGramKeepSteps))
            .setTitleMultipleLines(true)
            .setItems(new CharSequence[]{
                getString(R.string.TextGramKeepOpenTakeout),
                getString(R.string.TextGramKeepChooseFile)
            }, new int[]{
                R.drawable.msg_openin,
                R.drawable.msg_sendfile
            }, (dialog, which) -> {
                try {
                    if (which == 0) {
                        // en el navegador del teléfono, donde la persona ya tiene abierta su cuenta de Google
                        activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(TAKEOUT)));
                    } else {
                        activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQUEST_OPEN);
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
            })
            .create());
    }

    static void onFileChosen(Activity activity, Uri uri) {
        final String labels = getString(R.string.TextGramKeepLabels);
        final AlertDialog progress = NotesBackupUi.showProgress(activity);
        Utilities.globalQueue.postRunnable(() -> {
            // el archivo puede estar en Drive o en otra app: se trae una copia para poder leerlo por partes
            final File copy = new File(AndroidUtilities.getCacheDir(), "keep.zip");
            boolean copied = false;
            KeepImport.Content read = null;
            try (InputStream in = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(copy)) {
                if (in == null) {
                    throw new IOException("sin datos");
                }
                NotesBackup.copy(in, out);
                copied = true;
            } catch (Exception e) {
                FileLog.e(e);
            }
            if (copied) {
                try {
                    read = KeepImport.read(copy, labels);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            final KeepImport.Content content = read;
            final int error = copied ? R.string.TextGramKeepInvalidText : R.string.TextGramKeepErrorText;
            AndroidUtilities.runOnUIThread(() -> {
                progress.dismiss();
                if (content == null || content.notes.isEmpty()) {
                    NotesBackupUi.delete(copy, true);
                    NotesBackupUi.showError(activity, R.string.TextGramKeepInvalidTitle, error);
                } else if (activity.isFinishing()) {
                    NotesBackupUi.delete(copy, true);
                } else {
                    confirm(activity, copy, content);
                }
            });
        });
    }

    private static void confirm(Activity activity, File file, KeepImport.Content content) {
        final String notes = formatPluralString("TextGramNotesCount", content.notes.size());
        final String text = content.imagesCount == 0
            ? formatString(R.string.TextGramKeepFound, notes)
            : formatString(R.string.TextGramKeepFoundImages, notes, formatPluralString("TextGramImagesCount", content.imagesCount));
        new AlertDialog.Builder(activity)
            .setTitle(getString(R.string.TextGramKeepImport))
            .setMessage(text)
            .setPositiveButton(getString(R.string.TextGramKeepImportButton), (dialog, which) -> save(activity, file, content))
            .setNegativeButton(getString(R.string.Cancel), (dialog, which) -> NotesBackupUi.delete(file, true))
            .setOnCancelListener(dialog -> NotesBackupUi.delete(file, true))
            .show();
    }

    private static void save(Activity activity, File file, KeepImport.Content content) {
        final NotesStore store = NotesStore.getInstance();
        final AlertDialog progress = NotesBackupUi.showProgress(activity);
        store.whenLoaded(() -> {
            if (!store.isLoaded()) {
                progress.dismiss();
                NotesBackupUi.delete(file, true);
                NotesBackupUi.showError(activity, R.string.TextGramKeepInvalidTitle, R.string.TextGramKeepErrorText);
                return;
            }
            final HashMap<Long, Long> current = new HashMap<>();
            for (Note note : store.snapshot()) {
                current.put(note.id, note.updated);
            }
            Utilities.globalQueue.postRunnable(() -> {
                final ArrayList<Note> notes = KeepImport.onlyNew(content.notes, current);
                boolean ok = true;
                try (ZipFile zip = new ZipFile(file)) {
                    for (Note note : notes) {
                        final List<String> images = content.images.get(note.id);
                        if (images != null) {
                            addImages(zip, note, images);
                        }
                    }
                    for (int i = notes.size() - 1; i >= 0; i--) {
                        if (notes.get(i).isEmpty()) {
                            notes.remove(i); // solo tenía imágenes y ninguna se pudo leer
                        }
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                    ok = false;
                }
                NotesBackupUi.delete(file, true);
                final boolean read = ok;
                AndroidUtilities.runOnUIThread(() -> {
                    if (!read) {
                        progress.dismiss();
                        NotesBackupUi.showError(activity, R.string.TextGramKeepInvalidTitle, R.string.TextGramKeepErrorText);
                        return;
                    }
                    store.merge(notes, success -> {
                        progress.dismiss();
                        if (!success) {
                            NotesBackupUi.showError(activity, R.string.TextGramKeepInvalidTitle, R.string.TextGramKeepErrorText);
                            return;
                        }
                        BulletinFactory.global().createSimpleBulletin(R.raw.contact_check, notes.isEmpty()
                            ? getString(R.string.TextGramKeepUpToDate)
                            : formatPluralString("TextGramKeepImported", notes.size())).show();
                    });
                });
            });
        });
    }

    /** Las fotos de una nota van juntas en un PDF, que es lo que las notas de la app saben llevar. */
    private static void addImages(ZipFile zip, Note note, List<String> images) throws IOException {
        // siempre el mismo nombre para la misma nota: al importar otra vez no se duplica
        final String name = String.format(Locale.US, "Keep %s-%06d.pdf", new SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(new Date(note.created)), note.id % 1_000_000);
        final File target = ScanFiles.get(name);
        if (target == null) {
            throw new IOException("sin almacenamiento");
        }
        int pages = 0;
        boolean ok = false;
        try (ImagesPdf pdf = new ImagesPdf(new BufferedOutputStream(new FileOutputStream(target)))) {
            for (String image : images) {
                final byte[] data = KeepImport.readImage(zip, image);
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
        if (pages > 0) {
            note.scans.add(new Note.Scan(name, pages));
        }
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
