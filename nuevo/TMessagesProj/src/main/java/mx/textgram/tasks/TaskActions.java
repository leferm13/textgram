/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.tasks;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ItemOptions;

import java.util.List;

import mx.textgram.notes.LabelsUi;
import mx.textgram.notes.MessageNotes;
import mx.textgram.notes.Note;
import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;

/** Lo que se hace con una tarea sin abrirla: marcarla, cambiarle la fecha, borrarla o crearla a partir de un mensaje. */
public final class TaskActions {

    private TaskActions() {
    }

    /** La marca como hecha o la regresa a pendientes, y deja arrepentirse: en la lista basta un toque. */
    public static void toggle(BaseFragment fragment, Task task) {
        final TasksStore store = TasksStore.getInstance();
        final long due = task.due;
        final long done = task.done;
        final boolean moved = store.setDone(task, done == 0);
        if (task.done == 0 && !moved || !BulletinFactory.canShowBulletin(fragment)) {
            return; // regresó a pendientes: se ve en la lista
        }
        final String text = moved ? formatString(R.string.TextGramTaskNext, TaskDates.format(task.due)) : getString(R.string.TextGramTaskIsDone);
        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, text, getString(R.string.TextGramUndo), Bulletin.DURATION_PROLONG, () -> {
            task.due = due;
            task.done = done;
            store.save(task, true);
        }).show();
    }

    public static void addOptions(BaseFragment fragment, ItemOptions options, Task task) {
        final TasksStore store = TasksStore.getInstance();
        options
            .add(R.drawable.textgram_task, getString(task.done > 0 ? R.string.TextGramTaskUndo : R.string.TextGramTaskDo), () -> toggle(fragment, task))
            .add(R.drawable.msg_calendar2, getString(task.due > 0 ? R.string.TextGramTaskChangeDate : R.string.TextGramTaskAddDate), () -> TaskDates.choose(fragment, task.due, date -> {
                task.setDue(date, task.getRepeat());
                store.save(task, true);
                if (date > 0) {
                    TaskReminders.askExact(fragment);
                }
            }))
            .addIf(FeatureGate.isOpen(PlanCatalog.Feature.LABELS), R.drawable.menu_tag_edit, getString(R.string.TextGramLabels), () -> LabelsUi.choose(fragment, task.labels, (name, on) -> {
                if (task.setLabel(name, on)) {
                    store.save(task, false);
                }
            }))
            .add(R.drawable.msg_delete, getString(R.string.Delete), true, () -> confirmDelete(fragment, task, null));
    }

    static void confirmDelete(BaseFragment fragment, Task task, Runnable onDeleted) {
        confirm(fragment, R.string.TextGramTaskDeleteTitle, R.string.TextGramTaskDeleteText, () -> {
            TasksStore.getInstance().delete(task);
            if (onDeleted != null) {
                onDeleted.run();
            }
        });
    }

    public static void confirmDeleteDone(BaseFragment fragment) {
        confirm(fragment, R.string.TextGramTasksDoneDelete, R.string.TextGramTasksDoneDeleteText, () -> TasksStore.getInstance().deleteDone());
    }

    private static void confirm(BaseFragment fragment, int title, int text, Runnable action) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        fragment.showDialog(new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider())
            .setTitle(getString(title))
            .setMessage(getString(text))
            .setPositiveButton(getString(R.string.Delete), (dialog, which) -> action.run())
            .setNegativeButton(getString(R.string.Cancel), null)
            .makeRed(AlertDialog.BUTTON_POSITIVE)
            .create());
    }

    /* Mensaje → tarea */

    /** Con las mismas reglas que guardar en Notas: lo que alguien protegió se queda en su chat. */
    public static boolean canCreate(int chatMode, MessageObject message) {
        return FeatureGate.isOpen(PlanCatalog.Feature.TASKS) && MessageNotes.isAllowed(chatMode, message);
    }

    /** Pregunta para cuándo y la crea. Si se cierra sin elegir, no se crea nada. A la otra persona no le llega ningún aviso. */
    public static void create(BaseFragment fragment, List<MessageObject> messages) {
        final Note.Origin origin = MessageNotes.createOrigin(messages.get(0));
        final Task task = new Task();
        task.setText(MessageNotes.getText(messages));
        task.setOrigin(origin);
        if (task.isEmpty()) {
            task.setText(origin == null ? getString(R.string.TextGramTask) : origin.name);
        }
        final TasksStore store = TasksStore.getInstance();
        final Utilities.Callback<Long> save = date -> {
            task.setDue(date, Task.REPEAT_NEVER);
            store.save(task, true);
            if (BulletinFactory.canShowBulletin(fragment)) {
                final String text = date > 0 ? formatString(R.string.TextGramTaskCreatedFor, TaskDates.format(date)) : getString(R.string.TextGramTaskCreated);
                BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, text, getString(R.string.TextGramNoteOpen), Bulletin.DURATION_PROLONG, () -> fragment.presentFragment(new TaskEditActivity(task))).show();
            }
            if (date > 0) {
                TaskReminders.askExact(fragment);
            }
        };
        store.whenLoaded(() -> TaskDates.choose(fragment, 0, save));
    }
}
