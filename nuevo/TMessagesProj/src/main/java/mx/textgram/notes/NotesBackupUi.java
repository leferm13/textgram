/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.LocaleController.formatPluralString;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.text.TextUtils;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.Components.BulletinFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import mx.textgram.cloud.CloudActivity;
import mx.textgram.scan.ScanFiles;
import mx.textgram.tasks.Task;
import mx.textgram.tasks.TasksStore;

/**
 * Lo que la persona ve del respaldo: su contraseña, a dónde mandarlo y de dónde restaurarlo. El archivo lo arma y lo lee
 * {@link NotesBackup}.
 *
 * Se restaura desde el menú de Notas o tocando el archivo en cualquier chat.
 */
public final class NotesBackupUi {

    /** No deben coincidir con otros códigos de LaunchActivity.onActivityResult. */
    private static final int REQUEST_SAVE = 7411;
    private static final int REQUEST_OPEN = 7412;

    /** El archivo va cifrado: para las demás apps son datos sin un tipo conocido. */
    private static final String MIME_TYPE = "application/octet-stream";
    private static final String EXTENSION = ".feraga";
    private static final String KEY_LAST_BACKUP = "lastNotesBackup";

    public static final BackupCrypto.KeyDerivation KEY_DERIVATION = (password, salt, key, iterations) -> Utilities.pbkdf2(password, salt, key, iterations) == 1;

    /** El respaldo que espera a que se elija dónde guardarlo. */
    private static File pendingFile;

    private NotesBackupUi() {
    }

    /* Crear */

    /** Lo que se lleva el respaldo: una copia, porque lo original puede cambiar mientras se escribe. */
    private static final class Everything {
        final ArrayList<Note> notes = NotesStore.getInstance().snapshot();
        final ArrayList<Task> tasks = TasksStore.getInstance().snapshot();
        final ArrayList<Label> labels = LabelsStore.getInstance().snapshot();
    }

    private static void whenLoaded(Runnable action) {
        NotesStore.getInstance().whenLoaded(() -> TasksStore.getInstance().whenLoaded(() -> LabelsStore.getInstance().whenLoaded(action)));
    }

    private static boolean isLoaded() {
        return NotesStore.getInstance().isLoaded() && TasksStore.getInstance().isLoaded();
    }

    public static void create(BaseFragment fragment) {
        whenLoaded(() -> {
            final Activity activity = fragment.getParentActivity();
            if (activity == null) {
                return;
            }
            if (!isLoaded()) {
                showError(activity, R.string.TextGramBackupErrorTitle, R.string.TextGramBackupErrorText);
                return;
            }
            final Everything all = new Everything();
            if (all.notes.isEmpty() && all.tasks.isEmpty()) {
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, getString(R.string.TextGramBackupNothing)).show();
                return;
            }
            int scans = 0;
            long size = 0;
            for (Note note : all.notes) {
                for (Note.Scan scan : note.scans) {
                    final File file = ScanFiles.get(scan.fileName);
                    if (file != null && file.isFile()) {
                        scans++;
                        size += file.length();
                    }
                }
            }
            String info = formatString(R.string.TextGramBackupInfo, describe(all.notes.size(), all.tasks.size(), scans, size));
            final long last = getPreferences().getLong(KEY_LAST_BACKUP, 0);
            if (last > 0) {
                info += "\n" + formatString(R.string.TextGramBackupLast, LocaleController.formatDateChat(last / 1000));
            }
            fragment.showDialog(new BottomSheet.Builder(activity, false, fragment.getResourceProvider())
                .setTitle(info)
                .setTitleMultipleLines(true)
                .setItems(new CharSequence[]{
                    getString(R.string.TextGramBackupToSaved),
                    getString(R.string.TextGramBackupToFile)
                }, new int[]{
                    R.drawable.msg_saved,
                    R.drawable.msg_download
                }, (dialog, which) -> BackupPasswordDialog.askNew(activity, fragment.getResourceProvider(), password -> write(fragment, all, password, which == 0)))
                .create());
        });
    }

    private static void write(BaseFragment fragment, Everything all, String password, boolean toSavedMessages) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final String prefix = getString(R.string.TextGramBackupFileName);
        final NotesBackup.Words words = new NotesBackup.Words();
        words.untitled = getString(R.string.TextGramNoteUntitled);
        words.documents = getString(R.string.TextGramTabDocuments);
        words.origin = getString(R.string.TextGramBackupOrigin);
        words.labels = getString(R.string.TextGramLabels);
        words.due = getString(R.string.TextGramBackupDue);
        words.dates = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        final AlertDialog progress = showProgress(activity);
        Utilities.globalQueue.postRunnable(() -> {
            File file = null;
            try {
                final File folder = getFolder();
                if (folder == null) {
                    throw new IOException("sin almacenamiento");
                }
                deleteOld(folder);
                final Date now = new Date();
                file = new File(folder, prefix + " " + new SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(now) + EXTENSION);
                NotesBackup.write(file, password, KEY_DERIVATION, all.notes, all.tasks, all.labels, ScanFiles::get, now.getTime(), words);
            } catch (Exception e) {
                FileLog.e(e);
                file = null;
            }
            final File result = file;
            AndroidUtilities.runOnUIThread(() -> {
                progress.dismiss();
                if (result == null) {
                    showError(activity, R.string.TextGramBackupErrorTitle, R.string.TextGramBackupErrorText);
                } else if (toSavedMessages) {
                    send(fragment, result, describe(all.notes.size(), all.tasks.size(), 0, 0));
                } else {
                    chooseFolder(activity, result);
                }
            });
        });
    }

    private static void send(BaseFragment fragment, File file, String content) {
        final int account = fragment.getCurrentAccount();
        final String path = file.getAbsolutePath();
        final String caption = formatString(R.string.TextGramBackupCaption, content);
        SendMessagesHelper.prepareSendingDocument(AccountInstance.getInstance(account), path, path, null, caption, MIME_TYPE, UserConfig.getInstance(account).getClientUserId(), null, null, null, null, null, true, 0, null, null, false);
        saveLastBackup();
        (BulletinFactory.canShowBulletin(fragment) ? BulletinFactory.of(fragment) : BulletinFactory.global())
            .createSimpleBulletin(R.raw.saved_messages, getString(R.string.TextGramBackupSent)).show();
    }

    private static void chooseFolder(Activity activity, File file) {
        pendingFile = file;
        final Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(MIME_TYPE);
        intent.putExtra(Intent.EXTRA_TITLE, file.getName());
        try {
            activity.startActivityForResult(intent, REQUEST_SAVE);
        } catch (Exception e) {
            FileLog.e(e);
            showError(activity, R.string.TextGramBackupErrorTitle, R.string.TextGramBackupErrorText);
        }
    }

    private static void saveTo(Activity activity, File file, Uri uri) {
        final AlertDialog progress = showProgress(activity);
        Utilities.globalQueue.postRunnable(() -> {
            final ContentResolver resolver = ApplicationLoader.applicationContext.getContentResolver();
            boolean ok = false;
            // si Android cerró la app mientras se elegía la carpeta ya no se sabe cuál era: es el último que se hizo
            final File source = file != null ? file : getLatest();
            if (source != null) {
                try (InputStream in = new FileInputStream(source); OutputStream out = resolver.openOutputStream(uri)) {
                    if (out == null) {
                        throw new IOException("no se puede escribir ahí");
                    }
                    NotesBackup.copy(in, out);
                    ok = true;
                } catch (Exception e) {
                    FileLog.e(e);
                    ok = false; // también puede fallar al cerrarlo, con todo ya escrito
                }
            }
            if (ok) {
                //noinspection ResultOfMethodCallIgnored
                source.delete(); // la copia ya está donde se pidió
            } else {
                try {
                    DocumentsContract.deleteDocument(resolver, uri); // no dejar un respaldo a medias que parezca bueno
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            final boolean success = ok;
            AndroidUtilities.runOnUIThread(() -> {
                progress.dismiss();
                if (success) {
                    saveLastBackup();
                    BulletinFactory.global().createSimpleBulletin(R.raw.contact_check, getString(R.string.TextGramBackupSaved)).show();
                } else {
                    showError(activity, R.string.TextGramBackupErrorTitle, R.string.TextGramBackupErrorText);
                }
            });
        });
    }

    /* Restaurar */

    public static void chooseFile(BaseFragment fragment) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*"); // ninguna otra app sabe de qué tipo es; si no es un respaldo se avisa después
        try {
            activity.startActivityForResult(intent, REQUEST_OPEN);
        } catch (Exception e) {
            FileLog.e(e);
            showError(activity, R.string.TextGramBackupInvalidTitle, R.string.TextGramBackupInvalidText);
        }
    }

    /** La llama LaunchActivity con cada resultado. Devuelve true si era del respaldo, de la copia en Drive o de Google Keep. */
    public static boolean onActivityResult(Activity activity, int requestCode, int resultCode, Intent data) {
        if (CloudActivity.onActivityResult(activity, requestCode, resultCode, data)) {
            return true;
        }
        if (requestCode != REQUEST_SAVE && requestCode != REQUEST_OPEN && requestCode != KeepUi.REQUEST_OPEN) {
            return false;
        }
        final Uri uri = resultCode == Activity.RESULT_OK && data != null ? data.getData() : null;
        if (requestCode == REQUEST_SAVE) {
            final File file = pendingFile;
            pendingFile = null;
            if (uri != null) {
                saveTo(activity, file, uri);
            }
        } else if (uri != null && requestCode == KeepUi.REQUEST_OPEN) {
            KeepUi.onFileChosen(activity, uri);
        } else if (uri != null) {
            restoreFrom(activity, uri);
        }
        return true;
    }

    /** La llama Telegram al abrir un archivo de un chat. Devuelve true si era un respaldo de notas: ya se encargó de él. */
    public static boolean openFromChat(File file, String fileName, Activity activity) {
        if (file == null || !file.isFile() || activity == null) {
            return false;
        }
        // las primeras versiones hacían un .zip sin contraseña
        final boolean ours = isNamed(file, fileName, EXTENSION) || isNamed(file, fileName, ".zip") && NotesBackup.isBackup(file);
        if (ours) {
            open(activity, file, false);
        }
        return ours;
    }

    private static boolean isNamed(File file, String fileName, String extension) {
        return fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(extension) || file.getName().toLowerCase(Locale.ROOT).endsWith(extension);
    }

    private static void restoreFrom(Activity activity, Uri uri) {
        final AlertDialog progress = showProgress(activity);
        Utilities.globalQueue.postRunnable(() -> {
            // el archivo puede estar en Drive o en otra app: se trae una copia para poder leerlo por partes
            final File copy = new File(AndroidUtilities.getCacheDir(), "respaldo" + EXTENSION);
            boolean ok = false;
            try (InputStream in = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(copy)) {
                if (in == null) {
                    throw new IOException("sin datos");
                }
                NotesBackup.copy(in, out);
                ok = true;
            } catch (Exception e) {
                FileLog.e(e);
                ok = false;
            }
            final boolean success = ok;
            AndroidUtilities.runOnUIThread(() -> {
                progress.dismiss();
                if (success) {
                    open(activity, copy, true);
                } else {
                    delete(copy, true);
                    showError(activity, R.string.TextGramBackupInvalidTitle, R.string.TextGramBackupRestoreErrorText);
                }
            });
        });
    }

    /** Si tiene contraseña la pide, y sigue con una copia ya abierta. */
    private static void open(Activity activity, File file, boolean temporary) {
        if (!BackupCrypto.isEncrypted(file)) {
            confirmRestore(activity, file, temporary);
            return;
        }
        if (activity.isFinishing()) {
            delete(file, temporary);
            return;
        }
        final File opened = new File(getOpenedFolder(), System.nanoTime() + ".zip");
        final AtomicBoolean cancelled = new AtomicBoolean();
        BackupPasswordDialog.ask(activity, (password, close, retry) -> Utilities.globalQueue.postRunnable(() -> {
            boolean wrong = false;
            boolean ok = false;
            //noinspection ResultOfMethodCallIgnored
            opened.getParentFile().mkdirs();
            try (InputStream in = new FileInputStream(file); OutputStream out = new FileOutputStream(opened)) {
                BackupCrypto.decrypt(in, out, password, KEY_DERIVATION);
                ok = true;
            } catch (BackupCrypto.WrongPasswordException e) {
                wrong = true;
            } catch (Exception e) {
                FileLog.e(e);
                ok = false;
            }
            final boolean tryAgain = wrong;
            final boolean success = ok;
            final boolean full = !ok && opened.getParentFile().getUsableSpace() < file.length();
            AndroidUtilities.runOnUIThread(() -> {
                if (cancelled.get() || !success) {
                    delete(opened, true);
                }
                if (cancelled.get()) {
                    return;
                }
                if (tryAgain) {
                    retry.run();
                    return;
                }
                close.run();
                delete(file, temporary);
                if (success) {
                    confirmRestore(activity, opened, true);
                } else {
                    showError(activity, R.string.TextGramBackupInvalidTitle, full ? R.string.TextGramBackupRestoreErrorText : R.string.TextGramBackupInvalidText);
                }
            });
        }), () -> {
            cancelled.set(true);
            delete(file, temporary);
        });
    }

    /** Donde está un respaldo ya sin contraseña mientras se restaura: en el espacio privado de la app, igual que las notas. */
    private static File getOpenedFolder() {
        return new File(ApplicationLoader.applicationContext.getCacheDir(), "respaldos_abiertos");
    }

    private static void confirmRestore(Activity activity, File file, boolean temporary) {
        final AlertDialog progress = showProgress(activity);
        Utilities.globalQueue.postRunnable(() -> {
            NotesBackup.Content read = null;
            try {
                read = NotesBackup.read(file);
            } catch (Exception e) {
                FileLog.e(e);
            }
            final NotesBackup.Content content = read;
            AndroidUtilities.runOnUIThread(() -> {
                progress.dismiss();
                if (content == null || content.notes.isEmpty() && content.tasks.isEmpty()) {
                    delete(file, temporary);
                    showError(activity, R.string.TextGramBackupInvalidTitle, R.string.TextGramBackupInvalidText);
                    return;
                }
                if (activity.isFinishing()) {
                    delete(file, temporary);
                    return;
                }
                new AlertDialog.Builder(activity)
                    .setTitle(getString(R.string.TextGramBackupRestoreTitle))
                    .setMessage(formatString(R.string.TextGramBackupRestoreText, LocaleController.formatDateChat(content.created / 1000), describe(content.notes.size(), content.tasks.size(), content.scans, content.scansSize)))
                    .setPositiveButton(getString(R.string.TextGramBackupRestoreButton), (dialog, which) -> restore(activity, file, content, temporary))
                    .setNegativeButton(getString(R.string.Cancel), (dialog, which) -> delete(file, temporary))
                    .setOnCancelListener(dialog -> delete(file, temporary))
                    .show();
            });
        });
    }

    private static void restore(Activity activity, File file, NotesBackup.Content content, boolean temporary) {
        final NotesStore store = NotesStore.getInstance();
        final AlertDialog progress = showProgress(activity);
        whenLoaded(() -> {
            if (!isLoaded()) {
                progress.dismiss();
                delete(file, temporary);
                showError(activity, R.string.TextGramBackupInvalidTitle, R.string.TextGramBackupRestoreErrorText);
                return;
            }
            final HashMap<Long, Long> current = new HashMap<>();
            for (Note note : store.snapshot()) {
                current.put(note.id, note.updated);
            }
            Utilities.globalQueue.postRunnable(() -> {
                ArrayList<Note> extracted = null;
                try {
                    extracted = NotesBackup.extract(file, content, current, ScanFiles::get);
                } catch (Exception e) {
                    FileLog.e(e);
                }
                delete(file, temporary);
                final ArrayList<Note> notes = extracted;
                AndroidUtilities.runOnUIThread(() -> {
                    if (notes == null) {
                        progress.dismiss();
                        showError(activity, R.string.TextGramBackupInvalidTitle, R.string.TextGramBackupRestoreErrorText);
                        return;
                    }
                    LabelsStore.getInstance().merge(content.labels);
                    final boolean[] saved = {true};
                    final int tasks = TasksStore.getInstance().merge(content.tasks, success -> saved[0] = success);
                    store.merge(notes, success -> { // las dos se guardan en el mismo hilo: al terminar esta, la otra ya terminó
                        progress.dismiss();
                        if (!success || !saved[0]) {
                            showError(activity, R.string.TextGramBackupInvalidTitle, R.string.TextGramBackupRestoreErrorText);
                            return;
                        }
                        BulletinFactory.global().createSimpleBulletin(R.raw.contact_check, notes.isEmpty() && tasks == 0
                            ? getString(R.string.TextGramBackupUpToDate)
                            : formatString(R.string.TextGramBackupRestored, describe(notes.size(), tasks, 0, 0))).show();
                    });
                });
            });
        });
    }

    /* Piezas comunes */

    /** «12 notas», «12 notas y 3 tareas» o «12 notas, 3 tareas y 5 documentos (8.4 MB)». */
    public static String describe(int notes, int tasks, int scans, long scansSize) {
        final ArrayList<String> parts = new ArrayList<>();
        if (notes > 0 || tasks == 0) {
            parts.add(formatPluralString("TextGramNotesCount", notes));
        }
        if (tasks > 0) {
            parts.add(formatPluralString("TextGramTasksCount", tasks));
        }
        if (scans > 0) {
            parts.add(formatPluralString("TextGramScansCount", scans) + (scansSize > 0 ? " (" + AndroidUtilities.formatFileSize(scansSize) + ")" : ""));
        }
        final String last = parts.remove(parts.size() - 1);
        return parts.isEmpty() ? last : formatString(R.string.TextGramAnd, TextUtils.join(", ", parts), last);
    }

    /** Como los escaneos: en el espacio de la app en el almacenamiento compartido, para que Telegram acepte enviarlo. */
    private static File getFolder() {
        final File root = ApplicationLoader.applicationContext.getExternalFilesDir(null);
        if (root == null) {
            return null;
        }
        final File folder = new File(root, "respaldos");
        return folder.isDirectory() || folder.mkdirs() ? folder : null;
    }

    private static File[] listNewestFirst(File folder) {
        final File[] files = folder == null ? null : folder.listFiles();
        if (files == null) {
            return new File[0];
        }
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return files;
    }

    private static File getLatest() {
        for (File file : listNewestFirst(getFolder())) {
            if (file.getName().endsWith(EXTENSION)) {
                return file;
            }
        }
        return null;
    }

    /** Conserva solo el más reciente, que todavía puede estar subiendo a Mensajes guardados. */
    private static void deleteOld(File folder) {
        final File[] files = listNewestFirst(folder);
        for (int i = 1; i < files.length; i++) {
            delete(files[i], true);
        }
    }

    /** Quita del teléfono las copias de respaldos ya enviados. Se les da un día, por si todavía se están subiendo. */
    static void deleteSent() {
        Utilities.globalQueue.postRunnable(() -> {
            final ArrayList<File> files = new ArrayList<>(Arrays.asList(listNewestFirst(getFolder())));
            files.addAll(Arrays.asList(listNewestFirst(getOpenedFolder()))); // solo queda algo si la app se cerró a la mitad de restaurar
            for (File file : files) {
                if (Math.abs(System.currentTimeMillis() - file.lastModified()) > 24 * 60 * 60 * 1000L) {
                    delete(file, true);
                }
            }
        });
    }

    static void delete(File file, boolean really) {
        if (really && file.exists() && !file.delete()) {
            FileLog.d("textgram: no se pudo borrar una copia del respaldo");
        }
    }

    private static SharedPreferences getPreferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences("textgram", Context.MODE_PRIVATE);
    }

    private static void saveLastBackup() {
        getPreferences().edit().putLong(KEY_LAST_BACKUP, System.currentTimeMillis()).apply();
    }

    public static AlertDialog showProgress(Activity activity) {
        final AlertDialog progress = new AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER);
        progress.setCanCancel(false);
        progress.showDelayed(300); // casi siempre termina antes y no hace falta mostrarlo
        return progress;
    }

    public static void showError(Activity activity, int title, int text) {
        if (activity.isFinishing()) {
            return;
        }
        try {
            new AlertDialog.Builder(activity)
                .setTitle(getString(title))
                .setMessage(getString(text))
                .setPositiveButton(getString(R.string.OK), null)
                .show();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
}
