/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.tasks;

import android.content.ContentValues;
import android.database.Cursor;

import org.telegram.messenger.Utilities;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import mx.textgram.Analytics;
import mx.textgram.cloud.Cloud;
import mx.textgram.notes.Gone;
import mx.textgram.notes.ItemJson;
import mx.textgram.notes.Label;
import mx.textgram.notes.LabelsStore;
import mx.textgram.notes.Note;
import mx.textgram.notes.NotesDatabase;
import mx.textgram.notes.Version;

/** Las tareas del teléfono, en el mismo archivo que las notas. La lista solo se toca desde el hilo principal. */
public final class TasksStore {

    public interface Listener {
        void onTasksChanged();
    }

    private static TasksStore instance;

    public static TasksStore getInstance() {
        if (instance == null) {
            instance = new TasksStore();
        }
        return instance;
    }

    private final ArrayList<Task> tasks = new ArrayList<>();
    private final ArrayList<Listener> listeners = new ArrayList<>();
    private final ArrayList<Runnable> editors = new ArrayList<>();
    private final ArrayList<Runnable> waiting = new ArrayList<>();
    private boolean loading;
    private boolean loaded;
    private long lastId;
    private int quiet;
    private boolean receiving;

    private TasksStore() {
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

    /** Una tarea abierta: ver NotesStore.addEditor. */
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

    /** Corre la acción cuando termine de leerlas; de inmediato si ya las tiene. Si no se pudieron leer, isLoaded() es false. */
    public void whenLoaded(Runnable action) {
        if (loaded) {
            action.run();
            return;
        }
        waiting.add(action);
        load();
    }

    public ArrayList<Task> snapshot() {
        final ArrayList<Task> result = new ArrayList<>(tasks.size());
        for (Task task : tasks) {
            result.add(task.copy());
        }
        return result;
    }

    /** Todas, sin orden. No es una copia: solo para recorrerla. */
    public List<Task> all() {
        return tasks;
    }

    /** null si no existe. */
    public Task get(long id) {
        for (Task task : tasks) {
            if (task.id == id) {
                return task;
            }
        }
        return null;
    }

    /** Las que se ven en la lista, en orden. */
    public ArrayList<Task> find(String query, String label) {
        final ArrayList<Task> result = new ArrayList<>();
        for (Task task : tasks) {
            if ((label == null || Label.contains(task.labels, label)) && task.matches(query)) {
                result.add(task);
            }
        }
        Task.sort(result);
        return result;
    }

    /** Guarda la tarea, nueva o existente. */
    public void save(Task task, boolean touch) {
        final long now = System.currentTimeMillis();
        if (task.id == 0) {
            task.id = lastId = Math.max(now, lastId + 1);
            task.created = now;
            Analytics.log(Analytics.Event.TASK_CREATED);
        }
        if (touch || task.updated == 0) {
            task.updated = now;
        }
        task.version = task.version.join(Gone.remove(ItemJson.TASK, String.valueOf(task.id))).next(NotesDatabase.getDevice(), now);
        if (!tasks.contains(task)) {
            tasks.add(task);
        }
        write(task);
        notifyChanged();
        Cloud.onLocalChange();
    }

    /** Marca una como hecha o la regresa a pendientes. Devuelve true si se repite y pasó a otra fecha. */
    public boolean setDone(Task task, boolean done) {
        final boolean moved = task.setDone(done, System.currentTimeMillis());
        save(task, true);
        return moved;
    }

    public void delete(Task task) {
        if (task.id != 0) {
            Gone.add(ItemJson.TASK, String.valueOf(task.id), task.version);
        }
        remove(task);
        notifyChanged();
        Cloud.onLocalChange();
    }

    /** Borra las que ya se hicieron. */
    public void deleteDone() {
        for (Task task : new ArrayList<>(tasks)) {
            if (task.done > 0) {
                Gone.add(ItemJson.TASK, String.valueOf(task.id), task.version);
                remove(task);
            }
        }
        notifyChanged();
        Cloud.onLocalChange();
    }

    private void remove(Task task) {
        tasks.remove(task);
        if (task.id != 0) {
            NotesDatabase.save("tasks", String.valueOf(task.id), null);
        }
    }

    /** Anota que ya se avisó de esa fecha y cuándo hay que volver a avisar (0 si nunca). No cuenta como un cambio de la tarea. */
    void setNoticed(Task task, long later) {
        task.noticed = task.due;
        task.later = later;
        write(task);
    }

    private static void write(Task task) {
        NotesDatabase.save("tasks", String.valueOf(task.id), toValues(task));
    }

    private static ContentValues toValues(Task task) {
        final ContentValues values = new ContentValues();
        values.put("id", task.id);
        values.put("title", task.title);
        values.put("body", task.body);
        values.put("due", task.due);
        values.put("repeat", task.getRepeatCode());
        values.put("done", task.done);
        values.put("labels", Label.encode(task.labels));
        values.put("origin", Note.Origin.encode(task.getOrigin()));
        values.put("created", task.created);
        values.put("updated", task.updated);
        values.put("noticed", task.noticed);
        values.put("later", task.later);
        values.put("version", task.version.toString());
        values.put("base", task.base);
        return values;
    }

    /** Agrega las de un respaldo: las que faltan y las que allá son más nuevas. Devuelve cuántas fueron. */
    public int merge(List<Task> restored, Utilities.Callback<Boolean> onDone) {
        final long now = System.currentTimeMillis();
        final ArrayList<ContentValues> rows = new ArrayList<>();
        final ArrayList<String> labels = new ArrayList<>();
        for (Task task : restored) {
            final Version gone = Gone.remove(ItemJson.TASK, String.valueOf(task.id));
            final Task local = get(task.id);
            if (local != null && local.updated >= task.updated) {
                continue;
            }
            final Version version = local == null ? task.version.join(gone) : local.version.join(task.version);
            final Task target = local == null ? task : local;
            final String base = local == null ? "" : local.base;
            target.set(task);
            target.base = base;
            target.version = local != null || !gone.isNone() || version.isNone() ? version.next(NotesDatabase.getDevice(), now) : version;
            if (local == null) {
                tasks.add(target);
                countId(target);
            }
            labels.addAll(target.labels);
            rows.add(toValues(target));
        }
        LabelsStore.getInstance().ensure(labels);
        NotesDatabase.post(db -> {
            for (ContentValues values : rows) {
                NotesDatabase.put(db, "tasks", values);
            }
        }, onDone);
        notifyChanged();
        Cloud.onLocalChange();
        return rows.size();
    }

    /** Pone lo que llegó de otro teléfono: ver NotesStore.receive. */
    public boolean receive(List<Task> changed, Map<Long, Version> removed, Map<Long, Version> seen) {
        saveEditors();
        boolean all = true;
        boolean any = false;
        for (Task task : changed) {
            final Task local = get(task.id);
            if (!isAsSeen(local, seen.get(task.id))) {
                all = false;
                continue;
            }
            Gone.remove(ItemJson.TASK, String.valueOf(task.id));
            if (local == null) {
                tasks.add(task);
                countId(task);
            } else {
                local.set(task);
            }
            write(local == null ? task : local);
            any = true;
        }
        for (Map.Entry<Long, Version> entry : removed.entrySet()) {
            final Task local = get(entry.getKey());
            if (!isAsSeen(local, seen.get(entry.getKey()))) {
                all = false;
                continue;
            }
            Gone.put(ItemJson.TASK, String.valueOf(entry.getKey()), entry.getValue());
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

    private static boolean isAsSeen(Task local, Version seen) {
        return local == null ? seen == null : local.version.equals(seen);
    }

    /** Anota cómo las tienen ya los demás teléfonos, por su id. */
    public void setBases(Map<Long, String> bases) {
        for (Task task : tasks) {
            final String base = bases.get(task.id);
            if (base != null) {
                task.base = base;
            }
        }
        NotesDatabase.post(db -> NotesDatabase.putBases(db, "tasks", bases));
    }

    private void load() {
        if (loaded || loading) {
            return;
        }
        loading = true;
        final ArrayList<Task> stored = new ArrayList<>();
        final HashMap<String, Version> gone = new HashMap<>();
        NotesDatabase.post(db -> {
            try (Cursor cursor = db.rawQuery("SELECT id, " + NotesDatabase.text("title") + ", " + NotesDatabase.text("body") + ", due, repeat, done, labels, origin, created, updated, noticed, later, version, base FROM tasks", null)) {
                while (cursor.moveToNext()) {
                    final Task task = new Task();
                    task.id = cursor.getLong(0);
                    task.setContent(NotesDatabase.getText(db, cursor, 1, "tasks", "title"), NotesDatabase.getText(db, cursor, 2, "tasks", "body"));
                    task.due = cursor.getLong(3);
                    task.setRepeatCode(cursor.getInt(4));
                    task.done = cursor.getLong(5);
                    task.labels.addAll(Label.decode(cursor.getString(6)));
                    task.setOrigin(Note.Origin.decode(cursor.getString(7)));
                    task.created = cursor.getLong(8);
                    task.updated = cursor.getLong(9);
                    task.noticed = cursor.getLong(10);
                    task.later = cursor.getLong(11);
                    task.version = Version.parse(cursor.getString(12));
                    task.base = cursor.getString(13);
                    stored.add(task);
                }
            }
            Gone.load(db, ItemJson.TASK, gone);
        }, success -> {
            loading = false;
            loaded = success;
            Gone.loaded(ItemJson.TASK, gone);
            for (Task task : stored) {
                countId(task);
                if (get(task.id) == null) {
                    tasks.add(task);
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

    private void countId(Task task) {
        if (Note.isClockId(task.id)) {
            lastId = Math.max(lastId, task.id);
        }
    }

    /** Hace varios cambios seguidos y avisa una sola vez, al final. */
    public void batch(Runnable changes) {
        quiet++;
        changes.run();
        quiet--;
        notifyChanged();
    }

    private void notifyChanged() {
        if (quiet > 0) {
            return;
        }
        TaskReminders.update();
        for (Listener listener : new ArrayList<>(listeners)) {
            listener.onTasksChanged();
        }
    }
}
