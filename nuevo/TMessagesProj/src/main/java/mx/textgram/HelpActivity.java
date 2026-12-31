/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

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
import org.telegram.ui.MainTabsActivity;

import java.util.ArrayList;
import java.util.List;

import mx.textgram.cloud.Cloud;
import mx.textgram.cloud.CloudActivity;
import mx.textgram.notes.NotesActivity;
import mx.textgram.notes.NotesBackupUi;
import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;
import mx.textgram.scan.ScanText;

/**
 * La ayuda propia: cómo respaldar y recuperar las notas, cómo borrar la cuenta, las estadísticas de uso, a quién escribirle y qué es
 * la app.
 *
 * Toma el lugar de «Hacer una pregunta», que manda con los voluntarios de Telegram: ellos solo atienden sus apps oficiales.
 */
public class HelpActivity extends UniversalFragment {

    /** La página oficial para borrar la cuenta (telegram.org/faq). FERAGA no la borra por su cuenta: no se puede deshacer. */
    static final String DELETE_ACCOUNT_URL = "https://telegram.org/deactivate";

    private static final int ID_BACKUP = 1;
    private static final int ID_RESTORE = 2;
    private static final int ID_MOVE = 3;
    private static final int ID_FORGOT = 4;
    private static final int ID_WHERE = 5;
    private static final int ID_DELETE_ACCOUNT = 6;
    private static final int ID_CONTACT = 7;
    private static final int ID_ABOUT = 8;
    private static final int ID_POLICY = 9;
    private static final int ID_STATS = 10;
    private static final int ID_STATS_ERASE = 11;
    private static final int ID_CLOUD = 12;
    private static final int ID_SCAN = 13;
    private static final int ID_CHAT = 14;
    private static final int ID_CLOSED = 15;

    private View headerView;

    /** Siempre devuelve true, para escribir «if (open(fragment)) return». */
    public static boolean open(BaseFragment fragment) {
        fragment.presentFragment(new HelpActivity());
        return true;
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
        headerView = createHeader(context, getResourceProvider());
        fragmentView = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        return fragmentView;
    }

    /** El ícono, el nombre y la versión. */
    static View createHeader(Context context, Theme.ResourcesProvider resourcesProvider) {
        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.setPadding(dp(24), dp(12), dp(24), dp(20));

        final ImageView icon = new ImageView(context);
        icon.setImageResource(R.mipmap.ic_launcher);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        layout.addView(icon, LayoutHelper.createLinear(76, 76));

        final TextView name = new TextView(context);
        name.setText(TextGram.NAME);
        name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        name.setTypeface(AndroidUtilities.bold());
        ThemeBind.textColor(name, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        layout.addView(name, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 10, 0, 0));

        final TextView version = new TextView(context);
        version.setText(formatString(R.string.TextGramHelpVersion, TextGram.getVersion()));
        version.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        ThemeBind.textColor(version, Theme.key_windowBackgroundWhiteGrayText4, resourcesProvider);
        layout.addView(version, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));
        return layout;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asCustomShadow(headerView));

        items.add(UItem.asHeader(getString(R.string.TextGramHelpNotes)));
        if (Cloud.isOpen()) {
            items.add(UItem.asButton(ID_CLOUD, R.drawable.textgram_cloud, getString(R.string.TextGramHelpCloud)));
        }
        if (ScanText.isOpen()) {
            items.add(UItem.asButton(ID_SCAN, R.drawable.textgram_scan_text, getString(R.string.TextGramHelpScan)));
        }
        if (FeatureGate.isOpen(PlanCatalog.Feature.NOTES_IN_CHAT)) {
            items.add(UItem.asButton(ID_CHAT, R.drawable.msg_msgbubble3, getString(R.string.TextGramHelpChat)));
        }
        items.add(UItem.asButton(ID_BACKUP, R.drawable.msg_archive, getString(R.string.TextGramHelpBackup)));
        items.add(UItem.asButton(ID_RESTORE, R.drawable.msg_unarchive, getString(R.string.TextGramHelpRestore)));
        items.add(UItem.asButton(ID_MOVE, R.drawable.msg2_devices, getString(R.string.TextGramHelpMove)));
        items.add(UItem.asButton(ID_FORGOT, R.drawable.msg2_secret, getString(R.string.TextGramHelpForgot)));
        items.add(UItem.asButton(ID_WHERE, R.drawable.msg2_help, getString(R.string.TextGramHelpWhere)));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.TextGramHelpAccount)));
        items.add(UItem.asButton(ID_DELETE_ACCOUNT, R.drawable.msg_delete, getString(R.string.TextGramDeleteAccount)).red());
        items.add(UItem.asShadow(getString(R.string.TextGramDeleteAccountInfo)));

        if (Analytics.isAvailable()) {
            String info = getString(R.string.TextGramStatsInfo);
            items.add(UItem.asHeader(getString(R.string.TextGramStats)));
            items.add(UItem.asCheck(ID_STATS, getString(R.string.TextGramStatsSend)).setChecked(Analytics.isEnabled()));
            if (Analytics.isEnabled()) { // al apagarlas se borra el número con el que se pide
                items.add(UItem.asButton(ID_STATS_ERASE, getString(R.string.TextGramStatsErase)));
                info += " " + getString(R.string.TextGramStatsEraseFirst);
            }
            items.add(UItem.asShadow(info));
        }

        items.add(UItem.asHeader(getString(R.string.TextGramHelpMore)));
        items.add(UItem.asButton(ID_CLOSED, R.drawable.msg_retry, getString(R.string.TextGramHelpClosed)));
        items.add(UItem.asButton(ID_CONTACT, R.drawable.msg2_email, getString(R.string.TextGramHelpContact)));
        items.add(UItem.asButton(ID_ABOUT, R.drawable.msg_info, getString(R.string.TextGramAbout)));
        items.add(UItem.asButton(ID_POLICY, R.drawable.msg2_policy, getString(R.string.PrivacyPolicy)));
        // el correo va aquí y no en su renglón, porque uno largo no cabe
        items.add(UItem.asShadow(formatString(R.string.TextGramHelpContactInfo, TextGram.CONTACT)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            case ID_CLOUD:
                explain(R.string.TextGramHelpCloud, R.string.TextGramHelpCloudText, R.string.TextGramCloud, () -> presentFragment(new CloudActivity()));
                break;
            case ID_SCAN:
                explain(R.string.TextGramHelpScan, R.string.TextGramHelpScanText, R.string.TextGramHelpScanButton, () -> NotesActivity.scanText(this));
                break;
            case ID_CHAT:
                explain(R.string.TextGramHelpChat, R.string.TextGramHelpChatText, R.string.TextGramHelpChatButton, () -> MainTabsActivity.openChats(this, getString(R.string.TextGramChatHint)));
                break;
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
                explain(R.string.TextGramHelpWhere, Cloud.isOpen() ? R.string.TextGramHelpWhereText : R.string.TextGramHelpWhereFree, R.string.TextGramBackupCreate, () -> NotesBackupUi.create(this));
                break;
            case ID_DELETE_ACCOUNT:
                askDeleteAccount(this);
                break;
            case ID_STATS:
                Analytics.setEnabled(!Analytics.isEnabled());
                listView.adapter.update(true);
                break;
            case ID_STATS_ERASE:
                askEraseStats();
                break;
            case ID_CLOSED:
                explainClosed();
                break;
            case ID_CONTACT:
                writeToUs(this);
                break;
            case ID_ABOUT:
                presentFragment(new DocumentActivity(DocumentActivity.ABOUT));
                break;
            case ID_POLICY:
                DocumentActivity.openPolicy(this);
                break;
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_CONTACT) {
            copyContact(this);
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

    /** Por qué al regresar de otra app parece que se reinició: qué hacer, y qué pasó las últimas veces según Android. */
    private void explainClosed() {
        final Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        String text = getString(R.string.TextGramHelpClosedText);
        final List<String> last = ExitReasons.getLast();
        final AlertDialog.Builder builder = new AlertDialog.Builder(activity, getResourceProvider());
        if (!last.isEmpty()) {
            text += "\n\n**" + getString(R.string.TextGramHelpClosedLast) + "**\n" + TextUtils.join("\n", last);
            builder.setNeutralButton(getString(R.string.TextGramHelpClosedSend), (dialog, which) -> {
                if (!write(this, getString(R.string.TextGramHelpClosed), ExitReasons.getDetail())) {
                    copyContact(this);
                }
            });
        }
        showDialog(builder.setTitle(getString(R.string.TextGramHelpClosed))
            .setMessage(AndroidUtilities.replaceTags(text))
            .setPositiveButton(getString(R.string.TextGramHelpClosedButton), (dialog, which) -> {
                try {
                    activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.getPackageName(), null)));
                } catch (Exception e) {
                    FileLog.e(e);
                }
            })
            .setNegativeButton(getString(R.string.Close), null)
            .create());
    }

    /** Quién las usó no se sabe: para encontrar las de este teléfono hace falta el número de la instalación. */
    private void askEraseStats() {
        Analytics.getInstallation(number -> {
            if (getParentActivity() == null) {
                return;
            }
            if (TextUtils.isEmpty(number)) {
                BulletinFactory.of(this).createErrorBulletin(getString(R.string.TextGramStatsNothing)).show();
                return;
            }
            final String text = formatString(R.string.TextGramStatsEraseText, number);
            if (!write(this, getString(R.string.TextGramStatsEraseSubject), text) && AndroidUtilities.addToClipboard(TextGram.CONTACT + "\n\n" + text)) {
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextGramStatsEraseCopied)).show();
            }
        });
    }

    static void writeToUs(BaseFragment fragment) {
        if (!write(fragment, TextGram.NAME + " " + TextGram.getVersion(), null)) {
            copyContact(fragment);
        }
    }

    /** Abre un correo para la persona responsable. Devuelve false si no hay ninguna app de correo. */
    private static boolean write(BaseFragment fragment, String subject, @Nullable String text) {
        final Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", TextGram.CONTACT, null));
        intent.putExtra(Intent.EXTRA_EMAIL, new String[]{TextGram.CONTACT});
        intent.putExtra(Intent.EXTRA_SUBJECT, subject);
        if (text != null) {
            intent.putExtra(Intent.EXTRA_TEXT, text);
        }
        try {
            fragment.getParentActivity().startActivity(intent);
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    static void copyContact(BaseFragment fragment) {
        if (AndroidUtilities.addToClipboard(TextGram.CONTACT)) {
            BulletinFactory.of(fragment).createCopyBulletin(getString(R.string.TextGramHelpContactCopied)).show();
        }
    }
}
