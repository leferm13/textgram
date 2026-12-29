/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.PorterDuff;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;
import java.util.List;

import mx.textgram.tasks.Task;
import mx.textgram.tasks.TasksStore;

/** Todas las etiquetas: crearlas, cambiarles el nombre o el color, ponerlas en orden y borrarlas. */
public final class LabelsActivity extends UniversalFragment implements NotesStore.Listener {

    private static final int ID_NEW = 1;

    private final LabelsStore store = LabelsStore.getInstance();

    @Override
    public boolean onFragmentCreate() {
        NotesStore.getInstance().addListener(this);
        TasksStore.getInstance().whenLoaded(this::onNotesChanged);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotesStore.getInstance().removeListener(this);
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
        return getString(R.string.TextGramLabels);
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        fragmentView = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        listView.listenReorder((section, items) -> {
            final ArrayList<Label> order = new ArrayList<>();
            for (UItem item : items) {
                order.add((Label) item.object);
            }
            store.setOrder(order);
        });
        listView.allowReorder(true);
        listView.setReorderLongPressEnabled(true);
        return fragmentView;
    }

    @Override
    public void onNotesChanged() {
        if (listView != null && !listView.isReordering()) {
            listView.adapter.update(true);
        }
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asButton(ID_NEW, R.drawable.menu_tag_plus, getString(R.string.TextGramLabelNew)).accent());
        items.add(UItem.asShadow(getString(store.getAll().isEmpty() ? R.string.TextGramLabelsEmpty : R.string.TextGramLabelsInfo)));
        if (store.getAll().isEmpty()) {
            return;
        }
        adapter.reorderSectionStart();
        for (Label label : store.getAll()) {
            items.add(Cell.Factory.of(label, count(label)));
        }
        adapter.reorderSectionEnd();
        items.add(UItem.asShadow(null));
    }

    /** «3 notas y 2 tareas», o nada si no la lleva ninguna. */
    private static String count(Label label) {
        int notes = 0;
        for (Note note : NotesStore.getInstance().all()) {
            notes += Label.contains(note.labels, label.name) ? 1 : 0;
        }
        int tasks = 0;
        for (Task task : TasksStore.getInstance().all()) {
            tasks += Label.contains(task.labels, label.name) ? 1 : 0;
        }
        return notes + tasks == 0 ? "" : NotesBackupUi.describe(notes, tasks, 0, 0);
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_NEW) {
            LabelsUi.edit(this, null, label -> onNotesChanged());
        } else if (item.object instanceof Label) {
            final Label label = (Label) item.object;
            ItemOptions.makeOptions(this, view)
                .setScrimViewBackground(listView.getClipBackground(view))
                .add(R.drawable.msg_edit, getString(R.string.Edit), () -> LabelsUi.edit(this, label, edited -> onNotesChanged()))
                .add(R.drawable.msg_delete, getString(R.string.Delete), true, () -> confirmDelete(label))
                .show();
        }
    }

    private void confirmDelete(Label label) {
        if (getParentActivity() == null) {
            return;
        }
        showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
            .setTitle(getString(R.string.TextGramLabelDeleteTitle))
            .setMessage(formatString(R.string.TextGramLabelDeleteText, label.name))
            .setPositiveButton(getString(R.string.Delete), (dialog, which) -> store.delete(label))
            .setNegativeButton(getString(R.string.Cancel), null)
            .makeRed(AlertDialog.BUTTON_POSITIVE)
            .create());
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false; // con el dedo sostenido se cambia de lugar
    }

    private static final class Cell extends LinearLayout {
        private final Theme.ResourcesProvider resourcesProvider;
        private final ImageView dot;
        private final TextView name;
        private final TextView info;

        Cell(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(18), 0, dp(18), 0);

            dot = new ImageView(context);
            dot.setScaleType(ImageView.ScaleType.CENTER);
            addView(dot, LayoutHelper.createLinear(24, 24));

            name = new TextView(context);
            name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            ThemeBind.textColor(name, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
            addView(name, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 20, 0, 8, 0));

            info = new TextView(context);
            info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            info.setSingleLine(true);
            ThemeBind.textColor(info, Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
            addView(info, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

            final ImageView handle = new ImageView(context);
            handle.setScaleType(ImageView.ScaleType.CENTER);
            handle.setImageResource(R.drawable.list_reorder);
            ThemeBind.colorFilter(handle, Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider, PorterDuff.Mode.SRC_IN);
            addView(handle, LayoutHelper.createLinear(24, 24, Gravity.CENTER_VERTICAL, 12, 0, 0, 0));
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(50), MeasureSpec.EXACTLY));
        }

        void set(Label label, String count) {
            dot.setImageDrawable(LabelsUi.createDot(label.color, 14, resourcesProvider));
            name.setText(label.name);
            info.setText(count);
        }

        static final class Factory extends UItem.UItemFactory<Cell> {
            static {
                setup(new Factory());
            }

            @Override
            public Cell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
                return new Cell(context, resourcesProvider);
            }

            @Override
            public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
                ((Cell) view).set((Label) item.object, item.text.toString());
            }

            static UItem of(Label label, String count) {
                final UItem item = UItem.ofFactory(Factory.class);
                item.object = label;
                item.text = count;
                return item;
            }

            @Override
            public boolean equals(UItem a, UItem b) {
                return a.object == b.object;
            }

            @Override
            public boolean contentsEquals(UItem a, UItem b) {
                return false;
            }
        }
    }
}
