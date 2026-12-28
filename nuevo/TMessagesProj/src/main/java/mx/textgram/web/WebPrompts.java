/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.web;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.text.TextUtils;
import android.util.TypedValue;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.MimeTypeMap;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;

/** Lo que una página le pide a la persona: que conteste un aviso, escoja un archivo o deje usar el micrófono y la cámara. */
final class WebPrompts implements NotificationCenter.NotificationCenterDelegate {

    private static final int REQUEST_FILES = 7414;
    private static final int REQUEST_PERMISSION = 7415;

    /** Los sitios a los que ya se les dio permiso: «https://sitio.com micrófono». */
    private static final String KEY_ALLOWED = "allowed";

    @Nullable private ValueCallback<Uri[]> filesCallback;
    @Nullable private Utilities.Callback<Boolean> permissionCallback;
    @Nullable private PermissionRequest shownRequest;
    @Nullable private Dialog shownRequestDialog;

    WebPrompts() {
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.onActivityResultReceived);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.onRequestPermissionResultReceived);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        final int requestCode = (int) args[0];
        if (id == NotificationCenter.onActivityResultReceived && requestCode == REQUEST_FILES && filesCallback != null) {
            final ValueCallback<Uri[]> callback = filesCallback;
            filesCallback = null;
            callback.onReceiveValue(getFiles((int) args[1], (Intent) args[2]));
        } else if (id == NotificationCenter.onRequestPermissionResultReceived && requestCode == REQUEST_PERMISSION && permissionCallback != null) {
            final Utilities.Callback<Boolean> callback = permissionCallback;
            permissionCallback = null;
            boolean granted = ((int[]) args[2]).length > 0;
            for (int result : (int[]) args[2]) {
                granted &= result == PackageManager.PERMISSION_GRANTED;
            }
            callback.run(granted);
        }
    }

    // ---------- Archivos ----------

    boolean chooseFiles(@Nullable Activity activity, ValueCallback<Uri[]> callback, WebChromeClient.FileChooserParams params) {
        if (activity == null) {
            return false;
        }
        if (filesCallback != null) {
            filesCallback.onReceiveValue(null);
            filesCallback = null;
        }
        // el intent que arma WebView no abre nada cuando el sitio acepta varios tipos de archivo
        final ArrayList<String> types = new ArrayList<>();
        for (String accepted : params.getAcceptTypes()) {
            for (String type : accepted.toLowerCase(Locale.ROOT).split(",")) {
                type = type.trim();
                if (type.startsWith(".")) {
                    type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(type.substring(1));
                    if (type == null) {
                        type = "*/*";
                    }
                }
                if (type.indexOf('/') > 0 && !types.contains(type)) {
                    types.add(type);
                }
            }
        }
        final Intent intent = new Intent(Intent.ACTION_GET_CONTENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(types.size() == 1 ? types.get(0) : "*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE);
        if (types.size() > 1 && !types.contains("*/*")) {
            intent.putExtra(Intent.EXTRA_MIME_TYPES, types.toArray(new String[0]));
        }
        try {
            activity.startActivityForResult(intent, REQUEST_FILES);
        } catch (ActivityNotFoundException e) {
            FileLog.e(e);
            return false;
        }
        filesCallback = callback;
        return true;
    }

    @Nullable
    private static Uri[] getFiles(int resultCode, @Nullable Intent data) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            return null;
        }
        final ArrayList<Uri> files = new ArrayList<>();
        final ClipData clip = data.getClipData();
        for (int a = 0; clip != null && a < clip.getItemCount(); a++) {
            addFile(files, clip.getItemAt(a).getUri());
        }
        addFile(files, data.getData());
        return files.isEmpty() ? null : files.toArray(new Uri[0]);
    }

    private static void addFile(ArrayList<Uri> files, @Nullable Uri uri) {
        // solo lo que comparte otra app: con la ruta de un archivo se podría sacar algo de los datos de esta
        if (uri != null && ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()) && !AndroidUtilities.isInternalUri(uri) && !files.contains(uri)) {
            files.add(uri);
        }
    }

    // ---------- Micrófono y cámara ----------

    void askPermission(@Nullable Activity activity, PermissionRequest request) {
        boolean microphone = false, camera = false, other = false;
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) {
                microphone = true;
            } else if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) {
                camera = true;
            } else {
                other = true;
            }
        }
        if (activity == null || other || !microphone && !camera) {
            request.deny();
            return;
        }
        final String key = request.getOrigin() + (microphone ? " micrófono" : "") + (camera ? " cámara" : "");
        final String[] permissions = microphone && camera ? new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO} : new String[]{camera ? Manifest.permission.CAMERA : Manifest.permission.RECORD_AUDIO};
        final Utilities.Callback<Boolean> answer = allowed -> {
            if (allowed) {
                request.grant(request.getResources());
            } else {
                request.deny();
            }
        };
        if (getAllowed().contains(key)) {
            withPermissions(activity, permissions, answer);
            return;
        }
        final String host = WebSites.getLabel(request.getOrigin().toString());
        shownRequest = request;
        shownRequestDialog = AlertsCreator.createWebViewPermissionsRequestDialog(activity, null, permissions,
            camera ? R.raw.permission_request_camera : R.raw.permission_request_microphone,
            formatString(microphone && camera ? R.string.WebViewRequestCameraMicPermission : camera ? R.string.WebViewRequestCameraPermission : R.string.WebViewRequestMicrophonePermission, host),
            formatString(microphone && camera ? R.string.WebViewRequestCameraMicPermissionWithHint : camera ? R.string.WebViewRequestCameraPermissionWithHint : R.string.WebViewRequestMicrophonePermissionWithHint, host),
            allowed -> {
                if (shownRequest != request) {
                    return; // la página ya no lo quiere
                }
                shownRequest = null;
                shownRequestDialog = null;
                if (!allowed) {
                    request.deny();
                    return;
                }
                withPermissions(activity, permissions, granted -> {
                    if (granted) {
                        final HashSet<String> all = new HashSet<>(getAllowed());
                        all.add(key);
                        WebData.getPreferences().edit().putStringSet(KEY_ALLOWED, all).apply();
                    }
                    answer.run(granted);
                });
            });
        shownRequestDialog.show();
    }

    void cancelPermission(PermissionRequest request) {
        if (shownRequest == request && shownRequestDialog != null) {
            shownRequest = null;
            shownRequestDialog.dismiss();
            shownRequestDialog = null;
        }
    }

    private static HashSet<String> getAllowed() {
        return new HashSet<>(WebData.getPreferences().getStringSet(KEY_ALLOWED, new HashSet<>()));
    }

    static void forgetPermissions() {
        WebData.getPreferences().edit().remove(KEY_ALLOWED).apply();
    }

    /** Pide los permisos de Android que falten y dice si se dieron. */
    void withPermissions(Activity activity, String[] permissions, Utilities.Callback<Boolean> callback) {
        for (String permission : permissions) {
            if (activity.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                if (permissionCallback != null) {
                    permissionCallback.run(false);
                }
                permissionCallback = callback;
                activity.requestPermissions(permissions, REQUEST_PERMISSION);
                return;
            }
        }
        callback.run(true);
    }

    // ---------- Avisos de la página: alert, confirm y prompt ----------

    /** text: lo que ya viene escrito, si hay que escribir algo. */
    boolean showDialog(@Nullable Activity activity, String url, String message, boolean cancel, @Nullable String text, JsResult result) {
        if (activity == null || !AndroidUtilities.isSafeToShow(activity)) {
            result.cancel();
            return true;
        }
        final boolean[] answered = new boolean[1];
        final AlertDialog.Builder builder = new AlertDialog.Builder(activity)
            .setTitle(formatString(R.string.WebsiteSays, WebSites.getLabel(url)))
            .setMessage(message);
        final EditTextBoldCursor editText = text == null ? null : createEditText(activity, builder, text);
        builder.setPositiveButton(getString(R.string.OK), (dialog, which) -> {
            answered[0] = true;
            if (editText != null) {
                ((JsPromptResult) result).confirm(editText.getText().toString());
            } else {
                result.confirm();
            }
        });
        if (cancel) {
            builder.setNegativeButton(getString(R.string.Cancel), null);
        }
        builder.setOnDismissListener(dialog -> {
            if (!answered[0]) {
                result.cancel();
            }
        });
        builder.show();
        if (editText != null) {
            editText.requestFocus();
            AndroidUtilities.runOnUIThread(() -> AndroidUtilities.showKeyboard(editText), 200);
        }
        return true;
    }

    private static EditTextBoldCursor createEditText(Activity activity, AlertDialog.Builder builder, String text) {
        final EditTextBoldCursor editText = new EditTextBoldCursor(activity);
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        editText.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated));
        editText.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField), Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated), Theme.getColor(Theme.key_text_RedRegular));
        editText.setBackground(null);
        editText.setSingleLine(true);
        editText.setPadding(0, dp(6), 0, dp(6));
        editText.setText(text);
        editText.setSelection(editText.length());
        final FrameLayout layout = new FrameLayout(activity);
        layout.addView(editText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 24, 0, 24, 10));
        builder.setView(layout);
        return editText;
    }

    // ---------- Otras apps ----------

    /** Abre en su app un enlace que no es una página, como tel: o mailto:. Si no hay app, devuelve la página que propone el sitio, o null. */
    @Nullable
    static String openOutside(Activity activity, String url) {
        String fallback = null;
        try {
            if (Browser.isInternalUrl(url, null)) {
                Browser.openUrl(activity, url);
                return null;
            }
            final Intent intent;
            if (url.startsWith("intent:")) {
                intent = Browser.parseWebIntent(url);
                fallback = intent.getStringExtra("browser_fallback_url");
                intent.removeExtra("browser_fallback_url");
            } else {
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE);
            }
            activity.startActivity(intent);
            return null;
        } catch (Exception e) {
            FileLog.e(e);
        }
        if (WebSites.isWeb(fallback)) {
            return fallback;
        }
        Toast.makeText(activity, getString(R.string.TextGramBrowserNoApp), Toast.LENGTH_SHORT).show();
        return null;
    }

    /** Abre una página en el navegador que la persona use en su teléfono. */
    static void openInOtherBrowser(Activity activity, String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (Exception e) {
            FileLog.e(e);
            Toast.makeText(activity, getString(R.string.TextGramBrowserNoApp), Toast.LENGTH_SHORT).show();
        }
    }

    static void share(Activity activity, String url, String title) {
        final Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url);
        if (!TextUtils.isEmpty(title)) {
            intent.putExtra(Intent.EXTRA_SUBJECT, title);
        }
        activity.startActivity(Intent.createChooser(intent, null));
    }
}
