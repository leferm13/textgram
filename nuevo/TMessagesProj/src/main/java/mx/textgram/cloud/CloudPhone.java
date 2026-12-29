/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.cloud;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import mx.textgram.notes.DocumentsStore;
import mx.textgram.notes.Gone;
import mx.textgram.notes.LabelsStore;
import mx.textgram.notes.Note;
import mx.textgram.notes.NotesDatabase;
import mx.textgram.notes.NotesStore;
import mx.textgram.scan.ScanFiles;
import mx.textgram.tasks.Task;
import mx.textgram.tasks.TasksStore;

/** Lo que {@link Sync} necesita de este teléfono. Se usa desde el hilo de la copia, y espera al principal para tocar las listas. */
final class CloudPhone implements Sync.Phone, Sync.Memory {

    private final SharedPreferences preferences;
    private final boolean anyNetwork;

    /** @param anyNetwork para mover los documentos aunque no haya Wi-Fi */
    CloudPhone(SharedPreferences preferences, boolean anyNetwork) {
        this.preferences = preferences;
        this.anyNetwork = anyNetwork;
    }

    /** Hace algo en el hilo principal y espera a que termine. */
    static <T> T onMain(Callable<T> work) throws IOException {
        final FutureTask<T> task = new FutureTask<>(work);
        AndroidUtilities.runOnUIThread(task);
        try {
            return task.get();
        } catch (ExecutionException e) {
            throw new IOException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    /** Lo que se ve en los demás teléfonos: «Oppo Reno», por ejemplo. */
    static String getDeviceName() {
        final Context context = ApplicationLoader.applicationContext;
        final String chosen = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1 ? Settings.Global.getString(context.getContentResolver(), Settings.Global.DEVICE_NAME) : null;
        if (!TextUtils.isEmpty(chosen)) {
            return chosen;
        }
        return Build.MODEL.toLowerCase(Locale.ROOT).startsWith(Build.MANUFACTURER.toLowerCase(Locale.ROOT)) ? Build.MODEL : Build.MANUFACTURER + " " + Build.MODEL;
    }

    @Override
    public Snapshot getSnapshot() throws IOException {
        final Snapshot snapshot = onMain(() -> {
            final NotesStore notes = NotesStore.getInstance();
            final TasksStore tasks = TasksStore.getInstance();
            final DocumentsStore documents = DocumentsStore.getInstance();
            if (!notes.isLoaded() || !tasks.isLoaded() || !LabelsStore.getInstance().isLoaded()) {
                throw new IOException("no se pudieron leer las notas");
            }
            notes.saveEditors();
            tasks.saveEditors();
            final Snapshot result = new Snapshot();
            result.notes.addAll(notes.snapshot());
            result.tasks.addAll(tasks.snapshot());
            result.labels.addAll(LabelsStore.getInstance().snapshot());
            for (String kind : result.gone.keySet()) {
                result.gone.get(kind).putAll(Gone.get(kind));
            }
            for (Note note : result.notes) {
                for (Note.Scan scan : note.scans) {
                    final String hash = documents.getHash(scan.fileName);
                    if (hash != null) {
                        result.docs.put(scan.fileName, new Snapshot.Doc(hash, documents.getSize(scan.fileName)));
                    }
                }
            }
            return result;
        });
        for (Note note : snapshot.notes) {
            for (Note.Scan scan : note.scans) {
                final File file = getDocument(scan.fileName);
                if (snapshot.docs.containsKey(scan.fileName) || !file.isFile()) {
                    continue; // ya se sabe, o el archivo se perdió y no hay qué copiar
                }
                final long size = file.length();
                final long modified = file.lastModified();
                final String hash;
                try (InputStream in = new FileInputStream(file)) {
                    hash = Vault.getHash(in);
                }
                snapshot.docs.put(scan.fileName, new Snapshot.Doc(hash, size));
                AndroidUtilities.runOnUIThread(() -> DocumentsStore.getInstance().setHash(scan.fileName, size, modified, hash));
            }
        }
        return snapshot;
    }

    @Override
    public boolean apply(Merge merge, Sync.Versions before, Map<String, Snapshot.Doc> docs) throws IOException {
        final int failures = NotesDatabase.getFailures();
        final boolean all = onMain(() -> {
            if (!setDocuments(docs)) {
                return false;
            }
            final NotesStore notes = NotesStore.getInstance();
            final TasksStore tasks = TasksStore.getInstance();
            boolean done = LabelsStore.getInstance().receive(new ArrayList<>(merge.labels.values()), merge.goneLabels, before.labels);
            done &= notes.receive(new ArrayList<>(merge.notes.values()), merge.goneNotes, before.notes);
            done &= tasks.receive(new ArrayList<>(merge.tasks.values()), merge.goneTasks, before.tasks);
            notes.setBases(merge.noteBases);
            tasks.setBases(merge.taskBases);
            final ArrayList<String> labels = new ArrayList<>();
            for (Note note : merge.notes.values()) {
                labels.addAll(note.labels);
            }
            for (Task task : merge.tasks.values()) {
                labels.addAll(task.labels);
            }
            LabelsStore.getInstance().ensure(labels); // una pudo borrarse en un teléfono mientras en otro se le ponía a una nota
            return done;
        });
        flush(failures);
        return all;
    }

    /** Espera a que lo anterior quede guardado: hasta entonces no se puede decir que ya se juntó. */
    static void flush(int failures) throws IOException {
        final FutureTask<Boolean> saved = new FutureTask<>(() -> NotesDatabase.getFailures() == failures);
        NotesDatabase.post(db -> saved.run());
        try {
            if (!saved.get()) {
                throw new IOException("no se pudo guardar lo que llegó");
            }
        } catch (ExecutionException | InterruptedException e) {
            throw new IOException(e);
        }
    }

    /** Anota los documentos que faltan de bajar. false si alguno de esos nombres se acaba de ocupar. */
    static boolean setDocuments(Map<String, Snapshot.Doc> docs) {
        final DocumentsStore documents = DocumentsStore.getInstance();
        for (String name : docs.keySet()) {
            if (documents.getDoc(name) != null || !documents.isMissing(name)) {
                return false;
            }
        }
        for (Map.Entry<String, Snapshot.Doc> doc : docs.entrySet()) {
            documents.setHash(doc.getKey(), doc.getValue().size, 0, doc.getValue().hash);
        }
        return true;
    }

    @Override
    public File getDocument(String name) throws IOException {
        final File file = ScanFiles.get(name);
        if (file == null) {
            throw new IOException("sin almacenamiento"); // en este momento: los documentos siguen existiendo
        }
        return file;
    }

    @Override
    public boolean isUsed(String name) {
        final File file = ScanFiles.get(name);
        return file != null && file.exists();
    }

    @Override
    public void saveDocument(String name, File file, Snapshot.Doc doc) throws IOException {
        final File target = getDocument(name);
        final File part = new File(target.getPath() + ".parte");
        try (InputStream in = new FileInputStream(file); OutputStream out = new FileOutputStream(part)) {
            final byte[] buffer = new byte[64 * 1024];
            for (int read; (read = in.read(buffer)) != -1; ) {
                out.write(buffer, 0, read);
            }
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw e;
        }
        onMain(() -> {
            // pudo borrarse la nota mientras se bajaba
            if (NotesStore.getInstance().getByScan(name) == null || target.exists() || !part.renameTo(target)) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                return null;
            }
            DocumentsStore.getInstance().setHash(name, target.length(), target.lastModified(), doc.hash);
            NotesStore.getInstance().notifyChanged(); // para que las pantallas abiertas lo muestren
            return null;
        });
    }

    /** En el espacio privado de la app: ahí pasa un momento la copia sin cifrar. */
    @Override
    public File createTemp() throws IOException {
        final File folder = getTempFolder();
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IOException("sin espacio");
        }
        return File.createTempFile("copia", null, folder);
    }

    private static File getTempFolder() {
        return new File(ApplicationLoader.applicationContext.getCacheDir(), "copia_drive");
    }

    /** Lo que haya quedado si la app se cerró a la mitad. */
    static void deleteTemp() {
        final File[] files = getTempFolder().listFiles();
        for (File file : files == null ? new File[0] : files) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    @Override
    public boolean canMoveDocuments() {
        return anyNetwork || !Cloud.isWifiOnly() || !isMetered();
    }

    private static boolean isMetered() {
        return ((ConnectivityManager) ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE)).isActiveNetworkMetered();
    }

    @Override
    public long now() {
        return System.currentTimeMillis();
    }

    /* Lo que se recuerda, junto con lo demás de la copia */

    @Override
    public String get(String key) {
        return preferences.getString("sync." + key, "");
    }

    @Override
    public void put(String key, String value) {
        preferences.edit().putString("sync." + key, value).apply();
    }
}
