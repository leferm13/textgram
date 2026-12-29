/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.cloud;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import mx.textgram.notes.ItemJson;
import mx.textgram.notes.Label;
import mx.textgram.notes.Note;
import mx.textgram.notes.Version;
import mx.textgram.tasks.Task;

/**
 * Junta lo de otros teléfonos con lo de este y dice qué hay que cambiar aquí. No guarda nada ni usa la red. Sin dependencias de
 * Android, para poder probarlo solo.
 *
 * Si algo cambió en un solo lado, gana ese cambio. Si cambió en los dos, se juntan los datos que no se estorban, comparando con la
 * última copia que tenían en común. Cuando los dos reescribieron el mismo texto, se queda el más nuevo y el otro se guarda en una nota
 * aparte: nunca se pierde lo que alguien escribió.
 */
final class Merge {

    /** Los nombres de los documentos en este teléfono: el mismo PDF puede llamarse distinto en cada uno. */
    interface Files {
        /** El que ya trae eso; null si no hay ninguno. */
        String find(String hash);

        /** Un nombre que nadie use, lo más parecido al que pide. */
        String reserve(String wanted, Snapshot.Doc doc);
    }

    private static final int MAX_BASE = 200_000;

    /** Lo de este teléfono. Al terminar es lo de todos junto. */
    final Snapshot local;
    private final Files files;
    static final String SEPARATOR = " · ";

    private final String otherVersion;
    private final String device;
    private final long now;

    /* Lo que hay que poner en este teléfono */
    final LinkedHashMap<Long, Note> notes = new LinkedHashMap<>();
    final LinkedHashMap<Long, Task> tasks = new LinkedHashMap<>();
    final LinkedHashMap<String, Label> labels = new LinkedHashMap<>();
    /* Lo que hay que borrar, o anotar como borrado, con su versión */
    final HashMap<Long, Version> goneNotes = new HashMap<>();
    final HashMap<Long, Version> goneTasks = new HashMap<>();
    final HashMap<String, Version> goneLabels = new HashMap<>();
    /* La última copia en común de cada una */
    final HashMap<Long, String> noteBases = new HashMap<>();
    final HashMap<Long, String> taskBases = new HashMap<>();

    private final HashMap<Long, Note> localNotes = new HashMap<>();
    private final HashMap<Long, Task> localTasks = new HashMap<>();
    private final HashMap<String, Label> localLabels = new HashMap<>();

    /**
     * @param otherVersion lo que se agrega al título de la nota aparte
     * @param device       ver NotesDatabase.getDevice
     */
    Merge(Snapshot local, Files files, String otherVersion, String device, long now) {
        this.local = local;
        this.files = files;
        this.otherVersion = otherVersion;
        this.device = device;
        this.now = now;
        for (Note note : local.notes) {
            localNotes.put(note.id, note);
        }
        for (Task task : local.tasks) {
            localTasks.put(task.id, task);
        }
        for (Label label : local.labels) {
            localLabels.put(label.getKey(), label);
        }
    }

    /** Junta lo de otro teléfono. Se puede llamar una vez por cada uno. */
    void add(Snapshot remote) throws JSONException {
        addLabels(remote);
        addNotes(remote);
        addTasks(remote);
        local.notes.clear();
        local.notes.addAll(localNotes.values());
        local.tasks.clear();
        local.tasks.addAll(localTasks.values());
        local.labels.clear();
        local.labels.addAll(localLabels.values());
    }

    /* Notas */

    private void addNotes(Snapshot remote) throws JSONException {
        final HashMap<String, Version> gone = local.gone.get(ItemJson.NOTE);
        for (Note original : remote.notes) {
            final Note theirs = withLocalNames(original, remote);
            final Note mine = localNotes.get(theirs.id);
            if (mine == null) {
                if (survives(theirs.version, gone.get(String.valueOf(theirs.id)))) {
                    theirs.version = afterGone(theirs.version, gone.get(String.valueOf(theirs.id)));
                    put(theirs, original, remote);
                }
                continue;
            }
            switch (theirs.version.compare(mine.version)) {
                case SAME:
                case OLDER:
                    setBase(mine, original, remote);
                    break;
                case NEWER:
                    put(theirs, original, remote);
                    break;
                case APART:
                    put(join(mine, theirs), original, remote);
                    break;
            }
        }
        for (Map.Entry<String, Version> entry : remote.gone.get(ItemJson.NOTE).entrySet()) {
            final long id = parseId(entry.getKey());
            final Note mine = localNotes.get(id);
            if (id <= 0 || mine == null && !addGone(gone, entry.getKey(), entry.getValue())) {
                continue;
            }
            if (mine != null) {
                final Version.Order order = entry.getValue().compare(mine.version);
                if (order == Version.Order.OLDER) {
                    continue;
                }
                if (order == Version.Order.APART) { // aquí se cambió sin saber que allá se había borrado: se queda
                    final Note kept = mine.copy();
                    kept.version = mine.version.join(entry.getValue()).next(device, now);
                    localNotes.put(id, kept);
                    notes.put(id, kept);
                    continue;
                }
                localNotes.remove(id);
                notes.remove(id);
                noteBases.remove(id);
                gone.put(entry.getKey(), entry.getValue());
            }
            goneNotes.put(id, gone.get(entry.getKey()));
        }
    }

    private void put(Note note, Note original, Snapshot remote) throws JSONException {
        note.base = toBase(remote.writeNote(original));
        localNotes.put(note.id, note);
        notes.put(note.id, note);
        noteBases.remove(note.id); // ya la lleva
        goneNotes.remove(note.id);
        local.gone.get(ItemJson.NOTE).remove(String.valueOf(note.id));
    }

    private void setBase(Note mine, Note original, Snapshot remote) throws JSONException {
        if (original.version.compare(getVersion(mine.base)) == Version.Order.NEWER) {
            mine.base = toBase(remote.writeNote(original));
            noteBases.put(mine.id, mine.base);
        }
    }

    /** La misma nota, con los nombres que sus documentos tienen o van a tener en este teléfono. */
    private Note withLocalNames(Note original, Snapshot remote) {
        final Note note = original.copy();
        note.scans.clear();
        for (Note.Scan scan : original.scans) {
            final Snapshot.Doc doc = remote.docs.get(scan.fileName);
            if (doc == null) {
                continue;
            }
            String name = files.find(doc.hash);
            if (name == null) {
                name = files.reserve(scan.fileName, doc);
            }
            local.docs.put(name, doc);
            if (!note.hasScan(name)) {
                note.scans.add(new Note.Scan(name, scan.pages));
            }
        }
        return note;
    }

    private Note join(Note mine, Note theirs) {
        final Snapshot source = new Snapshot();
        final JSONObject json = getBase(mine.base, theirs.version);
        final Note base = json == null ? null : source.readNote(json);
        final Note result = mine.copy();
        Note lost = null;
        if (!isSameText(mine.title, mine.body, theirs.title, theirs.body)) {
            final String title = pick(base == null ? null : base.title, mine.title, theirs.title);
            final String body = pick(base == null ? null : base.body, mine.body, theirs.body);
            if (title != null && body != null) {
                result.setContent(title, body);
            } else {
                final boolean mineWins = isLater(mine.updated, mine.version, theirs.updated, theirs.version);
                final Note winner = mineWins ? mine : theirs;
                lost = mineWins ? theirs : mine;
                result.setContent(winner.title, winner.body);
            }
        }
        final boolean mineIsLater = isLater(mine.version.time, mine.version, theirs.version.time, theirs.version);
        result.pinned = pick(base == null ? null : base.pinned, mine.pinned, theirs.pinned, mineIsLater);
        result.archived = pick(base == null ? null : base.archived, mine.archived, theirs.archived, mineIsLater);
        joinLabels(result.labels, base == null ? null : base.labels, theirs.labels);
        joinScans(result, base == null ? null : getHashes(base, source), theirs);
        result.created = Math.min(mine.created, theirs.created);
        result.updated = Math.max(mine.updated, theirs.updated);
        if (result.getOrigin() == null) {
            result.setOrigin(theirs.getOrigin());
        }
        result.version = mine.version.join(theirs.version);
        if (!isSame(result, mine) || !isSame(result, theirs)) {
            result.version = result.version.next(device, now); // no es igual a ninguna de las dos: los demás tienen que recibirla
        }
        if (lost != null && !holds(result.title, result.body, lost.title, lost.body)) {
            keepApart(lost);
        }
        return result;
    }

    /** Guarda en otra nota el texto que no se quedó. */
    private void keepApart(Note lost) {
        final Note copy = lost.copy();
        copy.id = Note.getCopyId(lost.id, lost.version);
        if (localNotes.containsKey(copy.id) || local.gone.get(ItemJson.NOTE).containsKey(String.valueOf(copy.id))) {
            return; // ya la hizo el otro teléfono
        }
        copy.setContent(addOtherVersion(lost.getListTitle()), lost.title.trim().isEmpty() ? withoutFirstLine(lost.body) : lost.body);
        copy.pinned = false;
        copy.version = Version.NONE.next("copia", lost.version.time);
        copy.base = "";
        localNotes.put(copy.id, copy);
        notes.put(copy.id, copy);
    }

    private String addOtherVersion(String title) {
        return title.isEmpty() ? otherVersion : title + SEPARATOR + otherVersion;
    }

    /** El primer renglón pasó a ser el título. */
    private static String withoutFirstLine(String body) {
        final String text = body.trim();
        final int end = text.indexOf('\n');
        return end < 0 ? "" : text.substring(end + 1);
    }

    private void joinScans(Note result, HashSet<String> base, Note theirs) {
        final HashSet<String> theirHashes = getHashes(theirs, local);
        final HashSet<String> mineHashes = getHashes(result, local);
        for (Note.Scan scan : new ArrayList<>(result.scans)) {
            final Snapshot.Doc doc = local.docs.get(scan.fileName);
            if (doc != null && base != null && base.contains(doc.hash) && !theirHashes.contains(doc.hash)) {
                result.scans.remove(scan); // allá lo quitaron
            }
        }
        for (Note.Scan scan : theirs.scans) {
            final Snapshot.Doc doc = local.docs.get(scan.fileName);
            if (doc != null && !mineHashes.contains(doc.hash) && (base == null || !base.contains(doc.hash))) {
                result.scans.add(scan);
            }
        }
    }

    private static HashSet<String> getHashes(Note note, Snapshot source) {
        final HashSet<String> hashes = new HashSet<>();
        for (Note.Scan scan : note.scans) {
            final Snapshot.Doc doc = source.docs.get(scan.fileName);
            if (doc != null) {
                hashes.add(doc.hash);
            }
        }
        return hashes;
    }

    private boolean isSame(Note a, Note b) {
        return isSameText(a.title, a.body, b.title, b.body) && a.pinned == b.pinned && a.archived == b.archived && getKeys(a.labels).equals(getKeys(b.labels))
            && getHashes(a, local).equals(getHashes(b, local));
    }

    /* Tareas */

    private void addTasks(Snapshot remote) throws JSONException {
        final HashMap<String, Version> gone = local.gone.get(ItemJson.TASK);
        for (Task original : remote.tasks) {
            final Task theirs = original.copy();
            final Task mine = localTasks.get(theirs.id);
            if (mine == null) {
                if (survives(theirs.version, gone.get(String.valueOf(theirs.id)))) {
                    theirs.version = afterGone(theirs.version, gone.get(String.valueOf(theirs.id)));
                    put(theirs, original);
                }
                continue;
            }
            switch (theirs.version.compare(mine.version)) {
                case SAME:
                case OLDER:
                    if (original.version.compare(getVersion(mine.base)) == Version.Order.NEWER) {
                        mine.base = toBase(ItemJson.write(original));
                        taskBases.put(mine.id, mine.base);
                    }
                    break;
                case NEWER:
                    put(theirs, original);
                    break;
                case APART:
                    put(join(mine, theirs), original);
                    break;
            }
        }
        for (Map.Entry<String, Version> entry : remote.gone.get(ItemJson.TASK).entrySet()) {
            final long id = parseId(entry.getKey());
            final Task mine = localTasks.get(id);
            if (id <= 0 || mine == null && !addGone(gone, entry.getKey(), entry.getValue())) {
                continue;
            }
            if (mine != null) {
                final Version.Order order = entry.getValue().compare(mine.version);
                if (order == Version.Order.OLDER) {
                    continue;
                }
                if (order == Version.Order.APART) {
                    final Task kept = mine.copy();
                    kept.version = mine.version.join(entry.getValue()).next(device, now);
                    localTasks.put(id, kept);
                    tasks.put(id, kept);
                    continue;
                }
                localTasks.remove(id);
                tasks.remove(id);
                taskBases.remove(id);
                gone.put(entry.getKey(), entry.getValue());
            }
            goneTasks.put(id, gone.get(entry.getKey()));
        }
    }

    private void put(Task task, Task original) throws JSONException {
        task.base = toBase(ItemJson.write(original));
        localTasks.put(task.id, task);
        tasks.put(task.id, task);
        taskBases.remove(task.id);
        goneTasks.remove(task.id);
        local.gone.get(ItemJson.TASK).remove(String.valueOf(task.id));
    }

    private Task join(Task mine, Task theirs) {
        final JSONObject json = getBase(mine.base, theirs.version);
        final Task base = json == null ? null : ItemJson.readTask(json);
        final Task result = mine.copy();
        final boolean mineWins = isLater(mine.updated, mine.version, theirs.updated, theirs.version);
        Task lost = null;
        if (!isSameText(mine.title, mine.body, theirs.title, theirs.body)) {
            final String title = pick(base == null ? null : base.title, mine.title, theirs.title);
            final String body = pick(base == null ? null : base.body, mine.body, theirs.body);
            if (title != null && body != null) {
                result.setContent(title, body);
            } else {
                final Task winner = mineWins ? mine : theirs;
                lost = mineWins ? theirs : mine;
                result.setContent(winner.title, winner.body);
            }
        }
        final boolean sameDate = mine.due == theirs.due && mine.getRepeatCode() == theirs.getRepeatCode();
        final boolean mineDate = sameDate || (base == null || isChanged(base, mine) == isChanged(base, theirs) ? mineWins : isChanged(base, mine));
        result.due = mineDate ? mine.due : theirs.due;
        result.setRepeatCode(mineDate ? mine.getRepeatCode() : theirs.getRepeatCode());
        final boolean mineDone = base == null || base.done != mine.done == (base.done != theirs.done) ? mineWins : base.done != mine.done;
        result.done = mineDone ? mine.done : theirs.done;
        joinLabels(result.labels, base == null ? null : base.labels, theirs.labels);
        result.created = Math.min(mine.created, theirs.created);
        result.updated = Math.max(mine.updated, theirs.updated);
        if (result.getOrigin() == null) {
            result.setOrigin(theirs.getOrigin());
        }
        result.version = mine.version.join(theirs.version);
        if (!isSame(result, mine) || !isSame(result, theirs)) {
            result.version = result.version.next(device, now);
        }
        if (lost != null && !holds(result.title, result.body, lost.title, lost.body)) {
            final Task copy = lost.copy();
            copy.id = Note.getCopyId(lost.id, lost.version);
            if (!localTasks.containsKey(copy.id) && !local.gone.get(ItemJson.TASK).containsKey(String.valueOf(copy.id))) {
                copy.setContent(addOtherVersion(lost.getListTitle()), lost.title.trim().isEmpty() ? withoutFirstLine(lost.body) : lost.body);
                copy.setDue(0, Task.REPEAT_NEVER); // que no avise dos veces
                copy.version = Version.NONE.next("copia", lost.version.time);
                copy.base = "";
                localTasks.put(copy.id, copy);
                tasks.put(copy.id, copy);
            }
        }
        return result;
    }

    private static boolean isChanged(Task base, Task task) {
        return base.due != task.due || base.getRepeatCode() != task.getRepeatCode();
    }

    private static boolean isSame(Task a, Task b) {
        return isSameText(a.title, a.body, b.title, b.body) && a.due == b.due && a.getRepeatCode() == b.getRepeatCode() && a.done == b.done && getKeys(a.labels).equals(getKeys(b.labels));
    }

    /* Etiquetas */

    private void addLabels(Snapshot remote) {
        final HashMap<String, Version> gone = local.gone.get(ItemJson.LABEL);
        for (Label original : remote.labels) {
            final Label theirs = original.copy();
            final String key = theirs.getKey();
            final Label mine = localLabels.get(key);
            if (mine == null) {
                if (!survives(theirs.version, gone.get(key))) {
                    continue;
                }
                theirs.version = afterGone(theirs.version, gone.get(key));
            } else {
                final Version.Order order = theirs.version.compare(mine.version);
                if (order == Version.Order.SAME || order == Version.Order.OLDER) {
                    continue;
                }
                if (order == Version.Order.APART) { // solo se distinguen por el color o el lugar: se queda la del último cambio
                    final Label winner = isLater(mine.version.time, mine.version, theirs.version.time, theirs.version) ? mine : theirs;
                    final Version joined = mine.version.join(theirs.version);
                    theirs.name = winner.name;
                    theirs.color = winner.color;
                    theirs.place = winner.place;
                    theirs.version = joined;
                }
            }
            localLabels.put(key, theirs);
            labels.put(key, theirs);
            goneLabels.remove(key);
            gone.remove(key);
        }
        for (Map.Entry<String, Version> entry : remote.gone.get(ItemJson.LABEL).entrySet()) {
            final String key = entry.getKey();
            final Label mine = localLabels.get(key);
            if (mine == null && !addGone(gone, key, entry.getValue())) {
                continue;
            }
            if (mine != null) {
                final Version.Order order = entry.getValue().compare(mine.version);
                if (order == Version.Order.OLDER) {
                    continue;
                }
                if (order == Version.Order.APART) {
                    final Label kept = mine.copy();
                    kept.version = mine.version.join(entry.getValue()).next(device, now);
                    localLabels.put(key, kept);
                    labels.put(key, kept);
                    continue;
                }
                localLabels.remove(key);
                labels.remove(key);
                gone.put(key, entry.getValue());
            }
            goneLabels.put(key, gone.get(key));
        }
    }

    /* Piezas comunes */

    /** De un texto enorme no se guarda otra copia: si cambia en los dos lados, las dos versiones se quedan completas. */
    private static String toBase(JSONObject json) {
        final String text = json.toString();
        return text.length() > MAX_BASE ? "" : text;
    }

    /** true si lo que llega tiene algún cambio que no se conocía al borrarlo aquí. */
    private static boolean survives(Version version, Version gone) {
        if (gone == null) {
            return true;
        }
        final Version.Order order = version.compare(gone);
        return order == Version.Order.NEWER || order == Version.Order.APART;
    }

    private Version afterGone(Version version, Version gone) {
        return gone != null && version.compare(gone) == Version.Order.APART ? version.join(gone).next(device, now) : version;
    }

    /** Anota que en otro teléfono se borró algo que aquí no está. Devuelve false si ya se sabía. */
    private static boolean addGone(HashMap<String, Version> gone, String id, Version version) {
        final Version known = gone.get(id);
        final Version joined = known == null ? version : known.join(version);
        if (joined.equals(known)) {
            return false;
        }
        gone.put(id, joined);
        return true;
    }

    private static long parseId(String id) {
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Version getVersion(String base) {
        try {
            return base.isEmpty() ? Version.NONE : Version.parse(new JSONObject(base).optString("version"));
        } catch (JSONException e) {
            return Version.NONE;
        }
    }

    /** La última copia en común; null si no se tiene o si la otra viene de una más vieja, y entonces no se sabe quién cambió qué. */
    private static JSONObject getBase(String base, Version theirs) {
        try {
            final JSONObject json = base.isEmpty() ? null : new JSONObject(base);
            if (json == null) {
                return null;
            }
            final Version version = Version.parse(json.optString("version"));
            final Version.Order order = theirs.compare(version);
            return !version.isNone() && (order == Version.Order.NEWER || order == Version.Order.SAME) ? json : null;
        } catch (JSONException e) {
            return null;
        }
    }

    /** El que cambió; null si cambiaron los dos y no quedaron iguales. */
    private static String pick(String base, String mine, String theirs) {
        if (mine.equals(theirs)) {
            return mine;
        }
        return base == null ? null : base.equals(mine) ? theirs : base.equals(theirs) ? mine : null;
    }

    private static boolean pick(Boolean base, boolean mine, boolean theirs, boolean mineIsLater) {
        return mine == theirs || base == null ? (mineIsLater ? mine : theirs) : base == mine ? theirs : mine;
    }

    /** Quién gana cuando los dos cambiaron lo mismo. Sale igual en cualquier teléfono. */
    private static boolean isLater(long mineTime, Version mine, long theirTime, Version theirs) {
        return mineTime != theirTime ? mineTime > theirTime : mine.toString().compareTo(theirs.toString()) >= 0;
    }

    private static boolean isSameText(String titleA, String bodyA, String titleB, String bodyB) {
        return titleA.equals(titleB) && bodyA.equals(bodyB);
    }

    /** true si lo que se quedó ya incluye el otro texto: por ejemplo, porque solo se le agregó algo al final. */
    private static boolean holds(String title, String body, String lostTitle, String lostBody) {
        final String all = title + "\n" + body;
        return all.contains(lostTitle.trim()) && all.contains(lostBody.trim());
    }

    private static void joinLabels(List<String> mine, List<String> base, List<String> theirs) {
        for (String name : new ArrayList<>(mine)) {
            if (base != null && Label.contains(base, name) && !Label.contains(theirs, name)) {
                Label.remove(mine, name); // allá la quitaron
            }
        }
        for (String name : theirs) {
            if (base == null || !Label.contains(base, name)) {
                Label.add(mine, name);
            }
        }
    }

    private static HashSet<String> getKeys(List<String> names) {
        final HashSet<String> keys = new HashSet<>();
        for (String name : names) {
            keys.add(Label.key(name));
        }
        return keys;
    }
}
