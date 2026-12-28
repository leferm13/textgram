/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

import mx.textgram.notes.NotesBackupUi;

/**
 * La ayuda propia: cómo respaldar y recuperar las notas, cómo borrar la cuenta y a quién escribirle.
 *
 * Toma el lugar de «Hacer una pregunta», que manda con los voluntarios de Telegram: ellos solo atienden sus apps oficiales.
 */
public class HelpActivity extends UniversalFragment {

    /** La página oficial para borrar la cuenta (telegram.org/faq). FERAGA no la borra por su cuenta: no se puede deshacer. */
    private static final String DELETE_ACCOUNT_URL = "https://telegram.org/deactivate";

    private static final int ID_BACKUP = 1;
    private static final int ID_RESTORE = 2;
    private static final int ID_MOVE = 3;
    private static final int ID_FORGOT = 4;
    private static final int ID_WHERE = 5;
    private static final int ID_DELETE_ACCOUNT = 6;
    private static final int ID_CONTACT = 7;
    private static final int ID_SOURCE = 8;
    private static final int ID_POLICY = 9;
    private static final int ID_TELEGRAM_POLICY = 10;

    private View headerView;

    /** Siempre devuelve true, para escribir «if (open(fragment)) return». */
    public static boolean open(BaseFragment fragment) {
        fragment.presentFragment(new HelpActivity());
        return true;
    }

    /** La política que se ofrece en los Ajustes: la de FERAGA cuando ya está publicada; si no, la de Telegram. */
    public static String getPolicyName() {
        return getString(TextUtils.isEmpty(TextGram.POLICY_URL) ? R.string.TextGramTelegramPolicy : R.string.PrivacyPolicy);
    }

    public static String getPolicyUrl() {
        return TextUtils.isEmpty(TextGram.POLICY_URL) ? getString(R.string.PrivacyPolicyUrl) : TextGram.POLICY_URL;
    }

    /** Explica lo que se pierde y, si la persona sigue, abre la página de Telegram en el navegador. */
    public static void askDeleteAccount(BaseFragment fragment) {
        final Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        fragment.showDialog(new AlertDialog.Builder(context, fragment.getResourceProvider())
            .setTitle(getString(R.string.TextGramDeleteAccountTitle))
            .setMessage(getString(R.string.TextGramDeleteAccountText))
            .setPositiveButton(getString(R.string.TextGramDeleteAccountButton), (dialog, which) -> Browser.openUrlInSystemBrowser(context, DELETE_ACCOUNT_URL))
            .setNegativeButton(getString(R.string.Cancel), null)
            .create());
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
        return getString(R.string.TextGramHelp);
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        headerView = createHeader(context);
        fragmentView = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        return fragmentView;
    }

    private View createHeader(Context context) {
        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.setPadding(dp(24), dp(12), dp(24), dp(20));

        final ImageView icon = new ImageView(context);
        icon.setImageResource(R.mipmap.ic_launcher);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        layout.addView(icon, LayoutHelper.createLinear(76, 76));

        layout.addView(createText(context, TextGram.NAME, 20, Theme.key_windowBackgroundWhiteBlackText, true), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 10, 0, 0));
        layout.addView(createText(context, formatString(R.string.TextGramHelpVersion, TextGram.getVersion()), 14, Theme.key_windowBackgroundWhiteGrayText4, false), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));
        layout.addView(createText(context, getString(R.string.TextGramHelpAbout), 14, Theme.key_windowBackgroundWhiteGrayText4, false), LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));
        return layout;
    }

    private TextView createText(Context context, CharSequence text, int size, int colorKey, boolean bold) {
        final TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setGravity(Gravity.CENTER_HORIZONTAL);
        if (bold) {
            view.setTypeface(AndroidUtilities.bold());
        }
        ThemeBind.textColor(view, colorKey, getResourceProvider());
        return view;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asCustomShadow(headerView));

        items.add(UItem.asHeader(getString(R.string.TextGramHelpNotes)));
        items.add(UItem.asButton(ID_BACKUP, R.drawable.msg_archive, getString(R.string.TextGramHelpBackup)));
        items.add(UItem.asButton(ID_RESTORE, R.drawable.msg_unarchive, getString(R.string.TextGramHelpRestore)));
        items.add(UItem.asButton(ID_MOVE, R.drawable.msg2_devices, getString(R.string.TextGramHelpMove)));
        items.add(UItem.asButton(ID_FORGOT, R.drawable.msg2_secret, getString(R.string.TextGramHelpForgot)));
        items.add(UItem.asButton(ID_WHERE, R.drawable.msg2_help, getString(R.string.TextGramHelpWhere)));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.TextGramHelpAccount)));
        items.add(UItem.asButton(ID_DELETE_ACCOUNT, R.drawable.msg_delete, getString(R.string.TextGramDeleteAccount)).red());
        items.add(UItem.asShadow(getString(R.string.TextGramDeleteAccountInfo)));

        items.add(UItem.asHeader(getString(R.string.TextGramHelpMore)));
        if (!TextUtils.isEmpty(TextGram.CONTACT)) {
            items.add(UItem.asButton(ID_CONTACT, R.drawable.msg2_email, getString(R.string.TextGramHelpContact)));
        }
        items.add(UItem.asButton(ID_SOURCE, R.drawable.msg2_link2, getString(R.string.TextGramHelpSource), "GNU GPL v2"));
        if (!TextUtils.isEmpty(TextGram.POLICY_URL)) {
            items.add(UItem.asButton(ID_POLICY, R.drawable.msg2_policy, getString(R.string.TextGramHelpPolicy)));
        }
        items.add(UItem.asButton(ID_TELEGRAM_POLICY, R.drawable.msg2_policy, getString(R.string.TextGramTelegramPolicy)));
        // el correo va aquí y no en su renglón, porque uno largo no cabe
        items.add(UItem.asShadow(TextUtils.isEmpty(TextGram.CONTACT) ? null : formatString(R.string.TextGramHelpContactInfo, TextGram.CONTACT)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            case ID_BACKUP:
                explain(R.string.TextGramHelpBackup, R.string.TextGramHelpBackupText, R.string.TextGramBackupCreate, () -> NotesBackupUi.create(this));
                break;
            case ID_RESTORE:
                explain(R.string.TextGramHelpRestore, R.string.TextGramHelpRestoreText, R.string.TextGramBackupRestore, () -> NotesBackupUi.chooseFile(this));
                break;
            case ID_MOVE:
                explain(R.string.TextGramHelpMove, R.string.TextGramHelpMoveText, R.string.TextGramBackupCreate, () -> NotesBackupUi.create(this));
                break;
            case ID_FORGOT:
                explain(R.string.TextGramHelpForgot, R.string.TextGramHelpForgotText, R.string.TextGramBackupCreate, () -> NotesBackupUi.create(this));
                break;
            case ID_WHERE:
                explain(R.string.TextGramHelpWhere, R.string.TextGramHelpWhereText, R.string.TextGramBackupCreate, () -> NotesBackupUi.create(this));
                break;
            case ID_DELETE_ACCOUNT:
                askDeleteAccount(this);
                break;
            case ID_CONTACT:
                writeToUs();
                break;
            case ID_SOURCE:
                Browser.openUrlInSystemBrowser(getContext(), TextGram.SOURCE_URL);
                break;
            case ID_POLICY:
                Browser.openUrl(getContext(), TextGram.POLICY_URL);
                break;
            case ID_TELEGRAM_POLICY:
                Browser.openUrl(getContext(), getString(R.string.PrivacyPolicyUrl));
                break;
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_CONTACT) {
            copyContact();
            return true;
        }
        return false;
    }

    private void explain(int title, int text, int button, Runnable action) {
        if (getParentActivity() == null) {
            return;
        }
        showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
            .setTitle(getString(title))
            .setMessage(getString(text))
            .setPositiveButton(getString(button), (dialog, which) -> action.run())
            .setNegativeButton(getString(R.string.Close), null)
            .create());
    }

    private void writeToUs() {
        final Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", TextGram.CONTACT, null));
        intent.putExtra(Intent.EXTRA_EMAIL, new String[]{TextGram.CONTACT});
        intent.putExtra(Intent.EXTRA_SUBJECT, TextGram.NAME + " " + TextGram.getVersion());
        try {
            getParentActivity().startActivity(intent);
        } catch (Exception e) {
            FileLog.e(e);
            copyContact(); // no hay ninguna app de correo
        }
    }

    private void copyContact() {
        if (AndroidUtilities.addToClipboard(TextGram.CONTACT)) {
            BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextGramHelpContactCopied)).show();
        }
    }
}
