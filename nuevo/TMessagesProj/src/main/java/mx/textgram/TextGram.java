/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import android.content.Context;
import android.content.pm.PackageInfo;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.utils.glass.BaseFragmentSimpleGlass;

import java.util.HashSet;

import mx.textgram.cloud.Cloud;
import mx.textgram.notes.NotesDatabase;
import mx.textgram.premium.EntitlementManager;
import mx.textgram.tasks.TaskReminders;

/**
 * Lo que el resto de la app necesita saber de FERAGA. El código conserva el nombre con el que empezó el proyecto, TextGram.
 *
 * Telegram descarga de su servidor las traducciones y con ellas reemplaza los textos locales. Sin este ajuste, la app
 * volvería a llamarse «Telegram» en cuanto se conecta. Solo se cambian los textos que hablan de la app instalada en el
 * teléfono; los que hablan del servicio (Telegram Premium, cuentas de Telegram, etc.) se quedan como están.
 */
public final class TextGram {

    public static final String NAME = "FERAGA";
    private static final String BASE_NAME = "Telegram";

    /** El morado del ícono. Se usa donde la app no sigue el color del tema: la bienvenida y los avisos. */
    public static final int COLOR = 0xFF6D15E4;

    /** El correo de quien publica la app, que se escribe en datos.txt. */
    public static final String CONTACT = BuildConfig.TEXTGRAM_CONTACT;

    private TextGram() {
    }

    /** Cada vez que la app pasa al frente. */
    public static void onAppOpened() {
        Analytics.log(Analytics.Event.APP_OPEN);
        EntitlementManager.onAppOpened();
        TaskReminders.start();
        Cloud.onAppOpened();
        NotesDatabase.retry();
    }

    /**
     * Los márgenes de una lista que pasa por debajo de las barras. Si estaba en el principio se queda ahí: por sí sola conservaría el
     * lugar de antes, y la barra taparía lo primero.
     */
    public static void setListMargins(RecyclerView list, int top, int bottom, int paddingTop, int paddingBottom) {
        final boolean atStart = !list.canScrollVertically(-1);
        final int before = list.getPaddingTop();
        BaseFragmentSimpleGlass.setListViewParams(list, top, bottom, paddingTop, paddingBottom);
        if (atStart && list.getPaddingTop() != before) {
            ((LinearLayoutManager) list.getLayoutManager()).scrollToPositionWithOffset(0, 0);
        }
    }

    /**
     * «13.4.6 (12)»: la versión de Telegram en la que se basa y el número de esta compilación. Android recibe los dos en un
     * solo número que siempre sube (ver compilar.sh).
     */
    public static String getVersion() {
        try {
            final Context context = ApplicationLoader.applicationContext;
            final PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionName + " (" + info.versionCode % 10_000 + ")";
        } catch (Exception e) {
            FileLog.e(e);
            return BuildVars.BUILD_VERSION_STRING;
        }
    }

    /**
     * El acento con el que empieza cada tema incluido: el violeta que ya trae Telegram para ese tema. Solo cuenta la
     * primera vez; después manda lo que la persona elija en Ajustes.
     */
    public static int getDefaultAccentId(String themeAssetName) {
        return "day.attheme".equals(themeAssetName) ? 6 : 5;
    }

    /** Textos propios: nunca se toman del servidor. */
    private static final HashSet<Integer> OWN = setOf(
        R.string.AppName,
        R.string.AppNameBeta,
        R.string.Page1Title,
        R.string.Page1Message,
        R.string.TelegramVersion
    );

    /** Textos del servidor en los que «Telegram» es el nombre de esta app. */
    private static final HashSet<Integer> ABOUT_APP = setOf(
        // inicio y avisos
        R.string.NoChats,
        R.string.NotificationHiddenName,
        R.string.NotificationHiddenChatName,
        R.string.SecretChatName,
        R.string.UpdateContactsMessage,
        R.string.ImportImportingInfo,
        R.string.LiveLocationPausedText,
        R.string.ProfilePopupNotificationInfo,
        R.string.UseProxySponsorInfo,
        R.string.IncomingCallsSystemSettingDescription,
        R.string.BotLocationPermissionRequestDeniedApp,
        // permisos
        R.string.ContactsPermissionAlert,
        R.string.NotificationsPermissionAlertSubtitle,
        R.string.QRCodePermissionNoCameraWithHint,
        R.string.AllowReadCall,
        R.string.AllowReadCallAndLog,
        R.string.AllowReadCallLog,
        R.string.AllowFillNumber,
        R.string.PermissionStorageWithHint,
        R.string.PermissionNoAudioWithHint,
        R.string.PermissionNoBluetoothWithHint,
        R.string.PermissionNoAudioVideoWithHint,
        R.string.PermissionNoCameraWithHint,
        R.string.PermissionNoCameraMicVideo,
        R.string.PermissionNoLocation,
        R.string.PermissionNoLocationStory,
        R.string.PermissionNoLocationFriends,
        R.string.PermissionNoLocationNavigation,
        R.string.PermissionNoContactsSharing,
        R.string.PermissionNoContactsSaving,
        R.string.PermissionNoStorageAvatar,
        R.string.PermissionNoAudioStorageStory,
        R.string.PermissionDrawAboveOtherApps,
        R.string.PermissionDrawAboveOtherAppsGroupCall,
        R.string.PermissionXiaomiLockscreen,
        R.string.PermissionFSILockscreen,
        R.string.PermissionBackgroundLocation,
        R.string.VoipNeedMicPermissionWithHint,
        R.string.VoipNeedMicCameraPermissionWithHint,
        R.string.VoipNeedCameraPermission,
        R.string.AgeVerificationNeedCameraPermission,
        R.string.AllowBackgroundActivityInfo,
        R.string.AllowBackgroundActivityInfoOneUIBelowS,
        R.string.AllowBackgroundActivityInfoOneUIAboveS,
        // bloqueo con código
        R.string.UnlockToUse,
        R.string.AppLocked,
        R.string.ChangePasscodeInfo,
        R.string.EnterYourPasscodeInfo,
        R.string.EnterYourTelegramPasscode,
        R.string.CreatePasscodeInfoPIN,
        R.string.CreatePasscodeInfoPassword,
        R.string.WalletAuthorizeTransactionPasscode,
        // almacenamiento
        R.string.LowDiskSpaceMessage,
        R.string.ClearingCacheDescription,
        R.string.LocalDatabaseInfo,
        R.string.StorageUsageTelegram,
        R.string.StorageUsageTelegramLess,
        R.string.ClearTelegramCache,
        R.string.TelegramCacheSize,
        R.string.LocalDatabaseSize,
        R.string.OptimizingTelegram,
        R.string.MigrateOldFolderDescription,
        R.string.SdCardAlert,
        R.string.SdCardErrorDescription,
        // versión de la app
        R.string.AppUpdate,
        R.string.AppUpdateBeta,
        R.string.UpdateTelegram,
        R.string.UpdateAppAlert,
        R.string.UnsupportedMedia2,
        R.string.UnsupportedBlockMessage,
        R.string.UnsupportedMessageMessage,
        R.string.StoryUnsupported,
        R.string.GiftOnchainErrorUnsupported,
        R.string.Gift2ExportTONUpdateRequiredText,
        // navegador interno
        R.string.OpenInTelegramBrowser,
        R.string.BrowserSettingsCustomTabs,
        R.string.BrowserSettingsNoCustomTabsInfo,
        R.string.BrowserSettingsEnableInfo,
        R.string.BrowserSettingsCookiesInfo,
        R.string.BrowserExternalRestricted,
        // llamadas: distingue estas entradas de las del Telegram oficial en la agenda
        R.string.VoipInCallBranding,
        R.string.VoipInVideoCallBranding,
        R.string.VoipInConferenceCallBranding,
        R.string.VoipInCallBrandingWithName,
        R.string.VoipInVideoCallBrandingWithName,
        R.string.VoipOutgoingCall,
        R.string.CallViaTelegram,
        R.string.VideoCallViaTelegram,
        R.string.VoiceCallViaTelegram
    );

    private static HashSet<Integer> setOf(int... resIds) {
        final HashSet<Integer> set = new HashSet<>(resIds.length * 2);
        for (int resId : resIds) {
            set.add(resId);
        }
        return set;
    }

    /** true si el texto es propio de FERAGA y no debe tomarse de la traducción del servidor. */
    public static boolean isOwnText(int resId) {
        return resId != 0 && OWN.contains(resId);
    }

    /** Pone el nombre de la app en un texto que llegó del servidor, si es de los que hablan de la app. */
    public static String brand(int resId, String text) {
        if (text == null || resId == 0 || !ABOUT_APP.contains(resId)) {
            return text;
        }
        if (resId == R.string.ContactsPermissionAlert) {
            // pide el permiso FERAGA, pero los contactos se guardan en los servidores de Telegram: eso no debe cambiar
            return text.replaceFirst(BASE_NAME, NAME);
        }
        return text.replace(BASE_NAME, NAME);
    }
}
