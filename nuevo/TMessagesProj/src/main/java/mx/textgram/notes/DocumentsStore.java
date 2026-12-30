/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;

import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;
import mx.textgram.scan.ScanFiles;
import mx.textgram.scan.TextReader;

/**
 * Lo que se sabe de cada PDF de las notas: el texto que se leyó en él y su huella, con la que se reconoce en otros teléfonos. El
 * archivo está en la carpeta de escaneos (ver {@link ScanFiles}). Solo se toca desde el hilo principal.
 */
public final class DocumentsStore implements Note.DocumentTexts {

    /** Falta leerlo. */
    public static final int WAITING = 0;
    public static final int READ = 1;
    /** Se leyó y no tiene texto: una foto, por ejemplo. */
    public static final int EMPTY = 2;
    /** No se pudo abrir: está dañado o tiene contraseña. */
    public static final int FAILED = 3;

    /** Con qué versión del lector se leyeron. */
    private static final String KEY_READER = "documentReader";

    private static final int SNIPPET = 160;
    private static final int SNIPPET_BEFORE = 30;
    private static final int NEAR = 2000;

    /** Lo que va entre dos páginas. */
    public static final char PAGE = '\f';

    public static final class Doc {
        public final String name;
        long size;
        long modified;
        /** SHA-256 de lo que trae el archivo; vacía si todavía no se calcula. */
        String hash = "";
        public int pages;
        public int state;
        /** Con {@link #PAGE} entre las páginas. */
        public String text = "";
        private String search;

        private Doc(String name) {
            this.name = name;
        }

        /** true si lo que se sabe es de este archivo y no de uno anterior. */
        private boolean isOf(File file) {
            return size == file.length() && modified == file.lastModified();
        }
    }

    private static DocumentsStore instance;

    public static DocumentsStore getInstance() {
        if (instance == null) {
            instance = new DocumentsStore();
            Note.documentTexts = instance;
        }
        return instance;
    }

    private final HashMap<String, Doc> docs = new HashMap<>();
    private final ArrayList<Runnable> waiting = new ArrayList<>();
    private boolean loading;
    private boolean loaded;

    private DocumentsStore() {
    }

    public void whenLoaded(Runnable action) {
        if (loaded) {
            action.run();
            return;
        }
        waiting.add(action);
        load();
    }

    /** null si todavía no se sabe nada de él. */
    public Doc getDoc(String fileName) {
        return docs.get(fileName);
    }

    @Override
    public String get(String fileName) {
        final Doc doc = docs.get(fileName);
        if (doc == null || doc.text.isEmpty() || !canRead()) {
            return null;
        }
        if (doc.search == null) {
            doc.search = Note.normalize(doc.text);
        }
        return doc.search;
    }

    /** true si ese archivo está en el teléfono y todavía no se lee. */
    public boolean needsReading(String fileName) {
        final Doc doc = docs.get(fileName);
        final File file = ScanFiles.get(fileName);
        return file != null && file.isFile() && file.length() > 0 && (doc == null || doc.state == WAITING || !doc.isOf(file));
    }

    /** false si la lectura de texto está apagada en este plan. */
    static boolean canRead() {
        return FeatureGate.isOpen(PlanCatalog.Feature.DOCUMENT_TEXT);
    }

    /** true si la nota lo lleva pero el archivo no está: se borró, o falta bajarlo de Google Drive. */
    public boolean isMissing(String fileName) {
        final File file = ScanFiles.get(fileName);
        return file == null || !file.isFile();
    }

    /** La huella del archivo, si ya se calculó y no ha cambiado desde entonces; null si hay que calcularla. */
    public String getHash(String fileName) {
        final Doc doc = docs.get(fileName);
        final File file = ScanFiles.get(fileName);
        return doc == null || doc.hash.isEmpty() || file != null && file.isFile() && !doc.isOf(file) ? null : doc.hash;
    }

    /** El documento que tiene esa huella, esté o no el archivo; null si ninguno. */
    public String findByHash(String hash) {
        for (Doc doc : docs.values()) {
            if (doc.hash.equals(hash)) {
                return doc.name;
            }
        }
        return null;
    }

    /**
     * El pedazo del texto en el que está la primera de las palabras que se buscan, en un solo renglón y con todas resaltadas; null si
     * no hay ninguna.
     *
     * @param color el de lo resaltado
     */
    CharSequence getSnippet(String fileName, String query, int color) {
        final String[] words = Note.words(query);
        final String search = words.length == 0 ? null : get(fileName);
        int near = -1;
        for (int i = 0; search != null && i < words.length && near < 0; i++) {
            near = search.indexOf(words[i]);
        }
        if (near < 0) {
            return null;
        }
        // en el texto sin acentos está casi en el mismo lugar: así no se recorre un documento largo con cada letra que se escribe
        final String all = docs.get(fileName).text;
        final String part = all.substring(Math.min(all.length(), Math.max(0, near - NEAR)), Math.min(all.length(), near + NEAR));
        final ArrayList<int[]> found = new TextSearch(part).find(words);
        if (found.isEmpty()) {
            return null;
        }
        final int start = Math.max(0, found.get(0)[0] - SNIPPET_BEFORE);
        final int end = Math.min(part.length(), start + SNIPPET);
        final SpannableStringBuilder text = new SpannableStringBuilder(start > 0 ? "…" : "");
        final int shift = text.length() - start;
        text.append(part.substring(start, end).replace('\n', ' ').replace(PAGE, ' '));
        for (int[] place : found) {
            if (place[1] <= end) {
                text.setSpan(new ForegroundColorSpan(color), place[0] + shift, place[1] + shift, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return text;
    }

    /** El texto para sacarlo de aquí: las páginas quedan separadas por un renglón vacío. */
    public static String toPlain(String text) {
        return text.replaceAll("\\s*" + PAGE + "\\s*", "\n\n").trim();
    }

    /** Cómo empieza, en un solo renglón; vacío si no se encontró texto. */
    String getStart(String fileName) {
        final Doc doc = docs.get(fileName);
        return doc == null || doc.state != READ || !canRead() ? "" : doc.text.substring(0, Math.min(doc.text.length(), SNIPPET)).replaceAll("\\s+", " ").trim();
    }

    /** Lo que se leyó. */
    public void setText(String fileName, long size, long modified, int pages, int state, String text) {
        final Doc doc = getOrCreate(fileName, size, modified);
        doc.pages = pages;
        doc.state = state;
        doc.text = text;
        doc.search = null;
        write(doc);
        NotesStore.getInstance().notifyChanged();
    }

    /** La huella de un archivo que está aquí, o de uno que falta bajar: entonces la fecha es 0. */
    public void setHash(String fileName, long size, long modified, String hash) {
        final Doc doc = getOrCreate(fileName, size, modified);
        doc.hash = hash;
        write(doc);
    }

    private Doc getOrCreate(String fileName, long size, long modified) {
        Doc doc = docs.get(fileName);
        if (doc == null || doc.size != size || doc.modified != modified) {
            // el mismo contenido recién bajado conserva lo que ya se sabía
            final String hash = doc != null && doc.size == size && doc.modified == 0 ? doc.hash : "";
            docs.put(fileName, doc = new Doc(fileName));
            doc.size = size;
            doc.modified = modified;
            doc.hash = hash;
        }
        return doc;
    }

    /** Cuánto pesa, esté o no en el teléfono; 0 si no se sabe. */
    public long getSize(String fileName) {
        final File file = ScanFiles.get(fileName);
        final Doc doc = docs.get(fileName);
        return file != null && file.isFile() ? file.length() : doc == null ? 0 : doc.size;
    }

    /** Le pone otro nombre al archivo. Devuelve el que le quedó, que cambia si ya había otro igual; null si no se pudo. */
    public String rename(String fileName, String newName) {
        final File file = ScanFiles.get(fileName);
        final File target = file == null || !file.isFile() ? null : ScanFiles.createNamed(newName);
        if (target == null || !file.renameTo(target)) {
            return null;
        }
        final Doc before = docs.remove(fileName);
        final Doc doc = new Doc(target.getName());
        doc.size = target.length();
        doc.modified = target.lastModified();
        if (before != null) {
            doc.hash = before.hash;
            doc.pages = before.pages;
            doc.state = before.state;
            doc.text = before.text;
        }
        docs.put(doc.name, doc);
        NotesDatabase.post(db -> db.delete("documents", "name = ?", new String[]{fileName}));
        write(doc);
        return doc.name;
    }

    /** Borra el archivo y lo que se sabía de él. */
    public void delete(String fileName) {
        docs.remove(fileName);
        NotesDatabase.post(db -> {
            db.delete("documents", "name = ?", new String[]{fileName});
            final File file = ScanFiles.get(fileName);
            if (file != null && file.exists() && !file.delete()) {
                FileLog.d("textgram: no se pudo borrar un escaneo");
            }
        });
    }

    private static void write(Doc doc) {
        final ContentValues values = new ContentValues();
        values.put("name", doc.name);
        values.put("size", doc.size);
        values.put("modified", doc.modified);
        values.put("hash", doc.hash);
        values.put("pages", doc.pages);
        values.put("state", doc.state);
        values.put("text", doc.text);
        NotesDatabase.post(db -> NotesDatabase.put(db, "documents", values));
    }

    private void load() {
        if (loaded || loading) {
            return;
        }
        loading = true;
        final ArrayList<Doc> stored = new ArrayList<>();
        final SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences("textgram", Context.MODE_PRIVATE);
        NotesDatabase.post(db -> {
            if (preferences.getInt(KEY_READER, 1) < TextReader.VERSION) { // se vuelve a leer, porque ahora queda mejor; mientras, sirve lo de antes
                db.execSQL("UPDATE documents SET state = " + WAITING + " WHERE state = " + READ);
                preferences.edit().putInt(KEY_READER, TextReader.VERSION).apply();
            }
            try (Cursor cursor = db.rawQuery("SELECT name, size, modified, hash, pages, state, text FROM documents", null)) {
                while (cursor.moveToNext()) {
                    final Doc doc = new Doc(cursor.getString(0));
                    doc.size = cursor.getLong(1);
                    doc.modified = cursor.getLong(2);
                    doc.hash = cursor.getString(3);
                    doc.pages = cursor.getInt(4);
                    doc.state = cursor.getInt(5);
                    doc.text = cursor.getString(6);
                    stored.add(doc);
                }
            }
        }, success -> {
            loading = false;
            loaded = true; // sin esto las notas se usan igual: todo se puede volver a calcular
            for (Doc doc : stored) {
                if (!docs.containsKey(doc.name)) {
                    docs.put(doc.name, doc);
                }
            }
            final ArrayList<Runnable> actions = new ArrayList<>(waiting);
            waiting.clear();
            for (Runnable action : actions) {
                action.run();
            }
            NotesStore.getInstance().notifyChanged();
            TextReader.update();
        });
    }
}
