/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

/**
 * Lo que se va a medir del uso de la app: solo el nombre de lo que pasó. A propósito no se le puede agregar nada más, para que
 * nunca lleve mensajes, contactos, notas, archivos ni de qué chat se trata.
 *
 * Todavía no se guarda ni se manda a ningún lado: log() no hace nada. Para encenderlo falta escoger el servicio y decir en la
 * política de privacidad y en la ficha de la tienda qué se mide, para qué y cómo se borra.
 */
public final class Analytics {

    public enum Event {
        APP_OPEN,
        ONBOARDING_COMPLETED,
        TELEGRAM_LOGIN_COMPLETED,
        NOTE_CREATED,
        SCAN_EXPORTED,
        DRIVE_ATTACH_STARTED,
        PREMIUM_OFFER_VIEWED
        // los de compra se agregan junto con el cobro
    }

    private Analytics() {
    }

    public static void log(Event event) {
    }
}
