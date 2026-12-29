/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

import mx.textgram.tasks.Task;

/**
 * Las notas, tareas y etiquetas en JSON, como van en un respaldo y en la copia de Google Drive. Los documentos los agrega cada quien,
 * porque en uno van por nombre y en el otro por su huella. Al leer, lo que falta o viene mal se queda vacío: los datos pueden ser
 * de otra versión de la app o de alguien más. Sin dependencias de Android, para poder probarlo solo.
 */
public final class ItemJson {

    /* Los tipos de datos, como se anotan */
    public static final String NOTE = "n";
    public static final String TASK = "t";
    public static final String LABEL = "l";

    private ItemJson() {
    }

    /** Sin los documentos. */
    public static JSONObject write(Note note) throws JSONException {
        final JSONObject json = new JSONObject()
            .put("id", note.id)
            .put("title", note.title)
            .put("body", note.body)
            .put("pinned", note.pinned)
            .put("created", note.created)
            .put("updated", note.updated);
        if (note.archived) {
            json.put("archived", true);
        }
        putCommon(json, note.labels, note.getOrigin(), note.version);
        return json;
    }

    /** Sin los documentos. */
    public static Note readNote(JSONObject json) {
        final Note note = new Note();
        note.id = json.optLong("id");
        note.setContent(json.optString("title"), json.optString("body"));
        note.pinned = json.optBoolean("pinned");
        note.archived = json.optBoolean("archived");
        note.created = json.optLong("created");
        note.updated = json.optLong("updated");
        readLabels(json, note.labels);
        note.setOrigin(readOrigin(json));
        note.version = Version.parse(json.optString("version"));
        return note;
    }

    public static JSONObject write(Task task) throws JSONException {
        final JSONObject json = new JSONObject()
            .put("id", task.id)
            .put("title", task.title)
            .put("body", task.body)
            .put("due", task.due)
            .put("repeat", task.getRepeatCode())
            .put("done", task.done)
            .put("created", task.created)
            .put("updated", task.updated);
        putCommon(json, task.labels, task.getOrigin(), task.version);
        return json;
    }

    public static Task readTask(JSONObject json) {
        final Task task = new Task();
        task.id = json.optLong("id");
        task.setContent(json.optString("title"), json.optString("body"));
        task.due = Math.max(0, json.optLong("due"));
        task.setRepeatCode(json.optInt("repeat"));
        task.done = Math.max(0, json.optLong("done"));
        task.created = json.optLong("created");
        task.updated = json.optLong("updated");
        readLabels(json, task.labels);
        task.setOrigin(readOrigin(json));
        task.version = Version.parse(json.optString("version"));
        return task;
    }

    public static JSONObject write(Label label) throws JSONException {
        return new JSONObject().put("name", label.name).put("color", label.color).put("place", label.place).put("version", label.version.toString());
    }

    /** null si no tiene nombre. */
    public static Label readLabel(JSONObject json) {
        final Label label = new Label(json.optString("name"), json.optInt("color"), json.optInt("place"));
        label.version = Version.parse(json.optString("version"));
        return label.getKey().isEmpty() ? null : label;
    }

    private static void putCommon(JSONObject json, List<String> labels, Note.Origin origin, Version version) throws JSONException {
        if (!labels.isEmpty()) {
            json.put("labels", new JSONArray(labels));
        }
        if (origin != null) {
            json.put("origin", new JSONObject().put("account", origin.account).put("chat", origin.chat).put("topic", origin.topic).put("message", origin.message).put("date", origin.date).put("name", origin.name));
        }
        if (!version.isNone()) {
            json.put("version", version.toString());
        }
    }

    private static void readLabels(JSONObject json, List<String> target) {
        final JSONArray labels = json.optJSONArray("labels");
        for (int i = 0; labels != null && i < labels.length(); i++) {
            Label.add(target, labels.optString(i));
        }
    }

    private static Note.Origin readOrigin(JSONObject json) {
        final JSONObject origin = json.optJSONObject("origin");
        return origin == null ? null : Note.Origin.of(origin.optLong("account"), origin.optLong("chat"), origin.optLong("topic"), origin.optInt("message"), origin.optInt("date"), origin.optString("name"));
    }
}
