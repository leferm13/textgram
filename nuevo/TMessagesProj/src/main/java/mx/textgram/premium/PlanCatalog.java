/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

import org.telegram.messenger.BuildConfig;

/**
 * Los planes de FERAGA y lo que lleva cada uno. Es el único lugar donde se decide.
 *
 * Hoy todo lo que existe es gratis y no se vende nada. Para llegar a vender Premium:
 *
 * 1. Se programa y se prueba el beneficio, preguntando a FeatureGate antes de abrirlo, y aquí se marca con true.
 * 2. Se conecta el cobro de Google Play en EntitlementManager. Quién pagó lo confirma un servidor, nunca un valor guardado en el
 *    teléfono, que cualquiera puede cambiar.
 * 3. Con la aprobación de la dirección, PREMIUM_ON_SALE pasa a true y se publica una versión nueva. Antes hay que poner al día la
 *    política de privacidad, la sección de seguridad de los datos y la ficha de la tienda.
 */
public final class PlanCatalog {

    /** Mientras sea false no se cobra nada y lo que ya existe está abierto para todos. */
    static final boolean PREMIUM_ON_SALE = false;

    public enum Plan {
        FREE,
        PREMIUM
    }

    /** La mensajería de Telegram no está en la lista: nunca se cobra ni se limita. */
    public enum Feature {
        MORE_ACCOUNTS(Plan.FREE, true),
        MORE_PINNED_CHATS(Plan.FREE, true),
        BROWSER(Plan.FREE, true),
        MESSAGE_TO_NOTE(Plan.FREE, true),

        NOTE_LABELS(Plan.PREMIUM, false),
        DOCUMENT_SEARCH(Plan.PREMIUM, false),
        AUTOMATIC_BACKUP(Plan.PREMIUM, false),
        MESSAGE_TO_TASK(Plan.PREMIUM, false),
        NOTES_SYNC(Plan.PREMIUM, false);

        final Plan plan;
        /** true cuando ya está programada y probada. */
        final boolean ready;

        Feature(Plan plan, boolean ready) {
            this.plan = plan;
            this.ready = ready;
        }
    }

    private PlanCatalog() {
    }

    /** Si la app habla de Premium. El paquete para Google Play no lo menciona mientras no haya un beneficio terminado. */
    public static boolean showsPremium() {
        if (!BuildConfig.TEXTGRAM_TIENDA) {
            return true;
        }
        for (Feature feature : Feature.values()) {
            if (feature.plan == Plan.PREMIUM && feature.ready) {
                return true;
            }
        }
        return false;
    }
}
