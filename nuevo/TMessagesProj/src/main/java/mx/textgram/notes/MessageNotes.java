/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.SparseArray;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.Forum.ForumUtilities;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;
import mx.textgram.scan.ScanFiles;

/**
 * Convierte mensajes de un chat en una nota, que recuerda de cuál salió para poder volver a él.
 *
 * La nota lleva el texto, las fotos (juntas en un PDF) y los PDF que ya estén en el teléfono. De lo demás dice qué era: sigue en
 * el chat. No se le avisa a nadie ni se manda nada a Telegram.
 */
public final class MessageNotes {

    /** Lo más grande se queda en el chat: copiarlo ocuparía el doble de espacio. */
    private static final long MAX_FILE = 100L * 1024 * 1024;
    private static final long MAX_IMAGE = 48L * 1024 * 1024;

    private MessageNotes() {
    }

    /* Qué se puede guardar */

    public static boolean canSave(int chatMode, MessageObject message) {
        return FeatureGate.isOpen(PlanCatalog.Feature.MESSAGE_TO_NOTE) && isAllowed(chatMode, message);
    }

    /**
     * Lo mismo que Telegram deja copiar o reenviar. No se guarda lo que alguien protegió, lo que se borra al verse ni nada de un
     * chat secreto, que no debe dejar rastro.
     */
    public static boolean isAllowed(int chatMode, MessageObject message) {
        if (message == null || message.messageOwner == null || message.contentType != 0 || message.getId() <= 0) {
            return false; // un aviso del chat, o algo que todavía no termina de mandarse
        }
        if (chatMode != ChatActivity.MODE_DEFAULT && chatMode != ChatActivity.MODE_PINNED && chatMode != ChatActivity.MODE_SAVED && chatMode != ChatActivity.MODE_SEARCH) {
            return false; // mensajes programados, respuestas rápidas y otros que no están en un chat
        }
        final TLRPC.Message owner = message.messageOwner;
        if (owner.action != null && !(owner.action instanceof TLRPC.TL_messageActionEmpty)) {
            return false;
        }
        final long chat = message.getDialogId();
        if (chat == 0 || DialogObject.isEncryptedDialog(chat) || chat == UserObject.VERIFY) {
            return false;
        }
        if (owner.noforwards || MessagesController.getInstance(message.currentAccount).isPeerNoForwards(chat)) {
            return false;
        }
        if (message.scheduled || message.isSponsored() || message.isEphemeral() || message.isExpiredStory() || message.type == MessageObject.TYPE_PAID_MEDIA) {
            return false;
        }
        final TLRPC.MessageMedia media = MessageObject.getMedia(owner);
        return media == null || media.ttl_seconds == 0;
    }

    /** true si todos los mensajes marcados se pueden guardar. */
    public static boolean canSave(int chatMode, SparseArray<MessageObject>[] selected) {
        boolean any = false;
        for (SparseArray<MessageObject> messages : selected) {
            for (int i = 0; i < messages.size(); i++) {
                if (!canSave(chatMode, messages.valueAt(i))) {
                    return false;
                }
                any = true;
            }
        }
        return any;
    }

    /** Los mensajes marcados en el orden del chat. En el segundo grupo van los de antes de que el grupo se hiciera grande. */
    public static ArrayList<MessageObject> inOrder(SparseArray<MessageObject>[] selected) {
        final ArrayList<MessageObject> result = new ArrayList<>();
        for (int a = selected.length - 1; a >= 0; a--) {
            for (int i = 0; i < selected[a].size(); i++) {
                result.add(selected[a].valueAt(i));
            }
        }
        return result;
    }

    /* Guardar */

    public static void save(BaseFragment fragment, List<MessageObject> selected) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null || selected.isEmpty()) {
            return;
        }
        final ArrayList<MessageObject> messages = new ArrayList<>(selected);
        final Note.Origin origin = createOrigin(messages.get(0));
        final AlertDialog progress = NotesBackupUi.showProgress(activity); // las fotos pueden tardar un momento
        Utilities.globalQueue.postRunnable(() -> {
            Note created;
            try {
                created = create(messages, origin);
            } catch (Exception e) {
                FileLog.e(e);
                created = null;
            }
            final Note note = created;
            AndroidUtilities.runOnUIThread(() -> {
                progress.dismiss();
                if (note == null || note.isEmpty()) {
                    showError(fragment, R.string.TextGramNoteSaveError);
                    return;
                }
                NotesStore.getInstance().save(note, true);
                if (BulletinFactory.canShowBulletin(fragment)) { // cinco segundos: lo de siempre no alcanza para leerlo y tocar «Abrir»
                    BulletinFactory.of(fragment).createSimpleBulletin(R.raw.saved_messages, getString(R.string.TextGramNoteSaved), getString(R.string.TextGramNoteOpen), Bulletin.DURATION_PROLONG, () -> fragment.presentFragment(new NoteEditActivity(note))).show();
                }
            });
        });
    }

    /** null si no se puede volver a él. */
    public static Note.Origin createOrigin(MessageObject message) {
        final long chat = message.getDialogId();
        final long account = UserConfig.getInstance(message.currentAccount).getClientUserId();
        final TLRPC.Chat group = chat < 0 ? MessagesController.getInstance(message.currentAccount).getChat(-chat) : null;
        final long topic = group != null && group.forum ? MessageObject.getTopicId(message.currentAccount, message.messageOwner, true) : 0;
        return Note.Origin.of(account, chat, topic, message.getId(), message.messageOwner.date, getChatName(message.currentAccount, chat));
    }

    static String getChatName(int account, long chat) {
        return chat == UserConfig.getInstance(account).getClientUserId() ? getString(R.string.SavedMessages) : getName(account, chat);
    }

    /** Junta lo que dicen varios mensajes. Si son de varias personas, dice de quién es cada uno. */
    private static final class Body {
        private final StringBuilder text = new StringBuilder();
        private boolean severalAuthors;
        private long author;

        Body(List<MessageObject> messages) {
            for (MessageObject message : messages) {
                severalAuthors |= message.getFromChatId() != messages.get(0).getFromChatId();
            }
        }

        void add(MessageObject message, String messageText) {
            if (messageText.isEmpty()) {
                return;
            }
            if (text.length() > 0) {
                text.append("\n\n");
            }
            if (severalAuthors && author != message.getFromChatId()) {
                author = message.getFromChatId();
                final String name = getName(message.currentAccount, author);
                if (!name.isEmpty()) {
                    text.append(name).append(":\n");
                }
            }
            text.append(messageText);
        }
    }

    /** Lo que dicen los mensajes, sin sus archivos: de una foto o un video solo dice qué era. */
    public static String getText(List<MessageObject> messages) {
        final Body body = new Body(messages);
        for (MessageObject message : messages) {
            body.add(message, withDescription(message, getText(message)));
        }
        return body.text.toString();
    }

    /** El texto del mensaje y, si traía algo más, qué era. */
    private static String withDescription(MessageObject message, String text) {
        final TLRPC.MessageMedia media = MessageObject.getMedia(message.messageOwner);
        final String description = hasContent(media) ? describe(message, media) : "";
        return description.isEmpty() || text.equals(description) ? text : description + (text.isEmpty() ? "" : "\n" + text);
    }

    private static Note create(List<MessageObject> messages, Note.Origin origin) throws IOException {
        final Note note = new Note();
        final Body body = new Body(messages);
        final ArrayList<File> photos = new ArrayList<>();
        String fileTitle = "";
        for (MessageObject message : messages) {
            String text = getText(message);
            final TLRPC.MessageMedia media = MessageObject.getMedia(message.messageOwner);
            if (hasContent(media)) {
                final File file = isPhoto(media) || isPdf(media) ? getFile(message) : null;
                final File pdf = file != null && isPdf(media) && file.length() <= MAX_FILE ? ScanFiles.copyPdf(file, message.getDocumentName()) : null;
                if (pdf != null) {
                    note.scans.add(new Note.Scan(pdf.getName(), 0));
                    fileTitle = pdf.getName().substring(0, pdf.getName().length() - 4);
                } else if (file != null && isPhoto(media) && file.length() <= MAX_IMAGE) {
                    photos.add(file);
                } else {
                    text = withDescription(message, text);
                }
            }
            body.add(message, text);
        }
        if (!photos.isEmpty()) {
            final String prefix = getString(R.string.TextGramNotePhotos);
            final File pdf = ScanFiles.create(prefix);
            final int pages = pdf == null ? 0 : NoteImages.write(pdf, photos.size(), i -> readFile(photos.get(i)));
            if (pages > 0) {
                note.scans.add(new Note.Scan(pdf.getName(), pages));
            }
            if (pages < photos.size()) {
                body.text.append(body.text.length() > 0 ? "\n\n" : "").append(getString(R.string.TextGramNotePhotoMissing));
            }
            if (fileTitle.isEmpty()) {
                fileTitle = prefix;
            }
        }
        // de una plática entre varios el título es el chat; de lo demás se ve la primera línea, o el nombre del archivo si no hay texto
        note.setContent(body.severalAuthors && origin != null ? origin.name : body.text.length() == 0 ? fileTitle : "", body.text.toString());
        note.setOrigin(origin);
        return note;
    }

    /* Lo que trae un mensaje */

    private static String getText(MessageObject message) {
        final TLRPC.Message owner = message.messageOwner;
        final String restriction = MessagesController.getInstance(message.currentAccount).getRestrictionReason(owner.restriction_reason);
        if (!TextUtils.isEmpty(restriction)) {
            return restriction;
        }
        if (message.richLayout != null && !TextUtils.isEmpty(message.richLayout.joinedText)) {
            return message.richLayout.joinedText.toString().trim();
        }
        final String text = withLinks(owner.message, owner.entities).trim();
        if (text.isEmpty() && message.isVoiceTranscriptionOpen() && !TextUtils.isEmpty(message.getVoiceTranscription())) {
            return message.getVoiceTranscription().toString().trim();
        }
        if (text.isEmpty() && !hasContent(MessageObject.getMedia(owner)) && message.messageText != null) {
            return message.messageText.toString().trim();
        }
        return text;
    }

    /** El texto con la dirección al lado de cada enlace que solo muestra una palabra: en una nota no se puede tocar esa palabra. */
    static String withLinks(String text, List<TLRPC.MessageEntity> entities) {
        if (text == null) {
            return "";
        }
        if (entities == null || entities.isEmpty()) {
            return text;
        }
        final ArrayList<TLRPC.MessageEntity> links = new ArrayList<>();
        for (TLRPC.MessageEntity entity : entities) {
            final int end = entity.offset + entity.length;
            if (entity instanceof TLRPC.TL_messageEntityTextUrl && !TextUtils.isEmpty(entity.url) && entity.offset >= 0 && entity.length > 0 && end <= text.length() && !text.substring(entity.offset, end).contains(entity.url)) {
                links.add(entity);
            }
        }
        links.sort((a, b) -> Integer.compare(b.offset + b.length, a.offset + a.length)); // de atrás para adelante, para no mover los que faltan
        final StringBuilder result = new StringBuilder(text);
        for (TLRPC.MessageEntity link : links) {
            result.insert(link.offset + link.length, " (" + link.url + ")");
        }
        return result.toString();
    }

    /** true si trae algo más que texto. La vista previa de un enlace no cuenta: el enlace ya está en el texto. */
    private static boolean hasContent(TLRPC.MessageMedia media) {
        return media != null && !(media instanceof TLRPC.TL_messageMediaEmpty) && !(media instanceof TLRPC.TL_messageMediaWebPage);
    }

    private static boolean isPhoto(TLRPC.MessageMedia media) {
        if (media instanceof TLRPC.TL_messageMediaPhoto) {
            return true;
        }
        final TLRPC.Document document = getDocument(media);
        return document != null && document.mime_type != null && document.mime_type.toLowerCase(Locale.ROOT).startsWith("image/")
            && !MessageObject.isGifDocument(document) && !MessageObject.isStickerDocument(document) && !MessageObject.isAnimatedStickerDocument(document, true);
    }

    private static boolean isPdf(TLRPC.MessageMedia media) {
        final TLRPC.Document document = getDocument(media);
        return document != null && ("application/pdf".equalsIgnoreCase(document.mime_type) || FileLoader.getDocumentFileName(document).toLowerCase(Locale.ROOT).endsWith(".pdf"));
    }

    private static TLRPC.Document getDocument(TLRPC.MessageMedia media) {
        return media instanceof TLRPC.TL_messageMediaDocument ? media.document : null;
    }

    /** Lo que se escribe en lugar de algo que la nota no puede llevar. */
    private static String describe(MessageObject message, TLRPC.MessageMedia media) {
        if (media.geo != null) {
            final String place = join(", ", media.title, media.address);
            final String map = String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", media.geo.lat, media.geo._long);
            return place.isEmpty() ? map : place + "\n" + map;
        }
        if (media instanceof TLRPC.TL_messageMediaContact) {
            final String phone = TextUtils.isEmpty(media.phone_number) || media.phone_number.startsWith("+") ? media.phone_number : "+" + media.phone_number;
            return join("\n", ContactsController.formatName(media.first_name, media.last_name), phone);
        }
        if (media instanceof TLRPC.TL_messageMediaPoll) {
            final TLRPC.Poll poll = ((TLRPC.TL_messageMediaPoll) media).poll;
            final StringBuilder text = new StringBuilder(poll.question.text);
            for (TLRPC.PollAnswer answer : poll.answers) {
                text.append("\n- ").append(answer.text.text);
            }
            return text.toString();
        }
        if (media instanceof TLRPC.TL_messageMediaToDo) {
            final TLRPC.TodoList list = ((TLRPC.TL_messageMediaToDo) media).todo;
            final StringBuilder text = new StringBuilder(list.title.text);
            for (TLRPC.TodoItem item : list.list) {
                text.append("\n- ").append(item.title.text);
            }
            return text.toString();
        }
        final TLRPC.Document document = getDocument(media);
        String name = message.isMusic() ? join(" - ", message.getMusicAuthor(false), message.getMusicTitle(false)) : "";
        if (name.isEmpty() && document != null && (message.isMusic() || message.isDocument() && !message.isGif() && !message.isRoundVideo())) {
            name = FileLoader.getDocumentFileName(document);
        }
        if (TextUtils.isEmpty(name)) {
            name = message.messageText == null ? "" : message.messageText.toString().trim(); // «Video», «Nota de voz»…
        }
        return name.isEmpty() ? "" : "[" + name + "]";
    }

    private static String join(String separator, String... parts) {
        final StringBuilder result = new StringBuilder();
        for (String part : parts) {
            if (!TextUtils.isEmpty(part)) {
                result.append(result.length() > 0 ? separator : "").append(part.trim());
            }
        }
        return result.toString();
    }

    private static String getName(int account, long id) {
        final MessagesController controller = MessagesController.getInstance(account);
        if (id > 0) {
            final TLRPC.User user = controller.getUser(id);
            return user == null ? "" : UserObject.getUserName(user);
        }
        final TLRPC.Chat chat = controller.getChat(-id);
        return chat == null || chat.title == null ? "" : chat.title;
    }

    /** El archivo del mensaje, si ya se descargó completo. */
    private static File getFile(MessageObject message) {
        final TLRPC.Message owner = message.messageOwner;
        if (!TextUtils.isEmpty(owner.attachPath)) {
            final File file = new File(owner.attachPath);
            if (file.isFile()) {
                return file;
            }
        }
        final File file = FileLoader.getInstance(message.currentAccount).getPathToMessage(owner);
        return file != null && file.isFile() ? file : null;
    }

    private static byte[] readFile(File file) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(file.length() + 1, MAX_IMAGE));
        try (InputStream in = new FileInputStream(file)) {
            NotesBackup.copy(in, out);
            return out.toByteArray();
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    /* Volver al mensaje */

    public static void openOrigin(BaseFragment fragment, Note.Origin origin) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        int account = -1;
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT && account < 0; a++) {
            final UserConfig config = UserConfig.getInstance(a);
            if (config.isClientActivated() && config.getClientUserId() == origin.account) {
                account = a;
            }
        }
        if (account < 0) {
            showError(fragment, R.string.TextGramNoteOriginOtherAccount);
            return;
        }
        final boolean person = origin.chat > 0;
        if (account != fragment.getCurrentAccount()) {
            // cambia de cuenta y lo abre ahí, igual que un acceso directo de la pantalla de inicio
            Browser.openUrl(activity, "tg://openmessage?" + (person ? "user_id=" : "chat_id=") + Math.abs(origin.chat) + "&message_id=" + origin.message + "&account_user_id=" + origin.account);
            return;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        if (!person && origin.topic != 0) {
            final TLRPC.TL_forumTopic topic = controller.getTopicsController().findTopic(-origin.chat, origin.topic);
            if (topic != null && topic.topicStartMessage != null) {
                ForumUtilities.openTopic(fragment, -origin.chat, topic, origin.message);
                return;
            }
        }
        final Bundle args = new Bundle();
        args.putLong(person ? "user_id" : "chat_id", Math.abs(origin.chat));
        final TLRPC.Dialog dialog = controller.dialogs_dict.get(origin.chat);
        if (dialog == null || dialog.top_message != origin.message) {
            args.putInt("message_id", origin.message);
        } // el último ya se ve al abrir el chat, y sin conexión Telegram no encuentra el único mensaje de un chat si se le pide por número
        if (controller.checkCanOpenChat(args, fragment) && !fragment.presentFragment(new ChatActivity(args))) {
            showError(fragment, R.string.TextGramNoteOriginMissing);
        }
    }

    private static void showError(BaseFragment fragment, int text) {
        if (BulletinFactory.canShowBulletin(fragment)) {
            BulletinFactory.of(fragment).createErrorBulletin(getString(text)).show();
        }
    }
}
