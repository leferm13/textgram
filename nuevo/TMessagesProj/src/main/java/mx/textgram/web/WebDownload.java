/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.web;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Base64;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import android.webkit.WebView;

import org.json.JSONObject;
import org.json.JSONTokener;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Locale;

/**
 * Guarda en Descargas lo que una página manda descargar.
 *
 * Un archivo con dirección normal lo baja el administrador de descargas de Android. El que la página armó ella misma, como los de
 * WhatsApp Web, se lee desde dentro de la página, por pedazos (ver WebScripts).
 */
final class WebDownload {

    /** Si en este tiempo no llega nada, se da por perdida. */
    private static final int TIMEOUT = 60_000;

    private static final long MAX_FROM_WORKER = 64L * 1024 * 1024;

    private static int lastJob;

    private final WebPage page;
    private final WebView view;
    private final String url;
    private final String name;
    private final String mimeType;
    private final int job = ++lastJob;
    private Output output;
    private long lastPart;
    private boolean finished;

    private WebDownload(WebPage page, String url, String name, String mimeType) {
        this.page = page;
        this.view = page.view;
        this.url = url;
        this.name = name;
        this.mimeType = mimeType;
    }

    /** asked: lo pidió la persona, no la página por su cuenta. */
    static void start(WebPages pages, WebPage page, String url, String disposition, String mimeType, long size, boolean asked) {
        // hay archivos que la página tarda en preparar, y mientras tanto la persona se va a sus chats
        final boolean left = pages.getActivity(page) == null && page.wasTouched(120_000);
        final Activity activity = left ? LaunchActivity.instance : pages.getActivity(page);
        // si se manda descargar en una ventana nueva, el archivo lo tiene la página que la abrió
        final WebPage source = page.empty && page.opener != null && page.opener.view != null ? page.opener : page;
        final WebView view = source.view;
        if (activity == null || view == null) {
            return;
        }
        view.evaluateJavascript(WebScripts.describe(url), value -> {
            String given = "";
            boolean worker = false;
            try {
                final JSONObject description = new JSONObject((String) new JSONTokener(value).nextValue());
                given = description.optString("name");
                worker = description.optBoolean("worker");
            } catch (Exception e) {
                FileLog.e(e);
            }
            final boolean web = WebSites.isWeb(url);
            // lo que contesta un service worker solo existe para su página. Si es algo muy grande, seguro viene del servidor
            final boolean fromPage = !web || worker && size < MAX_FROM_WORKER && WebSites.getHost(url).equals(WebSites.getHost(source.url));
            final String name = createName(!TextUtils.isEmpty(given) ? given : web ? URLUtil.guessFileName(url, disposition, mimeType) : "", mimeType);
            final String type = getType(name, mimeType);
            final Runnable download = () -> pages.prompts.withPermissions(activity, getPermissions(), granted -> {
                if (!granted || source.view != view) {
                    showError();
                } else if (fromPage) {
                    new WebDownload(source, url, name, type).read();
                } else {
                    enqueue(url, name, type, view.getSettings().getUserAgentString());
                }
                if (page.empty && page.downloads == 0) { // la ventana solo era para esto
                    AndroidUtilities.runOnUIThread(() -> pages.close(page));
                }
            });
            if (asked || left) {
                download.run();
                return;
            }
            new AlertDialog.Builder(activity)
                .setTitle(getString(R.string.WebDownloadAlertTitle))
                .setMessage(AndroidUtilities.replaceTags(size > 0 ? formatString(R.string.WebDownloadAlertInfoWithSize, name, AndroidUtilities.formatFileSize(size)) : formatString(R.string.WebDownloadAlertInfo, name)))
                .setPositiveButton(getString(R.string.WebDownloadAlertYes), (dialog, which) -> download.run())
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
        });
    }

    /** Desde Android 10 no hace falta permiso para guardar en Descargas. */
    private static String[] getPermissions() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? new String[0] : new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE};
    }

    static String createName(String name, String mimeType) {
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        while (name.startsWith(".")) {
            name = name.substring(1);
        }
        if (name.isEmpty()) {
            name = getString(R.string.TextGramBrowserFile);
        }
        final int dot = name.lastIndexOf('.');
        String extension = dot > 0 ? name.substring(dot) : "";
        if (extension.isEmpty() || extension.length() > 10) {
            final String known = MimeTypeMap.getSingleton().getExtensionFromMimeType(clean(mimeType));
            extension = known == null ? "" : "." + known;
        } else {
            name = name.substring(0, dot);
        }
        return (name.length() > 100 ? name.substring(0, 100) : name) + extension;
    }

    /** «image/jpeg; charset=…» → «image/jpeg». */
    private static String clean(String mimeType) {
        return mimeType == null ? "" : mimeType.split(";")[0].trim().toLowerCase(Locale.ROOT);
    }

    /** El nombre manda sobre lo que diga el sitio, que a veces llama a todo «application/octet-stream». */
    private static String getType(String name, String mimeType) {
        final String byName = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT));
        return byName != null ? byName : TextUtils.isEmpty(clean(mimeType)) ? "application/octet-stream" : clean(mimeType);
    }

    // ---------- Con el administrador de descargas ----------

    private static void enqueue(String url, String name, String mimeType, String userAgent) {
        try {
            final DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setMimeType(mimeType)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                .addRequestHeader("User-Agent", userAgent);
            final String cookies = WebData.getCookies().getCookie(url);
            if (!TextUtils.isEmpty(cookies)) {
                request.addRequestHeader("Cookie", cookies);
            }
            ((DownloadManager) ApplicationLoader.applicationContext.getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(request);
            showStarted(name);
        } catch (Exception e) {
            FileLog.e(e);
            showError();
        }
    }

    // ---------- Desde dentro de la página ----------

    private void read() {
        showStarted(name);
        page.downloads++;
        lastPart = SystemClock.elapsedRealtime();
        view.evaluateJavascript(WebScripts.read(job, url), value -> next());
        AndroidUtilities.runOnUIThread(this::watch, 1000);
    }

    /** Si la página se cierra o se atora, WebView ya no contesta: hay que darse cuenta por fuera. */
    private void watch() {
        if (finished) {
            return;
        }
        if (page.view != view || SystemClock.elapsedRealtime() - lastPart > TIMEOUT) {
            finish(false);
        } else {
            AndroidUtilities.runOnUIThread(this::watch, 1000);
        }
    }

    private void next() {
        if (finished) {
            return;
        }
        view.evaluateJavascript(WebScripts.next(job), value -> {
            if ("0".equals(value)) {
                AndroidUtilities.runOnUIThread(this::next, 40);
            } else if ("2".equals(value)) {
                finish(true);
            } else if (value == null || !value.startsWith("\"")) {
                finish(false);
            } else {
                lastPart = SystemClock.elapsedRealtime();
                Utilities.globalQueue.postRunnable(() -> {
                    boolean written = false;
                    try {
                        if (output == null) {
                            output = new Output(name, mimeType);
                        }
                        output.stream.write(Base64.decode((String) new JSONTokener(value).nextValue(), Base64.DEFAULT));
                        written = true;
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                    final boolean ok = written;
                    AndroidUtilities.runOnUIThread(() -> {
                        if (ok) {
                            next();
                        } else {
                            finish(false);
                        }
                    });
                });
            }
        });
    }

    private void finish(boolean complete) {
        if (finished) {
            return;
        }
        finished = true;
        page.downloads--;
        if (page.view == view) {
            view.evaluateJavascript(WebScripts.forget(job), null);
        }
        Utilities.globalQueue.postRunnable(() -> {
            boolean saved = false;
            try {
                if (output == null && complete) {
                    output = new Output(name, mimeType); // un archivo vacío
                }
                if (output != null) {
                    saved = output.close(complete);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            final boolean ok = saved;
            AndroidUtilities.runOnUIThread(() -> {
                if (ok) {
                    showSaved();
                } else {
                    showError();
                }
            });
        });
    }

    private void showSaved() {
        final boolean app = "application/vnd.android.package-archive".equals(mimeType); // eso no se abre con un toque
        final CharSequence text = AndroidUtilities.replaceTags(formatString(R.string.TextGramBrowserSaved, output.name));
        if (app) {
            BulletinFactory.global().createSimpleBulletin(R.raw.ic_download, text).show();
        } else {
            BulletinFactory.global().createSimpleBulletin(R.raw.ic_download, text, getString(R.string.Open), this::open).show();
        }
    }

    private void open() {
        final Activity activity = LaunchActivity.instance;
        if (activity == null) {
            return;
        }
        if (output.file != null) {
            AndroidUtilities.openForView(output.file, output.name, mimeType, activity, null, false);
            return;
        }
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(output.uri, mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (Exception e) {
            FileLog.e(e);
            BulletinFactory.global().createErrorBulletin(getString(R.string.TextGramBrowserNoApp)).show();
        }
    }

    private static void showStarted(String name) {
        BulletinFactory.global().createSimpleBulletin(R.raw.ic_download, AndroidUtilities.replaceTags(formatString(R.string.TextGramBrowserDownloading, name))).show();
    }

    private static void showError() {
        BulletinFactory.global().createErrorBulletin(getString(R.string.TextGramBrowserDownloadError)).show();
    }

    /** El archivo que se está guardando. En Android 10 y posteriores es una entrada de la galería del sistema; antes, un archivo normal. */
    private static class Output {

        final OutputStream stream;
        String name;
        Uri uri;
        File file;

        Output(String name, String mimeType) throws IOException {
            this.name = name;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                final ContentResolver resolver = ApplicationLoader.applicationContext.getContentResolver();
                final ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, name);
                values.put(MediaStore.Downloads.MIME_TYPE, mimeType);
                values.put(MediaStore.Downloads.IS_PENDING, 1);
                uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                stream = uri == null ? null : resolver.openOutputStream(uri);
                if (stream == null) {
                    throw new IOException("no se puede guardar en Descargas");
                }
            } else {
                final File folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                //noinspection ResultOfMethodCallIgnored
                folder.mkdirs();
                file = new File(folder, name);
                final int dot = name.lastIndexOf('.');
                for (int a = 1; file.exists(); a++) {
                    file = new File(folder, dot > 0 ? name.substring(0, dot) + " (" + a + ")" + name.substring(dot) : name + " (" + a + ")");
                }
                this.name = file.getName();
                stream = new FileOutputStream(file);
            }
        }

        /** complete: si no llegó entero, no se deja a medias. */
        boolean close(boolean complete) throws IOException {
            stream.close();
            if (file != null) {
                if (complete) {
                    MediaScannerConnection.scanFile(ApplicationLoader.applicationContext, new String[]{file.getAbsolutePath()}, null, null);
                } else {
                    //noinspection ResultOfMethodCallIgnored
                    file.delete();
                }
                return complete;
            }
            final ContentResolver resolver = ApplicationLoader.applicationContext.getContentResolver();
            if (!complete) {
                resolver.delete(uri, null, null);
                return false;
            }
            final ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.IS_PENDING, 0);
            return resolver.update(uri, values, null, null) > 0;
        }
    }
}
