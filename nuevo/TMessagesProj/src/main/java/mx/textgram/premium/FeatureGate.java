/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

/** Lo que el resto de la app pregunta antes de abrir una función de FERAGA. No sabe de planes ni de precios. */
public final class FeatureGate {

    private FeatureGate() {
    }

    public static boolean isOpen(PlanCatalog.Feature feature) {
        return feature.ready && EntitlementManager.isEntitled(feature);
    }
}
