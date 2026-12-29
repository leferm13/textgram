/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.tasks;

import static org.telegram.messenger.LocaleController.getString;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.LaunchActivity;

import mx.textgram.TextGram;
import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;

/**
 * Avisa de las tareas a su hora, aunque la app esté cerrada. Lo hace el reloj de Android, sin internet: solo se le pide la siguiente
 * fecha y, cuando llega, se calcula la que sigue. Al encender el teléfono hay que volver a pedírsela.
 */
public final class TaskReminders extends BroadcastReceiver {

    private static final String CHANNEL = "feraga_tareas";
    private static final String TAG = "tarea";

    private static final String ACTION_NOTICE = "mx.textgram.tasks.NOTICE";
    private static final String ACTION_DONE = "mx.textgram.tasks.DONE";
    private static final String ACTION_LATER = "mx.textgram.tasks.LATER";
    private static final String ACTION_OPEN = "mx.textgram.tasks.OPEN";
    private static final String EXTRA_ID = "task";

    private static final long LATER = 60 * 60 * 1000L;
    /** De lo que venció hace más ya no se avisa: por ejemplo, lo que llega al sincronizar un teléfono que llevaba días guardado. */
    private static final long TOO_OLD = 24 * 60 * 60 * 1000L;

    private static final String KEY_ASKED = "exactAlarmsAsked";

    /** La llama Android: a la hora de una tarea, con los botones del aviso, al encender el teléfono o si cambió el reloj. */
    @Override
    public void onReceive(Context context, Intent intent) {
        ApplicationLoader.postInitApplication();
        final PendingResult result = goAsync();
        final TasksStore store = TasksStore.getInstance();
        final String action = intent.getAction();
        final long id = intent.getLongExtra(EXTRA_ID, 0);
        AndroidUtilities.runOnUIThread(() -> store.whenLoaded(() -> {
            final Task task = store.get(id);
            if (ACTION_DONE.equals(action) && task != null) {
                store.setDone(task, true);
            } else if (ACTION_LATER.equals(action) && task != null) {
                store.setNoticed(task, System.currentTimeMillis() + LATER);
            }
            if (id != 0) {
                getManager().cancel(TAG, number(id));
            }
            update();
            result.finish();
        }));
    }

    /** Al abrir la app: si alguien la había detenido desde los ajustes de Android, los avisos se perdieron. */
    public static void start() {
        if (FeatureGate.isOpen(PlanCatalog.Feature.TASKS)) {
            TasksStore.getInstance().whenLoaded(TaskReminders::update);
        }
    }

    /** Avisa de lo que ya toca, quita los avisos que sobran y pide la siguiente fecha. */
    static void update() {
        final TasksStore store = TasksStore.getInstance();
        if (!store.isLoaded()) {
            return;
        }
        final long now = System.currentTimeMillis();
        final boolean open = FeatureGate.isOpen(PlanCatalog.Feature.TASKS);
        long next = 0;
        for (Task task : store.all()) {
            final long time = open ? task.getNoticeTime() : 0;
            if (time > now) {
                next = next == 0 ? time : Math.min(next, time);
            } else if (time > 0) {
                store.setNoticed(task, 0);
                if (now - time < TOO_OLD) {
                    show(task);
                }
            }
        }
        cancelOld(store, now, open);
        setAlarm(next);
    }

    /** Los de tareas que ya se hicieron, se borraron o se pasaron a otra fecha. */
    private static void cancelOld(TasksStore store, long now, boolean open) {
        try {
            for (StatusBarNotification shown : getManager().getActiveNotifications()) {
                if (!TAG.equals(shown.getTag())) {
                    continue;
                }
                boolean needed = false;
                for (Task task : store.all()) {
                    needed |= open && number(task.id) == shown.getId() && task.done == 0 && task.due > 0 && task.due <= now;
                }
                if (!needed) {
                    getManager().cancel(TAG, shown.getId());
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void setAlarm(long time) {
        final Context context = ApplicationLoader.applicationContext;
        final AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        final PendingIntent intent = PendingIntent.getBroadcast(context, 0, new Intent(context, TaskReminders.class).setAction(ACTION_NOTICE), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            if (time == 0) {
                manager.cancel(intent);
            } else if (canBeExact()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent);
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent); // Android la puede atrasar unos minutos
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static boolean canBeExact() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || ((AlarmManager) ApplicationLoader.applicationContext.getSystemService(Context.ALARM_SERVICE)).canScheduleExactAlarms();
    }

    private static void show(Task task) {
        final Context context = ApplicationLoader.applicationContext;
        final NotificationManager manager = getManager();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.TextGramTaskReminders), NotificationManager.IMPORTANCE_HIGH));
        }
        // con el código de bloqueo puesto, el aviso no dice de qué se trata, igual que los de los mensajes
        final boolean hidden = AndroidUtilities.needShowPasscode() || SharedConfig.isWaitingForPasscodeEnter;
        final Intent open = new Intent(context, LaunchActivity.class).setAction(ACTION_OPEN).setData(getUri(task)).putExtra(EXTRA_ID, task.id).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        final NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.notification)
            .setColor(TextGram.COLOR)
            .setContentTitle(hidden ? getString(R.string.TextGramTaskNoticeHidden) : task.getListTitle())
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setWhen(task.due)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        if (!hidden) {
            final String text = task.title.trim().isEmpty() ? "" : task.body.trim();
            final String details = !text.isEmpty() ? text : task.getOrigin() != null ? task.getOrigin().name : getString(R.string.TextGramTask);
            builder.setContentText(details.replaceAll("\\s+", " ")).setStyle(new NotificationCompat.BigTextStyle().bigText(details));
            builder.addAction(0, getString(R.string.TextGramTaskNoticeDone), getAction(context, ACTION_DONE, task));
            builder.addAction(0, getString(R.string.TextGramTaskNoticeLater), getAction(context, ACTION_LATER, task));
        }
        try {
            manager.notify(TAG, number(task.id), builder.build());
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static PendingIntent getAction(Context context, String action, Task task) {
        final Intent intent = new Intent(context, TaskReminders.class).setAction(action).setData(getUri(task)).putExtra(EXTRA_ID, task.id);
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Hace que el intent de cada tarea sea distinto: Android no se fija en los datos extra. */
    private static Uri getUri(Task task) {
        return Uri.fromParts("feraga-tarea", String.valueOf(task.id), null);
    }

    private static int number(long id) {
        return (int) (id ^ id >>> 32);
    }

    private static NotificationManager getManager() {
        return (NotificationManager) ApplicationLoader.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    /** Con cada intent que le llega a LaunchActivity, ya pasado el bloqueo con código: si es de un aviso, abre su tarea. */
    public static void open(LaunchActivity activity, Intent intent, boolean restore) {
        if (intent == null || !ACTION_OPEN.equals(intent.getAction())) {
            return;
        }
        final long id = intent.getLongExtra(EXTRA_ID, 0);
        final boolean again = restore || (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0;
        intent.setAction(Intent.ACTION_MAIN);
        intent.setData(null);
        if (again || !UserConfig.getInstance(UserConfig.selectedAccount).isClientActivated()) {
            return;
        }
        final TasksStore store = TasksStore.getInstance();
        AndroidUtilities.runOnUIThread(() -> store.whenLoaded(() -> { // cuando LaunchActivity termine de armar sus pantallas
            final Task task = store.get(id);
            if (task != null) {
                activity.presentFragment(new TaskEditActivity(task));
            }
        }));
    }

    /** Android 14 y los que siguen no dejan avisar a la hora exacta si la persona no lo permite. Se le explica una sola vez. */
    static void askExact(BaseFragment fragment) {
        final Context context = fragment.getParentActivity();
        final SharedPreferences preferences = ApplicationLoader.applicationContext.getSharedPreferences("textgram", Context.MODE_PRIVATE);
        if (context == null || canBeExact() || preferences.getBoolean(KEY_ASKED, false)) {
            return;
        }
        preferences.edit().putBoolean(KEY_ASKED, true).apply();
        fragment.showDialog(new AlertDialog.Builder(context, fragment.getResourceProvider())
            .setTitle(getString(R.string.TextGramTaskExactTitle))
            .setMessage(getString(R.string.TextGramTaskExactText))
            .setPositiveButton(getString(R.string.TextGramTaskExactButton), (dialog, which) -> {
                try {
                    context.startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.getPackageName(), null)));
                } catch (Exception e) {
                    FileLog.e(e);
                }
            })
            .setNegativeButton(getString(R.string.TextGramTaskExactNo), null)
            .create());
    }
}
