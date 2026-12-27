/*
 * Ferraga: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Una nota: título, texto y los documentos escaneados que lleva. Sin dependencias de Android, para poder probarla sola. */
public class Note {

    /** Un documento escaneado de la nota: un PDF en la carpeta de escaneos. */
    public static class Scan {
        public final String fileName;
        public final int pages;

        public Scan(String fileName, int pages) {
            this.fileName = fileName;
            this.pages = Math.max(0, pages);
        }
    }

    public long id;
    public String title = "";
    public String body = "";
    public boolean pinned;
    public long created;
    public long updated;
    public final ArrayList<Scan> scans = new ArrayList<>();

    private String searchText;

    /**
     * Los id de las notas creadas aquí son milisegundos del reloj. Los de las que vienen de Google Keep son los microsegundos
     * en que se crearon, mil veces más grandes: no se confunden con las de aquí, y al importar otra vez se reconocen.
     */
    private static final long IMPORTED_FROM = 1_000_000_000_000_000L;

    static long getImportedId(long createdMicros) {
        return Math.max(createdMicros, IMPORTED_FROM);
    }

    boolean isImported() {
        return id >= IMPORTED_FROM;
    }

    public boolean isEmpty() {
        return title.trim().isEmpty() && body.trim().isEmpty() && scans.isEmpty();
    }

    /** Una copia aparte, para usarla en otro hilo mientras la original puede seguir cambiando. */
    public Note copy() {
        final Note copy = new Note();
        copy.id = id;
        copy.title = title;
        copy.body = body;
        copy.pinned = pinned;
        copy.created = created;
        copy.updated = updated;
        copy.scans.addAll(scans);
        return copy;
    }

    /** Cambia el contenido. Devuelve false si quedó igual, para no reescribir ni reordenar la nota sin motivo. */
    public boolean setContent(String newTitle, String newBody) {
        final String t = newTitle == null ? "" : newTitle;
        final String b = newBody == null ? "" : newBody;
        if (title.equals(t) && body.equals(b)) {
            return false;
        }
        title = t;
        body = b;
        searchText = null;
        return true;
    }

    /** En la lista caben un par de renglones: no hace falta procesar una nota larga completa para mostrarla. */
    private static final int LIST_TEXT_LIMIT = 300;

    /** Lo que se ve en negritas en la lista: el título o, si no hay, la primera línea con texto. Vacío si no hay ninguno. */
    public String getListTitle() {
        final String t = oneLine(title);
        return t.isEmpty() ? oneLine(firstLine(body)) : t;
    }

    /** El resumen debajo del título, en una sola línea y sin repetir lo que ya se usó como título. */
    public String getListPreview() {
        if (!oneLine(title).isEmpty()) {
            return oneLine(body);
        }
        final String text = trimStart(body);
        final int end = text.indexOf('\n');
        return end < 0 ? "" : oneLine(text.substring(end + 1));
    }

    /** El texto que se manda a un chat o se copia. */
    public String getShareText() {
        final String t = title.trim();
        final String b = trimEnd(body);
        if (t.isEmpty()) {
            return b.trim();
        }
        return b.trim().isEmpty() ? t : t + "\n\n" + b;
    }

    /** Busca sin distinguir mayúsculas ni acentos; todas las palabras deben estar, en cualquier orden. */
    public boolean matches(String query) {
        final String q = normalize(query);
        if (q.trim().isEmpty()) {
            return true;
        }
        if (searchText == null) {
            searchText = normalize(title + "\n" + body);
        }
        for (String word : q.trim().split("\\s+")) {
            if (!searchText.contains(word)) {
                return false;
            }
        }
        return true;
    }

    public boolean hasScan(String fileName) {
        for (Scan scan : scans) {
            if (scan.fileName.equals(fileName)) {
                return true;
            }
        }
        return false;
    }

    public int getScannedPages() {
        int pages = 0;
        for (Scan scan : scans) {
            pages += scan.pages;
        }
        return pages;
    }

    /* Los escaneos se guardan en una sola columna: una línea «páginas<tab>archivo» por documento. */

    public String encodeScans() {
        final StringBuilder sb = new StringBuilder();
        for (Scan scan : scans) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(scan.pages).append('\t').append(scan.fileName);
        }
        return sb.toString();
    }

    public void decodeScans(String value) {
        scans.clear();
        if (value == null || value.isEmpty()) {
            return;
        }
        for (String line : value.split("\n")) {
            final int tab = line.indexOf('\t');
            // un nombre con carpeta no lo escribió esta app: se ignora para no abrir ni borrar nada fuera de la carpeta
            if (tab <= 0 || tab == line.length() - 1 || line.indexOf('/', tab) >= 0) {
                continue;
            }
            try {
                scans.add(new Scan(line.substring(tab + 1), Integer.parseInt(line.substring(0, tab))));
            } catch (NumberFormatException ignore) {
                // línea dañada: se conserva el resto de la nota
            }
        }
    }

    /** Primero las fijadas y luego las más recientes. */
    public static void sort(List<Note> notes) {
        Collections.sort(notes, new Comparator<Note>() {
            @Override
            public int compare(Note a, Note b) {
                if (a.pinned != b.pinned) {
                    return a.pinned ? -1 : 1;
                }
                if (a.updated != b.updated) {
                    return a.updated > b.updated ? -1 : 1;
                }
                return a.id == b.id ? 0 : (a.id > b.id ? -1 : 1);
            }
        });
    }

    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }

    private static String firstLine(String text) {
        final String t = trimStart(text);
        final int end = t.indexOf('\n');
        return end < 0 ? t : t.substring(0, end);
    }

    private static String oneLine(String text) {
        final String t = trimStart(text);
        return (t.length() > LIST_TEXT_LIMIT ? t.substring(0, LIST_TEXT_LIMIT) : t).replaceAll("\\s+", " ").trim();
    }

    private static String trimStart(String text) {
        int start = 0;
        while (start < text.length() && Character.isWhitespace(text.charAt(start))) {
            start++;
        }
        return text.substring(start);
    }

    private static String trimEnd(String text) {
        int end = text.length();
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }
}
