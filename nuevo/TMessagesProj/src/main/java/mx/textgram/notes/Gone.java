/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.HashMap;

/** Lo que se borró, con todos los cambios que se conocían de ello. Solo se toca desde el hilo principal. */
public final class Gone {

    /** Por tipo (ver {@link ItemJson}) y por id: la versión con la que se borró. */
    private static final HashMap<String, HashMap<String, Version>> ALL = new HashMap<>();

    private Gone() {
    }

    /** La carga cada almacén junto con lo suyo. */
    public static void load(SQLiteDatabase db, String kind, HashMap<String, Version> target) {
        try (Cursor cursor = db.rawQuery("SELECT id, version FROM gone WHERE kind = ?", new String[]{kind})) {
            while (cursor.moveToNext()) {
                target.put(cursor.getString(0), Version.parse(cursor.getString(1)));
            }
        }
    }

    public static void loaded(String kind, HashMap<String, Version> versions) {
        get(kind).putAll(versions);
    }

    public static HashMap<String, Version> get(String kind) {
        HashMap<String, Version> versions = ALL.get(kind);
        if (versions == null) {
            ALL.put(kind, versions = new HashMap<>());
        }
        return versions;
    }

    /** Lo anota como borrado, con la versión que sigue de la que tenía. */
    public static void add(String kind, String id, Version version) {
        put(kind, id, version.next(NotesDatabase.getDevice(), System.currentTimeMillis()));
    }

    /** Lo anota como borrado, tal como llegó de otro teléfono. */
    public static void put(String kind, String id, Version version) {
        get(kind).put(id, version);
        final ContentValues values = new ContentValues();
        values.put("kind", kind);
        values.put("id", id);
        values.put("version", version.toString());
        NotesDatabase.save("gone " + kind + " " + id, db -> NotesDatabase.put(db, "gone", values));
    }

    /** Volvió a existir. Devuelve la versión con la que se había borrado, o NONE si no se había borrado. */
    public static Version remove(String kind, String id) {
        final Version version = get(kind).remove(id);
        if (version == null) {
            return Version.NONE;
        }
        NotesDatabase.save("gone " + kind + " " + id, db -> db.delete("gone", "kind = ? AND id = ?", new String[]{kind, id}));
        return version;
    }
}
