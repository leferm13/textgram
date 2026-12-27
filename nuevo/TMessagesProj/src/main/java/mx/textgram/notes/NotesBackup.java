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

/**
 * El respaldo de las notas: un .zip con las notas, los PDF escaneados y una copia en texto para leerlas sin la app, todo
 * cerrado con una contraseña por {@link BackupCrypto}. Las primeras versiones dejaban el .zip abierto y se siguen leyendo.
 * Sin dependencias de Android, para poder probarlo solo.
 *
 * Un respaldo puede llegar por un chat, así que nada de lo que trae se da por bueno: ver {@link #read}.
 */
final class NotesBackup {

    /** Dónde está, o estaría, un documento escaneado del teléfono. */
    interface Scans {
        /** null si no hay almacenamiento. */
        File get(String fileName);
    }

    /** Lo que trae un respaldo. */
    static final class Content {
        final ArrayList<Note> notes = new ArrayList<>();
        long created;
        int scans;
        long scansSize;
    }

    /** Un renglón con los datos del respaldo y otro por cada nota, para no tener que armar ni leer todo junto. */
    private static final String INDEX = "notas.jsonl";
    private static final String TEXT = "Notas.txt";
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
     *
     * @param dates, untitled, documents, origin para la copia en texto: ver {@link #writeText}
     */
    static void write(File target, String password, BackupCrypto.KeyDerivation derivation, List<Note> notes, Scans scans, long now, DateFormat dates, String untitled, String documents, String origin) throws IOException {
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
                    final JSONObject line = new JSONObject()
                        .put("id", note.id)
                        .put("title", note.title)
                        .put("body", note.body)
                        .put("pinned", note.pinned)
                        .put("created", note.created)
                        .put("updated", note.updated)
                        .put("scans", noteScans);
                    final Note.Origin from = note.getOrigin();
                    if (from != null) {
                        line.put("origin", new JSONObject().put("account", from.account).put("chat", from.chat).put("topic", from.topic).put("message", from.message).put("date", from.date).put("name", from.name));
                    }
                    lines.add(line);
                }
                final Writer out = new OutputStreamWriter(zip, StandardCharsets.UTF_8);
                zip.putNextEntry(new ZipEntry(TEXT));
                writeText(out, notes, dates, untitled, documents, origin);
                out.flush();
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry(INDEX));
                out.append(new JSONObject().put("format", FORMAT).put("version", VERSION).put("created", now).put("notes", lines.size()).toString()).append('\n');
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
                zip.closeEntry();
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
                    final Note note = new Note();
                    note.id = item.optLong("id");
                    note.setContent(item.optString("title"), item.optString("body"));
                    note.pinned = item.optBoolean("pinned");
                    note.created = item.optLong("created");
                    note.updated = item.optLong("updated");
                    final JSONObject from = item.optJSONObject("origin");
                    if (from != null) {
                        note.setOrigin(Note.Origin.of(from.optLong("account"), from.optLong("chat"), from.optLong("topic"), from.optInt("message"), from.optInt("date"), from.optString("name")));
                    }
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
        } catch (JSONException | RuntimeException e) {
            throw new IOException(e);
        }
        return content;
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
    private static void writeText(Writer out, List<Note> notes, DateFormat dates, String untitled, String documents, String origin) throws IOException {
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
            out.append(title.isEmpty() ? untitled : title).append('\n');
            out.append(dates.format(new Date(note.updated))).append('\n');
            final Note.Origin from = note.getOrigin();
            if (from != null) {
                out.append(origin).append(": ").append(from.name).append(" (").append(dates.format(new Date(from.date * 1000L))).append(")\n");
            }
            if (!body.isEmpty()) {
                out.append('\n').append(body).append('\n');
            }
            if (!note.scans.isEmpty()) {
                out.append('\n').append(documents).append(":\n");
            }
            for (Note.Scan scan : note.scans) {
                out.append("- ").append(scan.fileName).append('\n');
            }
        }
    }

    /** Un PDF sin carpeta ni caracteres raros. Con otro nombre, un respaldo ajeno podría escribir fuera de la carpeta de escaneos. */
    static boolean isSafeName(String name) {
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
