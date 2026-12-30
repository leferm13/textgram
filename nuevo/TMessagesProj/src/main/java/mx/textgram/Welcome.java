/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

/**
 * Lo que se presenta antes de entrar a la app: el dibujo de cada página y sus textos. El resto de la pantalla es IntroActivity.
 *
 * Solo va lo que siempre será gratis. Lo de Premium no se anuncia aquí mientras no esté a la venta (ver PlanCatalog).
 */
public final class Welcome extends View {

    private static final int[] ICONS = {R.drawable.appicon_mono, R.drawable.textgram_welcome_chats, R.drawable.textgram_tab_notes_outline, R.drawable.textgram_scan, R.drawable.textgram_welcome_backup};
    /** La primera lleva el nombre dibujado: lo pone IntroActivity. */
    private static final int[] TITLES = {0, R.string.TextGramWelcomeChats, R.string.TextGramWelcomeNotes, R.string.TextGramWelcomeScanner, R.string.TextGramWelcomeBackup};
    private static final int[] TEXTS = {R.string.Page1Message, R.string.TextGramWelcomeChatsText, R.string.TextGramWelcomeNotesText, R.string.TextGramWelcomeScannerText, R.string.TextGramWelcomeBackupText};

    private static final int ICON_SIZE = 76;
    /** El de la marca tiene mucho espacio alrededor. */
    private static final int LOGO_SIZE = 142;

    private final Drawable[] icons = new Drawable[ICONS.length];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path circle = new Path();
    /** La página que se ve; entre dos mientras se pasa de una a otra. */
    private float position;

    public Welcome(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        for (int i = 0; i < icons.length; i++) {
            icons[i] = context.getDrawable(ICONS[i]).mutate();
        }
    }

    public static CharSequence[] getTitles() {
        final CharSequence[] result = new CharSequence[TITLES.length];
        for (int i = 1; i < result.length; i++) {
            result[i] = LocaleController.getString(TITLES[i]);
        }
        return result;
    }

    public static String[] getTexts() {
        final String[] result = new String[TEXTS.length];
        for (int i = 0; i < result.length; i++) {
            result[i] = LocaleController.getString(TEXTS[i]);
        }
        return result;
    }

    public void setPosition(float newPosition) {
        if (position != newPosition) {
            position = newPosition;
            invalidate();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        paint.setShader(new LinearGradient(0, 0, 0, h, 0xFF9B51F5, TextGram.COLOR, Shader.TileMode.CLAMP));
        circle.rewind();
        circle.addCircle(w / 2f, h / 2f, Math.min(w, h) / 2f, Path.Direction.CW);
        for (int i = 0; i < icons.length; i++) {
            final int half = AndroidUtilities.dp(i == 0 ? LOGO_SIZE : ICON_SIZE) / 2;
            icons[i].setBounds(w / 2 - half, h / 2 - half, w / 2 + half, h / 2 + half);
        }
    }

    /** El círculo se queda en su lugar y los íconos pasan por dentro, uno tras otro. */
    @Override
    protected void onDraw(Canvas canvas) {
        final float radius = Math.min(getWidth(), getHeight()) / 2f;
        canvas.drawPath(circle, paint);
        canvas.save();
        canvas.clipPath(circle);
        for (int i = 0; i < icons.length; i++) {
            final float offset = i - position, visible = 1f - Math.abs(offset);
            if (visible <= 0) {
                continue;
            }
            canvas.save();
            canvas.translate(offset * radius * 1.4f, 0);
            canvas.scale(0.7f + 0.3f * visible, 0.7f + 0.3f * visible, getWidth() / 2f, getHeight() / 2f);
            icons[i].setAlpha(Math.round(255 * visible));
            icons[i].draw(canvas);
            canvas.restore();
        }
        canvas.restore();
    }
}
