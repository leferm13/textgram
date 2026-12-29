/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.tasks;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.CheckBox2;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import mx.textgram.notes.LabelsLine;

/** Una tarea en la lista: su casilla, qué hay que hacer, para cuándo y de qué chat salió. */
@SuppressLint("ViewConstructor")
public final class TaskCell extends LinearLayout {

    /** Lo ancho de la parte que marca la tarea como hecha. */
    private static final int CHECK_AREA = 58;

    private final Theme.ResourcesProvider resourcesProvider;
    private final CheckBox2 checkBox;
    private final TextView titleView;
    private final LinearLayout infoLayout;
    private final ImageView dateIconView;
    private final TextView dateView;
    private final ImageView repeatIconView;
    private final ImageView originIconView;
    private final TextView originView;
    private final LabelsLine labelsView;
    private Task task;
    private boolean needDivider;

    public TaskCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setOrientation(HORIZONTAL);
        setMinimumHeight(dp(52));
        setPadding(0, 0, LocaleController.isRTL ? 0 : dp(18), 0);
        setWillNotDraw(false);
        final int side = LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT;

        checkBox = new CheckBox2(context, 22, resourcesProvider);
        checkBox.setColor(Theme.key_radioBackgroundChecked, Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_checkboxCheck);
        checkBox.setDrawUnchecked(true);
        checkBox.setDrawBackgroundAsArc(10);
        addView(checkBox, LayoutHelper.createLinear(24, 24, Gravity.TOP, 17, 14, 17, 0));

        final LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(VERTICAL);
        addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 0, 13, 0, 12));

        titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setGravity(side);
        texts.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        infoLayout = new LinearLayout(context);
        infoLayout.setOrientation(HORIZONTAL);
        infoLayout.setGravity(side | Gravity.CENTER_VERTICAL);
        texts.addView(infoLayout, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));

        dateIconView = addInfoIcon(R.drawable.menu_premium_clock);
        dateView = addInfoText(5);
        repeatIconView = addInfoIcon(R.drawable.msg_retry);
        repeatIconView.setContentDescription(getString(R.string.TextGramTaskRepeat));
        originIconView = addInfoIcon(R.drawable.msg_msgbubble3);
        originView = addInfoText(5);
        originView.setEllipsize(TextUtils.TruncateAt.END);

        labelsView = new LabelsLine(context, resourcesProvider);
        texts.addView(labelsView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 0));
    }

    private ImageView addInfoIcon(int icon) {
        final ImageView view = new ImageView(getContext());
        view.setImageResource(icon);
        infoLayout.addView(view, LayoutHelper.createLinear(16, 16, Gravity.CENTER_VERTICAL, 0, 0, 0, 0));
        return view;
    }

    private TextView addInfoText(int left) {
        final TextView view = new TextView(getContext());
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        view.setSingleLine(true);
        infoLayout.addView(view, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, left, 0, 12, 0));
        return view;
    }

    public void setTask(Task newTask, boolean divider) {
        final boolean same = task == newTask;
        task = newTask;
        final boolean done = task.done > 0;
        checkBox.setChecked(done, same);
        checkBox.setContentDescription(formatString(done ? R.string.TextGramTaskUndoNamed : R.string.TextGramTaskDoNamed, task.getListTitle()));

        titleView.setText(task.getListTitle());
        titleView.setPaintFlags(done ? titleView.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG : titleView.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
        ThemeBind.textColor(titleView, done ? Theme.key_windowBackgroundWhiteGrayText : Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);

        final boolean dated = task.due > 0;
        final boolean late = dated && !done && task.due < System.currentTimeMillis();
        final int color = late ? Theme.key_text_RedRegular : Theme.key_windowBackgroundWhiteGrayText2;
        dateIconView.setVisibility(dated ? VISIBLE : GONE);
        dateView.setVisibility(dated ? VISIBLE : GONE);
        if (dated) {
            dateView.setText(TaskDates.format(task.due));
            ThemeBind.textColor(dateView, color, resourcesProvider);
            ThemeBind.colorFilter(dateIconView, color, resourcesProvider, PorterDuff.Mode.SRC_IN);
        }
        repeatIconView.setVisibility(task.getRepeat() != Task.REPEAT_NEVER ? VISIBLE : GONE);
        ((MarginLayoutParams) repeatIconView.getLayoutParams()).setMarginEnd(dp(12));
        ThemeBind.colorFilter(repeatIconView, color, resourcesProvider, PorterDuff.Mode.SRC_IN);
        final boolean hasOrigin = task.getOrigin() != null && !task.getOrigin().name.isEmpty();
        originIconView.setVisibility(hasOrigin ? VISIBLE : GONE);
        originView.setVisibility(hasOrigin ? VISIBLE : GONE);
        if (hasOrigin) {
            originView.setText(task.getOrigin().name);
            ThemeBind.textColor(originView, Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider);
            ThemeBind.colorFilter(originIconView, Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider, PorterDuff.Mode.SRC_IN);
        }
        infoLayout.setVisibility(dated || hasOrigin ? VISIBLE : GONE);
        labelsView.setLabels(task.labels);
        if (needDivider != divider) {
            needDivider = divider;
            invalidate();
        }
    }

    /** true si ahí se toca la casilla y no lo demás. */
    public boolean isOnCheckBox(float x) {
        return LocaleController.isRTL ? x > getWidth() - dp(CHECK_AREA) : x < dp(CHECK_AREA);
    }

    /** De lado a lado: la lista solo le dice cuánto cabe. */
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY), heightMeasureSpec);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (needDivider) {
            final int y = getMeasuredHeight() - 1;
            canvas.drawLine(LocaleController.isRTL ? 0 : dp(CHECK_AREA), y, getMeasuredWidth() - (LocaleController.isRTL ? dp(CHECK_AREA) : 0), y, Theme.dividerPaint);
        }
    }

    public static final class Factory extends UItem.UItemFactory<TaskCell> {
        static {
            setup(new Factory());
        }

        @Override
        public TaskCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new TaskCell(context, resourcesProvider);
        }

        @Override
        public void bindView(android.view.View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            ((TaskCell) view).setTask((Task) item.object, divider);
        }

        public static UItem of(Task task) {
            final UItem item = UItem.ofFactory(Factory.class);
            item.object = task;
            return item;
        }

        /** La misma tarea, aunque haya cambiado de lugar. */
        @Override
        public boolean equals(UItem a, UItem b) {
            return a.object == b.object;
        }

        /** El objeto es el mismo y no se sabe qué le cambió: se vuelve a dibujar. */
        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return false;
        }
    }
}
