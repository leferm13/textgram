/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.tasks;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

import mx.textgram.notes.Label;
import mx.textgram.notes.Note;
import mx.textgram.notes.Version;

/** Una tarea: qué hay que hacer, para cuándo y, si salió de un mensaje, de cuál. Sin dependencias de Android, para poder probarla sola. */
public class Task {

    /* Cada cuánto se repite. En las de cada mes, los bits de arriba guardan el día: así la del 31 no se queda en 28 después de febrero */
    public static final int REPEAT_NEVER = 0;
    public static final int REPEAT_DAY = 1;
    public static final int REPEAT_WORKDAYS = 2;
    public static final int REPEAT_WEEK = 3;
    public static final int REPEAT_MONTH = 4;
    public static final int REPEAT_YEAR = 5;
    private static final int REPEATS = 6;

    /** Los grupos de la lista, de arriba a abajo. */
    public enum Group {
        LATE,
        TODAY,
        TOMORROW,
        LATER,
        NO_DATE,
        DONE
    }

    private static final int MAX_TITLE = 120;

    public long id;
    public String title = "";
    public String body = "";
    /** Para cuándo es, en milisegundos; 0 si no tiene fecha. */
    public long due;
    private int repeat;
    /** Cuándo se hizo; 0 si está pendiente. */
    public long done;
    public long created;
    /** Cuándo cambió por última vez, sin contar las etiquetas. */
    public long updated;
    public final ArrayList<String> labels = new ArrayList<>();
    private Note.Origin origin;

    public Version version = Version.NONE;
    /** Como en las notas: cómo era la última vez que también la tenían así los demás teléfonos. */
    public String base = "";
    /* Lo de los avisos es de cada teléfono: no se copia ni se sincroniza */
    /** La fecha de la que ya se avisó. */
    public long noticed;
    /** Cuándo hay que volver a avisar, si la persona pidió que se le recordara más tarde; 0 si no. */
    public long later;

    private String searchText;

    public boolean isEmpty() {
        return title.trim().isEmpty() && body.trim().isEmpty();
    }

    public Task copy() {
        final Task copy = new Task();
        copy.id = id;
        copy.set(this);
        copy.noticed = noticed;
        copy.later = later;
        return copy;
    }

    /** Pone aquí todo lo de la otra, menos su id y lo de los avisos. */
    public void set(Task other) {
        title = other.title;
        body = other.body;
        due = other.due;
        repeat = other.repeat;
        done = other.done;
        created = other.created;
        updated = other.updated;
        origin = other.origin;
        version = other.version;
        base = other.base;
        if (other != this) {
            labels.clear();
            labels.addAll(other.labels);
        }
        searchText = null;
    }

    public Note.Origin getOrigin() {
        return origin;
    }

    public void setOrigin(Note.Origin newOrigin) {
        origin = newOrigin;
        searchText = null;
    }

    /** Cambia lo escrito. Devuelve false si quedó igual. */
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

    public boolean setLabel(String name, boolean on) {
        final boolean changed = on ? Label.add(labels, name) : Label.remove(labels, name);
        if (changed) {
            searchText = null;
        }
        return changed;
    }

    /** Lo que se ve en la lista: el título o, si no hay, el primer renglón de los detalles. */
    public String getListTitle() {
        final String t = Note.oneLine(title);
        return t.isEmpty() ? Note.oneLine(body.trim().split("\n", 2)[0]) : t;
    }

    /** Parte un texto largo: el primer renglón es lo que hay que hacer y lo demás son los detalles. */
    public void setText(String text) {
        final String all = text == null ? "" : text.trim();
        final int end = all.indexOf('\n');
        final String first = (end < 0 ? all : all.substring(0, end)).trim();
        if (first.length() <= MAX_TITLE) {
            setContent(first, end < 0 ? "" : all.substring(end).trim());
            return;
        }
        int cut = first.lastIndexOf(' ', MAX_TITLE);
        if (cut < MAX_TITLE / 2) {
            cut = Character.isHighSurrogate(first.charAt(MAX_TITLE - 1)) ? MAX_TITLE - 1 : MAX_TITLE; // una sola palabra enorme, como un enlace
        }
        setContent(first.substring(0, cut).trim() + "…", all); // el texto completo queda en los detalles
    }

    public boolean matches(String query) {
        if (searchText == null) {
            searchText = Note.normalize(title + "\n" + body + "\n" + Label.encode(labels) + (origin == null ? "" : "\n" + origin.name));
        }
        for (String word : Note.words(query)) {
            if (!searchText.contains(word)) {
                return false;
            }
        }
        return true;
    }

    /* Fechas */

    public int getRepeat() {
        return repeat & 0xFF;
    }

    /** El número como se guarda, con el día del mes si hace falta. */
    public int getRepeatCode() {
        return repeat;
    }

    public void setRepeatCode(int code) {
        repeat = code < 0 || (code & 0xFF) >= REPEATS || (code >> 8) > 31 ? REPEAT_NEVER : code;
    }

    /** Pone la fecha y cada cuánto se repite. Sin fecha no hay qué repetir. */
    public void setDue(long newDue, int newRepeat) {
        due = Math.max(0, newDue);
        repeat = due == 0 ? REPEAT_NEVER : newRepeat & 0xFF;
        if (repeat == REPEAT_MONTH) {
            repeat |= calendar(due).get(Calendar.DAY_OF_MONTH) << 8;
        }
    }

    /** Cuándo toca avisar; 0 si no hay de qué, o si ya se avisó. */
    public long getNoticeTime() {
        return done > 0 || due <= 0 ? 0 : noticed != due ? due : later;
    }

    public Group getGroup(long now) {
        if (done > 0) {
            return Group.DONE;
        }
        if (due <= 0) {
            return Group.NO_DATE;
        }
        if (due < now) {
            return Group.LATE;
        }
        final Calendar day = calendar(now);
        startOfDay(day);
        day.add(Calendar.DAY_OF_YEAR, 1);
        if (due < day.getTimeInMillis()) {
            return Group.TODAY;
        }
        day.add(Calendar.DAY_OF_YEAR, 1);
        return due < day.getTimeInMillis() ? Group.TOMORROW : Group.LATER;
    }

    /**
     * La marca como hecha o la regresa a pendientes. Si se repite no queda como hecha: pasa a la siguiente fecha.
     *
     * @return true si pasó a otra fecha
     */
    public boolean setDone(boolean value, long now) {
        if (value && getRepeat() != REPEAT_NEVER && due > 0) {
            due = getNext(now);
            return true;
        }
        done = value ? now : 0;
        return false;
    }

    /** La siguiente vez que toca, después de la que tiene puesta y de este momento. */
    public long getNext(long now) {
        final Calendar date = calendar(due);
        final int dayOfMonth = repeat >> 8;
        final long after = Math.max(due, now);
        // de golpe hasta cerca de hoy, por si la tarea llevaba años sin abrirse
        final long days = Math.max(0, (now - due) / (24 * 60 * 60 * 1000L) - 2);
        switch (getRepeat()) {
            case REPEAT_DAY:
            case REPEAT_WORKDAYS:
                date.add(Calendar.DAY_OF_YEAR, (int) days);
                break;
            case REPEAT_WEEK:
                date.add(Calendar.DAY_OF_YEAR, (int) (days / 7 * 7));
                break;
            default:
                break;
        }
        while (date.getTimeInMillis() <= after) {
            switch (getRepeat()) {
                case REPEAT_DAY:
                    date.add(Calendar.DAY_OF_YEAR, 1);
                    break;
                case REPEAT_WORKDAYS:
                    do {
                        date.add(Calendar.DAY_OF_YEAR, 1);
                    } while (isWeekend(date));
                    break;
                case REPEAT_WEEK:
                    date.add(Calendar.DAY_OF_YEAR, 7);
                    break;
                case REPEAT_MONTH:
                    date.set(Calendar.DAY_OF_MONTH, 1);
                    date.add(Calendar.MONTH, 1);
                    date.set(Calendar.DAY_OF_MONTH, Math.min(Math.max(1, dayOfMonth), date.getActualMaximum(Calendar.DAY_OF_MONTH)));
                    break;
                case REPEAT_YEAR:
                    date.add(Calendar.YEAR, 1);
                    break;
                default:
                    return due;
            }
        }
        return date.getTimeInMillis();
    }

    private static boolean isWeekend(Calendar date) {
        final int day = date.get(Calendar.DAY_OF_WEEK);
        return day == Calendar.SATURDAY || day == Calendar.SUNDAY;
    }

    /** A esa hora, tantos días después de hoy. */
    public static long at(long now, int days, int hour) {
        final Calendar date = calendar(now);
        startOfDay(date);
        date.add(Calendar.DAY_OF_YEAR, days);
        date.set(Calendar.HOUR_OF_DAY, hour);
        return date.getTimeInMillis();
    }

    /** Cuántos días faltan para el siguiente lunes; 7 si hoy es lunes. */
    public static int daysToMonday(long now) {
        final int day = calendar(now).get(Calendar.DAY_OF_WEEK);
        return Math.floorMod(Calendar.MONDAY - day - 1, 7) + 1;
    }

    private static Calendar calendar(long time) {
        final Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(time);
        return calendar;
    }

    private static void startOfDay(Calendar date) {
        date.set(Calendar.HOUR_OF_DAY, 0);
        date.set(Calendar.MINUTE, 0);
        date.set(Calendar.SECOND, 0);
        date.set(Calendar.MILLISECOND, 0);
    }

    /** Las pendientes por fecha, con las que no tienen al final y las más nuevas primero; luego las hechas, de la última a la primera. */
    public static void sort(List<Task> tasks) {
        Collections.sort(tasks, (a, b) -> {
            if (a.done > 0 != b.done > 0) {
                return a.done > 0 ? 1 : -1;
            }
            if (a.done != b.done) {
                return a.done > b.done ? -1 : 1;
            }
            if (a.due != b.due) {
                return a.due == 0 ? 1 : b.due == 0 ? -1 : Long.compare(a.due, b.due);
            }
            return a.created != b.created ? Long.compare(b.created, a.created) : Long.compare(b.id, a.id);
        });
    }
}
