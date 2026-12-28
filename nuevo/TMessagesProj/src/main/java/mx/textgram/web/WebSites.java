/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.web;

import android.net.Uri;
import android.util.Patterns;

import org.telegram.ui.web.SearchEngine;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Las direcciones: cómo se entienden, cómo se muestran y cómo se presenta el navegador ante los sitios. */
final class WebSites {

    static final String WHATSAPP = "https://web.whatsapp.com/";

    private static final Pattern COUNTER = Pattern.compile("^\\((\\d{1,4})\\+?\\)");
    private static final Pattern CHROME_VERSION = Pattern.compile("Chrome/(\\d+)");

    private WebSites() {
    }

    static boolean isWeb(String url) {
        return url != null && (url.regionMatches(true, 0, "https://", 0, 8) || url.regionMatches(true, 0, "http://", 0, 7));
    }

    /** Lo que se escribió en la barra: si no es una dirección, se busca. null si no se escribió nada. */
    static String fromText(String text) {
        text = text.trim();
        if (text.isEmpty()) {
            return null;
        }
        if (isWeb(text)) {
            return text;
        }
        if (text.indexOf('.') > 0 && Patterns.WEB_URL.matcher(text).matches()) {
            return "https://" + text;
        }
        return SearchEngine.getCurrent().getSearchURL(text);
    }

    static String getHost(String url) {
        final String host = url == null ? null : Uri.parse(url).getHost();
        return host == null ? "" : host.toLowerCase(Locale.ROOT);
    }

    /** «web.whatsapp.com», con «http://» por delante si la conexión no va cifrada. */
    static String getLabel(String url) {
        if (url == null) {
            return "";
        }
        final Uri uri = Uri.parse(url);
        String label = getHost(url);
        if (label.startsWith("www.")) {
            label = label.substring(4);
        }
        if (uri.getPort() != -1) {
            label += ":" + uri.getPort();
        }
        return "http".equalsIgnoreCase(uri.getScheme()) ? "http://" + label : label;
    }

    /** Los sitios que en un teléfono no abren o mandan a instalar su app. */
    static boolean needsDesktop(String url) {
        return "web.whatsapp.com".equals(getHost(url));
    }

    /** Lo que muchos sitios ponen en el título cuando hay algo sin leer: «(3) WhatsApp». */
    static int getCounter(String title) {
        final Matcher matcher = COUNTER.matcher(title == null ? "" : title);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    /** Lo mismo que dice Chrome en un teléfono, en una tableta o con la vista de computadora. original: lo que diría WebView. */
    static String getUserAgent(String original, boolean desktop, boolean tablet) {
        final Matcher matcher = CHROME_VERSION.matcher(original);
        if (!matcher.find()) {
            return original;
        }
        return "Mozilla/5.0 (" + (desktop ? "X11; Linux x86_64" : "Linux; Android 10; K") + ") AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + matcher.group(1) + ".0.0.0 " + (desktop || tablet ? "" : "Mobile ") + "Safari/537.36";
    }
}
