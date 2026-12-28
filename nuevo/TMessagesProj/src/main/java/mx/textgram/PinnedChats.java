/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.SharedPreferences;
import android.text.TextUtils;

import org.telegram.messenger.BaseController;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;

import java.util.ArrayList;

import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;

/**
 * Los chats que se fijan de más.
 *
 * Telegram guarda en su servidor los chats fijados y solo acepta 5 (10 con Telegram Premium). Los primeros se fijan ahí, como
 * siempre, y se ven en todos los aparatos; los demás se guardan aquí y se quedan en este teléfono.
 *
 * En la lista van juntos, primero los de Telegram. Para que el resto de la app los trate igual, a los de aquí también se les
 * pone «pinned», pero con un número negativo en pinnedNum: -1 el primero, -2 el siguiente… Ese número nunca llega a la base de
 * datos ni al servidor, y se vuelve a poner cada vez que se ordena la lista, por si algo que llegó del servidor lo quitó.
 */
public final class PinnedChats extends BaseController {

    private static final int LIMIT = 20;

    private static final String KEY = "textgramPinnedChats";

    private static final PinnedChats[] instances = new PinnedChats[UserConfig.MAX_ACCOUNT_COUNT];

    public static synchronized PinnedChats getInstance(int account) {
        if (instances[account] == null) {
            instances[account] = new PinnedChats(account);
        }
        return instances[account];
    }

    private static boolean isOpen() {
        return FeatureGate.isOpen(PlanCatalog.Feature.MORE_PINNED_CHATS);
    }

    /** Cuántos se pueden fijar en la lista principal. official: los que deja Telegram. */
    public static int getLimit(int official) {
        return isOpen() ? Math.max(official, LIMIT) : official;
    }

    /** Siempre devuelve true, para escribir «if (!showLimit(...))» antes del aviso de la app oficial. */
    public static boolean showLimit(BaseFragment fragment, int limit) {
        if (fragment.getParentActivity() != null) {
            fragment.showDialog(new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider())
                .setTitle(getString(R.string.TextGramPinnedLimit))
                .setMessage(formatString(R.string.TextGramPinnedLimitText, limit))
                .setPositiveButton(getString(R.string.OK), null)
                .create());
        }
        return true;
    }

    /** De quién es la lista: ese lugar puede cambiar de cuenta. */
    private long owner;
    private ArrayList<Long> ids = new ArrayList<>();

    private PinnedChats(int account) {
        super(account);
    }

    /** Los que se fijaron en este teléfono, en orden. Quien la reciba no debe cambiarla. */
    private synchronized ArrayList<Long> get() {
        final long user = getUserConfig().getClientUserId();
        if (owner != user) {
            owner = user;
            ids = new ArrayList<>();
            // está entre los datos de la cuenta, que la app borra al cerrar la sesión
            for (String id : getUserConfig().getPreferences().getString(KEY, "").split(",")) {
                if (!id.isEmpty()) {
                    ids.add(Long.parseLong(id));
                }
            }
        }
        return ids;
    }

    private synchronized void set(ArrayList<Long> list) {
        if (list.equals(get())) {
            return;
        }
        ids = list;
        final SharedPreferences.Editor editor = getUserConfig().getPreferences().edit();
        if (list.isEmpty()) {
            editor.remove(KEY);
        } else {
            editor.putString(KEY, TextUtils.join(",", list));
        }
        editor.apply();
    }

    private static boolean isHere(TLRPC.Dialog dialog) {
        return dialog.pinned && dialog.pinnedNum < 0;
    }

    private int getServerLimit() {
        final MessagesController controller = getMessagesController();
        return getUserConfig().isPremium() ? controller.config.maxPinnedDialogsCountPremium.get() : controller.config.maxPinnedDialogsCountDefault.get();
    }

    /** Se llama cada vez que se van a ordenar los chats. */
    public void apply(ArrayList<TLRPC.Dialog> dialogs) {
        final ArrayList<Long> pinned = isOpen() ? get() : new ArrayList<>();
        for (int a = 0, N = dialogs.size(); a < N; a++) { // los que se quitaron de la lista
            final TLRPC.Dialog dialog = dialogs.get(a);
            if (dialog.pinnedNum < 0 && (dialog.folder_id != 0 || !pinned.contains(dialog.id))) {
                dialog.pinned = false;
                dialog.pinnedNum = 0;
            }
        }
        ArrayList<Long> remaining = null;
        for (int a = 0; a < pinned.size(); a++) {
            final Long id = pinned.get(a);
            final TLRPC.Dialog dialog = getMessagesController().dialogs_dict.get(id);
            if (dialog == null || dialog.folder_id != 0) {
                continue; // todavía no se carga, o está archivado
            }
            if (dialog.pinned && dialog.pinnedNum >= 0) { // desde otro aparato se fijó en Telegram
                if (remaining == null) {
                    remaining = new ArrayList<>(pinned);
                }
                remaining.remove(id);
            } else {
                dialog.pinned = true;
                dialog.pinnedNum = -1 - a;
            }
        }
        if (remaining != null) {
            set(remaining);
        }
    }

    /** Fija un chat o lo quita, a petición de la persona. Devuelve false si no se pudo. */
    public boolean toggle(long dialogId, boolean pin) {
        final MessagesController controller = getMessagesController();
        final TLRPC.Dialog dialog = controller.dialogs_dict.get(dialogId);
        if (dialog == null || dialog.pinned == pin || dialog.folder_id != 0 || !isOpen() || (pin ? DialogObject.isEncryptedDialog(dialogId) || countInServer(controller.getDialogs(0)) < getServerLimit() : !isHere(dialog))) {
            return controller.pinDialog(dialogId, pin, null, -1); // la app manda después todo el orden al servidor, con reorderPinnedDialogs
        }
        final ArrayList<Long> list = new ArrayList<>(get());
        list.remove(dialogId);
        if (pin) {
            list.add(0, dialogId);
        }
        set(list);
        controller.sortDialogs(null);
        final ArrayList<TLRPC.Dialog> dialogs = controller.getDialogs(0);
        if (!pin && !dialogs.isEmpty() && dialogs.get(dialogs.size() - 1) == dialog && !controller.isDialogsEndReached(0)) {
            dialogs.remove(dialogs.size() - 1); // como en pinDialog: entre el anterior y este puede haber otros sin cargar
        }
        getNotificationCenter().postNotificationName(NotificationCenter.dialogsNeedReload);
        return true;
    }

    private static int countInServer(ArrayList<TLRPC.Dialog> dialogs) {
        int count = 0;
        for (TLRPC.Dialog dialog : dialogs) {
            if (dialog.pinned && dialog.pinnedNum >= 0 && !(dialog instanceof TLRPC.TL_dialogFolder) && !DialogObject.isEncryptedDialog(dialog.id)) {
                count++;
            }
        }
        return count;
    }

    /** Un chat que se fijó en Telegram, o que se borró, deja de ser de los de este teléfono. */
    public void release(TLRPC.Dialog dialog) {
        if (dialog == null || !isHere(dialog)) {
            return;
        }
        final ArrayList<Long> list = new ArrayList<>(get());
        list.remove(dialog.id);
        set(list);
        dialog.pinned = false;
        dialog.pinnedNum = 0;
    }

    /** Mientras se arrastra un chat fijado, la app intercambia su número con el del vecino: aquí se guarda el orden que va quedando. */
    public void readOrder(ArrayList<TLRPC.Dialog> dialogs) {
        if (!isOpen()) {
            return;
        }
        final ArrayList<Long> list = new ArrayList<>();
        for (int a = 0, N = dialogs.size(); a < N; a++) {
            if (isHere(dialogs.get(a))) {
                list.add(dialogs.get(a).id);
            }
        }
        for (Long id : get()) { // los que no están a la vista porque todavía no se cargan
            final TLRPC.Dialog dialog = getMessagesController().dialogs_dict.get(id);
            if (!list.contains(id) && (dialog == null || dialog.folder_id == 0 && isHere(dialog))) {
                list.add(id);
            }
        }
        set(list);
        renumber();
    }

    /**
     * Reparte los fijados según el orden en que se ven: los primeros, hasta donde acepta el servidor, son los de Telegram y los
     * demás se quedan aquí. Los chats secretos no cuentan, porque Telegram tampoco los fija en su servidor.
     */
    public void arrange(ArrayList<TLRPC.Dialog> dialogs) {
        if (!isOpen()) {
            return;
        }
        final ArrayList<TLRPC.Dialog> first = new ArrayList<>();
        int inServer = 0;
        final int limit = Math.max(getServerLimit(), countInServer(dialogs)); // quien dejó Telegram Premium conserva los que tenía
        boolean full = false;
        for (int a = 0, N = dialogs.size(); a < N; a++) {
            final TLRPC.Dialog dialog = dialogs.get(a);
            if (!dialog.pinned || dialog instanceof TLRPC.TL_dialogFolder) {
                continue;
            }
            final boolean counts = !DialogObject.isEncryptedDialog(dialog.id);
            full |= counts && inServer == limit;
            if (full) {
                dialog.pinnedNum = -1; // el número de cada quien se pone abajo
            } else {
                first.add(dialog);
                if (counts) {
                    inServer++;
                }
            }
        }
        for (int a = 0; a < first.size(); a++) {
            first.get(a).pinnedNum = first.size() - a;
        }
        readOrder(dialogs);
    }

    private void renumber() {
        final ArrayList<Long> list = get();
        for (int a = 0; a < list.size(); a++) {
            final TLRPC.Dialog dialog = getMessagesController().dialogs_dict.get(list.get(a));
            if (dialog != null && isHere(dialog)) {
                dialog.pinnedNum = -1 - a;
            }
        }
    }

    /**
     * Para la consulta que lee los chats por partes, de los más recientes a los más viejos: los de aquí van al principio, porque uno
     * viejo podría no venir en la primera parte. La base de datos no sabe que están fijados.
     */
    public String getSqlOrder(String column) {
        final ArrayList<Long> list = isOpen() ? get() : new ArrayList<>();
        return list.isEmpty() ? "" : column + " IN (" + TextUtils.join(",", list) + ") DESC, ";
    }
}
