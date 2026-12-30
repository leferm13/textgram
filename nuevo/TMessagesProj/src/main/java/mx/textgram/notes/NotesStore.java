/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import mx.textgram.Analytics;
import mx.textgram.cloud.Cloud;
import mx.textgram.scan.TextReader;

/**
 * Las notas del teléfono. No dependen de la cuenta con la que se inició sesión ni se suben a ningún lado, a menos que la persona
 * encienda la copia en su Google Drive (ver {@link Cloud}).
 *
 * La lista completa está en memoria y solo se toca desde el hilo principal; la base de datos, solo con {@link NotesDatabase#post}.
 */
public class NotesStore {

    public interface Listener {
        void onNotesChanged();
    }

    private static final String KEY_SORT = "notesSort";

    private static NotesStore instance;

    public static NotesStore getInstance() {
        if (instance == null) {
            instance = new NotesStore();
        }
        return instance;
    }

    private final ArrayList<Note> notes = new ArrayList<>();
    private final ArrayList<Listener> listeners = new ArrayList<>();
    private final ArrayList<Runnable> editors = new ArrayList<>();
    private final ArrayList<Runnable> waiting = new ArrayList<>();
    private boolean loading;
    private boolean loaded;
    private long lastId;
    private int quiet;
    private boolean receiving;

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

    /** Una nota abierta. La acción guarda lo que se esté escribiendo: se llama antes de poner algo que llegó de otro teléfono. */
    void addEditor(Runnable save) {
        editors.add(save);
    }

    void removeEditor(Runnable save) {
        editors.remove(save);
    }

    public void saveEditors() {
        for (Runnable save : new ArrayList<>(editors)) {
            save.run();
        }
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

    /** null si no existe. */
    public Note get(long id) {
        for (Note note : notes) {
            if (note.id == id) {
                return note;
            }
        }
        return null;
    }

    /** La nota que lleva ese documento; null si ninguna. */
    public Note getByScan(String fileName) {
        for (Note note : notes) {
            if (note.hasScan(fileName)) {
                return note;
            }
        }
        return null;
    }

    /** Todas, sin orden. No es una copia: solo para recorrerla. */
    List<Note> all() {
        return notes;
    }

    /**
     * Las notas que se ven en la lista, en el orden que eligió la persona.
     *
     * @param label    solo las que llevan esa etiqueta; null si no importa
     * @param archived las archivadas o las demás. Al buscar salen todas, y las archivadas van al final
     */
    public ArrayList<Note> find(String query, String label, boolean archived) {
        final ArrayList<Note> result = new ArrayList<>();
        for (Note note : getInOrder(Note.words(query).length > 0, label, archived)) {
            if (note.matches(query)) {
                result.add(note);
            }
        }
        return result;
    }

    /** Los documentos de esas mismas notas. Se buscan por su nombre, por lo que dicen y por el título de la nota. */
    ArrayList<DocumentCell.Item> findDocuments(String query, String label, boolean archived) {
        final ArrayList<DocumentCell.Item> result = new ArrayList<>();
        for (Note note : getInOrder(Note.words(query).length > 0, label, archived)) {
            for (Note.Scan scan : note.scans) {
                final DocumentCell.Item item = new DocumentCell.Item(note, scan, query);
                if (item.matches()) {
                    result.add(item);
                }
            }
        }
        return result;
    }

    private ArrayList<Note> getInOrder(boolean searching, String label, boolean archived) {
        final ArrayList<Note> result = new ArrayList<>();
        final ArrayList<Note> last = new ArrayList<>();
        for (Note note : notes) {
            if ((label == null || Label.contains(note.labels, label)) && (searching || note.archived == archived)) {
                (note.archived == archived ? result : last).add(note);
            }
        }
        Note.sort(result, getSort());
        Note.sort(last, getSort());
        result.addAll(last);
        return result;
    }

    public boolean hasArchived() {
        for (Note note : notes) {
            if (note.archived) {
                return true;
            }
        }
        return false;
    }

    public static Note.Sort getSort() {
        final int index = getPreferences().getInt(KEY_SORT, 0);
        final Note.Sort[] all = Note.Sort.values();
        return index >= 0 && index < all.length ? all[index] : Note.Sort.UPDATED;
    }

    public void setSort(Note.Sort sort) {
        getPreferences().edit().putInt(KEY_SORT, sort.ordinal()).apply();
        notifyChanged();
    }

    private static SharedPreferences getPreferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences("textgram", Context.MODE_PRIVATE);
    }

    /** Guarda la nota, nueva o existente. Con touch pasa a ser la más reciente. */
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
        note.version = note.version.join(Gone.remove(ItemJson.NOTE, String.valueOf(note.id))).next(NotesDatabase.getDevice(), now);
        if (!notes.contains(note)) {
            notes.add(note);
        }
        write(note);
        notifyChanged();
        Cloud.onLocalChange();
    }

    private static void write(Note note) {
        NotesDatabase.save("notes", String.valueOf(note.id), toValues(note));
    }

    private static ContentValues toValues(Note note) {
        final ContentValues values = new ContentValues();
        values.put("id", note.id);
        values.put("title", note.title);
        values.put("body", note.body);
        values.put("scans", note.encodeScans());
        values.put("origin", note.encodeOrigin());
        values.put("labels", Label.encode(note.labels));
        values.put("pinned", note.pinned ? 1 : 0);
        values.put("archived", note.archived ? 1 : 0);
        values.put("created", note.created);
        values.put("updated", note.updated);
        values.put("version", note.version.toString());
        values.put("base", note.base);
        return values;
    }

    /**
     * Agrega las notas de un respaldo o de Google Keep. Si alguna ya existe toma el contenido que llega, pero conserva
     * también los documentos y etiquetas que solo están aquí: esto nunca quita nada.
     */
    public void merge(List<Note> restored, Utilities.Callback<Boolean> onDone) {
        final long now = System.currentTimeMillis();
        final ArrayList<ContentValues> rows = new ArrayList<>();
        final ArrayList<String> labels = new ArrayList<>();
        for (Note note : restored) {
            final Version gone = Gone.remove(ItemJson.NOTE, String.valueOf(note.id));
            Note target = get(note.id);
            if (target == null) {
                target = note;
                target.base = "";
                if (!gone.isNone() || target.version.isNone()) {
                    target.version = target.version.join(gone).next(NotesDatabase.getDevice(), now);
                }
                notes.add(note);
                countId(note);
            } else {
                target.setContent(note.title, note.body);
                target.pinned = note.pinned;
                target.archived = note.archived;
                target.updated = note.updated;
                if (note.getOrigin() != null) {
                    target.setOrigin(note.getOrigin());
                }
                for (Note.Scan scan : note.scans) {
                    if (!target.hasScan(scan.fileName)) {
                        target.scans.add(scan);
                    }
                }
                for (String label : note.labels) {
                    target.setLabel(label, true);
                }
                target.version = target.version.join(note.version).next(NotesDatabase.getDevice(), now);
            }
            labels.addAll(note.labels);
            rows.add(toValues(target));
        }
        LabelsStore.getInstance().ensure(labels);
        NotesDatabase.post(db -> {
            for (ContentValues values : rows) {
                NotesDatabase.put(db, "notes", values);
            }
        }, onDone);
        notifyChanged();
        Cloud.onLocalChange();
    }

    /**
     * Pone lo que llegó de otro teléfono, tal como viene. Lo que cambió aquí mientras se bajaba no se toca: se junta en la siguiente
     * vuelta.
     *
     * @param changed las que hay que poner
     * @param removed las que se borraron allá, con la versión con la que se borraron
     * @param seen    la versión que tenía cada una al empezar; las que no están no existían
     * @return false si quedó alguna para la siguiente vuelta
     */
    public boolean receive(List<Note> changed, Map<Long, Version> removed, Map<Long, Version> seen) {
        saveEditors();
        boolean all = true;
        boolean any = false;
        for (Note note : changed) {
            final Note local = get(note.id);
            if (!isAsSeen(local, seen.get(note.id))) {
                all = false;
                continue;
            }
            Gone.remove(ItemJson.NOTE, String.valueOf(note.id));
            if (local == null) {
                notes.add(note);
                countId(note);
            } else {
                final ArrayList<Note.Scan> before = new ArrayList<>(local.scans);
                local.set(note);
                for (Note.Scan scan : before) {
                    if (!local.hasScan(scan.fileName)) {
                        deleteScanFile(scan);
                    }
                }
            }
            write(local == null ? note : local);
            any = true;
        }
        for (Map.Entry<Long, Version> entry : removed.entrySet()) {
            final Note local = get(entry.getKey());
            if (!isAsSeen(local, seen.get(entry.getKey()))) {
                all = false;
                continue;
            }
            Gone.put(ItemJson.NOTE, String.valueOf(entry.getKey()), entry.getValue());
            if (local != null) {
                remove(local);
                any = true;
            }
        }
        if (any) {
            receiving = true;
            notifyChanged();
            receiving = false;
        }
        return all;
    }

    /** true mientras se avisa de un cambio que llegó de otro teléfono. */
    boolean isReceiving() {
        return receiving;
    }

    private static boolean isAsSeen(Note local, Version seen) {
        return local == null ? seen == null : local.version.equals(seen);
    }

    /** Anota cómo las tienen ya los demás teléfonos, por su id. */
    public void setBases(Map<Long, String> bases) {
        for (Note note : notes) {
            final String base = bases.get(note.id);
            if (base != null) {
                note.base = base;
            }
        }
        NotesDatabase.post(db -> NotesDatabase.putBases(db, "notes", bases));
    }

    /** Borra la nota y sus documentos escaneados. */
    public void delete(Note note) {
        if (note.id != 0) {
            Gone.add(ItemJson.NOTE, String.valueOf(note.id), note.version);
        }
        remove(note);
        notifyChanged();
        Cloud.onLocalChange();
    }

    private void remove(Note note) {
        notes.remove(note);
        if (note.id != 0) {
            NotesDatabase.save("notes", String.valueOf(note.id), null);
        }
        for (Note.Scan scan : note.scans) {
            deleteScanFile(scan);
        }
    }

    /** Borra el archivo de un documento, si ya no lo lleva ninguna nota. */
    public void deleteScanFile(Note.Scan scan) {
        if (getByScan(scan.fileName) == null) {
            DocumentsStore.getInstance().delete(scan.fileName);
        }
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
        final ArrayList<Note> stored = new ArrayList<>();
        final HashMap<String, Version> gone = new HashMap<>();
        NotesDatabase.post(db -> {
            try (Cursor cursor = db.rawQuery("SELECT id, " + NotesDatabase.text("title") + ", " + NotesDatabase.text("body") + ", scans, pinned, created, updated, origin, labels, archived, version, base FROM notes", null)) {
                while (cursor.moveToNext()) {
                    final Note note = new Note();
                    note.id = cursor.getLong(0);
                    note.setContent(NotesDatabase.getText(db, cursor, 1, "notes", "title"), NotesDatabase.getText(db, cursor, 2, "notes", "body"));
                    note.decodeScans(cursor.getString(3));
                    note.pinned = cursor.getInt(4) != 0;
                    note.created = cursor.getLong(5);
                    note.updated = cursor.getLong(6);
                    note.decodeOrigin(cursor.getString(7));
                    note.labels.addAll(Label.decode(cursor.getString(8)));
                    note.archived = cursor.getInt(9) != 0;
                    note.version = Version.parse(cursor.getString(10));
                    note.base = cursor.getString(11);
                    stored.add(note);
                }
            }
            Gone.load(db, ItemJson.NOTE, gone);
        }, success -> {
            loading = false;
            loaded = success;
            Gone.loaded(ItemJson.NOTE, gone);
            for (Note note : stored) {
                countId(note);
                if (get(note.id) == null) {
                    notes.add(note);
                }
                if (note.version.isNone()) { // es de cuando la app todavía no contaba los cambios
                    note.version = note.version.next(NotesDatabase.getDevice(), note.updated);
                    write(note);
                }
            }
            notifyChanged();
            final ArrayList<Runnable> actions = new ArrayList<>(waiting);
            waiting.clear();
            for (Runnable action : actions) {
                action.run();
            }
        });
    }

    /** Para que la siguiente nota nueva no repita un id. Los que no salieron del reloj no cuentan: son de otra escala. */
    private void countId(Note note) {
        if (Note.isClockId(note.id)) {
            lastId = Math.max(lastId, note.id);
        }
    }

    /** Hace varios cambios seguidos y avisa una sola vez, al final. */
    void batch(Runnable changes) {
        quiet++;
        changes.run();
        quiet--;
        notifyChanged();
    }

    public void notifyChanged() {
        if (quiet > 0) {
            return;
        }
        for (Listener listener : new ArrayList<>(listeners)) {
            listener.onNotesChanged();
        }
        TextReader.update(); // por si llegó un documento
    }
}
