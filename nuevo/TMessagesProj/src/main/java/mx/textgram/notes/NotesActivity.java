/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.graphics.PorterDuff;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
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
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.FragmentFloatingButton;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.utils.glass.source.GlassSourceRenderNode;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import mx.textgram.TextGram;
import mx.textgram.cloud.Cloud;
import mx.textgram.cloud.CloudActivity;
import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;
import mx.textgram.premium.PremiumActivity;
import mx.textgram.scan.DocScanner;
import mx.textgram.scan.ScanText;
import mx.textgram.tasks.Task;
import mx.textgram.tasks.TaskActions;
import mx.textgram.tasks.TaskCell;
import mx.textgram.tasks.TaskEditActivity;
import mx.textgram.tasks.TasksStore;

/** La zona de notas: una de las pestañas principales de la app. Arriba se elige qué se ve: las notas, las tareas o los documentos. */
public class NotesActivity extends BaseFragment implements MainTabsActivity.TabFragmentDelegate, NotesStore.Listener, TasksStore.Listener {

    private static final int MENU_SEARCH = 1;
    private static final int MENU_OTHER = 2;
    private static final int MENU_BACKUP = 3;
    private static final int MENU_RESTORE = 4;
    private static final int MENU_KEEP = 5;
    private static final int MENU_CLOUD = 6;
    private static final int MENU_LABELS = 7;
    private static final int MENU_SORT = 8;

    private static final int ITEM_SHOW_DONE = 1;
    private static final int ITEM_DELETE_DONE = 2;

    private enum Section {
        NOTES(R.string.TextGramNotes, R.string.TextGramNotesSearch, R.drawable.textgram_notes_empty, R.string.TextGramNotesEmpty, R.string.TextGramNotesEmptyInfo),
        TASKS(R.string.TextGramTasks, R.string.TextGramTasksSearch, R.drawable.textgram_tasks_empty, R.string.TextGramTasksEmpty, R.string.TextGramTasksEmptyInfo),
        DOCUMENTS(R.string.TextGramTabDocuments, R.string.TextGramDocumentsSearch, R.drawable.textgram_documents_empty, R.string.TextGramDocumentsEmpty, R.string.TextGramDocumentsEmptyInfo);

        final int name;
        final int search;
        final int emptyIcon;
        final int emptyTitle;
        final int emptyText;

        Section(int name, int search, int emptyIcon, int emptyTitle, int emptyText) {
            this.name = name;
            this.search = search;
            this.emptyIcon = emptyIcon;
            this.emptyTitle = emptyTitle;
            this.emptyText = emptyText;
        }
    }

    /** En el orden de Task.Group. */
    private static final int[] TASK_GROUPS = {R.string.TextGramTasksLate, R.string.TextGramTasksToday, R.string.TextGramTasksTomorrow, R.string.TextGramTasksLater, R.string.TextGramTasksNoDate, R.string.TextGramTasksDone};

    /** Lo que se pidió ver desde otra pantalla. */
    private static Section requested;

    /** El chat desde el que se abrió, encima de él; null si es la pestaña. */
    @Nullable
    private final NotesChat chat;

    private final NotesStore store = NotesStore.getInstance();
    private final TasksStore tasks = TasksStore.getInstance();

    private Section section = Section.NOTES;
    /** La etiqueta de lo que se ve, {@link NotesHeader#ARCHIVED} o null si se ve todo. */
    private String filter;
    private boolean showDone;
    private String query = "";
    /** Cuántas notas, tareas o documentos hay en la lista. */
    private int count;

    private UniversalRecyclerView listView;
    private NotesHeader header;
    private ActionBarMenuItem searchItem;
    private ActionBarMenuItem otherItem;
    private LinearLayout emptyView;
    private ImageView emptyImageView;
    private TextView emptyTitleView;
    private TextView emptyTextView;
    private TextView emptyButton;
    private FragmentFloatingButton addButton;
    private FragmentFloatingButton scanButton;

    private boolean searching;
    private boolean scrollingDown;
    private int navigationBarHeight;
    private float bulletinOffset;

    public NotesActivity() {
        this(null);
    }

    NotesActivity(@Nullable NotesChat chat) {
        super();
        this.chat = chat;
    }

    boolean isFor(NotesChat other) {
        return chat == other;
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        store.addListener(this);
        tasks.addListener(this);
        tasks.whenLoaded(this::updateItems); // sin Premium, su lista solo está si hay alguna
        LabelsStore.getInstance().whenLoaded(this::updateItems);
        DocumentsStore.getInstance().whenLoaded(this::updateItems);
        NotesBackupUi.deleteSent();
        return true;
    }

    @Override
    public void onFragmentDestroy() {
        store.removeListener(this);
        tasks.removeListener(this);
        super.onFragmentDestroy();
    }

    /** Desde otra pantalla: muestra la pestaña de las notas, ya en las tareas. */
    public static void openTasks(BaseFragment from) {
        open(from, Section.TASKS);
    }

    /** Desde otra pantalla: muestra la pestaña de las notas, ya en los documentos. */
    public static void openDocuments(BaseFragment from) {
        open(from, Section.DOCUMENTS);
    }

    private static void open(BaseFragment from, Section section) {
        requested = section; // antes de regresar, porque la pestaña puede aparecer en ese momento
        if (!MainTabsActivity.openTab(from, false)) {
            requested = null;
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (requested != null && chat == null) {
            filter = null;
            setSection(requested);
            requested = null;
        } else {
            updateItems(); // «hoy» y «atrasadas» cambian con la hora
        }
        NotesDatabase.retry();
        Cloud.onNotesOpened();
    }

    @Override
    public void onPause() {
        super.onPause();
        Cloud.onNotesClosed();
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
        if (chat != null) {
            simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
            simpleActionBar.setSubtitle(formatString(R.string.TextGramChatFor, chat.getName()));
        }
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                onMenuClick(id);
            }
        });
        final SimpleActionBarMenu menu = simpleActionBar.createMenu();
        searchItem = menu.addItem(MENU_SEARCH, R.drawable.outline_header_search);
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

        otherItem = menu.addItem(MENU_OTHER, R.drawable.ic_ab_other);
        otherItem.setContentDescription(getString(R.string.AccDescrMoreOptions));
        if (chat == null) { // desde un chat solo se busca una nota: lo del respaldo está en la pestaña
            otherItem.addSubItem(MENU_CLOUD, R.drawable.textgram_cloud, getString(Cloud.isOpen() ? R.string.TextGramCloud : R.string.TextGramCloudRecover));
            otherItem.addSubItem(MENU_BACKUP, R.drawable.msg_archive, getString(R.string.TextGramBackupCreate));
            otherItem.addSubItem(MENU_RESTORE, R.drawable.msg_unarchive, getString(R.string.TextGramBackupRestore));
            otherItem.addSubItem(MENU_KEEP, R.drawable.msg_download, getString(R.string.TextGramKeepImport));
        }
        if (LabelsUi.isOpen()) {
            otherItem.addSubItem(MENU_LABELS, R.drawable.menu_tag_rename, getString(R.string.TextGramLabels));
            otherItem.addSubItem(MENU_SORT, R.drawable.textgram_sort, getString(R.string.TextGramSort));
        } else if (chat != null) {
            otherItem.setVisibility(View.GONE);
        }

        final FrameLayout contentView = new FrameLayout(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                updateListPadding();
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
        };
        fragmentView = contentView;

        header = new NotesHeader(context, getResourceProvider());
        listView = new UniversalRecyclerView(this, this::fillItems, this::onClick, this::onLongClick);
        listView.setCaptureSectionsDecoratorAllowed(true);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        listView.setClipToPadding(false);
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
        scanButton.setOnClickListener(this::chooseScan);
        contentView.addView(scanButton, FragmentFloatingButton.createSubButtonLayoutParams());

        addButton = new FragmentFloatingButton(context, getResourceProvider());
        addButton.setOnClickListener(v -> {
            if (section == Section.DOCUMENTS) {
                chooseScan(v);
            } else if (section == Section.TASKS) {
                if (FeatureGate.isOpen(PlanCatalog.Feature.TASKS)) {
                    presentFragment(new TaskEditActivity(createTask()));
                } else {
                    PremiumActivity.explainClosed(this, R.string.TextGramPlanClosedTasks);
                }
            } else {
                openNote(createNote());
            }
        });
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
        setSection(section);
        return fragmentView;
    }

    private void createEmptyView(Context context) {
        emptyView = new LinearLayout(context);
        emptyView.setOrientation(LinearLayout.VERTICAL);
        emptyView.setGravity(Gravity.CENTER_HORIZONTAL);

        emptyImageView = new ImageView(context);
        ThemeBind.colorFilter(emptyImageView, Theme.key_windowBackgroundWhiteBlueText2, getResourceProvider(), PorterDuff.Mode.SRC_IN);
        emptyView.addView(emptyImageView, LayoutHelper.createLinear(72, 72, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 14));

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

        // en un teléfono nuevo es lo primero que se busca
        emptyButton = new TextView(context);
        emptyButton.setText(getString(R.string.TextGramCloudRecover));
        emptyButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        emptyButton.setTypeface(AndroidUtilities.bold());
        emptyButton.setGravity(Gravity.CENTER);
        emptyButton.setPadding(dp(16), 0, dp(16), 0);
        emptyButton.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(20), 0, getThemedColor(Theme.key_listSelector)));
        ThemeBind.textColor(emptyButton, Theme.key_windowBackgroundWhiteBlueText2, getResourceProvider());
        emptyButton.setOnClickListener(v -> presentFragment(new CloudActivity()));
        emptyView.addView(emptyButton, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 40, Gravity.CENTER_HORIZONTAL, 0, 10, 0, 0));
    }

    private void onMenuClick(int id) {
        if (id == -1) {
            finishFragment();
        } else if (id == MENU_BACKUP) {
            NotesBackupUi.create(this);
        } else if (id == MENU_RESTORE) {
            NotesBackupUi.chooseFile(this);
        } else if (id == MENU_KEEP) {
            KeepUi.showImport(this);
        } else if (id == MENU_CLOUD) {
            presentFragment(new CloudActivity());
        } else if (id == MENU_LABELS) {
            presentFragment(new LabelsActivity());
        } else if (id == MENU_SORT) {
            chooseSort();
        }
    }

    private void chooseSort() {
        final Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        final String[] names = {getString(R.string.TextGramSortUpdated), getString(R.string.TextGramSortCreated), getString(R.string.TextGramSortTitle)};
        showDialog(AlertsCreator.createSingleChoiceDialog(activity, names, getString(R.string.TextGramSort), NotesStore.getSort().ordinal(), (dialog, which) -> store.setSort(Note.Sort.values()[which])));
    }

    /* Lo que se ve */

    /** Quien dejó de tener Premium sigue viendo las tareas que ya tenía. */
    private ArrayList<Section> getSections() {
        final ArrayList<Section> result = new ArrayList<>();
        result.add(Section.NOTES);
        if (FeatureGate.isOpen(PlanCatalog.Feature.TASKS) || !tasks.all().isEmpty()) {
            result.add(Section.TASKS);
        }
        if (FeatureGate.isOpen(PlanCatalog.Feature.DOCUMENT_TEXT)) {
            result.add(Section.DOCUMENTS);
        }
        return result;
    }

    private void setSection(Section newSection) {
        section = getSections().contains(newSection) ? newSection : Section.NOTES;
        searchItem.setSearchFieldHint(getString(section.search));
        otherItem.setSubItemShown(MENU_SORT, section != Section.TASKS); // las tareas van por fecha
        addButton.setImageResource(section == Section.TASKS ? R.drawable.textgram_add : section == Section.DOCUMENTS ? R.drawable.textgram_scan : R.drawable.floating_pencil);
        addButton.setContentDescription(getString(section == Section.TASKS ? R.string.TextGramTaskNew : section == Section.DOCUMENTS ? R.string.TextGramScanDocument : R.string.TextGramNoteNew));
        updateItems();
        listView.scrollToPosition(0);
    }

    private void setFilter(String newFilter) {
        filter = newFilter;
        updateItems();
        listView.scrollToPosition(0);
    }

    /** La etiqueta elegida, si es una. */
    private String getLabel() {
        return NotesHeader.ARCHIVED.equals(filter) ? null : filter;
    }

    private boolean isArchive() {
        return NotesHeader.ARCHIVED.equals(filter);
    }

    private void updateHeader() {
        final ArrayList<Section> all = getSections();
        final String[] names = new String[all.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = getString(all.get(i).name);
        }
        header.setSections(names, all.indexOf(section), index -> setSection(all.get(index)));

        final LabelsStore labels = LabelsStore.getInstance();
        final boolean archived = section != Section.TASKS && store.hasArchived();
        if (isArchive() ? !archived : filter != null && labels.isLoaded() && labels.get(filter) == null) {
            filter = null; // se borró, o ya no queda nada archivado
        }
        header.setFilters(labels.getAll(), archived, filter, this::setFilter);
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        updateHeader();
        if (!header.isEmpty()) {
            items.add(UItem.asCustomShadow(header));
        }
        if (section == Section.TASKS) {
            fillTasks(items);
        } else if (section == Section.DOCUMENTS) {
            final ArrayList<DocumentCell.Item> found = store.findDocuments(query, getLabel(), isArchive());
            for (DocumentCell.Item document : found) {
                items.add(DocumentCell.Factory.of(document, v -> presentFragment(new DocumentTextActivity(document.note, document.scan.fileName, query))));
            }
            count = found.size();
        } else {
            final ArrayList<Note> found = store.find(query, getLabel(), isArchive());
            count = found.size();
            if (chat != null) {
                fillFromChat(items, found);
            }
            boolean archive = isArchive();
            for (Note note : found) {
                if (note.archived != archive) { // al buscar, las archivadas van después de las demás
                    archive = note.archived;
                    items.add(UItem.asShadow(null));
                    items.add(UItem.asHeader(getString(archive ? R.string.TextGramNotesArchived : R.string.TextGramNotes)));
                }
                items.add(NoteCell.Factory.of(note, query));
            }
        }
    }

    /** Las que se guardaron de este chat van primero, y se quitan de las demás. */
    private void fillFromChat(ArrayList<UItem> items, ArrayList<Note> found) {
        final ArrayList<Note> here = new ArrayList<>();
        for (Note note : found) {
            if (chat.isOrigin(note)) {
                here.add(note);
            }
        }
        if (here.isEmpty()) {
            return;
        }
        found.removeAll(here);
        items.add(UItem.asHeader(getString(R.string.TextGramChatNotesHere)));
        for (Note note : here) {
            items.add(NoteCell.Factory.of(note, query));
        }
        if (!found.isEmpty()) {
            items.add(UItem.asShadow(null));
            if (found.get(0).archived == isArchive()) { // si no, sigue el encabezado de las archivadas
                items.add(UItem.asHeader(getString(R.string.TextGramChatNotesOthers)));
            }
        }
    }

    private void fillTasks(ArrayList<UItem> items) {
        final ArrayList<Task> found = tasks.find(query, getLabel());
        final boolean all = Note.words(query).length > 0;
        final long now = System.currentTimeMillis();
        int done = 0;
        for (Task task : found) {
            done += task.done > 0 ? 1 : 0;
        }
        Task.Group last = null;
        for (Task task : found) {
            final Task.Group group = task.getGroup(now);
            if (group != last) {
                if (last != null) {
                    items.add(UItem.asShadow(null));
                }
                last = group;
                if (group == Task.Group.DONE && !all) { // las hechas van al final y guardadas: serán cada vez más
                    items.add(UItem.asButton(ITEM_SHOW_DONE, R.drawable.textgram_task, getString(showDone ? R.string.TextGramTasksDoneHide : R.string.TextGramTasksDoneShow), String.valueOf(done)));
                } else {
                    items.add(UItem.asHeader(getString(TASK_GROUPS[group.ordinal()])));
                }
            }
            if (group == Task.Group.DONE && !all && !showDone) {
                break;
            }
            items.add(TaskCell.Factory.of(task));
        }
        if (done > 0 && showDone && !all) {
            items.add(UItem.asButton(ITEM_DELETE_DONE, R.drawable.msg_delete, getString(R.string.TextGramTasksDoneDelete)).red());
        }
        if (last != null) {
            items.add(UItem.asShadow(null));
        }
        count = found.size();
    }

    @Override
    public void onNotesChanged() {
        updateItems();
    }

    @Override
    public void onTasksChanged() {
        updateItems(section == Section.TASKS); // en las demás, por si aparece su lista
    }

    private void setQuery(String newQuery) {
        if (!query.equals(newQuery)) {
            query = newQuery;
            updateItems();
        }
    }

    private void updateItems() {
        updateItems(false);
    }

    private void updateItems(boolean animated) {
        if (listView == null) {
            return;
        }
        if (!getSections().contains(section)) { // sin Premium, se borró la última tarea
            setSection(Section.NOTES);
            return;
        }
        listView.adapter.update(animated);
        final boolean searched = Note.words(query).length > 0;
        final boolean plain = !searched && filter == null;
        emptyImageView.setImageResource(section.emptyIcon);
        emptyTitleView.setText(getString(plain ? section.emptyTitle : R.string.NoResult));
        final boolean cloud = Cloud.isOpen() && Cloud.isConnected();
        emptyTextView.setText(section == Section.NOTES && cloud ? getString(R.string.TextGramNotesEmptyCloud) : searched || filter == null ? getString(section.emptyText) : formatString(R.string.TextGramLabelNothing, filter));
        emptyTextView.setVisibility(searched ? View.GONE : View.VISIBLE);
        emptyButton.setVisibility(plain && section == Section.NOTES && Cloud.isOpen() && !Cloud.isConnected() ? View.VISIBLE : View.GONE);
        emptyView.setVisibility(count == 0 && (section == Section.TASKS ? tasks.isLoaded() : store.isLoaded()) ? View.VISIBLE : View.GONE);
        scrollingDown = false;
        updateButtonsVisible();
    }

    private void updateButtonsVisible() {
        final boolean visible = !searching && !scrollingDown;
        addButton.setButtonVisible(visible, true);
        scanButton.setButtonVisible(visible && section == Section.NOTES, true);
    }

    /* Lo que se hace */

    private void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ITEM_SHOW_DONE) {
            showDone = !showDone;
            updateItems(true);
        } else if (item.id == ITEM_DELETE_DONE) {
            TaskActions.confirmDeleteDone(this);
        } else if (item.object instanceof Note) {
            final Note note = (Note) item.object;
            final ItemOptions options = chat == null ? null : createOptions(view);
            if (options != null && chat.addOptions(this, options, note)) {
                options.add(R.drawable.textgram_tab_notes_outline, getString(R.string.Open), () -> openNote(note)).show();
            } else {
                openNote(note);
            }
        } else if (item.object instanceof Task) {
            if (((TaskCell) view).isOnCheckBox(x)) {
                TaskActions.toggle(this, (Task) item.object);
            } else {
                presentFragment(new TaskEditActivity((Task) item.object));
            }
        } else if (item.object instanceof DocumentCell.Item) {
            final DocumentCell.Item document = (DocumentCell.Item) item.object;
            final ItemOptions options = chat == null ? null : createOptions(view);
            if (options != null && chat.addOptions(this, options, document.scan)) {
                options.add(R.drawable.textgram_document, getString(R.string.Open), () -> openDocument(document)).show();
            } else {
                openDocument(document);
            }
        }
    }

    private ItemOptions createOptions(View view) {
        return ItemOptions.makeOptions(this, view).setScrimViewBackground(listView.getClipBackground(view));
    }

    private boolean onLongClick(UItem item, View view, int position, float x, float y) {
        final ItemOptions options = createOptions(view);
        if (item.object instanceof Note) {
            if (chat != null && chat.addOptions(this, options, (Note) item.object)) {
                options.addGap();
            }
            addNoteOptions(options, (Note) item.object);
        } else if (item.object instanceof Task) {
            TaskActions.addOptions(this, options, (Task) item.object);
        } else if (item.object instanceof DocumentCell.Item) {
            final DocumentCell.Item document = (DocumentCell.Item) item.object;
            DocumentUi.addOptions(this, options, document.note, document.scan, query, false, chat);
        } else {
            return false;
        }
        options.show();
        return true;
    }

    /** Con la etiqueta que se está viendo, para que quede a la vista. Si el plan no deja ponerla, se ven todas. */
    private Note createNote() {
        final Note note = new Note();
        if (getLabel() != null) {
            if (LabelsUi.isOpen()) {
                note.setLabel(getLabel(), true);
            } else {
                setFilter(null);
            }
        }
        return note;
    }

    private Task createTask() {
        final Task task = new Task();
        if (getLabel() != null) {
            task.setLabel(getLabel(), true);
        }
        return task;
    }

    private void openNote(Note note) {
        presentFragment(new NoteEditActivity(note, chat));
    }

    private void chooseScan(View button) {
        ScanText.choose(this, button,
            () -> DocScanner.start(getParentActivity(), (pdf, pages) -> openNote(createWithScan(createNote(), pdf, pages, null))),
            () -> ScanText.start(getParentActivity(), (pdf, pages, text) -> openNote(createWithScan(createNote(), pdf, pages, text))));
    }

    /** Desde cualquier pantalla: escanea una hoja y deja su texto en una nota nueva. */
    public static void scanText(BaseFragment fragment) {
        ScanText.start(fragment.getParentActivity(), (pdf, pages, text) -> fragment.presentFragment(new NoteEditActivity(createWithScan(new Note(), pdf, pages, text))));
    }

    /** @param text lo que dice la hoja, si se pidió: queda escrito en la nota, además del PDF */
    private static Note createWithScan(Note note, File pdf, int pages, @Nullable String text) {
        note.scans.add(new Note.Scan(pdf.getName(), pages));
        note.setContent("", text);
        NotesStore.getInstance().save(note, true);
        return note;
    }

    /** Si se encontró por lo que dice, se abre el texto en ese lugar: el lector de PDF no sabe llegar ahí. */
    private void openDocument(DocumentCell.Item item) {
        final String text = DocumentsStore.getInstance().get(item.scan.fileName);
        for (String word : Note.words(query)) {
            if (text != null && text.contains(word)) {
                presentFragment(new DocumentTextActivity(item.note, item.scan.fileName, query));
                return;
            }
        }
        DocumentUi.open(this, item.scan);
    }

    private void addNoteOptions(ItemOptions options, Note note) {
        final boolean labels = LabelsUi.isOpen();
        final boolean text = !note.getShareText().isEmpty();
        options
            .add(note.pinned ? R.drawable.msg_unpin : R.drawable.msg_pin, getString(note.pinned ? R.string.UnpinFromTop : R.string.PinToTop), () -> {
                note.pinned = !note.pinned;
                store.save(note, false);
            })
            .addIf(labels, R.drawable.menu_tag_edit, getString(R.string.TextGramLabels), () -> LabelsUi.choose(this, note.labels, (name, on) -> {
                if (note.setLabel(name, on)) {
                    store.save(note, false);
                }
            }))
            .addIf(labels || note.archived, note.archived ? R.drawable.msg_unarchive : R.drawable.msg_archive, getString(note.archived ? R.string.TextGramNoteUnarchive : R.string.TextGramNoteArchive), () -> archive(this, note))
            .add(R.drawable.msg_forward, getString(R.string.TextGramNoteSend), () -> NoteSender.send(this, note))
            .addIf(text, R.drawable.msg_openin, getString(R.string.TextGramKeepSend), () -> KeepUi.send(this, note))
            .addIf(text, R.drawable.msg_copy, getString(R.string.Copy), () -> copy(this, note))
            .add(R.drawable.msg_delete, getString(R.string.Delete), true, () -> confirmDelete(this, note, null));
    }

    /** La archiva o la regresa, y deja arrepentirse. */
    static void archive(BaseFragment fragment, Note note) {
        note.archived = !note.archived;
        NotesStore.getInstance().save(note, false);
        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, getString(note.archived ? R.string.TextGramNoteArchived : R.string.TextGramNoteUnarchived), getString(R.string.TextGramUndo), Bulletin.DURATION_PROLONG, () -> {
            note.archived = !note.archived;
            NotesStore.getInstance().save(note, false);
        }).show();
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
        return chat != null; // debajo de la pestaña está la barra de pestañas, que pinta su propio fondo
    }

    @Override
    public void onInsets(int left, int top, int right, int bottom) {
        navigationBarHeight = bottom;
        updateListPadding();
        updateButtonsPosition();
    }

    private int getTabsOffset() {
        return chat != null ? 0 : dp(DialogsActivity.MAIN_TABS_HEIGHT + DialogsActivity.MAIN_TABS_MARGIN);
    }

    private void updateListPadding() {
        if (listView != null) {
            final int bottom = chat != null ? FragmentFloatingButton.SIZE + 28 : DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS; // que el botón no tape la última
            TextGram.setListMargins(listView, mSystemInsets.top, mSystemInsets.bottom, ActionBar.getCurrentActionBarHeight(), dp(bottom));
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
        return header == null || !header.canScroll(listView, ev.getX(), ev.getY());
    }

    @Override
    public boolean isSwipeBackEnabled(MotionEvent ev) {
        return ev == null || canParentTabsSlide(ev, false); // que recorrer las etiquetas no cierre la pantalla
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
}
