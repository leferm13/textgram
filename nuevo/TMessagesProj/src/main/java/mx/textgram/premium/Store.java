/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

import android.app.Activity;

import androidx.annotation.Nullable;

import org.telegram.messenger.Utilities;

import java.util.List;

/** Donde se vende Premium: Google Play, o la tienda de mentira de la app que se instala a mano. Todo se llama y contesta en el hilo principal. */
abstract class Store {

    /** Lo que se puede comprar, con el precio que pone la tienda. */
    static class Offer {
        final License.Period period;
        /** Ya escrito como se usa en el país de la persona: «$10.00». */
        final String price;
        /** En millonésimas, para comparar una con otra. */
        final long micros;

        Offer(License.Period period, String price, long micros) {
            this.period = period;
            this.price = price;
            this.micros = micros;
        }
    }

    /** Cómo terminó una compra. */
    enum Outcome {
        DONE,
        /** La persona se arrepintió. No hay nada que decirle. */
        CANCELED,
        /** La tienda todavía no recibe el dinero. */
        PENDING,
        /** Ya pagó, pero falta que se confirme. Se vuelve a intentar solo. */
        UNCONFIRMED,
        FAILED
    }

    static Store get() {
        return TestStore.isOn() ? TestStore.getInstance() : PlayStore.getInstance();
    }

    /** Lo último que se supo; null si nunca ha tenido. No espera a la red. */
    @Nullable
    abstract License getLicense();

    /** true si falta que se pague o se confirme una compra: entonces se pregunta cada vez que se abre la app. */
    boolean isExpecting() {
        return false;
    }

    /** Entrega una lista vacía si no se pudo preguntar o no hay nada a la venta. */
    abstract void getOffers(Utilities.Callback<List<Offer>> onReady);

    abstract void buy(Activity activity, Offer offer, Utilities.Callback<Outcome> onDone);

    /**
     * Pregunta otra vez qué tiene la persona: por si se renovó, se canceló o es un teléfono nuevo.
     *
     * @param onDone recibe false si no se pudo preguntar
     */
    abstract void check(Utilities.Callback<Boolean> onDone);

    /** Donde se cancela, se cambia la forma de pago y se ven los cobros. */
    abstract void manage(Activity activity);
}
