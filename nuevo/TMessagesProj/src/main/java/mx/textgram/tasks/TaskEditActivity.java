/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.tasks;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import androidx.core.app.NotificationManagerCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CheckBox2;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

import mx.textgram.cloud.CloudActivity;
import mx.textgram.notes.ItemRow;
import mx.textgram.notes.LabelsUi;
import mx.textgram.notes.MessageNotes;
import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;

/** Una tarea abierta. Se guarda sola mientras se escribe y al salir, igual que las notas. */
public final class TaskEditActivity extends BaseFragment implements TasksStore.Listener {

    private static final int MENU_COPY = 1;
    private static final int MENU_DELETE = 2;

    private static final long SAVE_DELAY = 1000;

    private final TasksStore store = TasksStore.getInstance();
    private final Task task;
    private final boolean isNew;
    private boolean deleted;

    private CheckBox2 checkBox;
    private View checkBoxArea;
    private EditTextBoldCursor titleField;
    private EditTextBoldCursor bodyField;
    private ItemRow dateRow;
    private ItemRow repeatRow;
    private ItemRow labelsRow;
    /** Lo último que se puso en los campos o se guardó de ellos: así se sabe si la tarea cambió por otro lado. */
    private String shownTitle;
    private String shownBody;

    private final Runnable saveRunnable = this::save;

    public TaskEditActivity(Task task) {
        super();
        this.task = task;
        this.isNew = task.id == 0;
    }

    @Override
    public boolean onFragmentCreate() {
        store.addListener(this);
        store.addEditor(saveRunnable);
        return super.onFragmentCreate();
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(getString(R.string.TextGramTask));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_COPY) {
                    save();
                    final String text = (task.title.trim() + "\n\n" + task.body.trim()).trim();
                    if (!text.isEmpty() && AndroidUtilities.addToClipboard(text)) {
                        BulletinFactory.of(TaskEditActivity.this).createCopyBulletin(getString(R.string.TextCopied)).show();
                    }
                } else if (id == MENU_DELETE) {
                    save();
                    if (task.id == 0) {
                        finishFragment();
                    } else {
                        TaskActions.confirmDelete(TaskEditActivity.this, task, () -> {
                            deleted = true;
                            finishFragment();
                        });
                    }
                }
            }
        });
        final ActionBarMenu menu = actionBar.createMenu();
        final ActionBarMenuItem otherItem = menu.addItem(0, R.drawable.ic_ab_other);
        otherItem.setContentDescription(getString(R.string.AccDescrMoreOptions));
        otherItem.addSubItem(MENU_COPY, R.drawable.msg_copy, getString(R.string.Copy));
        otherItem.addSubItem(MENU_DELETE, R.drawable.msg_delete, getString(R.string.Delete))
            .setColors(getThemedColor(Theme.key_text_RedRegular), getThemedColor(Theme.key_text_RedRegular));

        final FrameLayout contentView = new FrameLayout(context);
        ThemeBind.backgroundColor(contentView, Theme.key_windowBackgroundWhite, getResourceProvider());
        fragmentView = contentView;

        final ScrollView scrollView = new ScrollView(context);
        scrollView.setFillViewport(true);
        contentView.addView(scrollView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(0, dp(12), 0, dp(16));
        scrollView.addView(layout, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        final LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        layout.addView(top, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        checkBox = new CheckBox2(context, 24, getResourceProvider());
        checkBox.setColor(Theme.key_radioBackgroundChecked, Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_checkboxCheck);
        checkBox.setDrawUnchecked(true);
        checkBox.setDrawBackgroundAsArc(10);
        final FrameLayout checkLayout = new FrameLayout(context);
        checkLayout.addView(checkBox, LayoutHelper.createFrame(26, 26, Gravity.CENTER));
        checkLayout.setBackground(Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        checkLayout.setOnClickListener(v -> toggleDone());
        checkBox.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        checkBoxArea = checkLayout;
        top.addView(checkLayout, LayoutHelper.createLinear(44, 44, Gravity.TOP, 10, 1, 2, 0));

        titleField = createField(context, 20, R.string.TextGramTaskTitleHint);
        titleField.setTypeface(AndroidUtilities.bold());
        titleField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        titleField.setMaxLines(4);
        titleField.setHorizontallyScrolling(false); // un renglón para el teclado, los que hagan falta en la pantalla
        titleField.setImeOptions(EditorInfo.IME_ACTION_NEXT | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        titleField.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_NEXT) {
                bodyField.requestFocus();
                return true;
            }
            return false;
        });
        top.addView(titleField, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 0, 0, 0, 20, 0));

        dateRow = addRow(layout, R.drawable.menu_premium_clock, v -> TaskDates.choose(this, task.due, date -> setDue(date, task.getRepeat())));
        repeatRow = addRow(layout, R.drawable.msg_retry, v -> TaskDates.chooseRepeat(this, repeat -> setDue(task.due, repeat)));
        labelsRow = addRow(layout, R.drawable.menu_tag_edit, v -> LabelsUi.choose(this, task.labels, (name, on) -> {
            if (task.setLabel(name, on)) {
                change(false);
            }
        }));
        if (!FeatureGate.isOpen(PlanCatalog.Feature.LABELS)) {
            labelsRow.setVisibility(View.GONE);
        }
        if (task.getOrigin() != null) {
            final ItemRow originRow = addRow(layout, R.drawable.msg_msgbubble3, v -> {
                save();
                MessageNotes.openOrigin(this, task.getOrigin());
            });
            originRow.setText(task.getOrigin().name, LocaleController.formatDateTime(task.getOrigin().date, true)).addArrow();
            originRow.setContentDescription(formatString(R.string.TextGramNoteOrigin, task.getOrigin().name));
        }

        bodyField = createField(context, 17, R.string.TextGramTaskBodyHint);
        bodyField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        bodyField.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        bodyField.setLineSpacing(dp(3), 1f);
        layout.addView(bodyField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f, 20, 8, 20, 0));

        fillFields();
        final TextWatcher watcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                AndroidUtilities.cancelRunOnUIThread(saveRunnable);
                AndroidUtilities.runOnUIThread(saveRunnable, SAVE_DELAY);
            }
        };
        titleField.addTextChangedListener(watcher);
        bodyField.addTextChangedListener(watcher);
        updateRows();
        return fragmentView;
    }

    private EditTextBoldCursor createField(Context context, int textSize, int hint) {
        final EditTextBoldCursor field = new EditTextBoldCursor(context);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, textSize);
        field.setBackground(null);
        field.setPadding(0, dp(8), 0, dp(8));
        field.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP);
        field.setHint(getString(hint));
        field.setCursorSize(dp(textSize + 3));
        field.setCursorWidth(1.5f);
        ThemeBind.textColor(field, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        ThemeBind.hintTextColor(field, Theme.key_windowBackgroundWhiteHintText, getResourceProvider());
        ThemeBind.cursorColor(field, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        return field;
    }

    private ItemRow addRow(LinearLayout layout, int icon, View.OnClickListener onClick) {
        final ItemRow row = new ItemRow(layout.getContext(), icon, getResourceProvider());
        row.setOnClickListener(onClick);
        layout.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 6, 16, 2));
        return row;
    }

    private void fillFields() {
        shownTitle = task.title;
        shownBody = task.body;
        titleField.setText(shownTitle);
        titleField.setSelection(titleField.length());
        bodyField.setText(shownBody);
        bodyField.setSelection(bodyField.length());
    }

    private void updateRows() {
        if (dateRow == null) {
            return;
        }
        checkBox.setChecked(task.done > 0, fragmentView != null && fragmentView.isAttachedToWindow());
        checkBoxArea.setContentDescription(getString(task.done > 0 ? R.string.TextGramTaskUndo : R.string.TextGramTaskDo));
        final boolean dated = task.due > 0;
        final boolean silent = dated && !NotificationManagerCompat.from(dateRow.getContext()).areNotificationsEnabled();
        dateRow.setText(dated ? TaskDates.format(task.due) : getString(R.string.TextGramTaskAddDate), silent ? getString(R.string.TextGramTaskSilent) : null);
        dateRow.setNameColor(dated && task.done == 0 && task.due < System.currentTimeMillis() ? Theme.key_text_RedRegular : Theme.key_windowBackgroundWhiteBlackText);
        repeatRow.setVisibility(dated ? View.VISIBLE : View.GONE);
        repeatRow.setText(TaskDates.formatRepeat(task.getRepeat()), null);
        labelsRow.setText(task.labels.isEmpty() ? getString(R.string.TextGramLabelsAdd) : TextUtils.join(", ", task.labels), null);
    }

    private void setDue(long due, int repeat) {
        task.setDue(due, repeat);
        change(true);
        if (due > 0) {
            TaskReminders.askExact(this);
        }
    }

    private void toggleDone() {
        save();
        if (task.setDone(task.done == 0, System.currentTimeMillis())) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, formatString(R.string.TextGramTaskNext, TaskDates.format(task.due))).show();
        }
        change(true);
    }

    /** Guarda un cambio que no es de lo escrito. Una tarea nueva y vacía todavía no se guarda. */
    private void change(boolean touch) {
        save();
        if (!task.isEmpty()) {
            store.save(task, touch);
        }
        updateRows();
    }

    /* Guardado */

    private void save() {
        AndroidUtilities.cancelRunOnUIThread(saveRunnable);
        if (deleted || titleField == null) {
            return;
        }
        final String title = titleField.getText().toString(), body = bodyField.getText().toString();
        if (title.equals(shownTitle) && body.equals(shownBody)) {
            return;
        }
        shownTitle = title;
        shownBody = body;
        if (task.setContent(title, body) && !task.isEmpty()) {
            store.save(task, true);
        }
    }

    /** Algo cambió en la lista: puede ser esta tarea, desde un aviso o desde otro teléfono. */
    @Override
    public void onTasksChanged() {
        if (deleted || titleField == null) {
            return;
        }
        if (task.id != 0 && store.get(task.id) == null) {
            deleted = true;
            finishFragment();
            return;
        }
        final boolean untouched = titleField.getText().toString().equals(shownTitle) && bodyField.getText().toString().equals(shownBody);
        if (untouched && (!task.title.equals(shownTitle) || !task.body.equals(shownBody))) {
            final String title = shownTitle, body = shownBody;
            fillFields();
            if (store.isReceiving()) {
                showReceived(title, body);
            }
        }
        updateRows();
    }

    private void showReceived(String title, String body) {
        String other = null;
        for (Task candidate : store.snapshot()) {
            if (CloudActivity.isOtherVersion(candidate.title, candidate.body, title, body)) {
                other = candidate.title;
            }
        }
        CloudActivity.showChanged(this, other);
    }

    @Override
    public void onResume() {
        super.onResume();
        AndroidUtilities.requestAdjustResize(getParentActivity(), classGuid);
        updateRows();
    }

    @Override
    public void onPause() {
        super.onPause();
        save();
    }

    @Override
    public void clearViews() {
        save(); // al cambiar de tema se vuelve a crear la pantalla y los campos se llenan desde la tarea
        super.clearViews();
    }

    @Override
    public void onFragmentDestroy() {
        save();
        store.removeEditor(saveRunnable);
        store.removeListener(this);
        if (!deleted && task.id != 0 && task.isEmpty()) {
            store.delete(task);
        }
        AndroidUtilities.removeAdjustResize(getParentActivity(), classGuid);
        super.onFragmentDestroy();
    }

    @Override
    public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
        super.onTransitionAnimationEnd(isOpen, backward);
        if (isOpen && !backward && isNew && task.isEmpty() && titleField != null) {
            titleField.requestFocus();
            AndroidUtilities.showKeyboard(titleField);
        }
    }
}
