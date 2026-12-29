/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import android.content.ComponentName;
import android.content.Intent;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.LaunchActivity;

import mx.textgram.tasks.TaskReminders;

/** Lo que otra app comparte con las notas: por ejemplo, una nota de Google Keep o el texto de una página. */
public final class NotesShare {

    /** El nombre en el manifiesto de la entrada «FERAGA Notas» del menú de compartir. */
    private static final String ENTRY = "mx.textgram.SaveToNotes";

    private NotesShare() {
    }

    /**
     * La llama LaunchActivity con cada intent, ya pasado el bloqueo con código. Si es para las notas, lo guarda como una nota
     * nueva, la abre y deja el intent como si solo se hubiera abierto la app. Si es del aviso de una tarea, la abre.
     */
    public static void receive(LaunchActivity activity, Intent intent, boolean restore) {
        TaskReminders.open(activity, intent, restore);
        final ComponentName component = intent == null ? null : intent.getComponent();
        if (component == null || !ENTRY.equals(component.getClassName()) || !Intent.ACTION_SEND.equals(intent.getAction())) {
            return;
        }
        final CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        final CharSequence title = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT);
        final boolean again = restore || (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0;
        intent.setAction(Intent.ACTION_MAIN);
        if (again) {
            return; // Android repite el último intent al recuperar la app: esa nota ya se guardó
        }
        final Note note = create(title, text);
        if (note.isEmpty()) {
            return;
        }
        NotesStore.getInstance().save(note, true);
        if (UserConfig.getInstance(UserConfig.selectedAccount).isClientActivated()) {
            // cuando LaunchActivity termine de armar sus pantallas
            AndroidUtilities.runOnUIThread(() -> activity.presentFragment(new NoteEditActivity(note)));
        }
    }

    private static Note create(CharSequence title, CharSequence text) {
        final String t = title == null ? "" : title.toString().trim();
        String b = text == null ? "" : text.toString().trim();
        if (!t.isEmpty() && b.startsWith(t + "\n")) {
            b = b.substring(t.length()).trim(); // algunas apps repiten el título al principio del texto
        }
        final Note note = new Note();
        note.setContent(b.equals(t) ? "" : t, b);
        return note;
    }
}
