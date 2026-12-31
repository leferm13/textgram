/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.cloud;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatPluralString;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;
import java.util.List;

import mx.textgram.notes.BackupPasswordDialog;
import mx.textgram.notes.Note;
import mx.textgram.notes.NotesBackupUi;
import mx.textgram.notes.NotesDatabase;
import mx.textgram.premium.PremiumActivity;

/**
 * «Copia y sincronización»: conectar Google Drive, qué se hace solo, recuperar lo de una copia y dejar de usarlo. Sin Premium queda lo
 * necesario para recuperar o borrar lo que ya se había guardado.
 */
public final class CloudActivity extends UniversalFragment implements Cloud.Listener {

    private static final int CONNECT = 1;
    private static final int FIX = 2;
    private static final int BACKUP = 3;
    private static final int COPY_NOW = 4;
    private static final int RESTORE = 5;
    private static final int SYNC = 6;
    private static final int WIFI_ONLY = 7;
    private static final int PASSWORD = 8;
    private static final int DISCONNECT = 9;
    private static final int ERASE = 10;
    private static final int PREMIUM = 11;

    private View headerView;
    private TextView titleView;
    private TextView textView;

    @Override
    public boolean onFragmentCreate() {
        Cloud.addListener(this);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        Cloud.removeListener(this);
        super.onFragmentDestroy();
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
        return getString(R.string.TextGramCloud);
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
        layout.addView(PremiumActivity.createIcon(context, R.drawable.textgram_cloud, 16, 20), LayoutHelper.createLinear(76, 76));

        titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setGravity(Gravity.CENTER);
        ThemeBind.textColor(titleView, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        layout.addView(titleView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));

        textView = new TextView(context);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        textView.setGravity(Gravity.CENTER);
        textView.setLineSpacing(dp(2), 1f);
        layout.addView(textView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));
        return layout;
    }

    @Override
    public void onCloudChanged() {
        if (listView != null) {
            listView.adapter.update(true);
            AndroidUtilities.runOnUIThread(this::showErased, 300); // si se está abriendo, cuando ya se vea
        }
    }

    /** Si alguien borró desde otro teléfono lo que había en Drive, dice una vez por qué esta pantalla regresó al principio. */
    private void showErased() {
        if (getParentActivity() != null && Cloud.wasErased()) {
            showMessage(R.string.TextGramCloudErasedTitle, R.string.TextGramCloudErasedText);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        onCloudChanged(); // «hace 5 minutos»
    }

    /* Lo que se ve */

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final boolean open = Cloud.isOpen();
        items.add(UItem.asCustomShadow(headerView));
        if (!Cloud.isConnected()) {
            titleView.setText(getString(open ? R.string.TextGramCloudTitle : R.string.TextGramCloudRecover));
            textView.setText(getString(open ? R.string.TextGramCloudText : R.string.TextGramCloudClosed));
            ThemeBind.textColor(textView, Theme.key_windowBackgroundWhiteGrayText4, getResourceProvider());
            items.add(UItem.asButton(CONNECT, R.drawable.textgram_cloud, getString(R.string.TextGramCloudConnect)).accent());
            items.add(UItem.asShadow(getString(open ? R.string.TextGramCloudConnectInfo : R.string.TextGramCloudClosedConnect)));
            if (!open) {
                addPremium(items);
            }
            return;
        }

        final Cloud.Problem problem = Cloud.getProblem();
        final boolean needsPerson = problem == Cloud.Problem.PERMISSION || problem == Cloud.Problem.PASSWORD;
        final boolean failed = (open ? problem != Cloud.Problem.NONE : needsPerson) && !Cloud.isRunning();
        titleView.setText(Cloud.getEmail());
        textView.setText(!open && !failed ? getString(R.string.TextGramCloudClosedOn)
            : Cloud.isRunning() ? getString(R.string.TextGramCloudRunning)
            : failed ? getString(getText(problem))
            : Cloud.getLastTime() == 0 ? getString(R.string.TextGramCloudNever)
            : formatString(R.string.TextGramCloudUpToDate, LocaleController.formatDateTime(Cloud.getLastTime() / 1000, true)));
        ThemeBind.textColor(textView, failed ? Theme.key_text_RedRegular : Theme.key_windowBackgroundWhiteGrayText4, getResourceProvider());
        if (needsPerson) {
            items.add(UItem.asButton(FIX, R.drawable.msg2_secret, getString(problem == Cloud.Problem.PERMISSION ? R.string.TextGramCloudFixPermission : R.string.TextGramCloudFixPassword)).accent());
            items.add(UItem.asShadow(null));
        }

        if (!open) {
            items.add(UItem.asButton(RESTORE, R.drawable.msg_reset, getString(R.string.TextGramCloudRestore)));
            items.add(UItem.asShadow(null));
            addPremium(items);
        }
        if (Cloud.isBackupOpen()) {
            items.add(UItem.asCheck(BACKUP, getString(R.string.TextGramCloudBackup)).setChecked(Cloud.isBackupOn()));
            items.add(UItem.asButton(COPY_NOW, R.drawable.textgram_cloud, getString(R.string.TextGramCloudCopyNow)));
            items.add(UItem.asButton(RESTORE, R.drawable.msg_reset, getString(R.string.TextGramCloudRestore)));
            final long last = Cloud.getCopyTime();
            final String info = formatString(R.string.TextGramCloudBackupInfo, Sync.COPIES);
            items.add(UItem.asShadow(last == 0 ? info : info + " " + formatString(R.string.TextGramCloudLastCopy, LocaleController.formatDateTime(last / 1000, true))));
        }
        if (Cloud.isSyncOpen()) {
            items.add(UItem.asCheck(SYNC, getString(R.string.TextGramCloudSync)).setChecked(Cloud.isSyncOn()));
            if (Cloud.isSyncOn()) {
                for (Sync.Device device : Cloud.getDevices()) {
                    final UItem item = UItem.asButton(0, R.drawable.msg2_devices, device.name, LocaleController.formatDateTime(device.time / 1000, true));
                    item.object = device;
                    items.add(item);
                }
            }
            items.add(UItem.asShadow(getString(R.string.TextGramCloudSyncInfo)));
        }
        items.add(UItem.asCheck(WIFI_ONLY, getString(R.string.TextGramCloudWifi)).setChecked(Cloud.isWifiOnly()));
        final int waiting = Cloud.getWaitingDocuments();
        items.add(UItem.asShadow(waiting > 0 ? formatPluralString("TextGramCloudWaiting", waiting) : getString(R.string.TextGramCloudWifiInfo)));
        items.add(UItem.asButton(PASSWORD, R.drawable.msg2_secret, getString(R.string.TextGramCloudChangePassword)));
        items.add(UItem.asButton(DISCONNECT, R.drawable.msg_leave, getString(R.string.TextGramCloudDisconnect)));
        items.add(UItem.asButton(ERASE, R.drawable.msg_delete, getString(R.string.TextGramCloudErase)).red());
        items.add(UItem.asShadow(getString(R.string.TextGramCloudEraseInfo)));
    }

    private static void addPremium(ArrayList<UItem> items) {
        items.add(UItem.asButton(PREMIUM, R.drawable.filled_rating_crown, getString(R.string.TextGramPlanSee)));
        items.add(UItem.asShadow(null));
    }

    private static int getText(Cloud.Problem problem) {
        switch (problem) {
            case INTERNET:
                return R.string.TextGramCloudProblemInternet;
            case PERMISSION:
                return R.string.TextGramCloudProblemPermission;
            case PASSWORD:
                return R.string.TextGramCloudProblemPassword;
            case FULL:
                return R.string.TextGramCloudProblemFull;
            case SETUP:
                return R.string.TextGramCloudProblemSetup;
            case NEWER:
                return R.string.TextGramCloudProblemNewer;
            default:
                return R.string.TextGramCloudProblemOther;
        }
    }

    /** Para lo que pide la persona. Si falla, no se repite solo, como sí pasa con la copia. */
    private static int getActionText(Cloud.Problem problem) {
        switch (problem) {
            case INTERNET:
                return R.string.TextGramCloudProblemInternetNow;
            case OTHER:
                return R.string.TextGramCloudProblemNow;
            default:
                return getText(problem);
        }
    }

    private void showMessage(int title, int text) {
        if (getParentActivity() != null) {
            NotesBackupUi.showError(getParentActivity(), title, text);
        }
    }

    private void showProblem(Cloud.Problem problem) {
        showMessage(R.string.TextGramCloudProblemTitle, getActionText(problem));
    }

    /** Google no dio el permiso. El número ayuda a saber por qué. */
    private void showRefusal(Exception error) {
        final int code = DriveAuth.getCode(error);
        final String text = getString(getActionText(Cloud.toProblem(error)));
        if (getParentActivity() != null) {
            showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                .setTitle(getString(R.string.TextGramCloudProblemTitle))
                .setMessage(code == 0 ? text : formatString(R.string.TextGramCloudProblemCode, text, code))
                .setPositiveButton(getString(R.string.OK), null)
                .create());
        }
    }

    private void showDone(int text) {
        if (BulletinFactory.canShowBulletin(this)) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(text)).show();
        }
    }

    /* Lo que se hace */

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.object instanceof Sync.Device) {
            confirmRemove((Sync.Device) item.object);
            return;
        }
        switch (item.id) {
            case CONNECT:
                connect(null);
                break;
            case FIX:
                if (Cloud.getProblem() == Cloud.Problem.PASSWORD) {
                    connect(Cloud.getEmail());
                } else {
                    askPermission();
                }
                break;
            case BACKUP:
                Cloud.setBackupOn(!Cloud.isBackupOn());
                break;
            case COPY_NOW:
                Cloud.run(true, false, () -> {
                    if (Cloud.getProblem() == Cloud.Problem.NONE && !askToUseData()) {
                        showDone(R.string.TextGramCloudCopied);
                    }
                });
                break;
            case RESTORE:
                chooseCopy();
                break;
            case SYNC:
                Cloud.setSyncOn(!Cloud.isSyncOn());
                break;
            case WIFI_ONLY:
                Cloud.setWifiOnly(!Cloud.isWifiOnly());
                break;
            case PASSWORD:
                changePassword();
                break;
            case PREMIUM:
                presentFragment(new PremiumActivity());
                break;
            case DISCONNECT:
                confirm(R.string.TextGramCloudDisconnect, getString(R.string.TextGramCloudDisconnectText), R.string.TextGramCloudDisconnectButton, () -> {
                    final AlertDialog progress = NotesBackupUi.showProgress(getParentActivity());
                    Cloud.disconnect(progress::dismiss);
                });
                break;
            case ERASE:
                confirm(R.string.TextGramCloudErase, getString(R.string.TextGramCloudEraseText), R.string.TextGramCloudEraseButton, () -> {
                    final AlertDialog progress = NotesBackupUi.showProgress(getParentActivity());
                    Cloud.erase((done, problem) -> {
                        progress.dismiss();
                        if (problem == Cloud.Problem.NONE) {
                            showDone(R.string.TextGramCloudEraseDone);
                        } else {
                            showProblem(problem);
                        }
                    });
                });
                break;
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private void confirm(int title, String text, int button, Runnable action) {
        if (getParentActivity() == null) {
            return;
        }
        showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
            .setTitle(getString(title))
            .setMessage(text)
            .setPositiveButton(getString(button), (dialog, which) -> action.run())
            .setNegativeButton(getString(R.string.Cancel), null)
            .makeRed(AlertDialog.BUTTON_POSITIVE)
            .create());
    }

    /**
     * Si algún documento espera al Wi-Fi, pregunta si se copia con los datos del teléfono: aunque la persona haya pedido la copia, no se
     * gastan sin decirle cuánto. Devuelve false si no hacía falta.
     */
    private boolean askToUseData() {
        final int waiting = Cloud.getWaitingDocuments();
        if (waiting == 0 || getParentActivity() == null) {
            return false;
        }
        showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
            .setTitle(getString(R.string.TextGramCloudDataTitle))
            .setMessage(formatPluralString("TextGramCloudDataText", waiting, AndroidUtilities.formatFileSize(Cloud.getWaitingBytes())))
            .setPositiveButton(getString(R.string.TextGramCloudDataNow), (dialog, which) -> Cloud.run(false, true, () -> {
                if (Cloud.getProblem() == Cloud.Problem.NONE && Cloud.getWaitingDocuments() == 0) {
                    showDone(R.string.TextGramCloudCopied);
                }
            }))
            .setNegativeButton(getString(R.string.TextGramCloudDataWait), null)
            .create());
        return true;
    }

    private void confirmRemove(Sync.Device device) {
        confirm(R.string.TextGramCloudRemove, formatString(R.string.TextGramCloudRemoveText, device.name), R.string.TextGramCloudRemoveButton, () -> Cloud.remove(device, (done, problem) -> {
            if (problem != Cloud.Problem.NONE) {
                showProblem(problem);
            }
        }));
    }

    /* Lo que dicen las demás pantallas */

    /** true si esa nota o tarea es la que se hizo para guardar aparte este texto (ver {@link Merge}). */
    public static boolean isOtherVersion(String otherTitle, String otherBody, String title, String body) {
        final String mark = getString(R.string.TextGramCloudOtherVersion);
        if (!otherTitle.endsWith(mark)) {
            return false;
        }
        String start = otherTitle.substring(0, otherTitle.length() - mark.length());
        if (start.endsWith(Merge.SEPARATOR)) {
            start = start.substring(0, start.length() - Merge.SEPARATOR.length());
        }
        return (start + "\n" + otherBody).trim().equals((title + "\n" + body).trim());
    }

    /**
     * Mientras se veía una nota o una tarea, llegó un cambio de otro teléfono.
     *
     * @param other cómo se llama la que guarda lo que tenía aquí; null si no hizo falta
     */
    public static void showChanged(BaseFragment fragment, String other) {
        if (BulletinFactory.canShowBulletin(fragment)) {
            final String text = other == null ? getString(R.string.TextGramCloudChanged) : formatString(R.string.TextGramCloudChangedBoth, other);
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, text, 4, other == null ? Bulletin.DURATION_LONG : Bulletin.DURATION_PROLONG).show();
        }
    }

    /** La llama LaunchActivity con cada resultado. Devuelve true si era del permiso de Google. */
    public static boolean onActivityResult(Activity activity, int requestCode, int resultCode, Intent data) {
        if (requestCode != DriveAuth.REQUEST) {
            return false;
        }
        DriveAuth.onActivityResult(activity, resultCode, data);
        return true;
    }

    /* Conectar */

    /** @param email la cuenta que ya se usaba; null para elegirla */
    private void connect(String email) {
        final Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        DriveAuth.ask(activity, email, (token, error) -> {
            if (token == null) {
                if (error != null) {
                    showRefusal(error);
                }
                return;
            }
            final AlertDialog progress = NotesBackupUi.showProgress(activity);
            Cloud.open(token, (account, problem) -> {
                progress.dismiss();
                if (problem != Cloud.Problem.NONE) {
                    showProblem(problem);
                } else if (account.isUsed()) {
                    askPassword(account);
                } else if (Cloud.isOpen()) {
                    choosePassword(account);
                } else {
                    showMessage(R.string.TextGramCloudRestore, R.string.TextGramCloudNoCopies);
                }
            });
        });
    }

    private void askPermission() {
        final Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        DriveAuth.ask(activity, Cloud.getEmail(), (token, error) -> {
            if (token != null) {
                Cloud.onPermission();
            } else if (error != null) {
                showRefusal(error);
            }
        });
    }

    private void choosePassword(Cloud.Account account) {
        final Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        BackupPasswordDialog.askNew(activity, getResourceProvider(), R.string.TextGramBackupPasswordNewTitle, R.string.TextGramCloudPasswordNewText, R.string.TextGramCloudPasswordNewButton, password -> {
            final AlertDialog progress = NotesBackupUi.showProgress(activity);
            Cloud.start(account, password, (done, problem) -> {
                progress.dismiss();
                if (problem != Cloud.Problem.NONE) {
                    showProblem(problem);
                } else if (done) {
                    onConnected();
                } else {
                    askPassword(account);
                }
            });
        });
    }

    private void askPassword(Cloud.Account account) {
        final Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        BackupPasswordDialog.ask(activity, R.string.TextGramCloudPasswordTitle, R.string.TextGramCloudPasswordText, () -> onForgot(account), (password, close, retry) -> Cloud.enter(account, password, (done, problem) -> {
            if (problem == Cloud.Problem.NONE && !done) {
                retry.run();
                return;
            }
            close.run();
            if (problem != Cloud.Problem.NONE) {
                showProblem(problem);
            } else {
                onConnected();
            }
        }), () -> {
        });
    }

    private void onForgot(Cloud.Account account) {
        confirm(R.string.TextGramCloudForgotTitle, getString(R.string.TextGramCloudForgotText), R.string.TextGramCloudForgotButton, () -> {
            final AlertDialog progress = NotesBackupUi.showProgress(getParentActivity());
            Cloud.erase(account, (done, problem) -> {
                progress.dismiss();
                if (problem != Cloud.Problem.NONE) {
                    showProblem(problem);
                } else if (Cloud.isOpen()) {
                    choosePassword(account);
                } else {
                    showDone(R.string.TextGramCloudEraseDone);
                }
            });
        });
    }

    /** Primero se junta lo de otros teléfonos que sincronicen. Si no hay ninguno, puede haber una copia de uno anterior. */
    private void onConnected() {
        Cloud.run(false, false, () -> {
            if (Cloud.getProblem() != Cloud.Problem.NONE) {
                return;
            }
            if (!Cloud.getDevices().isEmpty()) {
                askToUseData();
                return;
            }
            Cloud.getNewest((copy, problem) -> {
                if (copy != null && !copy.device.equals(NotesDatabase.getDevice())) {
                    confirmRestore(copy);
                } else {
                    askToUseData();
                }
            });
        });
    }

    private void changePassword() {
        final Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        BackupPasswordDialog.askNew(activity, getResourceProvider(), R.string.TextGramCloudChangePassword, R.string.TextGramCloudChangePasswordText, R.string.TextGramCloudChangePasswordButton, password -> {
            final AlertDialog progress = NotesBackupUi.showProgress(activity);
            Cloud.changePassword(password, (done, problem) -> {
                progress.dismiss();
                if (problem == Cloud.Problem.NONE) {
                    showDone(R.string.TextGramCloudPasswordChanged);
                } else {
                    showProblem(problem);
                }
            });
        });
    }

    /* Recuperar */

    private void chooseCopy() {
        final Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        final AlertDialog progress = NotesBackupUi.showProgress(activity);
        Cloud.getCopies((all, problem) -> {
            progress.dismiss();
            if (problem != Cloud.Problem.NONE) {
                showProblem(problem);
                return;
            }
            final List<Sync.Copy> copies = new ArrayList<>();
            for (Sync.Copy copy : all) {
                if (copy.time > 0 || !Cloud.isSyncOn()) { // lo de los que sincronizan ya está aquí
                    copies.add(copy);
                }
            }
            if (copies.isEmpty()) {
                showMessage(R.string.TextGramCloudRestore, R.string.TextGramCloudNoCopies);
                return;
            }
            final CharSequence[] names = new CharSequence[copies.size()];
            for (int i = 0; i < names.length; i++) {
                final long time = copies.get(i).time;
                names[i] = time == 0 ? getString(R.string.TextGramCloudOtherPhone) : LocaleController.formatDateTime(time / 1000, true);
            }
            showDialog(new AlertDialog.Builder(activity, getResourceProvider())
                .setTitle(getString(R.string.TextGramCloudRestore))
                .setItems(names, (dialog, which) -> read(copies.get(which)))
                .setNegativeButton(getString(R.string.Cancel), null)
                .create());
        });
    }

    private void read(Sync.Copy copy) {
        final AlertDialog progress = NotesBackupUi.showProgress(getParentActivity());
        Cloud.read(copy, (snapshot, problem) -> {
            progress.dismiss();
            if (problem == Cloud.Problem.NONE) {
                confirmRestore(snapshot);
            } else {
                showProblem(problem);
            }
        });
    }

    private void confirmRestore(Snapshot copy) {
        final Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        int documents = 0;
        long size = 0;
        for (Note note : copy.notes) {
            for (Note.Scan scan : note.scans) {
                documents++;
                size += copy.docs.get(scan.fileName).size;
            }
        }
        final String content = NotesBackupUi.describe(copy.notes.size(), copy.tasks.size(), documents, size);
        showDialog(new AlertDialog.Builder(activity, getResourceProvider())
            .setTitle(getString(R.string.TextGramCloudRestore))
            .setMessage(formatString(R.string.TextGramCloudRestoreText, copy.deviceName, LocaleController.formatDateTime(copy.time / 1000, true), content))
            .setPositiveButton(getString(R.string.TextGramCloudRestoreButton), (dialog, which) -> {
                final AlertDialog progress = NotesBackupUi.showProgress(activity);
                Cloud.restore(copy, (counts, problem) -> {
                    progress.dismiss();
                    if (problem != Cloud.Problem.NONE) {
                        showProblem(problem);
                        return;
                    }
                    BulletinFactory.global().createSimpleBulletin(R.raw.contact_check, counts[0] + counts[1] == 0 ? getString(R.string.TextGramCloudNothingNew)
                        : formatString(R.string.TextGramBackupRestored, NotesBackupUi.describe(counts[0], counts[1], 0, 0))).show();
                });
            })
            .setNegativeButton(getString(R.string.TextGramCloudNotNow), null)
            .create());
    }
}
