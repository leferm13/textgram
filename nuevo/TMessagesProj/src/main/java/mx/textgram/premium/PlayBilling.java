/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.PurchasesUpdatedListener;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Lo que se le pide a Google Play. Qué significa cada respuesta lo decide {@link PlayStore}. Todo contesta en el hilo principal. */
final class PlayBilling implements PurchasesUpdatedListener, BillingClientStateListener {

    enum Result {
        OK,
        CANCELED,
        /** Ya la tenía. */
        OWNED,
        FAILED
    }

    /** Una compra, según Google Play. */
    static final class Bought {
        final String token;
        final String product;
        final long time;
        /** false si todavía no recibe el dinero, por ejemplo cuando se paga en una tienda. */
        final boolean paid;
        /** true si ya se le avisó que la persona recibió lo que pagó. */
        final boolean acknowledged;

        Bought(String token, String product, long time, boolean paid, boolean acknowledged) {
            this.token = token;
            this.product = product;
            this.time = time;
            this.paid = paid;
            this.acknowledged = acknowledged;
        }
    }

    interface OnBought {
        /** Terminó la compra que se pidió, o una que estaba pendiente. */
        void run(Result result, List<Bought> purchases);
    }

    private static final class PlayOffer extends Store.Offer {
        final ProductDetails product;
        final String token;

        PlayOffer(ProductDetails product, String token, License.Period period, ProductDetails.PricingPhase price) {
            super(period, price.getFormattedPrice(), price.getPriceAmountMicros());
            this.product = product;
            this.token = token;
        }
    }

    private static final long CONNECTION_TIMEOUT = 15_000;

    private final OnBought onBought;
    private final ArrayList<Utilities.Callback<Boolean>> waiting = new ArrayList<>();
    private final Runnable giveUp = () -> onConnected(false);
    private BillingClient client;
    private boolean connecting;

    PlayBilling(OnBought onBought) {
        this.onBought = onBought;
    }

    /* La conexión con Google Play, que es otra app */

    private void connect(Utilities.Callback<Boolean> onReady) {
        if (client != null && client.isReady()) {
            onReady.run(true);
            return;
        }
        waiting.add(onReady);
        if (connecting) {
            return;
        }
        connecting = true;
        AndroidUtilities.runOnUIThread(giveUp, CONNECTION_TIMEOUT);
        try {
            if (client == null) {
                client = BillingClient.newBuilder(ApplicationLoader.applicationContext)
                    .setListener(this)
                    .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()) // hay que ponerlo aunque no se vendan de esos
                    .build();
            }
            client.startConnection(this);
        } catch (Exception e) {
            FileLog.e(e);
            onConnected(false);
        }
    }

    @Override
    public void onBillingSetupFinished(@NonNull BillingResult result) {
        final boolean ready = isOk(result);
        AndroidUtilities.runOnUIThread(() -> onConnected(ready));
    }

    @Override
    public void onBillingServiceDisconnected() {
        AndroidUtilities.runOnUIThread(() -> onConnected(false)); // si nadie esperaba, se conecta otra vez cuando haga falta
    }

    private void onConnected(boolean ready) {
        AndroidUtilities.cancelRunOnUIThread(giveUp);
        connecting = false;
        final ArrayList<Utilities.Callback<Boolean>> actions = new ArrayList<>(waiting);
        waiting.clear();
        for (Utilities.Callback<Boolean> action : actions) {
            action.run(ready);
        }
    }

    private static boolean isOk(BillingResult result) {
        if (result.getResponseCode() == BillingClient.BillingResponseCode.OK) {
            return true;
        }
        FileLog.d("premium: " + result.getResponseCode() + " " + result.getDebugMessage());
        return false;
    }

    /* Lo que hay a la venta */

    /** Entrega una lista vacía si no se pudo. */
    void getOffers(String[] ids, Utilities.Callback<List<Store.Offer>> onReady) {
        connect(ready -> {
            if (!ready) {
                onReady.run(Collections.emptyList());
                return;
            }
            final ArrayList<QueryProductDetailsParams.Product> products = new ArrayList<>();
            for (String id : ids) {
                products.add(QueryProductDetailsParams.Product.newBuilder().setProductId(id.trim()).setProductType(BillingClient.ProductType.SUBS).build());
            }
            client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(products).build(), (result, found) -> {
                final ArrayList<Store.Offer> offers = new ArrayList<>();
                if (isOk(result)) {
                    for (ProductDetails product : found.getProductDetailsList()) {
                        addOffers(offers, product);
                    }
                    Collections.sort(offers, (a, b) -> a.period.compareTo(b.period));
                }
                AndroidUtilities.runOnUIThread(() -> onReady.run(offers));
            });
        });
    }

    private static void addOffers(ArrayList<Store.Offer> offers, ProductDetails product) {
        if (product.getSubscriptionOfferDetails() == null) {
            return;
        }
        for (ProductDetails.SubscriptionOfferDetails offer : product.getSubscriptionOfferDetails()) {
            if (offer.getOfferId() != null) {
                continue; // una promoción: habría que explicar cuándo termina y cuánto cuesta después
            }
            final List<ProductDetails.PricingPhase> phases = offer.getPricingPhases().getPricingPhaseList();
            final ProductDetails.PricingPhase price = phases.get(phases.size() - 1);
            final License.Period period = License.Period.of(price.getBillingPeriod());
            if (period != null) {
                offers.add(new PlayOffer(product, offer.getOfferToken(), period, price));
            }
        }
    }

    /* Comprar */

    /** Contesta en onBought. */
    void buy(Activity activity, Store.Offer offer) {
        connect(ready -> {
            if (!ready || activity.isFinishing()) {
                onBought.run(Result.FAILED, Collections.emptyList());
                return;
            }
            final PlayOffer chosen = (PlayOffer) offer;
            final BillingResult result = client.launchBillingFlow(activity, BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(Collections.singletonList(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(chosen.product).setOfferToken(chosen.token).build()))
                .build());
            if (result.getResponseCode() != BillingClient.BillingResponseCode.OK) { // no llegó a abrirse
                onPurchasesUpdated(result, null);
            }
        });
    }

    @Override
    public void onPurchasesUpdated(@NonNull BillingResult result, @Nullable List<Purchase> purchases) {
        final int code = result.getResponseCode();
        final Result answer = isOk(result) ? Result.OK
            : code == BillingClient.BillingResponseCode.USER_CANCELED ? Result.CANCELED
            : code == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED ? Result.OWNED : Result.FAILED;
        final List<Bought> bought = convert(purchases);
        AndroidUtilities.runOnUIThread(() -> onBought.run(answer, bought));
    }

    /* Lo que ya compró */

    /** Las suscripciones que no se han terminado, de la cuenta con la que está Play Store. Entrega null si no se pudo. */
    void getPurchases(Utilities.Callback<List<Bought>> onReady) {
        connect(ready -> {
            if (!ready) {
                onReady.run(null);
                return;
            }
            client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build(), (result, purchases) -> {
                final List<Bought> bought = isOk(result) ? convert(purchases) : null;
                AndroidUtilities.runOnUIThread(() -> onReady.run(bought));
            });
        });
    }

    private static List<Bought> convert(@Nullable List<Purchase> purchases) {
        final ArrayList<Bought> result = new ArrayList<>();
        if (purchases != null) {
            for (Purchase purchase : purchases) {
                result.add(new Bought(
                    purchase.getPurchaseToken(),
                    purchase.getProducts().isEmpty() ? "" : purchase.getProducts().get(0),
                    purchase.getPurchaseTime(),
                    purchase.getPurchaseState() == Purchase.PurchaseState.PURCHASED,
                    purchase.isAcknowledged()));
            }
        }
        return result;
    }

    /** Le avisa que la persona ya recibió lo que pagó. Si nadie le avisa en tres días, Google le devuelve su dinero. */
    void acknowledge(String token) {
        connect(ready -> {
            if (ready) {
                client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build(), PlayBilling::isOk);
            }
        });
    }
}
