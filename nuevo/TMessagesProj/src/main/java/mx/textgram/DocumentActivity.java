/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ClickableSpan;
import android.text.style.LeadingMarginSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LinkSpanDrawable;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.TypefaceSpan;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;

/** «Acerca de FERAGA», la política de privacidad y la licencia, dentro de la app y sin necesidad de internet (ver Document). */
public class DocumentActivity extends UniversalFragment {

    public static final int ABOUT = 0;
    public static final int POLICY = 1;
    public static final int LICENSE = 2;

    /** El enlace de «Acerca de» que abre la licencia. */
    private static final String LICENSE_LINK = "feraga:licencia";

    private final int type;
    private View headerView;
    private final ArrayList<View> cards = new ArrayList<>();

    public DocumentActivity(int type) {
        this.type = type;
    }

    public static void openPolicy(BaseFragment fragment) {
        fragment.presentFragment(new DocumentActivity(POLICY));
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    @Override
    protected CharSequence getTitle() {
        switch (type) {
            case POLICY:
                return getString(R.string.PrivacyPolicy);
            case LICENSE:
                return getString(R.string.TextGramLicense);
            default:
                return getString(R.string.TextGramAbout);
        }
    }

    // ---------- El texto ----------

    private String load() {
        final String language = getString(R.string.TextGramDocuments);
        String text;
        switch (type) {
            case POLICY:
                text = read("politica_" + language + ".md");
                if (text == null) {
                    text = read("politica_es.md"); // la que se revisa y aprueba es la de español
                }
                if (text == null) {
                    text = getString(R.string.TextGramPolicyPending);
                }
                break;
            case LICENSE:
                text = read("licencia.md");
                break;
            default:
                text = read("acerca_" + language + ".md");
                break;
        }
        return text == null ? "" : text.replace("{CORREO}", TextGram.CONTACT).replace("{VERSION}", TextGram.getVersion());
    }

    /** null si la app no trae ese archivo. */
    private static String read(String name) {
        try (InputStream in = ApplicationLoader.applicationContext.getAssets().open("feraga/" + name)) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            return out.toString("UTF-8");
        } catch (IOException e) {
            return null;
        }
    }

    // ---------- La pantalla ----------

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        headerView = type == ABOUT ? HelpActivity.createHeader(context, getResourceProvider()) : null;
        cards.clear();
        for (Document.Section section : Document.parse(load())) {
            cards.add(createCard(context, section));
        }
        fragmentView = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        return fragmentView;
    }

    private View createCard(Context context, Document.Section section) {
        final LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(14), dp(20), dp(16));
        if (section.title != null) {
            final TextView title = createText(context, section.title, 15, Theme.key_windowBackgroundWhiteBlueHeader);
            title.setTypeface(AndroidUtilities.bold());
            ViewCompat.setAccessibilityHeading(title, true);
            add(card, title, WRAP_CONTENT, 0);
        }
        boolean inTable = false;
        for (Document.Block block : section.blocks) {
            final CharSequence text = format(block.text);
            switch (block.kind) {
                case Document.ROW:
                    if (inTable) {
                        final View line = new View(context);
                        ThemeBind.backgroundColor(line, Theme.key_divider, getResourceProvider());
                        add(card, line, 1, 10);
                    }
                    final TextView name = createText(context, text, 15, Theme.key_windowBackgroundWhiteBlackText);
                    name.setTypeface(AndroidUtilities.bold());
                    add(card, name, WRAP_CONTENT, 10);
                    for (Document.Text cell : block.cells) {
                        add(card, createText(context, format(cell), 14, Theme.key_windowBackgroundWhiteGrayText2), WRAP_CONTENT, 3);
                    }
                    break;
                case Document.BULLET:
                    final SpannableString item = new SpannableString(text);
                    item.setSpan(new Bullet(), 0, item.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE);
                    add(card, createText(context, item, 15, Theme.key_windowBackgroundWhiteBlackText), WRAP_CONTENT, 8);
                    break;
                case Document.WARNING:
                    final TextView warning = createText(context, text, 15, Theme.key_text_RedRegular);
                    final GradientDrawable background = new GradientDrawable();
                    background.setCornerRadius(dp(10));
                    background.setColor(Color.WHITE);
                    ThemeBind.drawableColorFilter(warning, background, ThemeBind.multAlpha(Theme.key_text_RedRegular, .1f), getResourceProvider(), PorterDuff.Mode.SRC_IN);
                    warning.setBackground(background);
                    warning.setPadding(dp(12), dp(10), dp(12), dp(10));
                    add(card, warning, WRAP_CONTENT, 8);
                    break;
                case Document.SMALL:
                    add(card, createText(context, text, 14, Theme.key_windowBackgroundWhiteGrayText2), WRAP_CONTENT, 8);
                    break;
                default:
                    add(card, createText(context, text, 15, Theme.key_windowBackgroundWhiteBlackText), WRAP_CONTENT, 8);
                    break;
            }
            inTable = block.kind == Document.ROW;
        }
        return card;
    }

    /** top: el espacio que lo separa de lo anterior, en dp. */
    private static void add(LinearLayout card, View view, int height, int top) {
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, height);
        params.topMargin = card.getChildCount() == 0 ? 0 : dp(top);
        card.addView(view, params);
    }

    private TextView createText(Context context, CharSequence text, int size, int colorKey) {
        final LinkSpanDrawable.LinksTextView view = new LinkSpanDrawable.LinksTextView(context, getResourceProvider());
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setLineSpacing(dp(2), 1f);
        ThemeBind.textColor(view, colorKey, getResourceProvider());
        ThemeBind.linkTextColor(view, Theme.key_windowBackgroundWhiteLinkText, getResourceProvider());
        view.setOnLinkLongPressListener(span -> copy(((Link) span).url));
        view.setText(text);
        return view;
    }

    private CharSequence format(Document.Text text) {
        final SpannableString string = new SpannableString(text.text);
        for (Document.Span span : text.spans) {
            string.setSpan(span.url == null ? new TypefaceSpan(AndroidUtilities.bold()) : new Link(span.url), span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return string;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (headerView != null) {
            items.add(UItem.asCustomShadow(headerView));
        }
        for (View card : cards) {
            items.add(UItem.asCustom(card));
            items.add(UItem.asShadow(null));
        }
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    // ---------- Los enlaces ----------

    private void open(String url) {
        if (LICENSE_LINK.equals(url)) {
            presentFragment(new DocumentActivity(LICENSE));
        } else if (url.startsWith("mailto:")) {
            HelpActivity.writeToUs(this);
        } else if (HelpActivity.DELETE_ACCOUNT_URL.equals(url)) {
            HelpActivity.askDeleteAccount(this);
        } else {
            Browser.openUrl(getParentActivity(), url);
        }
    }

    private void copy(String url) {
        if (url.startsWith("mailto:")) {
            HelpActivity.copyContact(this);
        } else if (!LICENSE_LINK.equals(url) && AndroidUtilities.addToClipboard(url)) {
            BulletinFactory.createCopyLinkBulletin(this).show();
        }
    }

    private final class Link extends ClickableSpan {

        final String url;

        Link(String url) {
            this.url = url;
        }

        @Override
        public void onClick(@NonNull View widget) {
            open(url);
        }

        @Override
        public void updateDrawState(@NonNull TextPaint paint) {
            paint.setColor(paint.linkColor);
        }
    }

    /** El punto de cada renglón de una lista, con el resto del texto alineado a su derecha. */
    private static final class Bullet implements LeadingMarginSpan {

        @Override
        public int getLeadingMargin(boolean first) {
            return dp(16);
        }

        @Override
        public void drawLeadingMargin(Canvas canvas, Paint paint, int x, int direction, int top, int baseline, int bottom, CharSequence text, int start, int end, boolean first, Layout layout) {
            if (first) {
                canvas.drawCircle(x + direction * dp(4), baseline - paint.getTextSize() * .33f, dp(2.3f), paint);
            }
        }
    }
}
