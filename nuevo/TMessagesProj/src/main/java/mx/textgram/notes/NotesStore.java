/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import mx.textgram.Analytics;
import mx.textgram.scan.ScanFiles;

/**
 * Las notas del teléfono. Viven en una base de datos propia, aparte de la de los chats: no dependen de la cuenta con la
 * que se inició sesión ni se suben a ningún servidor.
 *
 * La lista completa está en memoria y solo se toca desde el hilo principal; la base de datos solo desde {@link #queue}.
 */
public class NotesStore {

    public interface Listener {
        void onNotesChanged();
    }

    private static NotesStore instance;

    public static NotesStore getInstance() {
        if (instance == null) {
            instance = new NotesStore();
        }
        return instance;
    }

    private final DispatchQueue queue = new DispatchQueue("textgramNotes");
    private final ArrayList<Note> notes = new ArrayList<>();
    private final ArrayList<Listener> listeners = new ArrayList<>();
    private final ArrayList<Runnable> waiting = new ArrayList<>();
    private boolean loading;
    private boolean loaded;
    private long lastId;

    private Database database;

    private NotesStore() {
    }

    public void addListener(Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
        load();
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public boolean isLoaded() {
        return loaded;
    }

    /** Corre la acción cuando termine de leer las notas; de inmediato si ya las tiene. Si no se pudieron leer, isLoaded() es false. */
    public void whenLoaded(Runnable action) {
        if (loaded) {
            action.run();
            return;
        }
        waiting.add(action);
        load();
    }

    /** Una copia de todas las notas, para usarla fuera del hilo principal. */
    public ArrayList<Note> snapshot() {
        final ArrayList<Note> result = new ArrayList<>(notes.size());
        for (Note note : notes) {
            result.add(note.copy());
        }
        return result;
    }

    /** Las notas que contienen el texto buscado (todas si es vacío), en el orden de la lista. */
    public ArrayList<Note> find(String query) {
        final ArrayList<Note> result = new ArrayList<>();
        for (Note note : notes) {
            if (note.matches(query)) {
                result.add(note);
            }
        }
        Note.sort(result);
        return result;
    }

    /** Guarda la nota, nueva o existente. */
    public void save(Note note, boolean touch) {
        final long now = System.currentTimeMillis();
        if (note.id == 0) {
            // el id sale del reloj: no hay que esperar a la base de datos para conocerlo
            note.id = lastId = Math.max(now, lastId + 1);
            note.created = now;
            Analytics.log(Analytics.Event.NOTE_CREATED);
        }
        if (touch || note.updated == 0) {
            note.updated = now;
        }
        if (!notes.contains(note)) {
            notes.add(note);
        }
        final ContentValues values = toValues(note);
        queue.postRunnable(() -> {
            try {
                getDatabase().insertWithOnConflict("notes", null, values, SQLiteDatabase.CONFLICT_REPLACE);
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
        notifyChanged();
    }

    private static ContentValues toValues(Note note) {
        final ContentValues values = new ContentValues();
        values.put("id", note.id);
        values.put("title", note.title);
        values.put("body", note.body);
        values.put("scans", note.encodeScans());
        values.put("origin", note.encodeOrigin());
        values.put("pinned", note.pinned ? 1 : 0);
        values.put("created", note.created);
        values.put("updated", note.updated);
        return values;
    }

    /**
     * Agrega las notas de un respaldo o de Google Keep. Si alguna ya existe toma el contenido que llega, pero conserva
     * también los documentos que solo están aquí: esto nunca quita nada.
     */
    public void merge(List<Note> restored, Utilities.Callback<Boolean> onDone) {
        final ArrayList<ContentValues> rows = new ArrayList<>();
        for (Note note : restored) {
            Note target = findById(note.id);
            if (target == null) {
                target = note;
                notes.add(note);
                countId(note);
            } else {
                target.setContent(note.title, note.body);
                target.pinned = note.pinned;
                target.updated = note.updated;
                if (note.getOrigin() != null) {
                    target.setOrigin(note.getOrigin());
                }
                for (Note.Scan scan : note.scans) {
                    if (!target.hasScan(scan.fileName)) {
                        target.scans.add(scan);
                    }
                }
            }
            rows.add(toValues(target));
        }
        queue.postRunnable(() -> {
            boolean ok = false;
            try {
                final SQLiteDatabase db = getDatabase();
                db.beginTransaction();
                try {
                    for (ContentValues values : rows) {
                        db.insertWithOnConflict("notes", null, values, SQLiteDatabase.CONFLICT_REPLACE);
                    }
                    db.setTransactionSuccessful();
                } finally {
                    db.endTransaction();
                }
                ok = true;
            } catch (Exception e) {
                FileLog.e(e);
            }
            final boolean success = ok;
            AndroidUtilities.runOnUIThread(() -> onDone.run(success));
        });
        notifyChanged();
    }

    /** Borra la nota y sus documentos escaneados. */
    public void delete(Note note) {
        notes.remove(note);
        if (note.id != 0) {
            final long id = note.id;
            queue.postRunnable(() -> {
                try {
                    getDatabase().delete("notes", "id = ?", new String[]{String.valueOf(id)});
                } catch (Exception e) {
                    FileLog.e(e);
                }
            });
        }
        for (Note.Scan scan : note.scans) {
            deleteScanFile(scan);
        }
        notifyChanged();
    }

    public void deleteScanFile(Note.Scan scan) {
        queue.postRunnable(() -> {
            final File file = ScanFiles.get(scan.fileName);
            if (file != null && file.exists() && !file.delete()) {
                FileLog.d("textgram: no se pudo borrar un escaneo");
            }
        });
    }

    /** Crea una nota con un documento recién escaneado. */
    public Note createWithScan(File file, int pages) {
        final Note note = new Note();
        note.scans.add(new Note.Scan(file.getName(), pages));
        save(note, true);
        return note;
    }

    private void load() {
        if (loaded || loading) {
            return;
        }
        loading = true;
        queue.postRunnable(() -> {
            final ArrayList<Note> stored = new ArrayList<>();
            boolean ok = false;
            try (Cursor cursor = getDatabase().rawQuery("SELECT id, title, body, scans, pinned, created, updated, origin FROM notes", null)) {
                while (cursor.moveToNext()) {
                    final Note note = new Note();
                    note.id = cursor.getLong(0);
                    note.setContent(cursor.getString(1), cursor.getString(2));
                    note.decodeScans(cursor.getString(3));
                    note.pinned = cursor.getInt(4) != 0;
                    note.created = cursor.getLong(5);
                    note.updated = cursor.getLong(6);
                    note.decodeOrigin(cursor.getString(7));
                    stored.add(note);
                }
                ok = true;
            } catch (Exception e) {
                FileLog.e(e);
            }
            final boolean success = ok;
            AndroidUtilities.runOnUIThread(() -> {
                loading = false;
                loaded = success;
                for (Note note : stored) {
                    countId(note);
                    if (findById(note.id) == null) {
                        notes.add(note);
                    }
                }
                notifyChanged();
                final ArrayList<Runnable> actions = new ArrayList<>(waiting);
                waiting.clear();
                for (Runnable action : actions) {
                    action.run();
                }
            });
        });
    }

    /** Para que la siguiente nota nueva no repita un id. Las importadas no cuentan: los suyos son de otra escala. */
    private void countId(Note note) {
        if (!note.isImported()) {
            lastId = Math.max(lastId, note.id);
        }
    }

    private Note findById(long id) {
        for (Note note : notes) {
            if (note.id == id) {
                return note;
            }
        }
        return null;
    }

    private void notifyChanged() {
        for (Listener listener : new ArrayList<>(listeners)) {
            listener.onNotesChanged();
        }
    }

    private SQLiteDatabase getDatabase() {
        if (database == null) {
            database = new Database(ApplicationLoader.applicationContext);
        }
        return database.getWritableDatabase();
    }

    private static class Database extends SQLiteOpenHelper {

        Database(Context context) {
            super(context, "textgram_notas.db", null, 1);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE notes(" +
                "id INTEGER PRIMARY KEY, " +
                "title TEXT NOT NULL, " +
                "body TEXT NOT NULL, " +
                "scans TEXT NOT NULL DEFAULT '', " +
                "pinned INTEGER NOT NULL DEFAULT 0, " +
                "created INTEGER NOT NULL, " +
                "updated INTEGER NOT NULL)");
        }

        @Override
        public void onOpen(SQLiteDatabase db) {
            // La primera versión de la app no guardaba de qué mensaje salió la nota. La columna se agrega sin cambiar el número de
            // versión: así, si alguien vuelve a instalar una app anterior, todavía puede abrir sus notas.
            final boolean ready;
            try (Cursor cursor = db.rawQuery("SELECT * FROM notes LIMIT 0", null)) {
                ready = cursor.getColumnIndex("origin") >= 0;
            }
            if (!ready) {
                db.execSQL("ALTER TABLE notes ADD COLUMN origin TEXT NOT NULL DEFAULT ''");
            }
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            // versión 1: todavía no hay formatos anteriores que convertir
        }
    }
}
