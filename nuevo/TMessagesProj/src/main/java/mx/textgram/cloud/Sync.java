/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.cloud;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import mx.textgram.notes.BackupCrypto;
import mx.textgram.notes.Label;
import mx.textgram.notes.Note;
import mx.textgram.notes.Version;
import mx.textgram.tasks.Task;

/**
 * Lo que se hace con la carpeta de Google Drive: copiar, juntar lo de otros teléfonos y recuperar. No sabe de pantallas ni de Android,
 * para poder probarlo solo.
 *
 * En la carpeta hay cuatro tipos de archivos, todos cerrados por {@link Vault}:
 *
 *    llave                    la clave de los demás, en una caja que se abre con la contraseña
 *    estado-(teléfono)        cómo está todo en ese teléfono; cada uno escribe solo el suyo y lee los de los demás
 *    copia-(fecha)-(teléfono) cómo estaba ese día
 *    doc-(huella)             un documento; se sube una vez aunque lo lleven varias notas, copias o teléfonos
 *
 * Como nadie escribe el archivo de otro, dos teléfonos no se pueden estorbar aunque suban al mismo tiempo.
 */
final class Sync {

    /** Alguien borró desde otro teléfono lo que había en Drive. */
    static final class ErasedException extends IOException {
    }

    /** Lo que hay en Drive se cerró con otra clave: se borró y se empezó de nuevo. Hay que volver a conectar este teléfono. */
    static final class OtherKeyException extends IOException {
    }

    /** Lo que se necesita del teléfono. */
    interface Phone extends DocNames.Disk {
        /** Todo lo que hay en este momento. Falla si no se puede leer completo: a medias parecería que lo demás se borró. */
        Snapshot getSnapshot() throws IOException;

        /**
         * Pone lo que resultó de juntar.
         *
         * @param before cómo estaba cada cosa al empezar: lo que cambió desde entonces no se toca
         * @param docs   los documentos que faltan, con el nombre que van a tener
         * @return false si quedó algo sin poner y hay que juntar otra vez
         */
        boolean apply(Merge merge, Versions before, Map<String, Snapshot.Doc> docs) throws IOException;

        /** Dónde está ese documento, o dónde tiene que quedar. */
        File getDocument(String name) throws IOException;

        /** Deja en su lugar un documento que se acaba de bajar. */
        void saveDocument(String name, File file, Snapshot.Doc doc) throws IOException;

        /** Un archivo para trabajar. Lo borra quien lo pide. */
        File createTemp() throws IOException;

        /** false si hay que esperar al Wi-Fi. */
        boolean canMoveDocuments();

        long now();
    }

    /** Lo que se recuerda de una vuelta a otra. */
    interface Memory {
        String get(String key);

        void put(String key, String value);
    }

    /** La versión que tenía cada cosa en un momento. */
    static final class Versions {
        final HashMap<Long, Version> notes = new HashMap<>();
        final HashMap<Long, Version> tasks = new HashMap<>();
        final HashMap<String, Version> labels = new HashMap<>();

        Versions(Snapshot snapshot) {
            for (Note note : snapshot.notes) {
                notes.put(note.id, note.version);
            }
            for (Task task : snapshot.tasks) {
                tasks.put(task.id, task.version);
            }
            for (Label label : snapshot.labels) {
                labels.put(label.getKey(), label.version);
            }
        }
    }

    /** Qué hacer en una vuelta. */
    static final class Options {
        /** Bajar los documentos que faltan aquí y no tocar nada de lo que está en Drive. */
        boolean onlyBring;
        /** Juntar lo de este teléfono con lo de los demás. */
        boolean sync;
        /** Guardar una copia si ya toca. */
        boolean backup;
        /** Guardarla aunque no toque. */
        boolean copyNow;
    }

    static final class Result {
        /** Documentos que esperan al Wi-Fi para subir o bajar, y cuánto pesan. */
        int waiting;
        long waitingBytes;
        /** Documentos que ningún teléfono ha subido todavía. */
        int missing;
        /** Lo que no se pudo leer, por ejemplo porque lo hizo una versión más nueva de la app. */
        int unreadable;
        /** Cuántas notas y tareas llegaron de otros teléfonos. */
        int received;
    }

    /** Otro teléfono que también sincroniza. */
    static final class Device {
        String id;
        String name;
        /** Cuándo subió su último cambio. */
        long time;
    }

    /** Algo de lo que se puede recuperar. */
    static final class Copy {
        Drive.Item item;
        /** 0 si es lo último de un teléfono que sincroniza y no una copia de cierto día. */
        long time;
    }

    static final String KEY_FILE = "llave";
    private static final String STATE = "estado-";
    private static final String COPY = "copia-";
    private static final String DOC = "doc-";

    /** De cada teléfono. */
    static final int COPIES = 10;
    /** Un poco menos de un día, para que no se vaya recorriendo. */
    private static final long COPY_EVERY = 20 * 60 * 60 * 1000L;
    private static final long CLEAN_EVERY = 7 * 24 * 60 * 60 * 1000L;
    private static final int ROUNDS = 3;

    private static final String KEY_SEEN = "seen";
    private static final String KEY_STATE = "state";
    private static final String KEY_STATE_CHECK = "stateCheck";
    private static final String KEY_COPY = "copy";
    private static final String KEY_COPY_TIME = "copyTime";
    private static final String KEY_CLEAN_TIME = "cleanTime";
    private static final String KEY_KEY_CHECK = "keyCheck";

    private final Drive drive;
    private final Vault vault;
    private final Phone phone;
    private final Memory memory;
    private final String device;
    private final String deviceName;
    private final String otherVersion;

    private ArrayList<Drive.Item> items;
    private final Result result = new Result();

    /**
     * @param device       ver NotesDatabase.getDevice
     * @param otherVersion ver Merge
     */
    Sync(Drive drive, Vault vault, Phone phone, Memory memory, String device, String deviceName, String otherVersion) {
        this.drive = drive;
        this.vault = vault;
        this.phone = phone;
        this.memory = memory;
        this.device = device;
        this.deviceName = deviceName;
        this.otherVersion = otherVersion;
    }

    /* La llave */

    /** La primera que se subió: si dos teléfonos se conectaron al mismo tiempo, esa es la buena. null si la carpeta está vacía. */
    static Drive.Item findKey(List<Drive.Item> items) {
        for (Drive.Item item : items) {
            if (KEY_FILE.equals(item.name)) {
                return item;
            }
        }
        return null;
    }

    static byte[] readKey(Drive drive, Drive.Item item) throws IOException {
        final ByteArrayOutputStream key = new ByteArrayOutputStream();
        drive.download(item, in -> {
            key.reset();
            copy(in, key);
        });
        return key.toByteArray();
    }

    /** Guarda la clave cerrada con esa contraseña. Con item, cambia la que ya había. */
    static Drive.Item writeKey(Drive drive, Drive.Item item, Vault vault, String password, BackupCrypto.KeyDerivation derivation, File temp) throws IOException {
        try {
            try (OutputStream out = new FileOutputStream(temp)) {
                out.write(vault.lock(password, derivation));
            }
            return item == null ? drive.create(KEY_FILE, temp) : drive.update(item, temp);
        } finally {
            delete(temp);
        }
    }

    private void checkKey() throws IOException {
        final Drive.Item item = findKey(items);
        if (item == null) {
            throw new ErasedException();
        }
        if (item.check.equals(memory.get(KEY_KEY_CHECK))) {
            return; // es la misma de siempre
        }
        if (!vault.getId().equals(Vault.getId(readKey(drive, item)))) {
            throw new OtherKeyException();
        }
        memory.put(KEY_KEY_CHECK, item.check);
    }

    /* Una vuelta */

    Result run(Options options) throws IOException {
        items = drive.list();
        checkKey();
        if (options.onlyBring) {
            bringDocuments(phone.getSnapshot());
            return result;
        }
        removeRepeated();
        final Snapshot local = options.sync ? join() : phone.getSnapshot();
        local.device = device;
        local.deviceName = deviceName;
        local.time = phone.now();
        if (options.sync || options.backup || options.copyNow) {
            sendDocuments(local);
        }
        if (options.sync) {
            sendState(local);
        } else {
            forgetState();
        }
        if (options.backup || options.copyNow) {
            makeCopy(local, options.copyNow);
        }
        bringDocuments(local);
        clean(local);
        return result;
    }

    /** Si se cortó la conexión justo al terminar de subir algo, pudo subirse dos veces: cuenta la última. */
    private void removeRepeated() throws IOException {
        final HashMap<String, Drive.Item> last = new HashMap<>();
        for (Drive.Item item : items) {
            last.put(item.name, item);
        }
        for (Drive.Item item : new ArrayList<>(items)) {
            if (last.get(item.name) != item && !KEY_FILE.equals(item.name)) {
                items.remove(item);
                if (item.name.equals(STATE + device)) {
                    drive.delete(item);
                }
            }
        }
    }

    /** Junta lo que cambió en los demás teléfonos y devuelve cómo quedó todo aquí. */
    private Snapshot join() throws IOException {
        final HashMap<String, Snapshot> read = new HashMap<>();
        for (int round = 0; round < ROUNDS; round++) {
            final Snapshot local = phone.getSnapshot();
            final JSONObject seen = getSeen();
            final Versions before = new Versions(local);
            final DocNames names = new DocNames(local, phone);
            final Merge merge = new Merge(local, names, otherVersion, device, phone.now());
            final HashSet<String> present = new HashSet<>();
            boolean any = false;
            result.unreadable = 0;
            try {
                for (Drive.Item item : items) {
                    final String other = item.name.startsWith(STATE) ? item.name.substring(STATE.length()) : device;
                    if (other.equals(device)) {
                        continue;
                    }
                    present.add(other);
                    final JSONObject last = seen.optJSONObject(other);
                    if (last != null && item.check.equals(last.optString("check"))) {
                        continue; // ya se había juntado
                    }
                    if (!read.containsKey(item.id)) {
                        read.put(item.id, readOrNull(item));
                    }
                    final Snapshot remote = read.get(item.id);
                    if (remote == null) {
                        result.unreadable++;
                        continue;
                    }
                    merge.add(remote);
                    any = true;
                    seen.put(other, new JSONObject().put("check", item.check).put("name", remote.deviceName).put("time", remote.time));
                }
                for (Iterator<String> keys = seen.keys(); keys.hasNext(); ) {
                    if (!present.contains(keys.next())) {
                        keys.remove(); // ese teléfono dejó de sincronizar
                    }
                }
            } catch (JSONException e) {
                throw new IOException(e);
            }
            if (!any) {
                memory.put(KEY_SEEN, seen.toString());
                return local;
            }
            if (phone.apply(merge, before, names.added)) {
                memory.put(KEY_SEEN, seen.toString());
                result.received = merge.notes.size() + merge.tasks.size();
                return merge.local;
            }
        }
        return phone.getSnapshot(); // no dejan de cambiar cosas aquí: se junta en la siguiente vuelta
    }

    private JSONObject getSeen() {
        try {
            return new JSONObject(memory.get(KEY_SEEN));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    /** Los demás teléfonos, como se vieron en la última vuelta. */
    static ArrayList<Device> getDevices(Memory memory) {
        final ArrayList<Device> devices = new ArrayList<>();
        try {
            final JSONObject seen = new JSONObject(memory.get(KEY_SEEN));
            for (Iterator<String> keys = seen.keys(); keys.hasNext(); ) {
                final Device other = new Device();
                other.id = keys.next();
                other.name = seen.getJSONObject(other.id).optString("name");
                other.time = seen.getJSONObject(other.id).optLong("time");
                devices.add(other);
            }
        } catch (JSONException e) {
            devices.clear(); // todavía no se ha visto ninguno
        }
        Collections.sort(devices, (a, b) -> Long.compare(b.time, a.time));
        return devices;
    }

    static long getCopyTime(Memory memory) {
        return toLong(memory.get(KEY_COPY_TIME));
    }

    private Snapshot readOrNull(Drive.Item item) throws IOException {
        try {
            return read(item);
        } catch (Drive.RefusedException e) {
            if (e.code == 404) {
                return null; // lo acaban de quitar
            }
            throw e;
        } catch (Unreadable e) {
            return null;
        }
    }

    /** Lo que se bajó no se entiende. Bajarlo otra vez no sirve. */
    private static final class Unreadable extends IOException {
        Unreadable(Throwable cause) {
            super(cause);
        }
    }

    Snapshot read(Drive.Item item) throws IOException {
        final File temp = phone.createTemp();
        final File open = phone.createTemp();
        try {
            download(item, temp);
            try {
                try (InputStream in = new FileInputStream(temp); OutputStream out = new FileOutputStream(open)) {
                    vault.decrypt(in, out, item.name);
                }
                try (InputStream in = new FileInputStream(open)) {
                    return Snapshot.read(in);
                }
            } catch (IOException e) {
                throw new Unreadable(e);
            }
        } finally {
            delete(temp);
            delete(open);
        }
    }

    private void download(Drive.Item item, File target) throws IOException {
        drive.download(item, in -> {
            try (OutputStream out = new FileOutputStream(target)) {
                copy(in, out);
            }
        });
    }

    private Drive.Item send(Drive.Item before, String name, Snapshot snapshot) throws IOException {
        final File temp = phone.createTemp();
        try {
            try (OutputStream out = vault.encrypt(new FileOutputStream(temp), name)) {
                snapshot.write(out);
            }
            return before == null ? drive.create(name, temp) : drive.update(before, temp);
        } finally {
            delete(temp);
        }
    }

    private void sendState(Snapshot local) throws IOException {
        final String name = STATE + device;
        final Drive.Item item = find(name);
        final String digest = local.digest();
        if (item != null && digest.equals(memory.get(KEY_STATE)) && item.check.equals(memory.get(KEY_STATE_CHECK))) {
            return;
        }
        final Drive.Item sent = send(item, name, local);
        memory.put(KEY_STATE, digest);
        memory.put(KEY_STATE_CHECK, sent.check);
    }

    /** Si ya no sincroniza, los demás no tienen por qué seguir viéndolo. */
    private void forgetState() throws IOException {
        final Drive.Item item = find(STATE + device);
        if (item != null) {
            drive.delete(item);
            items.remove(item);
        }
        memory.put(KEY_STATE, "");
        memory.put(KEY_SEEN, "");
    }

    private void makeCopy(Snapshot local, boolean anyway) throws IOException {
        final ArrayList<Drive.Item> mine = new ArrayList<>(); // de la más vieja a la más nueva
        for (Drive.Item item : items) {
            if (item.name.startsWith(COPY) && item.name.endsWith("-" + device)) {
                mine.add(item);
            }
        }
        Collections.sort(mine, (a, b) -> Long.compare(getTime(a), getTime(b)));
        final long last = mine.isEmpty() ? 0 : getTime(mine.get(mine.size() - 1));
        final String digest = local.digest();
        final boolean due = Math.abs(local.time - last) >= COPY_EVERY && local.count() > 0 && (last == 0 || !digest.equals(memory.get(KEY_COPY)));
        if (!due && !anyway) {
            return; // no toca, o no ha cambiado nada: así las copias que se conservan son de días distintos
        }
        mine.add(send(null, COPY + local.time + "-" + device, local));
        memory.put(KEY_COPY, digest);
        memory.put(KEY_COPY_TIME, String.valueOf(local.time));
        while (mine.size() > COPIES) {
            final Drive.Item oldest = mine.remove(0);
            drive.delete(oldest);
            items.remove(oldest);
        }
    }

    private static long getTime(Drive.Item copy) {
        final String[] parts = copy.name.split("-");
        return parts.length < 3 ? 0 : toLong(parts[1]);
    }

    private static long toLong(String text) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /* Documentos */

    private void sendDocuments(Snapshot local) throws IOException {
        for (Map.Entry<String, Snapshot.Doc> entry : local.docs.entrySet()) {
            final String name = DOC + vault.getDocName(entry.getValue().hash);
            final File file = phone.getDocument(entry.getKey());
            if (find(name) != null || !file.isFile() || !isUsed(local, entry.getKey())) {
                continue;
            }
            if (!phone.canMoveDocuments()) {
                result.waiting++;
                result.waitingBytes += file.length();
                continue;
            }
            final File temp = phone.createTemp();
            try {
                try (InputStream in = new FileInputStream(file); OutputStream out = vault.encrypt(new FileOutputStream(temp), name)) {
                    copy(in, out);
                }
                items.add(drive.create(name, temp));
            } finally {
                delete(temp);
            }
        }
    }

    private void bringDocuments(Snapshot local) throws IOException {
        for (Map.Entry<String, Snapshot.Doc> entry : local.docs.entrySet()) {
            final File file = phone.getDocument(entry.getKey());
            if (file.exists() || !isUsed(local, entry.getKey())) {
                continue;
            }
            final Drive.Item item = find(DOC + vault.getDocName(entry.getValue().hash));
            if (item == null) {
                result.missing++;
                continue;
            }
            if (!phone.canMoveDocuments()) {
                result.waiting++;
                result.waitingBytes += item.size;
                continue;
            }
            final File temp = phone.createTemp();
            final File open = phone.createTemp();
            try {
                download(item, temp);
                final String hash;
                try (InputStream in = new FileInputStream(temp); OutputStream out = new FileOutputStream(open)) {
                    vault.decrypt(in, out, item.name);
                } catch (IOException e) {
                    result.unreadable++;
                    continue;
                }
                try (InputStream in = new FileInputStream(open)) {
                    hash = Vault.getHash(in);
                }
                if (hash.equals(entry.getValue().hash)) {
                    phone.saveDocument(entry.getKey(), open, entry.getValue());
                } else {
                    result.unreadable++;
                }
            } finally {
                delete(temp);
                delete(open);
            }
        }
    }

    private static boolean isUsed(Snapshot snapshot, String name) {
        for (Note note : snapshot.notes) {
            if (note.hasScan(name)) {
                return true;
            }
        }
        return false;
    }

    /** De vez en cuando, borra de Drive los documentos que ya no están en ningún teléfono ni en ninguna copia. */
    private void clean(Snapshot local) throws IOException {
        final long now = phone.now();
        if (Math.abs(now - toLong(memory.get(KEY_CLEAN_TIME))) < CLEAN_EVERY || !phone.canMoveDocuments()) {
            return;
        }
        final ArrayList<Drive.Item> docs = new ArrayList<>();
        for (Drive.Item item : items) {
            if (item.name.startsWith(DOC)) {
                docs.add(item);
            }
        }
        // la lista de ahora: mientras tanto otro teléfono pudo subir algo
        final HashSet<String> needed = new HashSet<>();
        for (Snapshot.Doc doc : local.docs.values()) {
            needed.add(DOC + vault.getDocName(doc.hash)); // si todavía no toca copia, aún no está en ninguna
        }
        final ArrayList<Drive.Item> current = drive.list();
        for (Drive.Item item : docs.isEmpty() ? new ArrayList<Drive.Item>() : current) {
            if (!item.name.startsWith(STATE) && !item.name.startsWith(COPY)) {
                continue;
            }
            final Snapshot snapshot = readOrNull(item);
            if (snapshot == null) {
                return; // sin leer todo no se sabe qué sobra: no se borra nada
            }
            for (Snapshot.Doc doc : snapshot.docs.values()) {
                needed.add(DOC + vault.getDocName(doc.hash));
            }
        }
        final String newest = current.isEmpty() ? "" : current.get(current.size() - 1).created;
        for (Drive.Item item : docs) {
            // los de hoy se quedan: el teléfono que los subió quizá todavía no avisa a qué nota pertenecen
            if (!needed.contains(item.name) && !isSameDay(item.created, newest)) {
                drive.delete(item);
            }
        }
        memory.put(KEY_CLEAN_TIME, String.valueOf(now));
    }

    private static boolean isSameDay(String a, String b) {
        return a.length() < 10 || b.length() < 10 || a.regionMatches(0, b, 0, 10);
    }

    /* Recuperar */

    /** De la más nueva a la más vieja; primero lo que tienen los teléfonos que sincronizan. */
    ArrayList<Copy> getCopies() throws IOException {
        items = drive.list();
        checkKey();
        final ArrayList<Copy> copies = new ArrayList<>();
        for (Drive.Item item : items) {
            final boolean state = item.name.startsWith(STATE) && !item.name.equals(STATE + device);
            if (state || item.name.startsWith(COPY)) {
                final Copy copy = new Copy();
                copy.item = item;
                copy.time = state ? 0 : getTime(item);
                copies.add(copy);
            }
        }
        Collections.sort(copies, (a, b) -> a.time == 0 || b.time == 0 ? Boolean.compare(b.time == 0, a.time == 0) : Long.compare(b.time, a.time));
        return copies;
    }

    /** Lo más nuevo que hay, sea una copia o lo último de otro teléfono; null si no hay nada. */
    Snapshot getNewest() throws IOException {
        Snapshot newest = null;
        boolean copied = false;
        for (Copy copy : getCopies()) {
            if (copy.time > 0 && copied) {
                break; // las que siguen son más viejas
            }
            final Snapshot snapshot = readOrNull(copy.item);
            copied |= copy.time > 0 && snapshot != null;
            if (snapshot != null && snapshot.count() > 0 && (newest == null || snapshot.time > newest.time)) {
                newest = snapshot;
            }
        }
        return newest;
    }

    /** Quita de la lista a otro teléfono. Si sigue sincronizando, vuelve a aparecer solo. */
    void remove(Device other) throws IOException {
        for (Drive.Item item : drive.list()) {
            if (item.name.equals(STATE + other.id)) {
                drive.delete(item);
            }
        }
        final JSONObject seen = getSeen();
        seen.remove(other.id);
        memory.put(KEY_SEEN, seen.toString());
    }

    /** Lo de este teléfono deja de verse en los demás. */
    void leave() throws IOException {
        items = drive.list();
        removeRepeated();
        forgetState();
    }

    /** Borra todo lo que FERAGA guardó en la cuenta. La llave va al final: mientras siga ahí se puede volver a intentar. */
    static void erase(Drive drive) throws IOException {
        final ArrayList<Drive.Item> items = drive.list();
        for (Drive.Item item : items) {
            if (!KEY_FILE.equals(item.name)) {
                drive.delete(item);
            }
        }
        for (Drive.Item item : items) {
            if (KEY_FILE.equals(item.name)) {
                drive.delete(item);
            }
        }
    }

    /* Piezas comunes */

    private Drive.Item find(String name) {
        for (Drive.Item item : items) {
            if (name.equals(item.name)) {
                return item;
            }
        }
        return null;
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        final byte[] buffer = new byte[64 * 1024];
        for (int read; (read = in.read(buffer)) != -1; ) {
            out.write(buffer, 0, read);
        }
    }

    private static void delete(File file) {
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
