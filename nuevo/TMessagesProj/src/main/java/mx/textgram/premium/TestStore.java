/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * La tienda de mentira: sirve para ver FERAGA como la verá quien no paga, comprar sin que se cobre nada y ver cómo se encienden y se
 * apagan las funciones. Solo está en la app que se instala a mano (ver TEXTGRAM_STORE en build.gradle).
 */
final class TestStore extends Store {

    /** Lo que se puede simular, en el orden en que se enseña. */
    enum Case {
        /** Nunca ha pagado. */
        FREE(null),
        PAID(License.State.ACTIVE),
        CANCELED(License.State.CANCELED),
        LATE(License.State.LATE),
        ENDED(License.State.ENDED);

        @Nullable
        final License.State state;

        Case(@Nullable License.State state) {
            this.state = state;
        }
    }

    private static final String KEY_ON = "testOn";
    private static final String KEY_CASE = "testCase";
    private static final String KEY_PERIOD = "testPeriod";
    private static final String KEY_UNTIL = "testUntil";

    /** Lo que tardaría en contestar una tienda de verdad. */
    private static final long WAIT = 800;

    private static final TestStore INSTANCE = new TestStore();

    private TestStore() {
    }

    static TestStore getInstance() {
        return INSTANCE;
    }

    static boolean isAvailable() {
        return !BuildConfig.TEXTGRAM_STORE;
    }

    static boolean isOn() {
        return isAvailable() && getPreferences().getBoolean(KEY_ON, false);
    }

    /** Al encenderla se empieza sin haber pagado. */
    static void setOn(boolean on) {
        getPreferences().edit().putBoolean(KEY_ON, on).remove(KEY_CASE).remove(KEY_PERIOD).remove(KEY_UNTIL).apply();
        EntitlementManager.refresh();
    }

    static Case getCase() {
        final int index = getPreferences().getInt(KEY_CASE, 0);
        return Case.values()[index < Case.values().length ? index : 0];
    }

    static void setCase(Case newCase) {
        final License.Period period = getPeriod();
        final Calendar until = Calendar.getInstance();
        if (newCase == Case.PAID) {
            until.add(period == License.Period.YEAR ? Calendar.YEAR : Calendar.MONTH, 1);
        } else {
            until.add(Calendar.DAY_OF_YEAR, newCase == Case.ENDED ? -1 : 3);
        }
        getPreferences().edit().putInt(KEY_CASE, newCase.ordinal()).putInt(KEY_PERIOD, period.ordinal()).putLong(KEY_UNTIL, until.getTimeInMillis()).apply();
        EntitlementManager.refresh();
    }

    private static License.Period getPeriod() {
        return getPreferences().getInt(KEY_PERIOD, 0) == License.Period.YEAR.ordinal() ? License.Period.YEAR : License.Period.MONTH;
    }

    private static SharedPreferences getPreferences() {
        return EntitlementManager.getPreferences();
    }

    @Nullable
    @Override
    License getLicense() {
        final License.State state = getCase().state;
        return state == null ? null : new License(getPeriod(), state, getPreferences().getLong(KEY_UNTIL, 0));
    }

    @Override
    void getOffers(Utilities.Callback<List<Offer>> onReady) {
        final ArrayList<Offer> offers = new ArrayList<>();
        offers.add(new Offer(License.Period.MONTH, "$1.00", 1_000_000));
        offers.add(new Offer(License.Period.YEAR, "$10.00", 10_000_000));
        AndroidUtilities.runOnUIThread(() -> onReady.run(offers), WAIT);
    }

    @Override
    void buy(Activity activity, Offer offer, Utilities.Callback<Outcome> onDone) {
        final Outcome[] outcome = {Outcome.CANCELED};
        new AlertDialog.Builder(activity)
            .setTitle(getString(R.string.TextGramTestBuy))
            .setMessage(formatString(R.string.TextGramTestBuyText, PremiumActivity.getPrice(offer)))
            .setPositiveButton(getString(R.string.TextGramTestBuyButton), (dialog, which) -> outcome[0] = Outcome.DONE)
            .setNegativeButton(getString(R.string.Cancel), null)
            .setOnDismissListener(dialog -> AndroidUtilities.runOnUIThread(() -> {
                if (outcome[0] == Outcome.DONE) {
                    getPreferences().edit().putInt(KEY_PERIOD, offer.period.ordinal()).apply();
                    setCase(Case.PAID);
                }
                onDone.run(outcome[0]);
            }, outcome[0] == Outcome.DONE ? WAIT : 0))
            .show();
    }

    @Override
    void check(Utilities.Callback<Boolean> onDone) {
        AndroidUtilities.runOnUIThread(() -> onDone.run(true), WAIT);
    }

    @Override
    void manage(Activity activity) {
        new AlertDialog.Builder(activity)
            .setTitle(getString(R.string.TextGramPlanManage))
            .setMessage(getString(R.string.TextGramTestManageText))
            .setPositiveButton(getString(R.string.OK), null)
            .show();
    }
}
