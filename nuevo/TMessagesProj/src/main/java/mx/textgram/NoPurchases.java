/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_payments;
import org.telegram.tgnet.tl.TL_phone;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.Premium.GiftPremiumBottomSheet;
import org.telegram.ui.Components.Premium.PremiumFeatureBottomSheet;
import org.telegram.ui.Components.Premium.PremiumNotAvailableBottomSheet;
import org.telegram.ui.Components.Premium.PremiumPreviewBottomSheet;
import org.telegram.ui.Gifts.AuctionBidSheet;
import org.telegram.ui.Gifts.AuctionJoinSheet;
import org.telegram.ui.Gifts.GiftRecipientSheet;
import org.telegram.ui.Gifts.GiftSheet;
import org.telegram.ui.Gifts.OnchainGiftConfirmSheet;
import org.telegram.ui.Gifts.OnchainOfferSheet;
import org.telegram.ui.Gifts.OnchainSellPriceSheet;
import org.telegram.ui.Gifts.ResaleGiftsFragment;
import org.telegram.ui.Gifts.SendGiftSheet;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.PremiumPreviewFragment;
import org.telegram.ui.StakedDiceSheet;
import org.telegram.ui.Stars.GiftOfferSheet;
import org.telegram.ui.Stars.StarsIntroActivity;
import org.telegram.ui.Stars.StarsReactionsSheet;
import org.telegram.ui.TON.TONIntroActivity;
import org.telegram.ui.Wallet.WalletActivity;

import java.util.ArrayList;
import java.util.regex.Pattern;

/**
 * Las estrellas, los regalos, Premium y la cartera los vende Telegram en su app oficial. FERAGA no los ofrece: no son suyos, y
 * una tienda solo deja cobrar lo digital con su propio sistema.
 *
 * Casi todo queda escondido con los ajustes fijos de AppGlobalConfig, los mismos que Telegram usa donde no vende. Esta clase
 * detiene lo que falta: las pantallas a las que se llega por un enlace o por un mensaje con precio, y cualquier pago que
 * estuviera por salir del teléfono. Pagarle con tarjeta a un bot algo que no es de Telegram, como una pizza, sigue igual.
 */
public final class NoPurchases {

    /** A dónde llevan los anuncios de Telegram que venden algo. */
    private static final Pattern OFFERS = Pattern.compile("premium|stars|gift|nft|auction|wallet|fragment\\.com", Pattern.CASE_INSENSITIVE);

    private static long lastShown = -10_000;

    private NoPurchases() {
    }

    /** Si es una pantalla o una hoja donde se compra o se paga, avisa que aquí no se puede y devuelve true: no hay que abrirla. */
    public static boolean stops(Object screen) {
        return isPurchase(screen) && show();
    }

    private static boolean isPurchase(Object screen) {
        if (screen instanceof BaseFragment) {
            if (screen instanceof PremiumPreviewFragment) {
                return !UserConfig.getInstance(((BaseFragment) screen).getCurrentAccount()).isPremium(); // a quien ya lo tiene le explica lo que incluye
            }
            return screen instanceof StarsIntroActivity || screen instanceof TONIntroActivity || screen instanceof WalletActivity || screen instanceof ResaleGiftsFragment;
        }
        if (screen instanceof PremiumFeatureBottomSheet || screen instanceof PremiumPreviewBottomSheet) {
            return !UserConfig.getInstance(UserConfig.selectedAccount).isPremium();
        }
        return screen instanceof StarsIntroActivity.StarsOptionsSheet
            || screen instanceof StarsIntroActivity.StarsNeededSheet
            || screen instanceof StarsIntroActivity.GiftStarsSheet
            || screen instanceof TONIntroActivity.StarsNeededSheet
            || screen instanceof StarsReactionsSheet
            || screen instanceof GiftSheet
            || screen instanceof SendGiftSheet
            || screen instanceof GiftRecipientSheet
            || screen instanceof GiftPremiumBottomSheet
            || screen instanceof PremiumNotAvailableBottomSheet
            || screen instanceof AuctionJoinSheet
            || screen instanceof AuctionBidSheet
            || screen instanceof GiftOfferSheet
            || screen instanceof OnchainGiftConfirmSheet
            || screen instanceof OnchainOfferSheet
            || screen instanceof OnchainSellPriceSheet
            || screen instanceof StakedDiceSheet;
    }

    /** Lo último antes de la red: true si esa petición paga algo o pide cómo pagarlo. */
    public static boolean stopsRequest(TLObject request) {
        if (request instanceof TLRPC.TL_payments_getPaymentForm) {
            final TLRPC.InputInvoice invoice = ((TLRPC.TL_payments_getPaymentForm) request).invoice;
            return !(invoice instanceof TLRPC.TL_inputInvoiceMessage) && !(invoice instanceof TLRPC.TL_inputInvoiceSlug); // las de los bots
        }
        return request instanceof TL_stars.TL_payments_sendStarsForm
            || request instanceof TLRPC.TL_messages_sendPaidReaction
            || request instanceof TL_payments.TL_sendStarGiftOffer
            || request instanceof TL_phone.sendGroupCallMessage && ((TL_phone.sendGroupCallMessage) request).allow_paid_stars > 0
            || request instanceof TLRPC.TL_channels_searchPosts && ((TLRPC.TL_channels_searchPosts) request).allow_paid_stars > 0
            || request instanceof TLRPC.TL_messages_sendMessage && ((TLRPC.TL_messages_sendMessage) request).allow_paid_stars > 0
            || request instanceof TLRPC.TL_messages_sendMedia && ((TLRPC.TL_messages_sendMedia) request).allow_paid_stars > 0
            || request instanceof TLRPC.TL_messages_sendMultiMedia && ((TLRPC.TL_messages_sendMultiMedia) request).allow_paid_stars > 0
            || request instanceof TLRPC.TL_messages_sendInlineBotResult && ((TLRPC.TL_messages_sendInlineBotResult) request).allow_paid_stars > 0
            || request instanceof TLRPC.TL_messages_forwardMessages && ((TLRPC.TL_messages_forwardMessages) request).allow_paid_stars > 0;
    }

    /** Las sugerencias del servidor para la parte de arriba de los chats, sin las que invitan a comprar. */
    public static ArrayList<String> withoutOffers(ArrayList<String> suggestions) {
        if (suggestions == null) {
            return null;
        }
        final ArrayList<String> result = new ArrayList<>();
        for (String suggestion : suggestions) {
            // las llaves de acceso no se venden, pero solo funcionan en la app oficial
            if (!suggestion.startsWith("PREMIUM_") && !suggestion.startsWith("STARS_") && !suggestion.startsWith("WALLET_") && !suggestion.equals("SETUP_PASSKEY")) {
                result.add(suggestion);
            }
        }
        return result;
    }

    /** true si es un anuncio del servidor que lleva a comprar algo. */
    public static boolean isOffer(TLRPC.TL_pendingSuggestion suggestion) {
        return suggestion != null && suggestion.url != null && OFFERS.matcher(suggestion.url).find();
    }

    /** Avisa que en FERAGA no se compra ni se paga nada. Siempre devuelve true, para escribir «if (show()) return». */
    public static boolean show() {
        AndroidUtilities.runOnUIThread(() -> {
            final long now = SystemClock.elapsedRealtime();
            final Activity activity = AndroidUtilities.getActivity();
            if (now - lastShown < 800 || activity == null || activity.isFinishing()) {
                return; // a veces una misma acción pasa por dos de estos lugares
            }
            lastShown = now;
            final BaseFragment fragment = LaunchActivity.getSafeLastFragment();
            try {
                new AlertDialog.Builder(activity, fragment == null ? null : fragment.getResourceProvider())
                    .setTitle(getString(R.string.TextGramNoPurchases))
                    .setMessage(getString(R.string.TextGramNoPurchasesText))
                    .setPositiveButton(getString(R.string.OK), null)
                    .show();
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
        return true;
    }
}
