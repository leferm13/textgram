package com.google.android.apps.docs.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/** Doble de prueba: contesta como un selector de archivos. La primera vez da un archivo y la segunda, dos. */
public class GetContentActivity extends Activity {
    static final String BASE = "content://com.google.android.apps.docs.storage.legacy/enc%3D";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final int vez = getPreferences(0).getInt("vez", 0) + 1;
        getPreferences(0).edit().putInt("vez", vez).commit();
        final Intent r = new Intent().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (vez == 1) {
            r.setData(Uri.parse(BASE + "1"));
        } else {
            final ClipData clip = new ClipData("", new String[]{"*/*"}, new ClipData.Item(Uri.parse(BASE + "2")));
            clip.addItem(new ClipData.Item(Uri.parse(BASE + "3")));
            r.setClipData(clip);
        }
        setResult(RESULT_OK, r);
        finish();
    }
}
