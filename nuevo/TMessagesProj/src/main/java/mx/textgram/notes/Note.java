/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/** Una nota: título, texto, etiquetas y los documentos escaneados que lleva. Sin dependencias de Android, para poder probarla sola. */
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

    /** El mensaje del que salió la nota, para poder volver a él. No se manda con la nota: solo lo ve quien la guardó. */
    public static class Origin {
        /** El id de la cuenta con la que se guardó: el mismo grupo puede verse desde varias. */
        public final long account;
        /** Positivo si el chat es con una persona; negativo si es un grupo o un canal. */
        public final long chat;
        /** El tema, si el grupo los tiene; 0 si no. */
        public final long topic;
        public final int message;
        /** Cuándo se mandó, en segundos. */
        public final int date;
        /** Cómo se llamaba el chat al guardar la nota. */
        public final String name;

        private Origin(long account, long chat, long topic, int message, int date, String name) {
            this.account = account;
            this.chat = chat;
            this.topic = topic;
            this.message = message;
            this.date = date;
            this.name = name;
        }

        /** null si con esos datos no se puede llegar a ningún mensaje. */
        public static Origin of(long account, long chat, long topic, int message, int date, String name) {
            if (account <= 0 || chat == 0 || message <= 0) {
                return null;
            }
            return new Origin(account, chat, Math.max(0, topic), message, Math.max(0, date), oneLine(name == null ? "" : name));
        }

        /* También va en una sola columna, con tabuladores entre los datos y el nombre al final */

        /** Vacío si no hay. */
        public static String encode(Origin origin) {
            return origin == null ? "" : origin.account + "\t" + origin.chat + "\t" + origin.topic + "\t" + origin.message + "\t" + origin.date + "\t" + origin.name;
        }

        /** null si no hay o si el dato está dañado: se conserva lo demás de la nota. */
        public static Origin decode(String value) {
            final String[] parts = value == null ? new String[0] : value.split("\t", 6);
            if (parts.length < 6) {
                return null;
            }
            try {
                return of(Long.parseLong(parts[0]), Long.parseLong(parts[1]), Long.parseLong(parts[2]), Integer.parseInt(parts[3]), Integer.parseInt(parts[4]), parts[5]);
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    public long id;
    public String title = "";
    public String body = "";
    public boolean pinned;
    /** Fuera de la lista de siempre, pero sin borrarla. */
    public boolean archived;
    public long created;
    /** Cuándo cambió lo que dice o lo que lleva. Fijarla, archivarla o etiquetarla no cuenta. */
    public long updated;
    public final ArrayList<Scan> scans = new ArrayList<>();
    public final ArrayList<String> labels = new ArrayList<>();
    private Origin origin;

    /** Todos sus cambios, incluso los que no mueven {@link #updated}. */
    public Version version = Version.NONE;
    /** Cómo era la última vez que también la tenían así los demás teléfonos (ver ItemJson); vacío si nunca se ha sincronizado. */
    public String base = "";

    private String searchText;

    /** Lo que se leyó en un documento, ya normalizado para buscar en él. */
    public interface DocumentTexts {
        /** null si todavía no se lee o no tiene texto. */
        String get(String fileName);
    }

    /** La pone DocumentsStore. Sin ella solo se busca en lo que está escrito en la nota. */
    public static DocumentTexts documentTexts = fileName -> null;

    /**
     * Los id de las notas creadas aquí son milisegundos del reloj. Los de las que vienen de Google Keep son los microsegundos
     * en que se crearon, mil veces más grandes: no se confunden con las de aquí, y al importar otra vez se reconocen.
     */
    private static final long IMPORTED_FROM = 1_000_000_000_000_000L;

    static long getImportedId(long createdMicros) {
        return Math.max(createdMicros, IMPORTED_FROM);
    }

    /** Los que se calculan para las copias que hace la sincronización van aparte de los otros dos: ver {@link #getCopyId}. */
    private static final long COPIES_FROM = 200_000_000_000_000L;
    private static final long COPIES = 100_000_000_000_000L;

    /** true si el id salió del reloj de un teléfono. */
    public static boolean isClockId(long id) {
        return id < COPIES_FROM;
    }

    /** El mismo en cualquier teléfono que haga la misma copia: así no queda repetida. */
    public static long getCopyId(long id, Version version) {
        long hash = 1125899906842597L;
        for (char c : (id + " " + version).toCharArray()) {
            hash = 31 * hash + c;
        }
        return COPIES_FROM + Math.floorMod(hash, COPIES);
    }

    public boolean isEmpty() {
        return title.trim().isEmpty() && body.trim().isEmpty() && scans.isEmpty();
    }

    /** Una copia aparte, para usarla en otro hilo mientras la original puede seguir cambiando. */
    public Note copy() {
        final Note copy = new Note();
        copy.id = id;
        copy.set(this);
        return copy;
    }

    /** Pone aquí todo lo de la otra, menos su id. */
    public void set(Note other) {
        title = other.title;
        body = other.body;
        pinned = other.pinned;
        archived = other.archived;
        created = other.created;
        updated = other.updated;
        origin = other.origin;
        version = other.version;
        base = other.base;
        if (other != this) {
            scans.clear();
            scans.addAll(other.scans);
            labels.clear();
            labels.addAll(other.labels);
        }
        searchText = null;
    }

    /** null si la nota no salió de un mensaje. */
    public Origin getOrigin() {
        return origin;
    }

    public void setOrigin(Origin newOrigin) {
        origin = newOrigin;
        searchText = null;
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

    /** Escribe algo al final, después de un renglón vacío. */
    public void addText(String text) {
        final String before = body.trim();
        setContent(title, before.isEmpty() ? text : before + "\n\n" + text);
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

    /**
     * Busca en el texto, las etiquetas, el nombre del chat del que salió y lo que dicen sus documentos, sin distinguir mayúsculas ni
     * acentos; deben estar todas las palabras.
     */
    public boolean matches(String query) {
        for (String word : words(query)) {
            if (!getSearchText().contains(word) && findInScans(word) == null) {
                return false;
            }
        }
        return true;
    }

    /** El documento por el que se encontró la nota; null si basta con lo que está escrito en ella. */
    public Scan findScan(String query) {
        for (String word : words(query)) {
            if (!getSearchText().contains(word)) {
                return findInScans(word);
            }
        }
        return null;
    }

    private String getSearchText() {
        if (searchText == null) {
            searchText = normalize(title + "\n" + body + "\n" + Label.encode(labels) + (origin == null ? "" : "\n" + origin.name));
        }
        return searchText;
    }

    private Scan findInScans(String word) {
        for (Scan scan : scans) {
            final String text = documentTexts.get(scan.fileName);
            if (text != null && text.contains(word) || normalize(scan.fileName).contains(word)) {
                return scan;
            }
        }
        return null;
    }

    /** Las palabras que se buscan, ya normalizadas. */
    public static String[] words(String query) {
        final String q = normalize(query).trim();
        return q.isEmpty() ? new String[0] : q.split("\\s+");
    }

    /** Pone o quita una etiqueta. Devuelve true si cambió. */
    public boolean setLabel(String name, boolean on) {
        final boolean changed = on ? Label.add(labels, name) : Label.remove(labels, name);
        if (changed) {
            searchText = null;
        }
        return changed;
    }

    public boolean hasScan(String fileName) {
        for (Scan scan : scans) {
            if (scan.fileName.equals(fileName)) {
                return true;
            }
        }
        return false;
    }

    /** Cambia el nombre de uno de sus documentos. Devuelve false si no lo lleva. */
    public boolean renameScan(String before, String after) {
        for (int i = 0; i < scans.size(); i++) {
            if (scans.get(i).fileName.equals(before)) {
                scans.set(i, new Scan(after, scans.get(i).pages));
                return true;
            }
        }
        return false;
    }

    /** Las páginas de todos sus documentos, o 0 si de alguno no se sabe: los PDF que llegan de un chat no se abren para contarlas. */
    public int getScannedPages() {
        int pages = 0;
        for (Scan scan : scans) {
            if (scan.pages == 0) {
                return 0;
            }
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

    public String encodeOrigin() {
        return Origin.encode(origin);
    }

    public void decodeOrigin(String value) {
        setOrigin(Origin.decode(value));
    }

    /** En qué orden se ven. */
    public enum Sort {
        UPDATED,
        CREATED,
        TITLE
    }

    /** Primero las fijadas y luego las más recientes. */
    public static void sort(List<Note> notes) {
        sort(notes, Sort.UPDATED);
    }

    /** Primero las fijadas y luego según el orden. Las que no tienen con qué ordenarse por título van al final. */
    public static void sort(List<Note> notes, Sort sort) {
        final HashMap<Note, String> titles = new HashMap<>();
        if (sort == Sort.TITLE) {
            for (Note note : notes) {
                titles.put(note, normalize(note.getListTitle()));
            }
        }
        Collections.sort(notes, new Comparator<Note>() {
            @Override
            public int compare(Note a, Note b) {
                if (a.pinned != b.pinned) {
                    return a.pinned ? -1 : 1;
                }
                if (sort == Sort.TITLE) {
                    final String first = titles.get(a), second = titles.get(b);
                    if (first.isEmpty() != second.isEmpty()) {
                        return first.isEmpty() ? 1 : -1;
                    }
                    if (!first.equals(second)) {
                        return first.compareTo(second);
                    }
                }
                final long first = sort == Sort.CREATED ? a.created : a.updated, second = sort == Sort.CREATED ? b.created : b.updated;
                if (first != second) {
                    return first > second ? -1 : 1;
                }
                return Long.compare(b.id, a.id);
            }
        });
    }

    public static String normalize(String text) {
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

    public static String oneLine(String text) {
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
