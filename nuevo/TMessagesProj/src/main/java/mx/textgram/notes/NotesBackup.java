/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.CheckedOutputStream;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import mx.textgram.tasks.Task;

/**
 * El respaldo de las notas: un .zip con las notas, las tareas, los PDF escaneados y una copia en texto para leerlas sin la app, todo
 * cerrado con una contraseña por {@link BackupCrypto}. Las primeras versiones dejaban el .zip abierto y no llevaban tareas ni
 * etiquetas; se siguen leyendo. Sin dependencias de Android, para poder probarlo solo.
 *
 * Un respaldo puede llegar por un chat, así que nada de lo que trae se da por bueno: ver {@link #read}.
 */
public final class NotesBackup {

    /** Dónde está, o estaría, un documento escaneado del teléfono. */
    interface Scans {
        /** null si no hay almacenamiento. */
        File get(String fileName);
    }

    /** Lo que trae un respaldo. */
    static final class Content {
        final ArrayList<Note> notes = new ArrayList<>();
        final ArrayList<Task> tasks = new ArrayList<>();
        final ArrayList<Label> labels = new ArrayList<>();
        long created;
        int scans;
        long scansSize;
    }

    /** Las palabras de la copia en texto, en el idioma de la persona. */
    static final class Words {
        String untitled;
        String documents;
        String origin;
        String labels;
        String due;
        DateFormat dates;
    }

    /** Un renglón con los datos del respaldo y otro por cada nota, para no tener que armar ni leer todo junto. */
    private static final String INDEX = "notas.jsonl";
    /** Uno por renglón. Van aparte porque las versiones que no los conocen se los saltan. */
    private static final String TASKS = "tareas.jsonl";
    private static final String LABELS = "etiquetas.jsonl";
    private static final String TEXT = "Notas.txt";
    private static final String TASKS_TEXT = "Tareas.txt";
    private static final String SCANS_FOLDER = "escaneos/";
    private static final String FORMAT = "notes-backup";
    private static final int VERSION = 1;
    /** Letras por nota y en total. Los mismos límites al crear y al leer: todo lo que se crea se puede restaurar. */
    private static final int MAX_LINE = 16_000_000;
    private static final int MAX_TOTAL = 100_000_000;

    private NotesBackup() {
    }

    /**
     * Escribe el respaldo, cifrado desde el primer byte. Si algo falla no deja un archivo a medias.
     */
    static void write(File target, String password, BackupCrypto.KeyDerivation derivation, List<Note> notes, List<Task> tasks, List<Label> labels, Scans scans, long now, Words words) throws IOException {
        final File temp = new File(target.getPath() + ".tmp");
        boolean ok = false;
        try {
            try (OutputStream file = new FileOutputStream(temp); ZipOutputStream zip = new ZipOutputStream(BackupCrypto.encrypt(file, password, derivation))) {
                zip.setLevel(Deflater.BEST_SPEED); // los PDF ya vienen comprimidos
                final HashSet<String> written = new HashSet<>();
                final ArrayList<JSONObject> lines = new ArrayList<>(notes.size());
                for (Note note : notes) {
                    final JSONArray noteScans = new JSONArray();
                    for (Note.Scan scan : note.scans) {
                        final File pdf = scans.get(scan.fileName);
                        if (!isSafeName(scan.fileName) || pdf == null || !pdf.isFile()) {
                            continue; // ya no está en el teléfono: no hay qué respaldar
                        }
                        if (written.add(scan.fileName)) {
                            zip.putNextEntry(new ZipEntry(SCANS_FOLDER + scan.fileName));
                            try (InputStream in = new FileInputStream(pdf)) {
                                copy(in, zip);
                            }
                            zip.closeEntry();
                        }
                        noteScans.put(new JSONObject().put("file", scan.fileName).put("pages", scan.pages));
                    }
                    lines.add(ItemJson.write(note).put("scans", noteScans));
                }
                final Writer out = new OutputStreamWriter(zip, StandardCharsets.UTF_8);
                zip.putNextEntry(new ZipEntry(TEXT));
                writeText(out, notes, words);
                out.flush();
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry(INDEX));
                out.append(new JSONObject().put("format", FORMAT).put("version", VERSION).put("created", now).put("notes", lines.size()).toString()).append('\n');
                writeLines(out, lines);
                zip.closeEntry();
                if (!tasks.isEmpty()) {
                    zip.putNextEntry(new ZipEntry(TASKS_TEXT));
                    writeTasksText(out, tasks, words);
                    out.flush();
                    zip.closeEntry();
                    lines.clear();
                    for (Task task : tasks) {
                        lines.add(ItemJson.write(task));
                    }
                    zip.putNextEntry(new ZipEntry(TASKS));
                    writeLines(out, lines);
                    zip.closeEntry();
                }
                if (!labels.isEmpty()) {
                    lines.clear();
                    for (Label label : labels) {
                        lines.add(ItemJson.write(label));
                    }
                    zip.putNextEntry(new ZipEntry(LABELS));
                    writeLines(out, lines);
                    zip.closeEntry();
                }
            } catch (JSONException e) {
                throw new IOException(e);
            }
            if (!temp.renameTo(target)) {
                throw new IOException("no se pudo guardar " + target.getName());
            }
            ok = true;
        } finally {
            if (!ok) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
        }
    }

    private static void writeLines(Writer out, List<JSONObject> lines) throws IOException {
        int total = 0;
        for (JSONObject line : lines) {
            final String text = line.toString();
            total += text.length();
            if (text.length() > MAX_LINE || total > MAX_TOTAL) {
                throw new IOException("demasiado texto para un respaldo");
            }
            out.append(text).append('\n');
        }
        out.flush();
    }

    /** true si el archivo es un respaldo de notas sin contraseña. Solo revisa la lista de lo que trae adentro: no tarda aunque sea grande. */
    static boolean isBackup(File file) {
        try (ZipFile zip = new ZipFile(file)) {
            return zip.getEntry(INDEX) != null;
        } catch (IOException | RuntimeException e) {
            return false; // no es un .zip, o está dañado
        }
    }

    /**
     * Lee un respaldo ya sin contraseña, sin guardar nada todavía. Falla si no lo es, si está incompleto o si lo hizo una versión más nueva.
     * Las notas o documentos con datos que la app no pudo haber escrito se omiten.
     */
    static Content read(File file) throws IOException {
        final Content content = new Content();
        try (ZipFile zip = new ZipFile(file)) {
            final ZipEntry index = zip.getEntry(INDEX);
            if (index == null) {
                throw new IOException("no es un respaldo de notas");
            }
            try (InputStream in = zip.getInputStream(index)) {
                final Lines lines = new Lines(new InputStreamReader(in, StandardCharsets.UTF_8));
                final JSONObject header = new JSONObject(String.valueOf(lines.next()));
                final int version = header.optInt("version");
                if (!FORMAT.equals(header.optString("format")) || version < 1 || version > VERSION) {
                    throw new IOException("respaldo de otro tipo o versión");
                }
                content.created = header.optLong("created");
                final HashSet<Long> ids = new HashSet<>();
                final HashSet<String> counted = new HashSet<>();
                int count = 0;
                for (String line; (line = lines.next()) != null; count++) {
                    final JSONObject item = new JSONObject(line);
                    final Note note = ItemJson.readNote(item);
                    final JSONArray noteScans = item.optJSONArray("scans");
                    for (int i = 0; noteScans != null && i < noteScans.length(); i++) {
                        final JSONObject scan = noteScans.getJSONObject(i);
                        final String name = scan.optString("file");
                        final ZipEntry entry = isSafeName(name) ? zip.getEntry(SCANS_FOLDER + name) : null;
                        if (entry == null) {
                            continue;
                        }
                        note.scans.add(new Note.Scan(name, scan.optInt("pages")));
                        if (counted.add(name)) {
                            content.scans++;
                            content.scansSize += Math.max(0, entry.getSize());
                        }
                    }
                    if (note.id > 0 && !note.isEmpty() && ids.add(note.id)) {
                        content.notes.add(note);
                    }
                }
                if (count != header.getInt("notes")) {
                    throw new IOException("faltan notas");
                }
            }
            final HashSet<Long> tasks = new HashSet<>();
            readLines(zip, TASKS, line -> {
                final Task task = ItemJson.readTask(line);
                if (task.id > 0 && !task.isEmpty() && tasks.add(task.id)) {
                    content.tasks.add(task);
                }
            });
            final HashSet<String> labels = new HashSet<>();
            readLines(zip, LABELS, line -> {
                final Label label = ItemJson.readLabel(line);
                if (label != null && labels.add(label.getKey())) {
                    content.labels.add(label);
                }
            });
        } catch (JSONException | RuntimeException e) {
            throw new IOException(e);
        }
        return content;
    }

    private interface OnLine {
        void run(JSONObject line);
    }

    private static void readLines(ZipFile zip, String name, OnLine onLine) throws IOException, JSONException {
        final ZipEntry entry = zip.getEntry(name);
        if (entry == null) {
            return; // el respaldo es de una versión que no los tenía, o no había ninguno
        }
        try (InputStream in = zip.getInputStream(entry)) {
            final Lines lines = new Lines(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line; (line = lines.next()) != null; ) {
                onLine.run(new JSONObject(line));
            }
        }
    }

    /**
     * Copia al teléfono los documentos de las notas que faltan, o que aquí son más viejas, y devuelve esas notas listas para
     * guardarse. Si algo falla borra lo que alcanzó a copiar.
     *
     * @param current las notas que ya hay en el teléfono: su id y la fecha de su último cambio
     */
    static ArrayList<Note> extract(File file, Content content, Map<Long, Long> current, Scans scans) throws IOException {
        final ArrayList<Note> result = new ArrayList<>();
        final ArrayList<File> copied = new ArrayList<>();
        boolean ok = false;
        try (ZipFile zip = new ZipFile(file)) {
            for (Note note : content.notes) {
                final Long updated = current.get(note.id);
                if (updated != null && updated >= note.updated) {
                    continue;
                }
                final Note restored = note.copy();
                restored.scans.clear();
                for (Note.Scan scan : note.scans) {
                    restored.scans.add(new Note.Scan(extractScan(zip, scan.fileName, scans, copied), scan.pages));
                }
                result.add(restored);
            }
            ok = true;
        } catch (RuntimeException e) {
            throw new IOException(e);
        } finally {
            if (!ok) {
                for (File copy : copied) {
                    //noinspection ResultOfMethodCallIgnored
                    copy.delete();
                }
            }
        }
        return result;
    }

    /** Devuelve el nombre con el que quedó el documento, que cambia si ya había otro distinto con el mismo. */
    private static String extractScan(ZipFile zip, String fileName, Scans scans, List<File> copied) throws IOException {
        final ZipEntry entry = zip.getEntry(SCANS_FOLDER + fileName);
        if (entry == null) {
            throw new IOException("falta " + fileName);
        }
        final int dot = fileName.lastIndexOf('.');
        String name = fileName;
        File target = scans.get(name);
        for (int n = 2; target != null && target.exists(); n++) {
            if (target.length() == entry.getSize() && checksum(target) == entry.getCrc()) {
                return name; // es el mismo
            }
            name = fileName.substring(0, dot) + " (" + n + ")" + fileName.substring(dot);
            target = scans.get(name);
        }
        if (target == null) {
            throw new IOException("sin almacenamiento");
        }
        copied.add(target);
        final CRC32 crc = new CRC32();
        try (InputStream in = zip.getInputStream(entry); OutputStream out = new CheckedOutputStream(new FileOutputStream(target), crc)) {
            copy(in, out);
        }
        if (crc.getValue() != entry.getCrc()) {
            throw new IOException("documento dañado: " + fileName);
        }
        return name;
    }

    /** Las notas en texto simple y en el orden de la lista, para leerlas en cualquier aparato sin la app. */
    private static void writeText(Writer out, List<Note> notes, Words words) throws IOException {
        final ArrayList<Note> sorted = new ArrayList<>(notes);
        Note.sort(sorted);
        boolean first = true;
        for (Note note : sorted) {
            if (!first) {
                out.append("\n----------------------------------------\n\n");
            }
            first = false;
            final String title = note.title.trim();
            final String body = note.body.trim();
            out.append(title.isEmpty() ? words.untitled : title).append('\n');
            out.append(words.dates.format(new Date(note.updated))).append('\n');
            writeCommon(out, note.labels, note.getOrigin(), words);
            if (!body.isEmpty()) {
                out.append('\n').append(body).append('\n');
            }
            if (!note.scans.isEmpty()) {
                out.append('\n').append(words.documents).append(":\n");
            }
            for (Note.Scan scan : note.scans) {
                out.append("- ").append(scan.fileName).append('\n');
            }
        }
    }

    private static void writeCommon(Writer out, List<String> labels, Note.Origin origin, Words words) throws IOException {
        if (!labels.isEmpty()) {
            out.append(words.labels).append(": ").append(Label.encode(labels).replace("\n", ", ")).append('\n');
        }
        if (origin != null) {
            out.append(words.origin).append(": ").append(origin.name).append(" (").append(words.dates.format(new Date(origin.date * 1000L))).append(")\n");
        }
    }

    /** Una por renglón, con su casilla marcada si ya se hizo, y sus detalles debajo. */
    private static void writeTasksText(Writer out, List<Task> tasks, Words words) throws IOException {
        final ArrayList<Task> sorted = new ArrayList<>(tasks);
        Task.sort(sorted);
        for (Task task : sorted) {
            out.append(task.done > 0 ? "[x] " : "[ ] ").append(task.getListTitle()).append('\n');
            if (task.due > 0) {
                out.append(words.due).append(": ").append(words.dates.format(new Date(task.due))).append('\n');
            }
            writeCommon(out, task.labels, task.getOrigin(), words);
            if (!task.title.trim().isEmpty() && !task.body.trim().isEmpty()) {
                out.append(task.body.trim()).append('\n');
            }
            out.append('\n');
        }
    }

    /** Un PDF sin carpeta ni caracteres raros. Con otro nombre, un respaldo ajeno podría escribir fuera de la carpeta de escaneos. */
    public static boolean isSafeName(String name) {
        if (name == null || name.length() < 5 || name.length() > 200 || !name.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            final char c = name.charAt(i);
            if (c < ' ' || c == '/' || c == '\\' || c == 0x7F) {
                return false;
            }
        }
        return true;
    }

    /** Lee renglón por renglón sin confiar en su tamaño: un archivo ajeno podría traer uno que no quepa en la memoria. */
    private static final class Lines {
        private final Reader in;
        private final char[] buffer = new char[64 * 1024];
        private int start;
        private int end;
        private int total;

        Lines(Reader in) {
            this.in = in;
        }

        /** El siguiente renglón, o null si ya no hay más. */
        String next() throws IOException {
            final StringBuilder line = new StringBuilder();
            while (true) {
                if (start == end) {
                    start = 0;
                    end = Math.max(0, in.read(buffer));
                    if (end == 0) {
                        return line.length() == 0 ? null : line.toString();
                    }
                }
                int stop = start;
                while (stop < end && buffer[stop] != '\n') {
                    stop++;
                }
                total += stop - start;
                if (line.length() + stop - start > MAX_LINE || total > MAX_TOTAL + MAX_LINE) {
                    throw new IOException("demasiado texto");
                }
                line.append(buffer, start, stop - start);
                start = stop;
                if (stop < end) {
                    start++;
                    return line.toString();
                }
            }
        }
    }

    private static long checksum(File file) throws IOException {
        final CRC32 crc = new CRC32();
        try (InputStream in = new FileInputStream(file)) {
            final byte[] buffer = new byte[64 * 1024];
            for (int read; (read = in.read(buffer)) != -1; ) {
                crc.update(buffer, 0, read);
            }
        }
        return crc.getValue();
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        final byte[] buffer = new byte[64 * 1024];
        for (int read; (read = in.read(buffer)) != -1; ) {
            out.write(buffer, 0, read);
        }
    }
}
