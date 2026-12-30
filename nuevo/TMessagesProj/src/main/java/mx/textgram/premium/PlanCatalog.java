/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

/**
 * Los planes de FERAGA y lo que lleva cada uno. Es el único lugar donde se decide.
 *
 * Hoy no se vende nada y todo está abierto para todos, también lo que será de Premium. Para llegar a venderlo:
 *
 * 1. Se programa y se prueba el beneficio, preguntando a FeatureGate en cada lugar por donde se entra, y se agrega a la lista de
 *    abajo. Solo entonces se anuncia, en PremiumActivity: antes, la app no ofrece ni nombra lo que no existe.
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
        MESSAGE_TO_NOTE(Plan.FREE, true),
        BROWSER(Plan.PREMIUM, true),
        /** También crear una a partir de un mensaje. */
        TASKS(Plan.PREMIUM, true),
        /** Etiquetas, archivo y orden de las notas. */
        LABELS(Plan.PREMIUM, true),
        /** Abrir las notas desde un chat, para poner su texto en el mensaje o mandar sus documentos. */
        NOTES_IN_CHAT(Plan.PREMIUM, true),
        /** Sacar el texto de una hoja al escanearla, leer el de los documentos, buscar en él y la lista de documentos. */
        DOCUMENT_TEXT(Plan.PREMIUM, true),
        AUTO_BACKUP(Plan.PREMIUM, true),
        SYNC(Plan.PREMIUM, true);

        final Plan plan;
        /** false mientras se programa, o para apagarla. */
        final boolean ready;

        Feature(Plan plan, boolean ready) {
            this.plan = plan;
            this.ready = ready;
        }
    }

    private PlanCatalog() {
    }
}
