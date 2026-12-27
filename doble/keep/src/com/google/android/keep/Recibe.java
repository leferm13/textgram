package com.google.android.keep;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

/** Doble de prueba: enseña lo que le mandan. */
public class Recibe extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final TextView t = new TextView(this);
        t.setTextSize(20);
        t.setPadding(60, 300, 60, 60);
        t.setText("TÍTULO: " + getIntent().getStringExtra(Intent.EXTRA_SUBJECT) + "\n\nTEXTO:\n" + getIntent().getStringExtra(Intent.EXTRA_TEXT));
        setContentView(t);
    }
}
