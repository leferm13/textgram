/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

import android.app.Activity;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** En la versión de prueba ocupa el lugar del verdadero: aquí Google Play es un programa, pruebas/tienda.mjs, y no se cobra nada. */
final class PlayBilling {

    enum Result {OK, CANCELED, OWNED, FAILED}

    static final class Bought {
        final String token;
        final String product;
        final long time;
        final boolean paid;
        final boolean acknowledged;

        Bought(String token, String product, long time, boolean paid, boolean acknowledged) {
            this.token = token;
            this.product = product;
            this.time = time;
            this.paid = paid;
            this.acknowledged = acknowledged;
        }
    }

    interface OnBought {
        void run(Result result, List<Bought> purchases);
    }

    static final String SERVER = "http://localhost:8098/";

    private final OnBought onBought;

    PlayBilling(OnBought onBought) {
        this.onBought = onBought;
    }

    /** La llave pública que hizo tienda.mjs. El recorrido la deja en la carpeta de la app. */
    static String readKey() throws Exception {
        try (InputStream in = new FileInputStream(new File(ApplicationLoader.applicationContext.getFilesDir(), "llave.txt"))) {
            return read(in);
        }
    }

    private static String read(InputStream in) throws Exception {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buffer = new byte[4096];
        for (int count; (count = in.read(buffer)) > 0; ) {
            out.write(buffer, 0, count);
        }
        return out.toString("UTF-8");
    }

    /** Entrega null si no contestó. */
    private static void ask(String what, Utilities.Callback<String> onReady) {
        Utilities.globalQueue.postRunnable(() -> {
            String answer = null;
            try {
                final HttpURLConnection connection = (HttpURLConnection) new URL(SERVER + "prueba/" + what).openConnection();
                if (connection.getResponseCode() == 200) {
                    answer = read(connection.getInputStream());
                }
                connection.disconnect();
            } catch (Exception e) {
                FileLog.e(e);
            }
            final String result = answer;
            AndroidUtilities.runOnUIThread(() -> onReady.run(result));
        });
    }

    private static List<Bought> toBought(JSONArray list) throws Exception {
        final ArrayList<Bought> result = new ArrayList<>();
        for (int a = 0; a < list.length(); a++) {
            final JSONObject one = list.getJSONObject(a);
            result.add(new Bought(one.getString("clave"), "feraga", one.getLong("cuando"), one.getBoolean("pagada"), one.getBoolean("reconocida")));
        }
        return result;
    }

    void getOffers(String[] ids, Utilities.Callback<List<Store.Offer>> onReady) {
        ask("ofertas", answer -> {
            final ArrayList<Store.Offer> offers = new ArrayList<>();
            try {
                final JSONArray list = new JSONArray(answer == null ? "[]" : answer);
                for (int a = 0; a < list.length(); a++) {
                    final JSONObject one = list.getJSONObject(a);
                    offers.add(new Store.Offer(License.Period.of(one.getString("periodo")), one.getString("precio"), one.getLong("millonesimas")));
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            onReady.run(offers);
        });
    }

    void buy(Activity activity, Store.Offer offer) {
        ask("comprar?periodo=" + offer.period.code, answer -> {
            try {
                final JSONObject json = new JSONObject(answer);
                onBought.run(Result.valueOf(json.getString("resultado")), toBought(json.getJSONArray("compras")));
            } catch (Exception e) {
                onBought.run(Result.FAILED, Collections.emptyList());
            }
        });
    }

    void getPurchases(Utilities.Callback<List<Bought>> onReady) {
        ask("compras", answer -> {
            List<Bought> bought = null;
            try {
                bought = answer == null ? null : toBought(new JSONArray(answer));
            } catch (Exception e) {
                FileLog.e(e);
            }
            onReady.run(bought);
        });
    }

    void acknowledge(String token) {
        ask("reconocer?clave=" + token, answer -> {
        });
    }
}
