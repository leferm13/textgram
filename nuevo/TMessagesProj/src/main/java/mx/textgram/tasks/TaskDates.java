/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.tasks;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.text.format.DateFormat;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.Components.AlertsCreator;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Cómo se dicen las fechas de las tareas y cómo se eligen. */
final class TaskDates {

    /** Lo que se elige más seguido, con un solo toque. */
    private static final int MORNING = 9;
    private static final int EVENING = 18;
    private static final int NIGHT = 21;

    private TaskDates() {
    }

    /** «Hoy, 18:00», «Mañana, 9:00» o «lun, 4 ene, 9:00», con el año si no es este. */
    static String format(long time) {
        final long now = System.currentTimeMillis();
        final String hour = LocaleController.getInstance().getFormatterDay().format(new Date(time));
        for (int days = -1; days <= 1; days++) {
            if (time >= Task.at(now, days, 0) && time < Task.at(now, days + 1, 0)) {
                return formatString(days < 0 ? R.string.TextGramTaskYesterday : days == 0 ? R.string.TextGramTaskToday : R.string.TextGramTaskTomorrow, hour);
            }
        }
        final Calendar date = Calendar.getInstance();
        final int year = date.get(Calendar.YEAR);
        date.setTimeInMillis(time);
        final Locale locale = LocaleController.getInstance().getCurrentLocale();
        final String pattern = DateFormat.getBestDateTimePattern(locale, date.get(Calendar.YEAR) == year ? "EEEdMMM" : "dMMMyyyy");
        return new SimpleDateFormat(pattern, locale).format(new Date(time)) + ", " + hour;
    }

    static String formatRepeat(int repeat) {
        return getString(new int[]{R.string.TextGramTaskRepeatNever, R.string.TextGramTaskRepeatDay, R.string.TextGramTaskRepeatWorkdays, R.string.TextGramTaskRepeatWeek, R.string.TextGramTaskRepeatMonth, R.string.TextGramTaskRepeatYear}[repeat]);
    }

    /** Pregunta para cuándo. Entrega 0 si se elige sin fecha; si se cierra sin elegir, no entrega nada. */
    static void choose(BaseFragment fragment, long current, Utilities.Callback<Long> onChosen) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final long now = System.currentTimeMillis();
        final ArrayList<CharSequence> names = new ArrayList<>();
        final ArrayList<Long> times = new ArrayList<>();
        final long today = Task.at(now, 0, EVENING) - now > 60 * 60 * 1000L ? Task.at(now, 0, EVENING) : Task.at(now, 0, NIGHT);
        if (today - now > 60 * 60 * 1000L) {
            times.add(today);
        }
        times.add(Task.at(now, 1, MORNING));
        final int monday = Task.daysToMonday(now);
        times.add(Task.at(now, monday == 1 ? 8 : monday, MORNING)); // si el lunes es mañana, el de la otra semana
        for (long time : times) {
            names.add(format(time));
        }
        names.add(getString(R.string.TextGramTaskChooseDate));
        names.add(getString(R.string.TextGramTaskNoDate));
        final int[] icons = new int[names.size()];
        for (int i = 0; i < icons.length; i++) {
            icons[i] = i < times.size() ? R.drawable.menu_premium_clock : i == times.size() ? R.drawable.msg_calendar2 : R.drawable.msg_cancel;
        }
        fragment.showDialog(new BottomSheet.Builder(activity, false, fragment.getResourceProvider())
            .setTitle(getString(R.string.TextGramTaskWhen), true)
            .setItems(names.toArray(new CharSequence[0]), icons, (dialog, which) -> {
                if (which < times.size()) {
                    onChosen.run(times.get(which));
                } else if (which == times.size()) {
                    pick(activity, current > now ? current : Task.at(now, 1, MORNING), onChosen);
                } else {
                    onChosen.run(0L);
                }
            })
            .create());
    }

    private static void pick(Activity activity, long current, Utilities.Callback<Long> onChosen) {
        AlertsCreator.createDatePickerDialog(activity, getString(R.string.TextGramTaskWhen), getString(R.string.TextGramTaskSetDate), current / 1000, (notify, date, repeat) -> onChosen.run(date / 60 * 60000L));
    }

    static void chooseRepeat(BaseFragment fragment, Utilities.Callback<Integer> onChosen) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final CharSequence[] names = new CharSequence[Task.REPEAT_YEAR + 1];
        for (int i = 0; i < names.length; i++) {
            names[i] = formatRepeat(i);
        }
        fragment.showDialog(new BottomSheet.Builder(activity, false, fragment.getResourceProvider())
            .setTitle(getString(R.string.TextGramTaskRepeat), true)
            .setItems(names, (dialog, which) -> onChosen.run(which))
            .create());
    }
}
