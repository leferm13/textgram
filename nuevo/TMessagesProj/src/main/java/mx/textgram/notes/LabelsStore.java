/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import android.content.ContentValues;
import android.database.Cursor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import mx.textgram.cloud.Cloud;
import mx.textgram.tasks.Task;
import mx.textgram.tasks.TasksStore;

/** Las etiquetas de las notas y las tareas. Solo se toca desde el hilo principal. */
public final class LabelsStore {

    private static LabelsStore instance;

    public static LabelsStore getInstance() {
        if (instance == null) {
            instance = new LabelsStore();
        }
        return instance;
    }

    private final ArrayList<Label> labels = new ArrayList<>();
    private final ArrayList<Runnable> waiting = new ArrayList<>();
    private boolean loading;
    private boolean loaded;

    private LabelsStore() {
        load();
    }

    /** En el orden de la persona. */
    public List<Label> getAll() {
        return Collections.unmodifiableList(labels);
    }

    public boolean isLoaded() {
        return loaded;
    }

    public void whenLoaded(Runnable action) {
        if (loaded) {
            action.run();
            return;
        }
        waiting.add(action);
        load();
    }

    /** null si no existe. */
    public Label get(String name) {
        final String key = Label.key(name);
        for (Label label : labels) {
            if (label.getKey().equals(key)) {
                return label;
            }
        }
        return null;
    }

    public int getColor(String name) {
        final Label label = get(name);
        return label == null ? 0 : label.color;
    }

    public ArrayList<Label> snapshot() {
        final ArrayList<Label> result = new ArrayList<>(labels.size());
        for (Label label : labels) {
            result.add(label.copy());
        }
        return result;
    }

    /** Crea la etiqueta si no existe, con un color que todavía no se use. null si el nombre está vacío. */
    public Label create(String name) {
        if (Label.key(name).isEmpty()) {
            return null;
        }
        final Label existing = get(name);
        if (existing != null) {
            return existing;
        }
        int place = 0;
        for (Label label : labels) {
            place = Math.max(place, label.place + 1);
        }
        final Label label = new Label(name, getNextColor(), place);
        labels.add(label);
        save(label);
        NotesStore.getInstance().notifyChanged();
        return label;
    }

    /** El color que menos se usa. */
    int getNextColor() {
        final int[] uses = new int[Label.COLORS];
        for (Label label : labels) {
            uses[label.color]++;
        }
        int color = 0;
        for (int i = 1; i < uses.length; i++) {
            if (uses[i] < uses[color]) {
                color = i;
            }
        }
        return color;
    }

    /** Crea las que falten: las notas de un respaldo o de Google Keep traen las suyas. */
    public void ensure(Collection<String> names) {
        whenLoaded(() -> {
            for (String name : names) {
                create(name);
            }
        });
    }

    /** Agrega las de un respaldo que falten, con su color. */
    public void merge(List<Label> restored) {
        for (Label label : restored) {
            if (get(label.name) == null) {
                setColor(create(label.name), label.color);
            }
        }
    }

    public void setColor(Label label, int color) {
        if (label.color != color) {
            label.color = Math.floorMod(color, Label.COLORS);
            save(label);
            NotesStore.getInstance().notifyChanged();
        }
    }

    /** Las deja en ese orden. */
    public void setOrder(List<Label> order) {
        for (int i = 0; i < order.size(); i++) {
            final Label label = order.get(i);
            if (label.place != i) {
                label.place = i;
                save(label);
            }
        }
        sort();
        NotesStore.getInstance().notifyChanged();
    }

    /**
     * Le cambia el nombre en todas partes. Si ya había otra que se llama así, se quedan juntas.
     *
     * @return false si el nombre está vacío
     */
    public boolean rename(Label label, String newName) {
        final String name = Label.clean(newName);
        final String before = label.name;
        if (Label.key(name).isEmpty()) {
            return false;
        }
        if (name.equals(before)) {
            return true;
        }
        if (Label.key(name).equals(label.getKey())) { // solo cambian mayúsculas o acentos: es la misma
            label.name = name;
            save(label);
        } else {
            if (get(name) == null) {
                final Label renamed = new Label(name, label.color, label.place);
                labels.add(renamed);
                save(renamed);
            }
            remove(label);
        }
        replace(before, name);
        return true;
    }

    /** La quita de todas las notas y tareas, que se quedan donde están. */
    public void delete(Label label) {
        remove(label);
        replace(label.name, null);
    }

    private void remove(Label label) {
        final String key = label.getKey();
        labels.remove(label);
        Gone.add(ItemJson.LABEL, key, label.version);
        NotesDatabase.post(db -> db.delete("labels", "id = ?", new String[]{key}));
    }

    private void replace(String before, String after) {
        final NotesStore notes = NotesStore.getInstance();
        final TasksStore tasks = TasksStore.getInstance();
        sort();
        tasks.batch(() -> {
            for (Task task : new ArrayList<>(tasks.all())) {
                if (task.setLabel(before, false)) {
                    if (after != null) {
                        task.setLabel(after, true);
                    }
                    tasks.save(task, false);
                }
            }
        });
        notes.batch(() -> {
            for (Note note : new ArrayList<>(notes.all())) {
                if (note.setLabel(before, false)) {
                    if (after != null) {
                        note.setLabel(after, true);
                    }
                    notes.save(note, false);
                }
            }
        });
    }

    private void save(Label label) {
        label.version = label.version.join(Gone.remove(ItemJson.LABEL, label.getKey())).next(NotesDatabase.getDevice(), System.currentTimeMillis());
        write(label);
        Cloud.onLocalChange();
    }

    private static void write(Label label) {
        final ContentValues values = new ContentValues();
        values.put("id", label.getKey());
        values.put("name", label.name);
        values.put("color", label.color);
        values.put("place", label.place);
        values.put("version", label.version.toString());
        NotesDatabase.post(db -> NotesDatabase.put(db, "labels", values));
    }

    /** Pone las que llegaron de otro teléfono. Ver {@link NotesStore#receive}. */
    public boolean receive(List<Label> changed, Map<String, Version> removed, Map<String, Version> seen) {
        boolean all = true;
        for (Label label : changed) {
            final Label local = get(label.name);
            if (!isAsSeen(local, seen.get(label.getKey()))) {
                all = false;
                continue;
            }
            Gone.remove(ItemJson.LABEL, label.getKey());
            if (local != null) {
                labels.remove(local);
            }
            labels.add(label);
            write(label);
        }
        for (Map.Entry<String, Version> entry : removed.entrySet()) {
            final Label local = get(entry.getKey());
            if (!isAsSeen(local, seen.get(entry.getKey()))) {
                all = false;
                continue;
            }
            Gone.put(ItemJson.LABEL, entry.getKey(), entry.getValue());
            if (local != null) {
                labels.remove(local);
                final String key = entry.getKey();
                NotesDatabase.post(db -> db.delete("labels", "id = ?", new String[]{key}));
            }
        }
        sort();
        return all;
    }

    private static boolean isAsSeen(Label local, Version seen) {
        return local == null ? seen == null : local.version.equals(seen);
    }

    private void sort() {
        Collections.sort(labels, (a, b) -> a.place != b.place ? Integer.compare(a.place, b.place) : a.getKey().compareTo(b.getKey()));
    }

    private void load() {
        if (loaded || loading) {
            return;
        }
        loading = true;
        final ArrayList<Label> stored = new ArrayList<>();
        final HashMap<String, Version> gone = new HashMap<>();
        NotesDatabase.post(db -> {
            try (Cursor cursor = db.rawQuery("SELECT name, color, place, version FROM labels", null)) {
                while (cursor.moveToNext()) {
                    final Label label = new Label(cursor.getString(0), cursor.getInt(1), cursor.getInt(2));
                    label.version = Version.parse(cursor.getString(3));
                    stored.add(label);
                }
            }
            Gone.load(db, ItemJson.LABEL, gone);
        }, success -> {
            loading = false;
            loaded = success;
            Gone.loaded(ItemJson.LABEL, gone);
            for (Label label : stored) {
                if (get(label.name) == null) {
                    labels.add(label);
                }
            }
            sort();
            NotesStore.getInstance().notifyChanged();
            final ArrayList<Runnable> actions = new ArrayList<>(waiting);
            waiting.clear();
            for (Runnable action : actions) {
                action.run();
            }
        });
    }
}
