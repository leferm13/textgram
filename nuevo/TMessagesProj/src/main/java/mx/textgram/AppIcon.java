/*
 * Ferraga: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;

import org.telegram.messenger.FileLog;
import org.telegram.ui.LauncherIconController;

/**
 * El ícono automático: claro u oscuro según el sistema.
 *
 * El cambio lo hace Android solo, porque el ícono tiene una versión para el modo oscuro (carpeta mipmap-night-anydpi-v26).
 * Pero muchos lanzadores guardan una copia y no la vuelven a leer hasta que la app cambia. Para avisarles se enciende o
 * apaga IconRefresh, un componente del manifiesto que no hace nada más: el ícono sigue siendo el mismo acceso, así que no
 * se quita de donde la persona lo haya puesto.
 */
public final class AppIcon {

    private static final String KEY_NIGHT = "iconNight";

    private AppIcon() {
    }

    /** Se llama al arrancar y cada vez que cambia la configuración del teléfono. */
    public static void followSystem(Context context) {
        try {
            final int mode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            if (mode == Configuration.UI_MODE_NIGHT_UNDEFINED) {
                return;
            }
            final int night = mode == Configuration.UI_MODE_NIGHT_YES ? 1 : 0;
            final SharedPreferences preferences = context.getSharedPreferences("textgram", Context.MODE_PRIVATE);
            if (preferences.getInt(KEY_NIGHT, -1) == night) {
                return;
            }
            preferences.edit().putInt(KEY_NIGHT, night).apply();
            if (!LauncherIconController.isEnabled(LauncherIconController.LauncherIcon.DEFAULT)) {
                return; // eligió un ícono fijo
            }
            context.getPackageManager().setComponentEnabledSetting(
                new ComponentName(context, "mx.textgram.IconRefresh"),
                night == 1 ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            );
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
}
