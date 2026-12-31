/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import androidx.annotation.Nullable;

import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.util.Collections;
import java.util.List;

/**
 * Google Play. Cobra él, con la cuenta de Google de la persona, y dice qué compró. Si eso es verdad lo confirma {@link PurchaseValidator}.
 *
 * Los productos no van escritos aquí: llegan al compilar (ver TEXTGRAM_PRODUCTS en build.gradle). Pueden ser dos, uno mensual y uno anual,
 * o uno solo con sus dos planes. El precio lo pone Google Play en la moneda de cada país.
 */
final class PlayStore extends Store {

    /** La última licencia que firmó el servidor, y la compra de la que es. */
    private static final String KEY_LICENSE = "license";
    private static final String KEY_TOKEN = "token";
    private static final String KEY_PRODUCT = "product";
    /** Una compra que ya se pagó y que el servidor no ha podido confirmar. */
    private static final String KEY_WAITING = "waiting";
    private static final String KEY_WAITING_PERIOD = "waitingPeriod";
    private static final String KEY_WAITING_SINCE = "waitingSince";
    /** Hay una compra que falta pagar. */
    private static final String KEY_UNPAID = "unpaid";

    /** Quien ya pagó no se queda sin Premium porque nuestro servidor no conteste. */
    private static final long PATIENCE = 7 * License.DAY;
    /** Lo normal es avisarle a Google cuando el servidor confirma. Si no contesta, se le avisa antes de que devuelva el dinero. */
    private static final long ACKNOWLEDGE_AFTER = License.DAY;

    private static final PlayStore INSTANCE = new PlayStore();

    private final PlayBilling billing = new PlayBilling(this::onBought);
    /** La compra que está haciendo la persona en este momento. */
    @Nullable private Utilities.Callback<Outcome> buying;
    @Nullable private Offer buyingOffer;

    /** Para no comprobar la firma cada vez que alguien pregunta. */
    private String readText = "";
    @Nullable private License readLicense;

    private PlayStore() {
    }

    static PlayStore getInstance() {
        return INSTANCE;
    }

    private static SharedPreferences getPreferences() {
        return EntitlementManager.getPreferences();
    }

    /** Sin productos, o sin quién confirme las compras, no se vende. */
    private static boolean isAvailable() {
        return !BuildConfig.TEXTGRAM_PRODUCTS.isEmpty() && PurchaseValidator.isAvailable();
    }

    /* Lo que se sabe */

    @Nullable
    @Override
    synchronized License getLicense() {
        final SharedPreferences preferences = getPreferences();
        final String text = preferences.getString(KEY_LICENSE, "");
        if (!text.equals(readText)) {
            readText = text;
            readLicense = PurchaseValidator.read(text, preferences.getString(KEY_TOKEN, ""));
        }
        final long since = preferences.getLong(KEY_WAITING_SINCE, 0);
        if (since > 0 && (readLicense == null || !readLicense.isOpen(System.currentTimeMillis()))) {
            final License.Period period = License.Period.of(preferences.getString(KEY_WAITING_PERIOD, ""));
            return new License(period == null ? License.Period.MONTH : period, License.State.WAITING, since + PATIENCE);
        }
        return readLicense;
    }

    @Override
    boolean isExpecting() {
        return getPreferences().getLong(KEY_WAITING_SINCE, 0) > 0 || getPreferences().getBoolean(KEY_UNPAID, false);
    }

    /* Comprar */

    @Override
    void getOffers(Utilities.Callback<List<Offer>> onReady) {
        if (isAvailable()) {
            billing.getOffers(BuildConfig.TEXTGRAM_PRODUCTS.split(","), onReady);
        } else {
            onReady.run(Collections.emptyList());
        }
    }

    @Override
    void buy(Activity activity, Offer offer, Utilities.Callback<Outcome> onDone) {
        if (buying != null) {
            onDone.run(Outcome.CANCELED); // ya hay una abierta
            return;
        }
        buying = onDone;
        buyingOffer = offer;
        EntitlementManager.forgetChecked(); // por si Android cierra la app antes de que Google Play conteste
        billing.buy(activity, offer);
    }

    private void onBought(PlayBilling.Result result, List<PlayBilling.Bought> purchases) {
        final Utilities.Callback<Outcome> onDone = buying;
        final Offer offer = buyingOffer;
        buying = null;
        buyingOffer = null;
        if (result == PlayBilling.Result.OWNED) { // la compró con esta cuenta en otro teléfono
            check(asked -> finish(onDone, EntitlementManager.hasPremium() ? Outcome.DONE : Outcome.FAILED));
            return;
        }
        final PlayBilling.Bought paid = result == PlayBilling.Result.OK ? getPaid(purchases) : null;
        if (paid == null) {
            final boolean unpaid = result == PlayBilling.Result.OK && !purchases.isEmpty();
            if (unpaid) {
                getPreferences().edit().putBoolean(KEY_UNPAID, true).apply();
            }
            finish(onDone, unpaid ? Outcome.PENDING : result == PlayBilling.Result.CANCELED ? Outcome.CANCELED : Outcome.FAILED);
            return;
        }
        await(paid, offer);
        confirm(paid.token, paid, asked -> finish(onDone, !asked ? Outcome.UNCONFIRMED : EntitlementManager.hasPremium() ? Outcome.DONE : Outcome.FAILED));
    }

    private static void finish(@Nullable Utilities.Callback<Outcome> onDone, Outcome outcome) {
        EntitlementManager.refresh();
        if (onDone != null) {
            onDone.run(outcome);
        }
    }

    /** Ya se pagó: se abre desde ahora, y el servidor la confirma cuando pueda. */
    private static void await(PlayBilling.Bought paid, @Nullable Offer offer) {
        final SharedPreferences preferences = getPreferences();
        if (!paid.token.equals(preferences.getString(KEY_WAITING, ""))) {
            preferences.edit()
                .putString(KEY_WAITING, paid.token)
                .putString(KEY_WAITING_PERIOD, offer == null ? "" : offer.period.code)
                .putLong(KEY_WAITING_SINCE, System.currentTimeMillis())
                .apply();
        }
    }

    /** La más nueva de las que ya se pagaron. */
    @Nullable
    private static PlayBilling.Bought getPaid(List<PlayBilling.Bought> purchases) {
        PlayBilling.Bought newest = null;
        for (PlayBilling.Bought purchase : purchases) {
            if (purchase.paid && (newest == null || purchase.time > newest.time)) {
                newest = purchase;
            }
        }
        return newest;
    }

    /* Confirmar */

    @Override
    void check(Utilities.Callback<Boolean> onDone) {
        if (!isAvailable()) {
            onDone.run(false);
            return;
        }
        billing.getPurchases(purchases -> {
            if (purchases == null) {
                onDone.run(false);
                return;
            }
            final SharedPreferences preferences = getPreferences();
            final PlayBilling.Bought paid = getPaid(purchases);
            preferences.edit().putBoolean(KEY_UNPAID, paid == null && !purchases.isEmpty()).apply();
            if (paid != null && !paid.acknowledged) {
                await(paid, null); // se pagó sin la app abierta, por ejemplo en una tienda
            }
            // si Google Play ya no la enseña pudo terminarse, o la persona entró a la tienda con otra cuenta: el servidor sabe cuál de las dos
            final String token = paid != null ? paid.token : preferences.getString(KEY_TOKEN, preferences.getString(KEY_WAITING, ""));
            if (token.isEmpty()) {
                onDone.run(true);
            } else {
                confirm(token, paid, onDone);
            }
        });
    }

    /** Le pregunta al servidor por esa compra y guarda lo que conteste. Entrega false si no contestó. */
    private void confirm(String token, @Nullable PlayBilling.Bought purchase, Utilities.Callback<Boolean> onDone) {
        PurchaseValidator.ask(token, (license, unknown) -> {
            final SharedPreferences preferences = getPreferences();
            final long since = preferences.getLong(KEY_WAITING_SINCE, 0);
            if (license != null || unknown) {
                final SharedPreferences.Editor editor = preferences.edit();
                if (license != null) {
                    editor.putString(KEY_LICENSE, license).putString(KEY_TOKEN, token);
                    if (purchase != null) {
                        editor.putString(KEY_PRODUCT, purchase.product);
                    }
                } else if (token.equals(preferences.getString(KEY_TOKEN, ""))) {
                    editor.remove(KEY_LICENSE).remove(KEY_TOKEN).remove(KEY_PRODUCT);
                }
                if (token.equals(preferences.getString(KEY_WAITING, ""))) {
                    editor.remove(KEY_WAITING).remove(KEY_WAITING_PERIOD).remove(KEY_WAITING_SINCE);
                }
                editor.apply();
            }
            if (purchase != null && !purchase.acknowledged && (license != null || !unknown && since > 0 && System.currentTimeMillis() - since > ACKNOWLEDGE_AFTER)) {
                billing.acknowledge(token);
            }
            onDone.run(license != null || unknown);
        });
    }

    /* Administrar */

    @Override
    void manage(Activity activity) {
        final Uri.Builder uri = Uri.parse("https://play.google.com/store/account/subscriptions").buildUpon();
        final String product = getPreferences().getString(KEY_PRODUCT, "");
        if (!product.isEmpty()) {
            uri.appendQueryParameter("sku", product).appendQueryParameter("package", activity.getPackageName());
        }
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, uri.build()));
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
}
