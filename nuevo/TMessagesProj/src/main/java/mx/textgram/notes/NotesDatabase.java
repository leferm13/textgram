/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.SystemClock;
import android.provider.Settings;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.LaunchActivity;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * El archivo donde viven las notas, las tareas, las etiquetas y lo que se leyó en los documentos. Es aparte del de los chats: no
 * depende de la cuenta con la que se inició sesión. Todo se hace en una sola cola, así nunca se estorban dos cambios.
 */
public final class NotesDatabase extends SQLiteOpenHelper {

    public interface Work {
        void run(SQLiteDatabase db) throws Exception;
    }

    private static final DispatchQueue QUEUE = new DispatchQueue("textgramNotes");
    private static final String KEY_DEVICE = "deviceId";
    private static final String KEY_DEVICE_CHECK = "deviceCheck";
    /** Android no deja leer un renglón de más de 2 MB. De un texto que pese más que esto se leen aparte sus pedazos. */
    private static final int MAX_READ = 500_000;
    /** Cada cuánto se avisa que no se puede guardar: con cada letra se vuelve a intentar. */
    private static final long NOTICE_EVERY = 2 * 60 * 1000;

    /** Lo que no se pudo guardar. Solo se toca desde la cola. */
    private static final LinkedHashMap<String, Work> PENDING = new LinkedHashMap<>();

    private static volatile int failures;
    private static long nextNotice;
    private static NotesDatabase instance;
    private static String device;

    private NotesDatabase(Context context) {
        super(context, "textgram_notas.db", null, 1);
    }

    /** Hace el trabajo en su turno. Si falla, queda anotado y lo demás sigue. */
    public static void post(Work work) {
        post(work, null);
    }

    /** El resultado llega en el hilo principal. */
    public static void post(Work work, Utilities.Callback<Boolean> onDone) {
        QUEUE.postRunnable(() -> {
            final boolean ok = run(work);
            if (onDone != null) {
                AndroidUtilities.runOnUIThread(() -> onDone.run(ok));
            }
        });
    }

    /**
     * Un cambio de la persona, que no se puede perder. Si no se guarda, casi siempre porque el teléfono está lleno, se le avisa y se
     * vuelve a intentar después del siguiente cambio que sí se guarde.
     *
     * @param what de qué renglón es: un cambio más nuevo toma el lugar del que no se pudo guardar
     */
    public static void save(String what, Work work) {
        QUEUE.postRunnable(() -> {
            if (run(work)) {
                PENDING.remove(what);
                savePending();
            } else {
                PENDING.put(what, work);
                AndroidUtilities.runOnUIThread(NotesDatabase::showFailure);
            }
        });
    }

    /** Pone un renglón o, si no trae valores, lo borra. */
    public static void save(String table, String id, ContentValues values) {
        save(table + " " + id, db -> {
            if (values == null) {
                db.delete(table, "id = ?", new String[]{id});
            } else {
                put(db, table, values);
            }
        });
    }

    /** Al regresar a la app o a las notas: la persona pudo haber hecho espacio. */
    public static void retry() {
        QUEUE.postRunnable(NotesDatabase::savePending);
    }

    private static void savePending() {
        for (Iterator<Work> i = PENDING.values().iterator(); i.hasNext(); i.remove()) {
            if (!run(i.next())) {
                return;
            }
        }
    }

    private static void showFailure() {
        final LaunchActivity activity = LaunchActivity.instance;
        final long now = SystemClock.elapsedRealtime();
        if (activity != null && !ApplicationLoader.mainInterfacePaused && now >= nextNotice) {
            nextNotice = now + NOTICE_EVERY;
            NotesBackupUi.showError(activity, R.string.TextGramSaveFailedTitle, R.string.TextGramSaveFailedText);
        }
    }

    /** Cuando termine lo que ya se pidió. */
    public static void afterAll(Runnable action) {
        QUEUE.postRunnable(action);
    }

    /** Todo o nada: si falla a la mitad no queda un cambio a medias. */
    private static boolean run(Work work) {
        try {
            if (instance == null) {
                instance = new NotesDatabase(ApplicationLoader.applicationContext);
            }
            final SQLiteDatabase db = instance.getWritableDatabase();
            db.beginTransaction();
            try {
                work.run(db);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            return true;
        } catch (Exception e) {
            failures++;
            FileLog.e(e);
            return false;
        }
    }

    /** Cuántos trabajos no se pudieron guardar desde que se abrió la app. */
    public static int getFailures() {
        return failures;
    }

    public static void put(SQLiteDatabase db, String table, ContentValues values) {
        db.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Para pedir una columna que puede traer un texto enorme: entonces llega vacía (null) y se lee con {@link #getText}. */
    public static String text(String column) {
        return "CASE WHEN length(CAST(" + column + " AS BLOB)) <= " + MAX_READ + " THEN " + column + " END";
    }

    /** Lo que trae una columna que se pidió con {@link #text}. El id va en la columna 0. */
    public static String getText(SQLiteDatabase db, Cursor row, int index, String table, String column) {
        if (!row.isNull(index)) {
            return row.getString(index);
        }
        final ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (int from = 1, read = MAX_READ; read == MAX_READ; from += read) {
            try (Cursor part = db.rawQuery("SELECT substr(CAST(" + column + " AS BLOB), " + from + ", " + MAX_READ + ") FROM " + table + " WHERE id = " + row.getLong(0), null)) {
                final byte[] bytes = part.moveToFirst() ? part.getBlob(0) : null;
                read = bytes == null ? 0 : bytes.length;
                all.write(bytes == null ? new byte[0] : bytes, 0, read);
            }
        }
        return new String(all.toByteArray(), StandardCharsets.UTF_8);
    }

    /** Cómo conocen los demás teléfonos cada nota o tarea, por su id. */
    public static void putBases(SQLiteDatabase db, String table, Map<Long, String> bases) {
        for (Map.Entry<Long, String> row : bases.entrySet()) {
            final ContentValues values = new ContentValues();
            values.put("base", row.getValue());
            db.update(table, values, "id = ?", new String[]{String.valueOf(row.getKey())});
        }
    }

    /**
     * El nombre con el que este teléfono cuenta sus cambios (ver {@link Version}): ocho letras al azar. Si alguien copia los datos de
     * la app a otro teléfono, ahí se cambia solo; con el mismo en los dos, los cambios de uno taparían los del otro.
     */
    public static synchronized String getDevice() {
        if (device == null) {
            final Context context = ApplicationLoader.applicationContext;
            final SharedPreferences preferences = context.getSharedPreferences("textgram", Context.MODE_PRIVATE);
            final String android = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID);
            final String check = String.format(Locale.US, "%08x", (KEY_DEVICE + android).hashCode());
            device = preferences.getString(KEY_DEVICE, "");
            if (device.isEmpty() || !check.equals(preferences.getString(KEY_DEVICE_CHECK, ""))) {
                device = String.format(Locale.US, "%08x", new SecureRandom().nextInt());
                preferences.edit().putString(KEY_DEVICE, device).putString(KEY_DEVICE_CHECK, check).apply();
            }
        }
        return device;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE notes(" +
            "id INTEGER PRIMARY KEY, " +
            "title TEXT NOT NULL, " +
            "body TEXT NOT NULL, " +
            "scans TEXT NOT NULL DEFAULT '', " +
            "pinned INTEGER NOT NULL DEFAULT 0, " +
            "created INTEGER NOT NULL, " +
            "updated INTEGER NOT NULL)");
    }

    /**
     * Lo que se fue agregando después de la primera versión de la app. Se pone sin cambiar el número de versión del archivo: así, si
     * alguien vuelve a instalar una app anterior, todavía puede abrir sus notas.
     */
    @Override
    public void onOpen(SQLiteDatabase db) {
        addColumns(db, "notes",
            "origin TEXT NOT NULL DEFAULT ''",
            "labels TEXT NOT NULL DEFAULT ''",
            "archived INTEGER NOT NULL DEFAULT 0",
            "version TEXT NOT NULL DEFAULT ''",
            "base TEXT NOT NULL DEFAULT ''");
        db.execSQL("CREATE TABLE IF NOT EXISTS tasks(" +
            "id INTEGER PRIMARY KEY, " +
            "title TEXT NOT NULL, " +
            "body TEXT NOT NULL, " +
            "due INTEGER NOT NULL DEFAULT 0, " +
            "repeat INTEGER NOT NULL DEFAULT 0, " +
            "done INTEGER NOT NULL DEFAULT 0, " +
            "labels TEXT NOT NULL DEFAULT '', " +
            "origin TEXT NOT NULL DEFAULT '', " +
            "created INTEGER NOT NULL, " +
            "updated INTEGER NOT NULL, " +
            "noticed INTEGER NOT NULL DEFAULT 0, " +
            "later INTEGER NOT NULL DEFAULT 0, " +
            "version TEXT NOT NULL DEFAULT '', " +
            "base TEXT NOT NULL DEFAULT '')");
        db.execSQL("CREATE TABLE IF NOT EXISTS labels(" +
            "id TEXT PRIMARY KEY, " +
            "name TEXT NOT NULL, " +
            "color INTEGER NOT NULL DEFAULT 0, " +
            "place INTEGER NOT NULL DEFAULT 0, " +
            "version TEXT NOT NULL DEFAULT '')");
        // lo que se borró, para que la sincronización lo borre también en los demás teléfonos en vez de traerlo de vuelta
        db.execSQL("CREATE TABLE IF NOT EXISTS gone(" +
            "kind TEXT NOT NULL, " +
            "id TEXT NOT NULL, " +
            "version TEXT NOT NULL, " +
            "PRIMARY KEY(kind, id))");
        // lo que se sabe de cada PDF: se puede volver a calcular
        db.execSQL("CREATE TABLE IF NOT EXISTS documents(" +
            "name TEXT PRIMARY KEY, " +
            "size INTEGER NOT NULL DEFAULT 0, " +
            "modified INTEGER NOT NULL DEFAULT 0, " +
            "hash TEXT NOT NULL DEFAULT '', " +
            "pages INTEGER NOT NULL DEFAULT 0, " +
            "state INTEGER NOT NULL DEFAULT 0, " +
            "text TEXT NOT NULL DEFAULT '')");
    }

    private static void addColumns(SQLiteDatabase db, String table, String... columns) {
        final HashSet<String> existing = new HashSet<>();
        try (Cursor cursor = db.rawQuery("SELECT * FROM " + table + " LIMIT 0", null)) {
            for (String name : cursor.getColumnNames()) {
                existing.add(name);
            }
        }
        for (String column : columns) {
            if (!existing.contains(column.substring(0, column.indexOf(' ')))) {
                db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column);
            }
        }
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // versión 1: todavía no hay formatos anteriores que convertir
    }
}
