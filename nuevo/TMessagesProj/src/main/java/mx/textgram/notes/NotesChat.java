/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.LocaleController.formatPluralString;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.text.TextUtils;
import android.view.View;

import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.ChatActivityEnterView;
import org.telegram.ui.Components.ItemOptions;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;
import mx.textgram.scan.ScanFiles;

/**
 * El chat desde el que se abrieron las notas: ahí llega lo que se elige en ellas.
 *
 * Nada se manda solo. El texto queda en el mensaje, para corregirlo antes de enviarlo, y antes de mandar un documento se pregunta.
 */
public final class NotesChat {

    /** Lo que tarda en cerrarse una pantalla. Antes de eso el chat todavía puede poner su borrador encima de lo que se escriba. */
    private static final long CLOSING = 350;

    private final ChatActivity chat;

    private NotesChat(ChatActivity chat) {
        this.chat = chat;
    }

    /** false en los mensajes programados, las respuestas rápidas y otros lugares donde lo elegido no llegaría a un chat en ese momento. */
    public static boolean canOpen(ChatActivity chat) {
        final int mode = chat.getChatMode();
        return FeatureGate.isOpen(PlanCatalog.Feature.NOTES_IN_CHAT) && (mode == ChatActivity.MODE_DEFAULT || mode == ChatActivity.MODE_SUGGESTIONS) && !chat.isReport();
    }

    public static void open(ChatActivity chat) {
        chat.presentFragment(new NotesActivity(new NotesChat(chat)));
    }

    /** El campo del mensaje; null si en ese chat no se puede escribir, o si se está cambiando uno que ya se mandó. */
    @Nullable
    public static ChatActivityEnterView getMessageField(ChatActivity chat) {
        final ChatActivityEnterView field = chat.getChatActivityEnterView();
        final boolean canWrite = chat.getCurrentChat() == null || ChatObject.canSendPlain(chat.getCurrentChat());
        // si no se puede mandar nada, en su lugar está otro botón: «Unirse», «Iniciar», «Desbloquear»
        return canWrite && field != null && field.getVisibility() == View.VISIBLE && field.getEditField() != null && !field.isEditingMessage() ? field : null;
    }

    /** Lo pone después de lo que ya se haya escrito. */
    public static void addText(ChatActivityEnterView field, String text) {
        final CharSequence before = field.getFieldText();
        field.setFieldText(before == null ? text : TextUtils.concat(before, "\n\n", text));
    }

    private boolean canSendFiles() {
        final ChatActivityEnterView field = chat.getChatActivityEnterView();
        return field != null && field.getVisibility() == View.VISIBLE && !field.isEditingMessage() && (chat.getCurrentChat() == null || ChatObject.canSendDocument(chat.getCurrentChat()));
    }

    String getName() {
        return MessageNotes.getChatName(chat.getCurrentAccount(), chat.getDialogId());
    }

    boolean canWrite() {
        return getMessageField(chat) != null;
    }

    /** true si la nota se guardó de un mensaje de este chat. */
    boolean isOrigin(Note note) {
        final Note.Origin origin = note.getOrigin();
        return origin != null && origin.chat == chat.getDialogId() && origin.account == UserConfig.getInstance(chat.getCurrentAccount()).getClientUserId();
    }

    /* Lo que se puede hacer con una nota o con un documento. Devuelven false si nada */

    boolean addOptions(BaseFragment from, ItemOptions options, Note note) {
        return addOptions(from, options, R.string.TextGramChatWrite, note.getShareText(), note.scans);
    }

    boolean addOptions(BaseFragment from, ItemOptions options, Note.Scan scan) {
        final DocumentsStore.Doc doc = DocumentsStore.canRead() ? DocumentsStore.getInstance().getDoc(scan.fileName) : null;
        final ArrayList<Note.Scan> scans = new ArrayList<>();
        scans.add(scan);
        return addOptions(from, options, R.string.TextGramChatWriteDocument, doc == null ? "" : DocumentsStore.toPlain(doc.text), scans);
    }

    private boolean addOptions(BaseFragment from, ItemOptions options, int write, String text, List<Note.Scan> scans) {
        final ArrayList<String> files = new ArrayList<>();
        for (Note.Scan scan : scans) {
            final File file = ScanFiles.get(scan.fileName);
            if (file != null && file.isFile()) {
                files.add(file.getAbsolutePath());
            }
        }
        final boolean canWrite = !text.isEmpty() && canWrite(), canSend = !files.isEmpty() && canSendFiles();
        options
            .addIf(canWrite, R.drawable.msg_edit, getString(write), () -> write(from, text))
            .addIf(canSend, R.drawable.msg_send, formatPluralString("TextGramChatSend", files.size()), () -> askSend(from, files));
        return canWrite || canSend;
    }

    void write(BaseFragment from, Note note) {
        write(from, note.getShareText());
    }

    private void write(BaseFragment from, String text) {
        close(from, () -> {
            final ChatActivityEnterView field = getMessageField(chat);
            if (field != null && !text.isEmpty()) {
                addText(field, text);
                field.openKeyboard();
            }
        });
    }

    private void askSend(BaseFragment from, ArrayList<String> files) {
        if (from.getParentActivity() == null) {
            return;
        }
        final StringBuilder names = new StringBuilder();
        for (String file : files) {
            names.append(names.length() > 0 ? "\n" : "").append(new File(file).getName());
        }
        from.showDialog(new AlertDialog.Builder(from.getParentActivity(), from.getResourceProvider())
            .setTitle(formatString(R.string.TextGramChatSendTo, getName()))
            .setMessage(names)
            .setPositiveButton(getString(R.string.Send), (dialog, which) -> close(from, () -> send(files)))
            .setNegativeButton(getString(R.string.Cancel), null)
            .create());
    }

    /** Como si se hubieran elegido con «Adjuntar»: con la respuesta, el tema y los límites del chat. */
    private void send(ArrayList<String> files) {
        AlertsCreator.ensurePaidMessageConfirmation(chat.getCurrentAccount(), chat.getDialogId(), files.size(), stars -> chat.didSelectFiles(files, null, null, new ArrayList<>(), true, 0, 0, 0, false, stars));
    }

    /** Cierra las notas que se abrieron encima del chat, y ya en él hace lo que sigue. */
    private void close(BaseFragment from, Runnable then) {
        final INavigationLayout layout = from.getParentLayout();
        if (layout == null) {
            return;
        }
        boolean above = false;
        for (BaseFragment fragment : new ArrayList<>(layout.getFragmentStack())) {
            above |= fragment instanceof NotesActivity && ((NotesActivity) fragment).isFor(this);
            if (above && fragment != from) {
                fragment.removeSelfFromStack();
            }
        }
        from.finishFragment();
        AndroidUtilities.runOnUIThread(() -> {
            if (chat.getParentLayout() != null) { // pudo cerrarse: por ejemplo, si sacaron a la persona del grupo
                then.run();
            }
        }, CLOSING);
    }
}
