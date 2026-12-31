/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.cloud;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.android.gms.common.api.CommonStatusCodes;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

import javax.net.ssl.SSLException;

import mx.textgram.notes.BackupCrypto;
import mx.textgram.notes.DocumentsStore;
import mx.textgram.notes.LabelsStore;
import mx.textgram.notes.NotesBackupUi;
import mx.textgram.notes.NotesDatabase;
import mx.textgram.notes.NotesStore;
import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;
import mx.textgram.tasks.TasksStore;

/**
 * La copia y la sincronización en el Google Drive de la persona: cuándo se hacen y cómo van. No hacen nada mientras no conecte su
 * cuenta. Cómo se hacen está en {@link Sync}, y lo que se ve, en {@link CloudActivity}.
 *
 * Copiar y sincronizar son de Premium. Quien ya no lo tiene puede recuperar lo que guardó, o borrarlo: en ese caso una vuelta solo baja los
 * documentos que falten, y lo que está en Drive se queda como estaba.
 *
 * Se usa desde el hilo principal; el trabajo se hace en el suyo, de uno en uno.
 */
public final class Cloud {

    interface Listener {
        void onCloudChanged();
    }

    /** Por qué no se pudo. */
    enum Problem {
        NONE,
        INTERNET,
        /** Google quiere volver a preguntar. */
        PERMISSION,
        /** Lo que hay en Drive se cerró con otra contraseña, o Android perdió la clave. */
        PASSWORD,
        FULL,
        /** Google no conoce esta versión de la app: falta registrarla, o apagaron Drive en el proyecto. */
        SETUP,
        /** Otro teléfono tiene una versión más nueva de FERAGA y aquí no se entiende lo que sube. */
        NEWER,
        OTHER
    }

    /** Lo que resulta de un trabajo. problem es NONE si salió bien. */
    interface Answer<T> {
        void run(T result, Problem problem);
    }

    private interface Work<T> {
        T run() throws Exception;
    }

    /** Lo que había en la cuenta al conectarla. */
    static final class Account {
        private Drive drive;
        private Drive.Item keyItem;
        private byte[] key;
        String email;

        /** true si ya se había usado con otro teléfono: tiene una contraseña y no hay que elegir otra. */
        boolean isUsed() {
            return key != null;
        }
    }

    private static final String KEY_EMAIL = "email";
    private static final String KEY_KEY = "key";
    private static final String KEY_BACKUP = "backupOn";
    private static final String KEY_SYNC = "syncOn";
    private static final String KEY_WIFI_ONLY = "wifiOnly";
    private static final String KEY_TIME = "lastTime";
    private static final String KEY_PROBLEM = "problem";
    private static final String KEY_ERASED = "erased";
    private static final String KEY_WAITING = "waitingDocuments";
    private static final String KEY_WAITING_BYTES = "waitingBytes";

    /** Se espera a que la persona deje de escribir. */
    private static final long AFTER_CHANGE = 10_000;
    /** Cada cuánto se busca si hay algo nuevo mientras se ven las notas. */
    private static final long WHILE_OPEN = 60_000;
    /** Al abrir la app no hace falta si se hizo hace poco. */
    private static final long AT_START = 10 * 60_000;
    private static final long FIRST_WAIT = 1000;

    private static final DispatchQueue QUEUE = new DispatchQueue("feragaCloud", true, android.os.Process.THREAD_PRIORITY_BACKGROUND);

    private static final ArrayList<Listener> listeners = new ArrayList<>();
    private static final ArrayList<Runnable> waiting = new ArrayList<>();
    private static final Runnable RUN = () -> run(false, false, null);
    private static final Runnable LOOK = Cloud::look;

    private static boolean running;
    private static boolean again;
    private static boolean copyNext;
    private static boolean anyNetworkNext;
    /** Algo cambió aquí y todavía no se sube. */
    private static boolean changed;
    private static long lastRun;

    private Cloud() {
    }

    /* Cómo está */

    public static boolean isOpen() {
        return isBackupOpen() || isSyncOpen();
    }

    static boolean isBackupOpen() {
        return FeatureGate.isOpen(PlanCatalog.Feature.AUTO_BACKUP);
    }

    static boolean isSyncOpen() {
        return FeatureGate.isOpen(PlanCatalog.Feature.SYNC);
    }

    public static boolean isConnected() {
        return getPreferences().contains(KEY_KEY);
    }

    static String getEmail() {
        return getPreferences().getString(KEY_EMAIL, "");
    }

    static boolean isBackupOn() {
        return isBackupOpen() && getPreferences().getBoolean(KEY_BACKUP, true);
    }

    static boolean isSyncOn() {
        return isSyncOpen() && getPreferences().getBoolean(KEY_SYNC, true);
    }

    static boolean isWifiOnly() {
        return getPreferences().getBoolean(KEY_WIFI_ONLY, true);
    }

    static boolean isRunning() {
        return running;
    }

    static Problem getProblem() {
        try {
            return Problem.valueOf(getPreferences().getString(KEY_PROBLEM, Problem.NONE.name()));
        } catch (IllegalArgumentException e) {
            return Problem.OTHER;
        }
    }

    /** Cuándo se terminó bien la última vuelta; 0 si nunca. */
    static long getLastTime() {
        return getPreferences().getLong(KEY_TIME, 0);
    }

    /** Cuántos documentos no se subieron o no se bajaron en la última vuelta porque no había Wi-Fi. */
    static int getWaitingDocuments() {
        return getPreferences().getInt(KEY_WAITING, 0);
    }

    static long getWaitingBytes() {
        return getPreferences().getLong(KEY_WAITING_BYTES, 0);
    }

    static long getCopyTime() {
        return Sync.getCopyTime(createPhone(false));
    }

    static ArrayList<Sync.Device> getDevices() {
        return Sync.getDevices(createPhone(false));
    }

    /** true, una sola vez, si alguien borró desde otro teléfono lo que había en Drive. */
    static boolean wasErased() {
        final boolean erased = getPreferences().getBoolean(KEY_ERASED, false);
        if (erased) {
            getPreferences().edit().remove(KEY_ERASED).apply();
        }
        return erased;
    }

    static SharedPreferences getPreferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences("feraga_copia", Context.MODE_PRIVATE);
    }

    static void addListener(Listener listener) {
        listeners.add(listener);
    }

    static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private static void notifyListeners() {
        for (Listener listener : new ArrayList<>(listeners)) {
            listener.onCloudChanged();
        }
    }

    static void setBackupOn(boolean on) {
        getPreferences().edit().putBoolean(KEY_BACKUP, on).apply();
        run(false, false, null);
    }

    static void setSyncOn(boolean on) {
        getPreferences().edit().putBoolean(KEY_SYNC, on).apply();
        run(false, false, null); // al apagarla también: los demás dejan de ver este teléfono
    }

    static void setWifiOnly(boolean on) {
        getPreferences().edit().putBoolean(KEY_WIFI_ONLY, on).apply();
        run(false, false, null);
    }

    /* Cuándo se hace */

    /** true si hay algo que hacer sin que la persona lo pida. */
    private static boolean isOn() {
        return isConnected() && (isSyncOn() || isBackupOn());
    }

    /** Lo que se recuperó puede tener documentos esperando al Wi-Fi, aunque lo demás esté apagado. */
    private static boolean isWaiting() {
        return isConnected() && getWaitingDocuments() > 0;
    }

    /** Al abrir la app, y cuando cambia el plan. */
    public static void onAppOpened() {
        if (!isOn() && !isWaiting()) {
            CloudJob.cancel();
            return;
        }
        if (isOn()) {
            CloudJob.schedulePeriodic();
        }
        if (Math.abs(System.currentTimeMillis() - Math.max(getLastTime(), lastRun)) > AT_START) {
            run(false, false, null);
        }
    }

    /** Android dice que ya toca, con la app abierta o cerrada. */
    static void onJob(Runnable onDone) {
        if (isOn() || isWaiting()) {
            run(false, false, onDone);
        } else {
            CloudJob.cancel();
            onDone.run();
        }
    }

    /** Se está viendo la pestaña de Notas, o una de ellas. */
    public static void onNotesOpened() {
        AndroidUtilities.cancelRunOnUIThread(LOOK);
        look();
    }

    public static void onNotesClosed() {
        AndroidUtilities.cancelRunOnUIThread(LOOK);
        if (changed) {
            run(false, false, null); // lo que se escribió, antes de que Android duerma la app
        }
    }

    private static void look() {
        if (!isOn()) {
            return;
        }
        if (changed || System.currentTimeMillis() - lastRun >= WHILE_OPEN) {
            run(false, false, null);
        }
        AndroidUtilities.runOnUIThread(LOOK, WHILE_OPEN);
    }

    /** La llaman las notas, las tareas y las etiquetas con cada cambio. */
    public static void onLocalChange() {
        if (!isConnected() || !isSyncOn()) {
            return;
        }
        if (!changed) {
            changed = true;
            CloudJob.scheduleSoon(AFTER_CHANGE); // por si la app se cierra antes
        }
        AndroidUtilities.cancelRunOnUIThread(RUN);
        AndroidUtilities.runOnUIThread(RUN, AFTER_CHANGE);
    }

    /** true si ese documento no está aquí pero se puede bajar de Drive. */
    public static boolean has(String fileName) {
        final DocumentsStore documents = DocumentsStore.getInstance();
        return isConnected() && documents.isMissing(fileName) && documents.getHash(fileName) != null;
    }

    /** Baja los documentos que faltan aunque no haya Wi-Fi: la persona quiere abrir uno. */
    public static void fetch() {
        run(false, true, null);
    }

    /**
     * Hace una vuelta. Si ya hay una, hace otra al terminar.
     *
     * @param copyNow    guarda una copia aunque no toque
     * @param anyNetwork mueve los documentos aunque no haya Wi-Fi
     * @param onDone     al terminar, bien o mal; puede ser null
     */
    static void run(boolean copyNow, boolean anyNetwork, Runnable onDone) {
        AndroidUtilities.cancelRunOnUIThread(RUN);
        if (onDone != null) {
            waiting.add(onDone);
        }
        copyNext |= copyNow;
        anyNetworkNext |= anyNetwork;
        if (running) {
            again = true;
            return;
        }
        if (!isConnected()) {
            copyNext = anyNetworkNext = false;
            finishWaiting();
            return;
        }
        final Sync.Options options = new Sync.Options();
        options.onlyBring = !isOpen();
        options.sync = isSyncOn();
        options.backup = isBackupOn();
        options.copyNow = copyNext;
        final boolean any = anyNetworkNext;
        running = true;
        again = copyNext = anyNetworkNext = changed = false;
        lastRun = System.currentTimeMillis();
        notifyListeners();
        whenLoaded(() -> work(() -> createSync(any).run(options), (result, problem) -> finish(options, result, problem)));
    }

    private static void finish(Sync.Options options, Sync.Result result, Problem problem) {
        running = false;
        final SharedPreferences.Editor editor = getPreferences().edit();
        if (problem == Problem.NONE) {
            editor.putInt(KEY_WAITING, result.waiting).putLong(KEY_WAITING_BYTES, result.waitingBytes);
            if (!options.onlyBring) {
                editor.putLong(KEY_TIME, System.currentTimeMillis());
            }
        }
        editor.putString(KEY_PROBLEM, (problem == Problem.NONE && result.unreadable > 0 ? Problem.NEWER : problem).name()).apply();
        if (problem == Problem.INTERNET || problem == Problem.OTHER) {
            CloudJob.scheduleSoon(CloudJob.RETRY);
        } else if (!changed) {
            CloudJob.cancelSoon();
        }
        CloudJob.setWaitingForWifi(problem == Problem.NONE && result.waiting > 0);
        notifyListeners();
        if (again) {
            run(false, false, null); // quienes esperan, esperan también a esta
        } else {
            finishWaiting();
        }
    }

    private static void finishWaiting() {
        final ArrayList<Runnable> actions = new ArrayList<>(waiting);
        waiting.clear();
        for (Runnable action : actions) {
            action.run();
        }
    }

    private static void whenLoaded(Runnable action) {
        NotesStore.getInstance().whenLoaded(() -> TasksStore.getInstance().whenLoaded(() -> LabelsStore.getInstance().whenLoaded(() -> DocumentsStore.getInstance().whenLoaded(action))));
    }

    private static <T> void work(Work<T> work, Answer<T> answer) {
        QUEUE.postRunnable(() -> {
            T result = null;
            Problem problem = Problem.NONE;
            boolean erased = false;
            try {
                result = work.run();
            } catch (Throwable e) {
                FileLog.e(e);
                problem = toProblem(e);
                erased = e instanceof Sync.ErasedException;
            }
            final T value = result;
            final Problem reason = problem;
            final boolean forget = erased;
            AndroidUtilities.runOnUIThread(() -> {
                if (forget && isConnected()) {
                    forget();
                    getPreferences().edit().putBoolean(KEY_ERASED, true).apply();
                }
                answer.run(value, reason);
            });
        });
    }

    static Problem toProblem(Throwable error) {
        for (Throwable e = error; e != null; e = e.getCause()) {
            if (e instanceof DriveAuth.NeedsPersonException) {
                return Problem.PERMISSION;
            }
            if (DriveAuth.isSetup(e)) {
                return Problem.SETUP;
            }
            if (e instanceof Sync.OtherKeyException) {
                return Problem.PASSWORD;
            }
            if (e instanceof Drive.RefusedException) {
                final Drive.RefusedException refused = (Drive.RefusedException) e;
                if (refused.code == 401 || refused.reason.equals("insufficientPermissions")) {
                    return Problem.PERMISSION;
                }
                return refused.reason.contains("storageQuota") ? Problem.FULL : refused.reason.equals("accessNotConfigured") ? Problem.SETUP : Problem.OTHER;
            }
            if (e instanceof UnknownHostException || e instanceof ConnectException || e instanceof SocketTimeoutException || e instanceof SocketException || e instanceof NoRouteToHostException || e instanceof SSLException) {
                return Problem.INTERNET;
            }
        }
        final int code = DriveAuth.getCode(error);
        return code == CommonStatusCodes.NETWORK_ERROR ? Problem.INTERNET : code == CommonStatusCodes.SIGN_IN_REQUIRED || code == CommonStatusCodes.INVALID_ACCOUNT ? Problem.PERMISSION : Problem.OTHER;
    }

    private static CloudPhone createPhone(boolean anyNetwork) {
        return new CloudPhone(getPreferences(), anyNetwork);
    }

    private static Drive createDrive() {
        final String email = getEmail();
        return new Drive(DriveAuth.SERVER, renew -> DriveAuth.getToken(email, renew), FIRST_WAIT);
    }

    private static Vault getVault() throws Sync.OtherKeyException {
        final byte[] key = CloudKey.unlock(getPreferences().getString(KEY_KEY, ""));
        if (key == null) {
            throw new Sync.OtherKeyException();
        }
        return new Vault(key);
    }

    private static Sync createSync(boolean anyNetwork) throws Sync.OtherKeyException {
        final CloudPhone phone = createPhone(anyNetwork);
        return new Sync(createDrive(), getVault(), phone, phone, NotesDatabase.getDevice(), CloudPhone.getDeviceName(), getString(R.string.TextGramCloudOtherVersion));
    }

    /* Conectar */

    /** Ve qué hay en la cuenta con el permiso que acaba de dar la persona. */
    static void open(String token, Answer<Account> answer) {
        work(() -> {
            CloudPhone.deleteTemp();
            final Account account = new Account();
            account.drive = new Drive(DriveAuth.SERVER, renew -> renew ? DriveAuth.getToken(account.email, true) : token, FIRST_WAIT);
            account.email = account.drive.getEmail();
            readKey(account);
            return account;
        }, answer);
    }

    private static void readKey(Account account) throws Exception {
        account.keyItem = Sync.findKey(account.drive.list());
        account.key = account.keyItem == null ? null : Sync.readKey(account.drive, account.keyItem);
    }

    /** Empieza a usar la cuenta con una contraseña nueva. Entrega false si otro teléfono se adelantó con otra: hay que pedirla. */
    static void start(Account account, String password, Answer<Boolean> answer) {
        work(() -> {
            final Drive.Item mine = Sync.writeKey(account.drive, null, Vault.create(), password, NotesBackupUi.KEY_DERIVATION, createPhone(false).createTemp());
            readKey(account);
            if (account.keyItem != null && !account.keyItem.id.equals(mine.id)) {
                account.drive.delete(mine);
            }
            return unlock(account, password);
        }, answer);
    }

    /** Entra con la contraseña que ya tenía. Entrega false si no es esa. */
    static void enter(Account account, String password, Answer<Boolean> answer) {
        work(() -> unlock(account, password), answer);
    }

    private static boolean unlock(Account account, String password) throws Exception {
        final Vault vault;
        try {
            vault = Vault.unlock(account.key, password, NotesBackupUi.KEY_DERIVATION);
        } catch (BackupCrypto.WrongPasswordException e) {
            return false;
        }
        final String key = CloudKey.lock(vault.getKey());
        CloudPhone.onMain(() -> {
            final SharedPreferences before = getPreferences();
            final boolean backup = before.getBoolean(KEY_BACKUP, true), sync = before.getBoolean(KEY_SYNC, true), wifi = before.getBoolean(KEY_WIFI_ONLY, true);
            // lo que se recordaba era de otra cuenta, o de lo que había antes en esta
            before.edit().clear().putString(KEY_EMAIL, account.email).putString(KEY_KEY, key).putBoolean(KEY_BACKUP, backup).putBoolean(KEY_SYNC, sync).putBoolean(KEY_WIFI_ONLY, wifi).apply();
            CloudJob.schedulePeriodic();
            notifyListeners();
            return null;
        });
        return true;
    }

    /** La persona volvió a dar permiso. */
    static void onPermission() {
        getPreferences().edit().putString(KEY_PROBLEM, Problem.NONE.name()).apply();
        run(false, false, null);
    }

    static void changePassword(String password, Answer<Boolean> answer) {
        work(() -> {
            final Drive drive = createDrive();
            final Drive.Item item = Sync.findKey(drive.list());
            if (item == null) {
                throw new Sync.ErasedException();
            }
            final Vault vault = getVault();
            if (!vault.getId().equals(Vault.getId(Sync.readKey(drive, item)))) {
                throw new Sync.OtherKeyException();
            }
            Sync.writeKey(drive, item, vault, password, NotesBackupUi.KEY_DERIVATION, createPhone(false).createTemp());
            return true;
        }, answer);
    }

    /** Este teléfono deja de usar la cuenta. Lo que hay en Drive se queda. */
    static void disconnect(Runnable onDone) {
        work(() -> {
            createSync(false).leave();
            return true;
        }, (result, problem) -> { // si no hay internet, los demás lo seguirán viendo en su lista y no pasa nada más
            forget();
            onDone.run();
        });
    }

    static void erase(Answer<Boolean> answer) {
        erase(createDrive(), answer);
    }

    /** Para empezar de nuevo si se olvidó la contraseña. */
    static void erase(Account account, Answer<Boolean> answer) {
        erase(account.drive, answer);
    }

    private static void erase(Drive drive, Answer<Boolean> answer) {
        work(() -> {
            Sync.erase(drive);
            return true;
        }, (result, problem) -> {
            if (problem == Problem.NONE) {
                forget();
            }
            answer.run(result, problem);
        });
    }

    private static void forget() {
        getPreferences().edit().clear().apply();
        CloudKey.forget();
        CloudJob.cancel();
        changed = false;
        notifyListeners();
    }

    static void remove(Sync.Device device, Answer<Boolean> answer) {
        work(() -> {
            createSync(false).remove(device);
            return true;
        }, (result, problem) -> {
            notifyListeners();
            answer.run(result, problem);
        });
    }

    /* Recuperar */

    static void getCopies(Answer<List<Sync.Copy>> answer) {
        work(() -> createSync(false).getCopies(), answer);
    }

    static void read(Sync.Copy copy, Answer<Snapshot> answer) {
        work(() -> createSync(false).read(copy.item), answer);
    }

    /** Lo más nuevo que haya en la cuenta; null si no hay nada. */
    static void getNewest(Answer<Snapshot> answer) {
        work(() -> createSync(false).getNewest(), answer);
    }

    /** Agrega lo que falta aquí. Entrega cuántas notas y cuántas tareas fueron; sus documentos se bajan después. */
    static void restore(Snapshot copy, Answer<int[]> answer) {
        whenLoaded(() -> work(() -> {
            final String mark = formatString(R.string.TextGramCloudCopyOf, LocaleController.formatDateChat(copy.time / 1000));
            final int failures = NotesDatabase.getFailures();
            int[] counts = null;
            while (counts == null) { // casi nunca pasa de una: solo si justo entonces se creó un archivo con uno de esos nombres
                final CloudPhone phone = createPhone(false);
                final Snapshot local = phone.getSnapshot();
                final Restore restore = new Restore(local, copy, new DocNames(local, phone), mark);
                counts = CloudPhone.onMain(() -> {
                    if (!CloudPhone.setDocuments(restore.docs)) {
                        return null;
                    }
                    LabelsStore.getInstance().merge(restore.labels);
                    NotesStore.getInstance().merge(restore.notes, null);
                    return new int[]{restore.notes.size(), TasksStore.getInstance().merge(restore.tasks, null)};
                });
            }
            CloudPhone.flush(failures);
            return counts;
        }, (counts, problem) -> {
            answer.run(counts, problem);
            if (problem == Problem.NONE && counts[0] > 0) {
                run(false, true, null);
            }
        }));
    }
}
