/*
 * Ferraga: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;

import org.telegram.ui.ActionBar.Theme;

import java.util.HashSet;

/**
 * Lo que va detrás de las barras de abajo de la lista de chats: la tapa por completo y arriba se desvanece, para que entre
 * barra y barra no asomen pedazos de los chats. Tampoco deja pasar los toques que caen entre ellas.
 */
public class BottomBarsBackground extends View implements Theme.Colorable {

    private static final int FADE_DP = 48;
    private static final int ABOVE_BARS_DP = 12;

    private final Paint fadePaint = new Paint();
    private final Paint solidPaint = new Paint();
    private int fadeHeight;
    private int barsHeight;

    public BottomBarsBackground(Context context) {
        super(context);
        updateColors();
    }

    /** Lo que ocupan las barras, medido desde el borde inferior de la pantalla. */
    public void setBarsHeight(int height) {
        if (barsHeight != height) {
            barsHeight = height;
            invalidate();
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        final int fade = dp(FADE_DP);
        if (fadeHeight != fade) {
            fadeHeight = fade;
            final int color = solidPaint.getColor();
            fadePaint.setShader(new LinearGradient(0, 0, 0, fade, new int[]{
                ColorUtils.setAlphaComponent(color, 0),
                ColorUtils.setAlphaComponent(color, 0x60),
                ColorUtils.setAlphaComponent(color, 0xB0),
                ColorUtils.setAlphaComponent(color, 0xE8),
                color
            }, null, Shader.TileMode.CLAMP));
        }
        final int top = getHeight() - barsHeight - dp(ABOVE_BARS_DP);
        canvas.save();
        canvas.translate(0, top);
        canvas.drawRect(0, 0, getWidth(), fade, fadePaint);
        canvas.drawRect(0, fade, getWidth(), getHeight() - top, solidPaint);
        canvas.restore();
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return getAlpha() > 0.5f && event.getY() > getHeight() - barsHeight;
    }

    @Override
    public void updateColors() {
        solidPaint.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        fadeHeight = 0;
        invalidate();
    }

    @Override
    public void addColorKeys(HashSet<Integer> colors) {
        colors.add(Theme.key_windowBackgroundWhite);
    }
}
