/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

/** La suscripción de la persona, como la dijo la tienda la última vez. */
final class License {

    enum Period {
        MONTH("P1M"),
        YEAR("P1Y");

        /** Como lo escribe Google Play. */
        final String code;

        Period(String code) {
            this.code = code;
        }

        /** null si es de otra duración: FERAGA no vende ninguna más. */
        static Period of(String code) {
            for (Period period : values()) {
                if (period.code.equals(code)) {
                    return period;
                }
            }
            return null;
        }
    }

    enum State {
        /** Se pagó en este teléfono, pero el servidor todavía no lo confirma. Mientras tanto queda abierta. */
        WAITING,
        /** Pagada, y se renueva sola. */
        ACTIVE,
        /** Ya no se va a renovar: sigue hasta que termine lo que se pagó. */
        CANCELED,
        /** No se pudo cobrar, y la tienda da unos días para arreglarlo. */
        LATE,
        /** Se terminó, está en pausa o se devolvió el dinero. */
        ENDED
    }

    static final long DAY = 24 * 60 * 60_000L;
    /** Pudo renovarse sin que el teléfono tuviera internet para saberlo: a quien está de viaje no se le cierra. */
    static final long OFFLINE = 7 * DAY;

    final Period period;
    final State state;
    /** El día en que se renueva o en que termina, o hasta el que se puede arreglar el pago: 0 si ese plazo ya pasó. */
    final long until;

    License(Period period, State state, long until) {
        this.period = period;
        this.state = state;
        this.until = until;
    }

    boolean isOpen(long now) {
        switch (state) {
            case ACTIVE:
                return now < until + OFFLINE;
            case WAITING:
            case CANCELED:
            case LATE:
                return now < until;
            default:
                return false;
        }
    }
}
