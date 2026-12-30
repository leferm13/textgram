/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.system.OsConstants;

import androidx.annotation.RequiresApi;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Por qué se cerró la app las últimas veces. Android lo anota desde su versión 11; así se sabe si fue el teléfono, la persona o una falla. */
final class ExitReasons {

    private static final int MAX_SHOWN = 6;
    /** REASON_MEMORY_LIMITER, de Android 17. */
    private static final int REASON_MEMORY_LIMITER = 17;

    private ExitReasons() {
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static List<ApplicationExitInfo> getExits() {
        final Context context = ApplicationLoader.applicationContext;
        final ArrayList<ApplicationExitInfo> exits = new ArrayList<>();
        try {
            for (ApplicationExitInfo exit : ((ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE)).getHistoricalProcessExitReasons(null, 0, 0)) {
                if (context.getPackageName().equals(exit.getProcessName())) { // los otros procesos no son la app: se cierran a cada rato
                    exits.add(exit);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return exits; // de la más nueva a la más vieja
    }

    /** true si después de ese momento la persona la quitó de las apps recientes. */
    static boolean wasRemovedSince(long time) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            for (ApplicationExitInfo exit : getExits()) {
                if (exit.getTimestamp() >= time && isRemoval(exit)) {
                    return true;
                }
            }
        }
        return false;
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static boolean isRemoval(ApplicationExitInfo exit) {
        return has(exit, "remove task");
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static boolean has(ApplicationExitInfo exit, String text) {
        return exit.getDescription() != null && exit.getDescription().toLowerCase(Locale.ROOT).contains(text);
    }

    /** Las últimas veces, una por renglón: cuándo y por qué. */
    static List<String> getLast() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return Collections.emptyList();
        }
        final ArrayList<String> lines = new ArrayList<>();
        for (ApplicationExitInfo exit : getExits()) {
            if (lines.size() < MAX_SHOWN) {
                lines.add(LocaleController.formatDateTime(exit.getTimestamp() / 1000, true) + ": " + LocaleController.getString(explain(exit)));
            }
        }
        return lines;
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static int explain(ApplicationExitInfo exit) {
        if (isRemoval(exit)) {
            return R.string.TextGramExitRemoved;
        }
        switch (exit.getReason()) {
            case ApplicationExitInfo.REASON_CRASH:
            case ApplicationExitInfo.REASON_CRASH_NATIVE:
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE:
                return R.string.TextGramExitCrash;
            case ApplicationExitInfo.REASON_ANR:
                return R.string.TextGramExitStuck;
            case ApplicationExitInfo.REASON_LOW_MEMORY:
            case REASON_MEMORY_LIMITER:
                return R.string.TextGramExitMemory;
            case ApplicationExitInfo.REASON_SIGNALED: // así lo dicen los teléfonos que no saben decir que fue por la memoria
                return exit.getStatus() == OsConstants.SIGKILL ? R.string.TextGramExitMemory : R.string.TextGramExitSystem;
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE:
                return R.string.TextGramExitPermission;
            case ApplicationExitInfo.REASON_PACKAGE_UPDATED:
                return R.string.TextGramExitUpdate;
            case ApplicationExitInfo.REASON_EXIT_SELF:
                return R.string.TextGramExitSelf;
            default:
                return has(exit, "memorylimiter") ? R.string.TextGramExitMemory : has(exit, "installpackage") ? R.string.TextGramExitUpdate : R.string.TextGramExitSystem;
        }
    }

    /** Para mandárnoslo: lo que dijo Android, sin traducir. No lleva nada de los chats ni de las notas. */
    static String getDetail() {
        final StringBuilder text = new StringBuilder();
        text.append(TextGram.NAME).append(' ').append(TextGram.getVersion()).append(" · ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append(" · Android ").append(Build.VERSION.RELEASE).append(" (").append(Build.DISPLAY).append(")\n");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            for (ApplicationExitInfo exit : getExits()) {
                text.append('\n').append(LocaleController.formatDateTime(exit.getTimestamp() / 1000, true))
                    .append(" · ").append(exit.getReason()).append('/').append(exit.getStatus())
                    .append(" · ").append(exit.getImportance())
                    .append(" · ").append(exit.getPss() / 1024).append(" MB · ").append(exit.getDescription());
            }
        }
        return text.toString();
    }
}
