/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

/** A qué tiene derecho la persona según su plan. */
final class EntitlementManager {

    private EntitlementManager() {
    }

    static boolean isEntitled(PlanCatalog.Feature feature) {
        return feature.plan == PlanCatalog.Plan.FREE || !PlanCatalog.PREMIUM_ON_SALE || hasPremium();
    }

    /** Nadie, porque todavía no se vende. Aquí se conecta el cobro (ver PlanCatalog). */
    private static boolean hasPremium() {
        return false;
    }
}
