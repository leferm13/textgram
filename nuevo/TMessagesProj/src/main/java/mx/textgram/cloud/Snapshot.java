/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.cloud;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import mx.textgram.notes.ItemJson;
import mx.textgram.notes.Label;
import mx.textgram.notes.Note;
import mx.textgram.notes.Version;
import mx.textgram.tasks.Task;

/**
 * Todo lo que se copia a Google Drive, tal como está en un teléfono en un momento: las notas, las tareas, las etiquetas y lo que se
 * borró. De los documentos lleva el nombre y la huella; los archivos van aparte y una sola vez (ver {@link Vault}).
 *
 * Se guarda como texto comprimido, un dato por renglón. Sin dependencias de Android, para poder probarlo solo.
 */
final class Snapshot {

    /** Un PDF, esté o no en el teléfono. */
    static final class Doc {
        /** SHA-256 de lo que trae, en hexadecimal. */
        final String hash;
        final long size;

        Doc(String hash, long size) {
            this.hash = hash;
            this.size = size;
        }
    }

    private static final String FORMAT = "feraga-copy";
    private static final int VERSION = 1;
    /** Letras. Muy por encima de lo que alguien escribe; solo evita que un archivo dañado llene la memoria. */
    private static final int MAX_LINE = 16_000_000;
    private static final long MAX_TOTAL = 200_000_000;

    /** El teléfono del que es: ver NotesDatabase.getDevice. */
    String device = "";
    /** Cómo lo llama su dueño o el fabricante. */
    String deviceName = "";
    long time;
    final ArrayList<Note> notes = new ArrayList<>();
    final ArrayList<Task> tasks = new ArrayList<>();
    final ArrayList<Label> labels = new ArrayList<>();
    /** Por tipo y por id: ver {@link ItemJson}. */
    final HashMap<String, HashMap<String, Version>> gone = new HashMap<>();
    /** Los documentos que llevan las notas, por el nombre que tienen en ese teléfono. */
    final HashMap<String, Doc> docs = new HashMap<>();

    Snapshot() {
        for (String kind : new String[]{ItemJson.NOTE, ItemJson.TASK, ItemJson.LABEL}) {
            gone.put(kind, new HashMap<>());
        }
    }

    /** Cuántas notas y tareas hay. */
    int count() {
        return notes.size() + tasks.size();
    }

    void write(OutputStream target) throws IOException {
        try (Writer out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(target), StandardCharsets.UTF_8))) {
            final List<String> lines = getLines();
            out.append(new JSONObject().put("format", FORMAT).put("version", VERSION).put("device", device).put("name", deviceName).put("time", time).put("lines", lines.size()).toString()).append('\n');
            for (String line : lines) {
                out.append(line).append('\n');
            }
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** Una huella de todo lo que trae, sin contar de quién es ni cuándo: si no cambia, no hay nada nuevo que copiar. */
    String digest() throws IOException {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String line : getLines()) {
                digest.update(line.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '\n');
            }
            return Vault.hex(digest.digest());
        } catch (JSONException | NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** Siempre en el mismo orden, para que dos copias de lo mismo salgan iguales. */
    private List<String> getLines() throws JSONException {
        final TreeMap<String, String> lines = new TreeMap<>();
        for (Note note : notes) {
            lines.put(ItemJson.NOTE + note.id, new JSONObject().put("k", ItemJson.NOTE).put("v", writeNote(note)).toString());
        }
        for (Task task : tasks) {
            lines.put(ItemJson.TASK + task.id, new JSONObject().put("k", ItemJson.TASK).put("v", ItemJson.write(task)).toString());
        }
        for (Label label : labels) {
            lines.put(ItemJson.LABEL + label.getKey(), new JSONObject().put("k", ItemJson.LABEL).put("v", ItemJson.write(label)).toString());
        }
        for (Map.Entry<String, HashMap<String, Version>> kind : gone.entrySet()) {
            for (Map.Entry<String, Version> item : kind.getValue().entrySet()) {
                lines.put("x" + kind.getKey() + item.getKey(), new JSONObject().put("k", "x").put("of", kind.getKey()).put("id", item.getKey()).put("version", item.getValue().toString()).toString());
            }
        }
        return new ArrayList<>(lines.values());
    }

    /** Una nota con la huella de sus documentos. Los que no tienen es porque el archivo ya no estaba: no hay nada que copiar. */
    JSONObject writeNote(Note note) throws JSONException {
        final JSONArray scans = new JSONArray();
        for (Note.Scan scan : note.scans) {
            final Doc doc = docs.get(scan.fileName);
            if (doc != null) {
                scans.put(new JSONObject().put("file", scan.fileName).put("pages", scan.pages).put("hash", doc.hash).put("size", doc.size));
            }
        }
        final JSONObject json = ItemJson.write(note);
        return scans.length() == 0 ? json : json.put("scans", scans);
    }

    /** Lee la nota y anota aquí la huella de sus documentos. */
    Note readNote(JSONObject json) {
        final Note note = ItemJson.readNote(json);
        final JSONArray scans = json.optJSONArray("scans");
        for (int i = 0; scans != null && i < scans.length(); i++) {
            final JSONObject scan = scans.optJSONObject(i);
            final String name = scan == null ? "" : scan.optString("file");
            final String hash = scan == null ? "" : scan.optString("hash");
            if (!name.isEmpty() && hash.matches("[0-9a-f]{64}")) {
                note.scans.add(new Note.Scan(name, scan.optInt("pages")));
                docs.put(name, new Doc(hash, Math.max(0, scan.optLong("size"))));
            }
        }
        return note;
    }

    /** Falla si no es una copia, si está incompleta o si la hizo una versión más nueva de la app. */
    static Snapshot read(InputStream source) throws IOException {
        final Snapshot result = new Snapshot();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new GZIPInputStream(source), StandardCharsets.UTF_8))) {
            long total = 0;
            final JSONObject header = new JSONObject(String.valueOf(readLine(in)));
            if (!FORMAT.equals(header.optString("format")) || header.optInt("version") < 1 || header.optInt("version") > VERSION) {
                throw new IOException("copia de otro tipo o versión");
            }
            result.device = header.optString("device");
            result.deviceName = header.optString("name");
            result.time = header.optLong("time");
            int count = 0;
            for (String line; (line = readLine(in)) != null; count++) {
                total += line.length();
                if (total > MAX_TOTAL) {
                    throw new IOException("demasiado texto");
                }
                result.add(new JSONObject(line));
            }
            if (count != header.optInt("lines", -1)) {
                throw new IOException("copia incompleta");
            }
        } catch (JSONException | RuntimeException e) {
            throw new IOException(e);
        }
        Collections.sort(result.labels, (a, b) -> Integer.compare(a.place, b.place));
        return result;
    }

    private void add(JSONObject line) {
        final JSONObject value = line.optJSONObject("v");
        switch (line.optString("k")) {
            case ItemJson.NOTE: {
                final Note note = value == null ? null : readNote(value);
                if (note != null && note.id > 0 && !note.isEmpty()) {
                    notes.add(note);
                }
                break;
            }
            case ItemJson.TASK: {
                final Task task = value == null ? null : ItemJson.readTask(value);
                if (task != null && task.id > 0 && !task.isEmpty()) {
                    tasks.add(task);
                }
                break;
            }
            case ItemJson.LABEL: {
                final Label label = value == null ? null : ItemJson.readLabel(value);
                if (label != null) {
                    labels.add(label);
                }
                break;
            }
            case "x": {
                final HashMap<String, Version> versions = gone.get(line.optString("of"));
                if (versions != null && !line.optString("id").isEmpty()) {
                    versions.put(line.optString("id"), Version.parse(line.optString("version")));
                }
                break;
            }
            default: // algo de una versión más nueva que esta no necesita
                break;
        }
    }

    private static String readLine(BufferedReader in) throws IOException {
        final StringBuilder line = new StringBuilder();
        for (int c; (c = in.read()) != -1; ) {
            if (c == '\n') {
                return line.toString();
            }
            line.append((char) c);
            if (line.length() > MAX_LINE) {
                throw new IOException("renglón demasiado largo");
            }
        }
        return line.length() == 0 ? null : line.toString();
    }
}
