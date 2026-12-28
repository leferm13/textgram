/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.pruebas;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.SQLite.SQLiteCursor;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_update;

import java.util.ArrayList;

import mx.textgram.PinnedChats;
import mx.textgram.Accounts;

/**
 * Para revisar los chats fijados y las cuentas: hace lo que se le pide y anota en el registro cómo quedó todo.
 * am broadcast -n mx.feraga.app/mx.textgram.pruebas.Fijados --ei vuelta 1 --es que fijar --es chats 9001,9002
 *
 * que: nada, fijar, quitar (como el botón de la lista), otro-aparato-fija, otro-aparato-quita, llega-lista (lo que manda
 * Telegram), archivar, desarchivar, borrar.
 */
public final class Fijados extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        final int cuenta = UserConfig.selectedAccount;
        final MessagesController controller = MessagesController.getInstance(cuenta);
        final String que = intent.getStringExtra("que");
        final ArrayList<Long> chats = new ArrayList<>();
        if (intent.getStringExtra("chats") != null) {
            for (String id : intent.getStringExtra("chats").split(",")) {
                chats.add(Long.parseLong(id));
            }
        }
        switch (que == null ? "nada" : que) {
            case "fijar":
            case "quitar":
                for (long id : chats) {
                    PinnedChats.getInstance(cuenta).toggle(id, que.equals("fijar"));
                }
                controller.reorderPinnedDialogs(0, null, 0);
                break;
            case "otro-aparato-fija":
            case "otro-aparato-quita":
                final ArrayList<TLRPC.Update> avisos = new ArrayList<>();
                for (long id : chats) {
                    final TL_update.TL_updateDialogPinned aviso = new TL_update.TL_updateDialogPinned();
                    aviso.pinned = que.equals("otro-aparato-fija");
                    final TLRPC.TL_dialogPeer con = new TLRPC.TL_dialogPeer();
                    con.peer = controller.getPeer(id);
                    aviso.peer = con;
                    avisos.add(aviso);
                }
                controller.processUpdateArray(avisos, null, null, false, 0);
                break;
            case "llega-lista": // lo mismo que hace loadPinnedDialogs con la respuesta
                for (TLRPC.Dialog dialog : controller.getDialogs(0)) {
                    if (dialog.pinned) {
                        dialog.pinned = false;
                        dialog.pinnedNum = 0;
                    }
                }
                final ArrayList<Integer> numeros = new ArrayList<>();
                for (int i = 0; i < chats.size(); i++) {
                    controller.dialogs_dict.get(chats.get(i)).pinned = true;
                    controller.dialogs_dict.get(chats.get(i)).pinnedNum = chats.size() - i;
                    numeros.add(chats.size() - i);
                }
                controller.sortDialogs(null);
                MessagesStorage.getInstance(cuenta).unpinAllDialogsExceptNew(chats, 0);
                MessagesStorage.getInstance(cuenta).setDialogsPinned(chats, numeros);
                NotificationCenter.getInstance(cuenta).postNotificationName(NotificationCenter.dialogsNeedReload);
                break;
            case "archivar":
            case "desarchivar":
                controller.addDialogToFolder(chats, que.equals("archivar") ? 1 : 0, -1, null, 0);
                break;
            case "borrar":
                for (long id : chats) {
                    controller.deleteDialog(id, 0);
                }
                break;
        }
        // cuando ya se haya escrito lo que estuviera pendiente
        final MessagesStorage storage = MessagesStorage.getInstance(cuenta);
        AndroidUtilities.runOnUIThread(() -> storage.getStorageQueue().postRunnable(() -> {
            final JSONArray base = new JSONArray();
            try {
                final SQLiteCursor cursor = storage.getDatabase().queryFinalized("SELECT did, pinned FROM dialogs WHERE pinned != 0 AND folder_id = 0 ORDER BY pinned DESC");
                while (cursor.next()) {
                    if (!DialogObject.isFolderDialogId(cursor.longValue(0))) base.put(new JSONArray().put(cursor.longValue(0)).put(cursor.intValue(1)));
                }
                cursor.dispose();
            } catch (Exception e) {
                base.put(e.toString());
            }
            AndroidUtilities.runOnUIThread(() -> anotar("vuelta " + intent.getIntExtra("vuelta", 0), cuenta, base));
        }), 700);
    }

    /** base: los que en la base de datos tienen número, si se consultó. */
    static void anotar(String cual, int cuenta, JSONArray base) {
        try {
            final MessagesController controller = MessagesController.getInstance(cuenta);
            final JSONArray lista = new JSONArray();
            for (TLRPC.Dialog dialog : controller.getDialogs(0)) {
                if (dialog.pinned && !(dialog instanceof TLRPC.TL_dialogFolder)) {
                    lista.put(new JSONArray().put(dialog.id).put(dialog.pinnedNum));
                }
            }
            final JSONArray abiertas = new JSONArray(); // las cuentas con sesión
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (UserConfig.getInstance(a).isClientActivated()) {
                    abiertas.put(a);
                }
            }
            Log.i("FERAGA", cual + " " + new JSONObject()
                .put("cuenta", cuenta).put("cuentas", abiertas).put("cuentas_max", Accounts.getLimit())
                .put("lista", lista).put("base", base == null ? new JSONArray() : base).put("aqui", UserConfig.getInstance(cuenta).getPreferences().getString("textgramPinnedChats", ""))
                .put("servidor", DatosDePrueba.ordenMandado == null ? JSONObject.NULL : new JSONArray(DatosDePrueba.ordenMandado))
                .put("chats", controller.getDialogs(0).size()));
            DatosDePrueba.ordenMandado = null; // la próxima vez, solo lo que se mande desde ahora
        } catch (Exception e) {
            Log.i("FERAGA", cual + " " + e);
        }
    }
}
