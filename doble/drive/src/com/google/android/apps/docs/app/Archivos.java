package com.google.android.apps.docs.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.OutputStream;

public class Archivos extends ContentProvider {
    private static final String[][] TODOS = {{"Contrato 2026.pdf", "application/pdf"}, {"Lista de precios.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"}, {"Plano de la casa.dwg", "application/octet-stream"}};
    private static final int PESO = 300_000;

    private static String[] cual(Uri uri) {
        final String s = uri.toString();
        return TODOS[s.charAt(s.length() - 1) - '1'];
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] p, String s, String[] a, String o) {
        if (p == null) p = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        final MatrixCursor c = new MatrixCursor(p);
        final Object[] fila = new Object[p.length];
        for (int i = 0; i < p.length; i++) {
            fila[i] = OpenableColumns.DISPLAY_NAME.equals(p[i]) ? cual(uri)[0] : OpenableColumns.SIZE.equals(p[i]) ? (Object) PESO : null;
        }
        c.addRow(fila);
        return c;
    }

    @Override
    public String getType(Uri uri) {
        return cual(uri)[1];
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws java.io.FileNotFoundException {
        try {
            final ParcelFileDescriptor[] tubo = ParcelFileDescriptor.createReliablePipe();
            new Thread(() -> { // llega de a poco, como una descarga
                try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(tubo[1])) {
                    for (int i = 0; i < 10; i++) {
                        Thread.sleep(250);
                        out.write(new byte[PESO / 10]);
                    }
                } catch (Exception ignore) {
                }
            }).start();
            return tubo[0];
        } catch (java.io.IOException e) {
            throw new java.io.FileNotFoundException(e.toString());
        }
    }

    @Override
    public Uri insert(Uri uri, ContentValues v) {
        return null;
    }

    @Override
    public int delete(Uri uri, String s, String[] a) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues v, String s, String[] a) {
        return 0;
    }
}
