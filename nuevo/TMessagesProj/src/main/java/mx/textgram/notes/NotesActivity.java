/*
 * Ferraga: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.PorterDuff;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleActionBarMenu;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.FragmentFloatingButton;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.utils.glass.BaseFragmentSimpleGlass;
import org.telegram.utils.glass.source.GlassSourceRenderNode;

import java.util.ArrayList;

import mx.textgram.scan.DocScanner;

/** La zona de notas: una de las pestañas principales de la app. */
public class NotesActivity extends BaseFragment implements MainTabsActivity.TabFragmentDelegate, NotesStore.Listener {

    private static final int MENU_SEARCH = 1;
    private static final int MENU_OTHER = 2;
    private static final int MENU_BACKUP = 3;
    private static final int MENU_RESTORE = 4;
    private static final int MENU_KEEP = 5;

    private final NotesStore store = NotesStore.getInstance();
    private ArrayList<Note> items = new ArrayList<>();
    private String query = "";

    private RecyclerListView listView;
    private ListAdapter adapter;
    private LinearLayout emptyView;
    private TextView emptyTitleView;
    private TextView emptyTextView;
    private FragmentFloatingButton addButton;
    private FragmentFloatingButton scanButton;

    private boolean searching;
    private boolean scrollingDown;
    private int navigationBarHeight;
    private float bulletinOffset;

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        store.addListener(this);
        NotesBackupUi.deleteSent();
        return true;
    }

    @Override
    public void onFragmentDestroy() {
        store.removeListener(this);
        super.onFragmentDestroy();
    }

    @Override
    public void onPause() {
        super.onPause();
        if (simpleActionBar != null) {
            simpleActionBar.closeSearchField();
        }
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        query = "";
        searching = false;
        scrollingDown = false;

        simpleActionBar.setTitle(getString(R.string.TextGramNotes));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == MENU_BACKUP) {
                    NotesBackupUi.create(NotesActivity.this);
                } else if (id == MENU_RESTORE) {
                    NotesBackupUi.chooseFile(NotesActivity.this);
                } else if (id == MENU_KEEP) {
                    KeepUi.showImport(NotesActivity.this);
                }
            }
        });
        final SimpleActionBarMenu menu = simpleActionBar.createMenu();
        final ActionBarMenuItem searchItem = menu.addItem(MENU_SEARCH, R.drawable.outline_header_search);
        searchItem.setIsSearchField(true).setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
            @Override
            public void onSearchExpand() {
                searching = true;
                updateButtonsVisible();
            }

            @Override
            public void onSearchCollapse() {
                searching = false;
                setQuery("");
                updateButtonsVisible();
            }

            @Override
            public void onTextChanged(EditText editText) {
                setQuery(editText.getText().toString());
            }
        });
        searchItem.setSearchFieldHint(getString(R.string.TextGramNotesSearch));

        final ActionBarMenuItem otherItem = menu.addItem(MENU_OTHER, R.drawable.ic_ab_other);
        otherItem.setContentDescription(getString(R.string.AccDescrMoreOptions));
        otherItem.addSubItem(MENU_BACKUP, R.drawable.msg_archive, getString(R.string.TextGramBackupCreate));
        otherItem.addSubItem(MENU_RESTORE, R.drawable.msg_unarchive, getString(R.string.TextGramBackupRestore));
        otherItem.addSubItem(MENU_KEEP, R.drawable.msg_download, getString(R.string.TextGramKeepImport));

        final FrameLayout contentView = new FrameLayout(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                updateListPadding();
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
        };
        fragmentView = contentView;

        listView = new RecyclerListView(context, getResourceProvider());
        listView.setCaptureSectionsDecoratorAllowed(true);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        listView.setClipToPadding(false);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setAdapter(adapter = new ListAdapter(context));
        listView.setOnItemClickListener((view, position) -> {
            if (position >= 0 && position < items.size()) {
                openNote(items.get(position));
            }
        });
        listView.setOnItemLongClickListener((view, position) -> {
            if (position < 0 || position >= items.size()) {
                return false;
            }
            showNoteMenu(view, items.get(position));
            return true;
        });
        listView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (dy != 0) {
                    scrollingDown = dy > 0;
                    updateButtonsVisible();
                }
            }
        });
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        createEmptyView(context);
        contentView.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 40, 0, 40, 40));

        scanButton = new FragmentFloatingButton(context, getResourceProvider(), true);
        scanButton.setImageResource(R.drawable.textgram_scan);
        scanButton.setContentDescription(getString(R.string.TextGramScanDocument));
        scanButton.setOnClickListener(v -> scanDocument());
        contentView.addView(scanButton, FragmentFloatingButton.createSubButtonLayoutParams());

        addButton = new FragmentFloatingButton(context, getResourceProvider());
        addButton.setImageResource(R.drawable.floating_pencil);
        addButton.setContentDescription(getString(R.string.TextGramNoteNew));
        addButton.setOnClickListener(v -> openNote(new Note()));
        contentView.addView(addButton, FragmentFloatingButton.createDefaultLayoutParams());

        contentView.addView(simpleActionBar);

        Bulletin.addDelegate(this, new Bulletin.Delegate() {
            @Override
            public void onBottomOffsetChange(float offset) {
                bulletinOffset = Math.max(0, offset - navigationBarHeight - getTabsOffset());
                updateButtonsPosition();
            }

            @Override
            public int getBottomOffset(int tag) {
                return navigationBarHeight + getTabsOffset();
            }
        });
        ViewCompat.setOnApplyWindowInsetsListener(fragmentView, this::onInsetsInternal);

        updateButtonsPosition();
        updateItems();
        return fragmentView;
    }

    private void createEmptyView(Context context) {
        emptyView = new LinearLayout(context);
        emptyView.setOrientation(LinearLayout.VERTICAL);
        emptyView.setGravity(Gravity.CENTER_HORIZONTAL);

        final ImageView imageView = new ImageView(context);
        imageView.setImageResource(R.drawable.textgram_notes_empty);
        ThemeBind.colorFilter(imageView, Theme.key_windowBackgroundWhiteBlueText2, getResourceProvider(), PorterDuff.Mode.SRC_IN);
        emptyView.addView(imageView, LayoutHelper.createLinear(72, 72, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 14));

        emptyTitleView = new TextView(context);
        emptyTitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        emptyTitleView.setTypeface(AndroidUtilities.bold());
        emptyTitleView.setGravity(Gravity.CENTER);
        ThemeBind.textColor(emptyTitleView, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        emptyView.addView(emptyTitleView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));

        emptyTextView = new TextView(context);
        emptyTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        emptyTextView.setGravity(Gravity.CENTER);
        emptyTextView.setLineSpacing(dp(2), 1f);
        ThemeBind.textColor(emptyTextView, Theme.key_windowBackgroundWhiteGrayText2, getResourceProvider());
        emptyView.addView(emptyTextView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 8, 0, 0));
    }

    @Override
    public void onNotesChanged() {
        updateItems();
    }

    private void setQuery(String newQuery) {
        if (!query.equals(newQuery)) {
            query = newQuery;
            updateItems();
        }
    }

    private void updateItems() {
        items = store.find(query);
        if (adapter == null || listView == null) {
            return;
        }
        adapter.notifyDataSetChanged();
        final boolean filtered = !query.trim().isEmpty();
        emptyTitleView.setText(getString(filtered ? R.string.NoResult : R.string.TextGramNotesEmpty));
        emptyTextView.setText(getString(R.string.TextGramNotesEmptyInfo));
        emptyTextView.setVisibility(filtered ? View.GONE : View.VISIBLE);
        emptyView.setVisibility(items.isEmpty() && store.isLoaded() ? View.VISIBLE : View.GONE);
        scrollingDown = false;
        updateButtonsVisible();
    }

    private void updateButtonsVisible() {
        final boolean visible = !searching && !scrollingDown;
        addButton.setButtonVisible(visible, true);
        scanButton.setButtonVisible(visible, true);
    }

    private void openNote(Note note) {
        presentFragment(new NoteEditActivity(note));
    }

    private void scanDocument() {
        DocScanner.start(getParentActivity(), (pdf, pages) -> openNote(store.createWithScan(pdf, pages)));
    }

    private void showNoteMenu(View view, Note note) {
        ItemOptions.makeOptions(this, view)
            .setScrimViewBackground(listView.getClipBackground(view))
            .add(note.pinned ? R.drawable.msg_unpin : R.drawable.msg_pin, getString(note.pinned ? R.string.UnpinFromTop : R.string.PinToTop), () -> {
                note.pinned = !note.pinned;
                store.save(note, false);
            })
            .add(R.drawable.msg_forward, getString(R.string.TextGramNoteSend), () -> NoteSender.send(this, note))
            .addIf(!note.getShareText().isEmpty(), R.drawable.msg_openin, getString(R.string.TextGramKeepSend), () -> KeepUi.send(this, note))
            .addIf(!note.getShareText().isEmpty(), R.drawable.msg_copy, getString(R.string.Copy), () -> copy(this, note))
            .add(R.drawable.msg_delete, getString(R.string.Delete), true, () -> confirmDelete(this, note, null))
            .show();
    }

    static void copy(BaseFragment fragment, Note note) {
        final String text = note.getShareText();
        if (!text.isEmpty() && AndroidUtilities.addToClipboard(text)) {
            BulletinFactory.of(fragment).createCopyBulletin(getString(R.string.TextCopied)).show();
        }
    }

    static void confirmDelete(BaseFragment fragment, Note note, @Nullable Runnable onDeleted) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        fragment.showDialog(new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider())
            .setTitle(getString(R.string.TextGramNoteDeleteTitle))
            .setMessage(getString(note.scans.isEmpty() ? R.string.TextGramNoteDeleteText : R.string.TextGramNoteDeleteScansText))
            .setPositiveButton(getString(R.string.Delete), (dialog, which) -> {
                NotesStore.getInstance().delete(note);
                if (onDeleted != null) {
                    onDeleted.run();
                }
            })
            .setNegativeButton(getString(R.string.Cancel), null)
            .makeRed(AlertDialog.BUTTON_POSITIVE)
            .create());
    }

    /* Márgenes del sistema y de la barra de pestañas */

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    public boolean drawEdgeNavigationBar() {
        return false; // debajo está la barra de pestañas, que pinta su propio fondo
    }

    @Override
    public void onInsets(int left, int top, int right, int bottom) {
        navigationBarHeight = bottom;
        updateListPadding();
        updateButtonsPosition();
    }

    private static int getTabsOffset() {
        return dp(DialogsActivity.MAIN_TABS_HEIGHT + DialogsActivity.MAIN_TABS_MARGIN);
    }

    private void updateListPadding() {
        if (listView != null) {
            BaseFragmentSimpleGlass.setListViewParams(listView, mSystemInsets.top, mSystemInsets.bottom, ActionBar.getCurrentActionBarHeight(), dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
        }
    }

    private void updateButtonsPosition() {
        if (addButton == null || scanButton == null) {
            return;
        }
        final float y = -navigationBarHeight - getTabsOffset() - bulletinOffset;
        addButton.setTranslationY(y);
        scanButton.setTranslationY(y - dp(FragmentFloatingButton.SIZE + 12));
    }

    /* Pestaña */

    @Override
    public boolean canParentTabsSlide(MotionEvent ev, boolean forward) {
        return true;
    }

    @Override
    public void onParentScrollToTop() {
        if (listView != null) {
            listView.smoothScrollToPosition(0);
        }
    }

    @Nullable
    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    @Override
    public GlassSourceRenderNode getGlassSource() {
        return getBaseSimpleGlass().getGlassSource();
    }

    @Override
    public GlassSourceRenderNode getFrostedGlassSource() {
        return getBaseSimpleGlass().getFrostedGlassSource();
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {

        private final Context context;

        ListAdapter(Context context) {
            this.context = context;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true;
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            final NoteCell cell = new NoteCell(context, getResourceProvider());
            cell.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(cell);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            ((NoteCell) holder.itemView).setNote(items.get(position), position != items.size() - 1);
        }
    }
}
