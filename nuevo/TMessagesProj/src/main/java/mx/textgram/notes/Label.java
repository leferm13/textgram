/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import java.util.ArrayList;
import java.util.List;

/**
 * Una etiqueta para ordenar notas y tareas. La identifica su nombre, sin contar mayúsculas ni acentos: así, si se crea la misma en dos
 * teléfonos, al sincronizar sigue siendo una. Sin dependencias de Android, para poder probarla sola.
 */
public final class Label {

    public static final int MAX_NAME = 40;
    /** Del 0 al 7, en el orden en que se ofrecen. El color exacto depende del tema (ver LabelsView). */
    public static final int COLORS = 8;

    public String name;
    public int color;
    /** Su lugar en la lista. */
    public int place;
    public Version version = Version.NONE;

    public Label(String name, int color, int place) {
        this.name = clean(name);
        this.color = Math.floorMod(color, COLORS);
        this.place = place;
    }

    public Label copy() {
        final Label copy = new Label(name, color, place);
        copy.version = version;
        return copy;
    }

    public String getKey() {
        return key(name);
    }

    /** El nombre en un solo renglón, sin espacios de más. Vacío si no queda nada que se pueda leer. */
    public static String clean(String name) {
        final String text = name == null ? "" : name.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
        if (text.length() <= MAX_NAME) {
            return text;
        }
        // sin partir un emoji a la mitad
        final int end = Character.isHighSurrogate(text.charAt(MAX_NAME - 1)) ? MAX_NAME - 1 : MAX_NAME;
        return text.substring(0, end).trim();
    }

    /** Lo que dos nombres iguales tienen en común. */
    public static String key(String name) {
        return Note.normalize(clean(name));
    }

    /* Las de una nota van en una sola columna, una por renglón */

    public static String encode(List<String> names) {
        final StringBuilder text = new StringBuilder();
        for (String name : names) {
            text.append(text.length() == 0 ? "" : "\n").append(name);
        }
        return text.toString();
    }

    public static ArrayList<String> decode(String value) {
        final ArrayList<String> names = new ArrayList<>();
        if (value != null && !value.isEmpty()) {
            for (String name : value.split("\n")) {
                add(names, name);
            }
        }
        return names;
    }

    /** Agrega el nombre si no estaba. Devuelve true si cambió la lista. */
    public static boolean add(List<String> names, String name) {
        final String cleaned = clean(name);
        if (cleaned.isEmpty() || indexOf(names, cleaned) >= 0) {
            return false;
        }
        names.add(cleaned);
        return true;
    }

    public static boolean remove(List<String> names, String name) {
        final int index = indexOf(names, name);
        if (index >= 0) {
            names.remove(index);
        }
        return index >= 0;
    }

    public static boolean contains(List<String> names, String name) {
        return indexOf(names, name) >= 0;
    }

    private static int indexOf(List<String> names, String name) {
        final String key = key(name);
        for (int i = 0; i < names.size(); i++) {
            if (key(names.get(i)).equals(key)) {
                return i;
            }
        }
        return -1;
    }
}
