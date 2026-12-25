/*
 * TextGram: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import android.os.Bundle;
import android.text.TextUtils;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.DialogsActivity;

import java.io.File;
import java.util.ArrayList;

import mx.textgram.scan.ScanFiles;

/** Manda una nota, con su texto y sus documentos, a uno o varios chats (también a Mensajes guardados). */
final class NoteSender {

    private NoteSender() {
    }

    static void send(BaseFragment parent, Note note) {
        final String text = note.getShareText();
        final ArrayList<String> files = new ArrayList<>();
        for (Note.Scan scan : note.scans) {
            final File file = ScanFiles.get(scan.fileName);
            if (file != null && file.exists()) {
                files.add(file.getAbsolutePath());
            }
        }
        if (text.isEmpty() && files.isEmpty()) {
            return;
        }

        final Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putBoolean("canSelectTopics", true);
        args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_FORWARD);
        // con estos textos, tocar un chat solo lo marca: la nota sale hasta que se confirma con el botón de enviar
        args.putString("selectAlertString", LocaleController.getString(R.string.SendMessagesToText));
        args.putString("selectAlertStringGroup", LocaleController.getString(R.string.SendMessagesToGroupText));
        final DialogsActivity picker = new DialogsActivity(args);
        picker.setDelegate((fragment, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
            final int account = fragment.getCurrentAccount();
            final ArrayList<MessagesStorage.TopicKey> targets = new ArrayList<>(dids);
            final String comment = message == null ? "" : message.toString().trim();
            final int count = (text.isEmpty() ? 0 : 1) + files.size() + (comment.isEmpty() ? 0 : 1);
            for (MessagesStorage.TopicKey key : targets) {
                if (AlertsCreator.checkSlowMode(fragment.getParentActivity(), account, key.dialogId, count > 1)) {
                    return false;
                }
            }
            AlertsCreator.ensurePaidMessagesMultiConfirmationTopicKeys(account, targets, count, prices -> {
                for (MessagesStorage.TopicKey key : targets) {
                    final Long price = prices == null ? null : prices.get(key.dialogId);
                    sendTo(account, key, comment, text, files, notify, scheduleDate, scheduleRepeatPeriod, price == null ? 0 : price);
                }
                if (topicsFragment != null) {
                    topicsFragment.removeSelfFromStack();
                }
                fragment.finishFragment();
                showSent(parent, account, targets);
            });
            return true;
        });
        parent.presentFragment(picker);
    }

    private static void sendTo(int account, MessagesStorage.TopicKey key, String comment, String text, ArrayList<String> files, boolean notify, int scheduleDate, int scheduleRepeatPeriod, long payStars) {
        final AccountInstance accountInstance = AccountInstance.getInstance(account);
        MessageObject topicMessage = null;
        if (key.topicId != 0) {
            final TLRPC.TL_forumTopic topic = accountInstance.getMessagesController().getTopicsController().findTopic(-key.dialogId, key.topicId);
            if (topic != null && topic.topicStartMessage != null) {
                topicMessage = new MessageObject(account, topic.topicStartMessage, false, false);
                topicMessage.isTopicMainMessage = true;
            }
        }
        sendText(accountInstance, key.dialogId, topicMessage, comment, notify, scheduleDate, scheduleRepeatPeriod, payStars);
        sendText(accountInstance, key.dialogId, topicMessage, text, notify, scheduleDate, scheduleRepeatPeriod, payStars);
        if (!files.isEmpty()) {
            SendMessagesHelper.prepareSendingDocuments(accountInstance, new ArrayList<>(files), new ArrayList<>(files), null, null, null, null, key.dialogId, topicMessage, topicMessage, null, null, null, notify, scheduleDate, scheduleRepeatPeriod, null, null, 0, false, payStars, 0, null);
        }
    }

    private static void sendText(AccountInstance accountInstance, long dialogId, MessageObject topicMessage, String text, boolean notify, int scheduleDate, int scheduleRepeatPeriod, long payStars) {
        if (TextUtils.isEmpty(text)) {
            return;
        }
        final int limit = Math.max(1, accountInstance.getMessagesController().getMaxMessageLength());
        for (int start = 0; start < text.length(); ) {
            int end = Math.min(start + limit, text.length());
            if (end < text.length() && end - start > 1 && Character.isHighSurrogate(text.charAt(end - 1))) {
                end--; // no partir un emoji entre dos mensajes
            }
            final SendMessagesHelper.SendMessageParams params = SendMessagesHelper.SendMessageParams.of(text.substring(start, end), dialogId, topicMessage, topicMessage, null, true, null, null, null, notify, scheduleDate, scheduleRepeatPeriod, null, false);
            params.payStars = payStars;
            accountInstance.getSendMessagesHelper().sendMessage(params);
            start = end;
        }
    }

    private static void showSent(BaseFragment parent, int account, ArrayList<MessagesStorage.TopicKey> targets) {
        final CharSequence text;
        if (targets.size() > 1) {
            text = LocaleController.formatPluralStringComma("FwdMessageToManyChats", targets.size());
        } else {
            final long dialogId = targets.get(0).dialogId;
            if (dialogId == UserConfig.getInstance(account).getClientUserId()) {
                text = LocaleController.getString(R.string.FwdMessageToSavedMessages);
            } else {
                text = LocaleController.formatString(dialogId > 0 ? R.string.FwdMessageToUser : R.string.FwdMessageToGroup, DialogObject.getShortName(dialogId));
            }
        }
        if (BulletinFactory.canShowBulletin(parent)) {
            BulletinFactory.of(parent).createSimpleBulletin(R.raw.forward, text).show();
        }
    }
}
