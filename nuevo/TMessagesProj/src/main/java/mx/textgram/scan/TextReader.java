/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.scan;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import mx.textgram.notes.DocumentsStore;
import mx.textgram.notes.Note;
import mx.textgram.notes.NotesStore;
import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;

/**
 * Lee el texto de los documentos de las notas, uno por uno y sin que la persona lo pida, para poder buscar en ellos.
 *
 * Lo hace el lector de Google (ML Kit) dentro del teléfono, sin internet: ni la hoja ni lo que dice salen de aquí.
 */
public final class TextReader {

    /** Sube cuando cambia cómo se lee, para volver a leer los documentos que ya había. */
    public static final int VERSION = 2;

    /** Con cuántos puntos de ancho se dibuja cada hoja: de los que se probaron, con este hubo menos letras equivocadas. */
    private static final int PAGE_WIDTH = 2300;
    private static final int MAX_PIXELS = 9_000_000;
    /** De un libro entero se lee el principio: cada página tarda entre medio segundo y dos. */
    private static final int MAX_PAGES = 150;
    /** Letras: unas cien páginas. Lo que se leyó de todos los documentos está en la memoria, para buscar mientras se escribe. */
    private static final int MAX_TEXT = 300_000;

    private static final DispatchQueue QUEUE = new DispatchQueue("feragaReader", true, android.os.Process.THREAD_PRIORITY_BACKGROUND);

    private static boolean reading;
    /** El que se está leyendo aparte porque la persona lo espera. */
    private static String urgent;

    private TextReader() {
    }

    private static final class Result {
        int pages;
        int state = DocumentsStore.FAILED;
        String text = "";
    }

    public static boolean isReading() {
        return reading;
    }

    /** Sigue con el primero que falte, si no está ya en uno. Se puede llamar cuantas veces sea. */
    public static void update() {
        if (reading || !FeatureGate.isOpen(PlanCatalog.Feature.DOCUMENT_TEXT) || !NotesStore.getInstance().isLoaded()) {
            return;
        }
        final DocumentsStore store = DocumentsStore.getInstance();
        store.whenLoaded(() -> {
            final String name = reading ? null : findNext(store);
            final File file = name == null ? null : ScanFiles.get(name);
            if (file == null) {
                return;
            }
            reading = true;
            final long size = file.length();
            final long modified = file.lastModified();
            QUEUE.postRunnable(() -> {
                final Place place = new Place(name);
                final Result result = read(file, place);
                place.leave();
                AndroidUtilities.runOnUIThread(() -> {
                    reading = false;
                    if (NotesStore.getInstance().getByScan(name) != null) { // pudo borrarse mientras se leía
                        store.setText(name, size, modified, result.pages, result.state, result.text);
                    }
                    update();
                });
            });
        });
    }

    /**
     * Lee uno en este momento, sin esperar a los demás: el que se acaba de escanear para sacarle el texto.
     *
     * @param onRead recibe el texto en el hilo principal; vacío si no tiene o no se pudo leer
     */
    static void readNow(File file, Utilities.Callback<String> onRead) {
        final String name = file.getName();
        final long size = file.length();
        final long modified = file.lastModified();
        urgent = name;
        new Thread(() -> {
            final Result result = read(file, null);
            AndroidUtilities.runOnUIThread(() -> {
                urgent = null;
                DocumentsStore.getInstance().setText(name, size, modified, result.pages, result.state, result.text); // así no se lee otra vez
                onRead.run(DocumentsStore.toPlain(result.text));
            });
        }, "feragaReadNow").start();
    }

    /** Primero los de las notas más nuevas. */
    private static String findNext(DocumentsStore store) {
        final ArrayList<Note> notes = NotesStore.getInstance().snapshot();
        Note.sort(notes);
        for (Note note : notes) {
            for (Note.Scan scan : note.scans) {
                if (!scan.fileName.equals(urgent) && store.needsReading(scan.fileName)) {
                    return scan.fileName;
                }
            }
        }
        return null;
    }

    /**
     * En qué hoja va. Un archivo dañado puede cerrar la app entera sin que haya cómo evitarlo, y como los documentos se leen solos, la
     * cerraría cada vez que se abre: si ya se cerró dos veces en la misma hoja, ese documento se queda sin leer.
     */
    private static final class Place {
        private static final String KEY = "documentPlace";
        private static final String KEY_TIMES = "documentPlaceTimes";
        private static final int MAX_TIMES = 2;

        private final SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences("textgram", Context.MODE_PRIVATE);
        private final String name;
        /** Lo que quedó anotado porque la app se cerró a la mitad, y cuántas veces ha pasado ahí. */
        private final String closed = preferences.getString(KEY, null);
        private final int times = preferences.getInt(KEY_TIMES, 0);

        Place(String name) {
            this.name = name;
        }

        /** Antes de cada hoja; la 0 es abrir el archivo. */
        @SuppressLint("ApplySharedPref")
        void enter(int page) throws IOException {
            final String place = name + '/' + page;
            final int before = place.equals(closed) ? times : 0;
            if (before >= MAX_TIMES) {
                throw new IOException("la app ya se cerró " + before + " veces en la hoja " + page);
            }
            preferences.edit().putString(KEY, place).putInt(KEY_TIMES, before + 1).commit(); // tiene que estar escrito antes de seguir
        }

        void leave() {
            preferences.edit().remove(KEY).remove(KEY_TIMES).apply();
        }
    }

    /** @param place null si la persona lo pidió: entonces no se repite solo */
    private static Result read(File file, Place place) {
        final long start = SystemClock.elapsedRealtime();
        final Result result = new Result();
        try {
            readPages(file, place, result);
        } catch (Throwable e) { // un PDF que llegó de un chat puede estar dañado, tener contraseña o no caber en la memoria
            result.state = DocumentsStore.FAILED;
            result.text = "";
            FileLog.e(e);
        }
        FileLog.d("textgram: " + result.pages + " páginas leídas en " + (SystemClock.elapsedRealtime() - start) + " ms");
        return result;
    }

    private static void readPages(File file, Place place, Result result) throws Exception {
        if (place != null) {
            place.enter(0);
        }
        final StringBuilder all = new StringBuilder();
        try (ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(descriptor);
             TextRecognizer recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)) {
            result.pages = renderer.getPageCount();
            boolean any = false;
            for (int i = 0; i < Math.min(result.pages, MAX_PAGES) && all.length() < MAX_TEXT; i++) {
                if (place != null) {
                    place.enter(i + 1);
                }
                final Bitmap bitmap;
                try (PdfRenderer.Page page = renderer.openPage(i)) {
                    bitmap = render(page);
                }
                final Text found;
                try {
                    found = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 2, TimeUnit.MINUTES);
                } finally {
                    bitmap.recycle();
                }
                final String text = PageText.compose(getLines(found));
                any |= !text.isEmpty();
                all.append(i > 0 ? String.valueOf(DocumentsStore.PAGE) : "").append(text);
            }
            result.state = any ? DocumentsStore.READ : DocumentsStore.EMPTY;
            result.text = any ? all.toString() : "";
        }
    }

    /** Los renglones que encontró, con su lugar en la hoja. */
    private static ArrayList<PageText.Line> getLines(Text found) {
        final ArrayList<PageText.Line> lines = new ArrayList<>();
        final List<Text.TextBlock> blocks = found.getTextBlocks();
        for (int i = 0; i < blocks.size(); i++) {
            for (Text.Line line : blocks.get(i).getLines()) {
                final String text = line.getText().trim();
                final Rect box = line.getBoundingBox();
                if (text.isEmpty() || box == null) {
                    continue;
                }
                final Rect first = line.getElements().isEmpty() ? null : line.getElements().get(0).getBoundingBox();
                lines.add(new PageText.Line(text, box.left, box.top, box.right, box.bottom, first == null ? box.width() : first.width(), i));
            }
        }
        return lines;
    }

    private static Bitmap render(PdfRenderer.Page page) {
        float scale = (float) PAGE_WIDTH / Math.min(page.getWidth(), page.getHeight());
        final float pixels = page.getWidth() * scale * page.getHeight() * scale;
        if (pixels > MAX_PIXELS) {
            scale *= (float) Math.sqrt(MAX_PIXELS / pixels);
        }
        final Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(page.getWidth() * scale)), Math.max(1, Math.round(page.getHeight() * scale)), Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.WHITE); // las páginas no traen fondo
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
        return bitmap;
    }
}
