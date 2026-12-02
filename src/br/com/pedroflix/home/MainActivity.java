package br.com.pedroflix.home;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PedroTv home, laid out like tvOS: a Top Shelf that shows the focused top-row app, then one
 * continuous grid of app icons. Moving down scrolls the page over the shelf on a spring; Back
 * returns to the top. Holding OK on an icon makes it wiggle so it can be moved with the arrows.
 *
 * Screen and focus owner only: catalogue, preferences, controls and document IO live elsewhere.
 */
public final class MainActivity extends Activity {
    static final String EXTRA_OPEN_QUICK_SETTINGS = "br.com.pedroflix.home.OPEN_QUICK_SETTINGS";

    // Geometry in the 1920 x 1080 design space.
    private static final int TILE_W = 308, TILE_H = 185, GAP = 48, LEFT = 94;
    private static final int ROW0_TOP = 652, PITCH = 282, FOCUS_LINE = 420;

    final Handler main = new Handler(Looper.getMainLooper());
    LauncherPreferences prefs;
    TvDesign design;
    AppRepository repository;
    LauncherControls controls;
    List<AppRepository.Entry> entries = Collections.emptyList();
    boolean closed;

    private FrameLayout root, stage, grid;
    private Backdrop backdrop;
    private TextView shelfTitle, shelfDetail, banner;
    private final Map<String, Cell> cells = new HashMap<>();
    private final List<Cell> ordered = new ArrayList<>();
    private Spring page, bannerSpring;
    private String focusedId = "", heroId = "", movingId = null;
    private boolean resumed, dirty = true, loading;
    private Runnable pendingHero, hideBanner;
    private int screenWidthDp;
    private final KeyRouter router = new KeyRouter();
    AppContent content;
    RemoteImages images;
    private TopShelf topShelf;
    private AppContent.Program heroProgram;
    private static final int EPG_REQUEST = 301;

    private final BroadcastReceiver packageChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent.getData() != null) repository.forget(intent.getData().getSchemeSpecificPart());
            dirty = true; if (resumed) loadApps();
        }
    };

    /** One grid position: the focusable icon plus the label that appears under it on focus. */
    private final class Cell {
        final FrameLayout frame = new FrameLayout(MainActivity.this);
        final AppTile tile;
        final TextView label;
        AppRepository.Entry entry;
        int index;
        Spring x, y;
        Cell(AppRepository.Entry entry) {
            this.entry = entry;
            frame.setClipChildren(false); frame.setClipToPadding(false);
            tile = new AppTile(MainActivity.this, design.px(TvDesign.TILE_RADIUS));
            tile.setId(View.generateViewId());
            frame.addView(tile, new FrameLayout.LayoutParams(design.px(TILE_W), design.px(TILE_H)));
            label = design.text(entry.label, 23, 500);
            label.setGravity(Gravity.CENTER); label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END); label.setAlpha(0);
            label.setShadowLayer(design.px(8), 0, design.px(2), 0x99000000);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(design.px(TILE_W + 40), design.px(36));
            lp.leftMargin = -design.px(20); lp.topMargin = design.px(TILE_H + 22);
            frame.addView(label, lp);
            bind(entry);
            tile.listener((view, focused, progress) -> {
                label.setAlpha(Math.max(0, Math.min(1, progress)));
                label.setTranslationY(progress * design.px(6));
            });
            tile.setOnFocusChangeListener((v, focused) -> { if (focused) focused(this); });
            tile.setOnClickListener(v -> { if (movingId == null) launch(this.entry); });
            tile.setOnLongClickListener(v -> { startMove(this, true); return true; });
            tile.setOnKeyListener((v, code, event) -> {
                if ((code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) && movingId == null) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) tile.press(true);
                    else if (event.getAction() == KeyEvent.ACTION_UP) tile.press(false);
                }
                return false;
            });
        }
        void bind(AppRepository.Entry next) {
            entry = next;
            tile.setContentDescription(next.label); label.setText(next.label);
            repository.art(next, false, (bitmap, bundled) -> { if (entry == next && bitmap != null) tile.art(bitmap); });
        }
    }

    // ---------------------------------------------------------------------------- lifecycle

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = new LauncherPreferences(this); design = new TvDesign(this, prefs);
        repository = new AppRepository(this); repository.tileSize(design.px(TILE_W), design.px(TILE_H));
        controls = new LauncherControls(this);
        content = new AppContent(this); images = new RemoteImages(this);
        focusedId = saved != null ? saved.getString("focus", "") : prefs.text("focus", "");
        screenWidthDp = getResources().getConfiguration().screenWidthDp;
        applyConfig(getIntent());
        retireWidgetHost();
        buildShell();
        IntentFilter changes = new IntentFilter(); changes.addAction(Intent.ACTION_PACKAGE_ADDED);
        changes.addAction(Intent.ACTION_PACKAGE_REMOVED); changes.addAction(Intent.ACTION_PACKAGE_CHANGED);
        changes.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(packageChanges, changes, Context.RECEIVER_EXPORTED);
        else registerReceiver(packageChanges, changes);
        refreshAppearance();
        if (getIntent().getBooleanExtra(EXTRA_OPEN_QUICK_SETTINGS, false)) {
            getIntent().removeExtra(EXTRA_OPEN_QUICK_SETTINGS); main.post(controls::show);
        }
    }

    @Override protected void onStop() { prefs.setText("focus", focusedId); super.onStop(); }

    /** Instrumentation hook: as HOME, the system may relaunch this before a test can start it. */
    static java.lang.ref.WeakReference<MainActivity> resumedInstance = new java.lang.ref.WeakReference<>(null);

    @Override protected void onResume() {
        super.onResume(); resumed = true; resumedInstance = new java.lang.ref.WeakReference<>(this); immersive(); design.syncMotion();
        if (dirty) loadApps();
        else if (!controls.visible()) { restoreFocus(); reloadHero(); }
        refreshContent();
    }

    @Override protected void onPause() {
        resumed = false; endMove(false);
        if (pendingHero != null) main.removeCallbacks(pendingHero);
        super.onPause();
    }

    @Override protected void onDestroy() {
        closed = true; unregisterReceiver(packageChanges); controls.close(); repository.close();
        content.close(); images.close();
        router.cancel(); main.removeCallbacksAndMessages(null); super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle out) { out.putString("focus", focusedId); super.onSaveInstanceState(out); }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent); setIntent(intent); applyConfig(intent);
        if (intent.getBooleanExtra(EXTRA_OPEN_QUICK_SETTINGS, false)) {
            intent.removeExtra(EXTRA_OPEN_QUICK_SETTINGS); controls.toggle();
        } else { controls.dismiss(); endMove(false); goTop(); }
        if (dirty && resumed) loadApps();
    }

    @Override public void onWindowFocusChanged(boolean focus) { super.onWindowFocusChanged(focus); if (focus) immersive(); }

    /** 2.0 recreated the whole Activity on every declared config change (remote pairing included). */
    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        if (config.screenWidthDp != screenWidthDp) recreate();
    }

    /** RAM on a 1.9 GB TV: when an app covers the home, drop the big Top Shelf art. */
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            backdrop.art(null, 0); heroId = "";
            if (level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE) { repository.clearImages(); images.clear(); }
            else for (AppRepository.Entry entry : entries) repository.forgetHero(entry.id);
        }
    }

    @Override public void onBackPressed() {
        if (movingId != null) { endMove(true); return; }
        if (controls.visible()) { controls.dismiss(); return; }
        Cell owner = cells.get(focusedId);
        View focus = getCurrentFocus();
        // Back from a Top Shelf card returns to its app icon first, like tvOS.
        if (owner != null && focus instanceof AppTile && focus != owner.tile && focus.getParent() != owner.frame) {
            owner.tile.requestFocus(); return;
        }
        goTop();
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private void applyConfig(Intent intent) {
        String apps = intent.getStringExtra("apps");
        if (apps != null) { prefs.order(java.util.Arrays.asList(apps.replace("\"", "").split("[,\\s]+"))); dirty = true; }
    }

    /** 2.0 hosted an optional AppWidget; tvOS has none and the host kept listening. Release it once. */
    private void retireWidgetHost() {
        if (prefs.text("widgetHostRetired", "").equals("1")) return;
        try { new android.appwidget.AppWidgetHost(this, 1401).deleteHost(); } catch (RuntimeException ignored) { }
        prefs.setText("widgetHostRetired", "1");
    }

    // ---------------------------------------------------------------------------- shell

    private FrameLayout.LayoutParams at(int x, int y, int width, int height) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(width < 0 ? width : design.px(width), height < 0 ? height : design.px(height));
        p.leftMargin = Math.round(x * design.scale); p.topMargin = Math.round(y * design.scale); return p;
    }

    private void buildShell() {
        root = new FrameLayout(this); root.setBackgroundColor(0xFF000000);
        backdrop = new Backdrop(this);
        root.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        stage = new FrameLayout(this); stage.setClipChildren(false);
        root.addView(stage, new FrameLayout.LayoutParams(design.px(1920), design.px(1080), Gravity.CENTER));

        shelfTitle = design.text("", 76, 700); shelfTitle.setMaxLines(2);
        shelfTitle.setGravity(Gravity.BOTTOM | Gravity.LEFT);
        shelfTitle.setShadowLayer(design.px(24), 0, design.px(4), 0x80000000);
        stage.addView(shelfTitle, at(LEFT + 4, 330, 1100, 200));
        shelfDetail = design.text("", 24, 500); shelfDetail.setTextColor(TvDesign.SECONDARY);
        stage.addView(shelfDetail, at(LEFT + 8, 546, 1100, 40));

        TextClock clock = new TextClock(this); clock.setFormat12Hour("h:mm"); clock.setFormat24Hour("HH:mm");
        clock.setTextColor(TvDesign.LABEL); clock.setTypeface(TvDesign.font(500));
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, design.px(34)); clock.setLetterSpacing(TvDesign.tracking(34));
        clock.setGravity(Gravity.RIGHT); clock.setShadowLayer(design.px(10), 0, design.px(2), 0x80000000);
        stage.addView(clock, at(1920 - LEFT - 300, 52, 300, 50));

        topShelf = new TopShelf(this, design, images, new TopShelf.Host() {
            @Override public void open(AppContent.Program program) { openProgram(program); }
            @Override public void focusCard(AppContent.Program program) { programBackdrop(program); }
        }, LEFT);
        stage.addView(topShelf, at(0, 286, 1920, 340));

        grid = new FrameLayout(this); grid.setClipChildren(false); grid.setClipToPadding(false);
        stage.addView(grid, at(0, 0, 1920, 1080));
        page = new Spring(0, Spring.CALM, .44f, .5f, value -> {
            grid.setTranslationY(value);
            float progress = Math.max(0, Math.min(1, -value / design.px(PITCH + ROW0_TOP - FOCUS_LINE)));
            shelfTitle.setAlpha(1 - Math.min(1, progress * 1.8f)); shelfDetail.setAlpha(shelfTitle.getAlpha());
            topShelf.setAlpha(shelfTitle.getAlpha());
            backdrop.dim(progress);
        });

        banner = design.text("", 22, 600); banner.setGravity(Gravity.CENTER);
        banner.setPadding(design.px(30), design.px(16), design.px(30), design.px(16));
        banner.setBackground(design.material(32, true)); banner.setAlpha(0);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        stage.addView(banner, bp);
        bannerSpring = new Spring(0, Spring.CALM, .38f, .002f, value -> {
            banner.setTranslationY(-design.px(90) + value * design.px(130)); banner.setAlpha(value);
        });
        setContentView(root);
    }

    // ---------------------------------------------------------------------------- apps

    void loadApps() {
        if (closed || loading) { dirty = true; return; }
        dirty = false; loading = true;
        repository.refresh((result, error) -> {
            loading = false; entries = result;
            if (error != null) message(error);
            refreshApps();
            if (dirty && resumed) loadApps();
        });
    }

    /** Visible, arranged home order (apps + the Ajustes tile), inputs excluded. */
    List<String> arranged() {
        List<String> available = new ArrayList<>();
        for (AppRepository.Entry entry : entries) if (!entry.input()) available.add(entry.id);
        return LauncherPolicy.arrange(prefs.order(), available, prefs.hidden());
    }

    AppRepository.Entry entry(String id) {
        for (AppRepository.Entry entry : entries) if (entry.id.equals(id)) return entry;
        return null;
    }

    void refreshApps() {
        List<AppRepository.Entry> next = new ArrayList<>();
        for (String id : arranged()) { AppRepository.Entry entry = entry(id); if (entry != null) next.add(entry); }
        for (AppRepository.Entry entry : entries) if (entry.input() && !prefs.hidden().contains(entry.id)) next.add(entry);
        boolean first = ordered.isEmpty();
        Map<String, Cell> keep = new HashMap<>();
        ordered.clear();
        for (AppRepository.Entry entry : next) {
            Cell cell = cells.get(entry.id);
            if (cell == null) { cell = new Cell(entry); grid.addView(cell.frame); }
            else if (!cell.entry.label.equals(entry.label) || cell.entry != entry) cell.bind(entry);
            keep.put(entry.id, cell); ordered.add(cell);
        }
        for (Map.Entry<String, Cell> old : cells.entrySet()) if (!keep.containsKey(old.getKey())) grid.removeView(old.getValue().frame);
        cells.clear(); cells.putAll(keep);
        layoutCells(!first);
        wireFocus();
        if (!controls.visible() && movingId == null) restoreFocus();
    }

    private int slotX(int index) { return LEFT + LauncherPolicy.column(index) * (TILE_W + GAP); }
    private int slotY(int index) { return ROW0_TOP + LauncherPolicy.row(index) * PITCH; }

    /** Places every cell at its slot. When animating, cells glide from where they are now
     *  (FLIP): real layout jumps, a compensating translation springs back to zero, X and Y
     *  on independent springs. */
    private void layoutCells(boolean animate) {
        for (int i = 0; i < ordered.size(); i++) {
            Cell cell = ordered.get(i); cell.index = i;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) cell.frame.getLayoutParams();
            int left = Math.round(slotX(i) * design.scale), top = Math.round(slotY(i) * design.scale);
            boolean placed = lp != null && lp.width > 0;
            float visualX = placed ? lp.leftMargin + cell.frame.getTranslationX() : left;
            float visualY = placed ? lp.topMargin + cell.frame.getTranslationY() : top;
            if (lp == null || lp.width <= 0) lp = new FrameLayout.LayoutParams(design.px(TILE_W), design.px(TILE_H + 70));
            if (lp.leftMargin == left && lp.topMargin == top && placed) continue;
            lp.leftMargin = left; lp.topMargin = top; cell.frame.setLayoutParams(lp);
            if (!animate || !placed) { cell.frame.setTranslationX(0); cell.frame.setTranslationY(0); continue; }
            final FrameLayout frame = cell.frame;
            if (cell.x == null) cell.x = new Spring(0, Spring.CALM, .38f, .5f, frame::setTranslationX);
            if (cell.y == null) cell.y = new Spring(0, Spring.CALM, .38f, .5f, frame::setTranslationY);
            cell.x.snapTo(visualX - left); cell.y.snapTo(visualY - top);
            cell.x.animateTo(0); cell.y.animateTo(0);
        }
        // The focused/moving cell draws above its neighbours while it is lifted.
        int rows = ordered.isEmpty() ? 1 : LauncherPolicy.row(ordered.size() - 1) + 1;
        FrameLayout.LayoutParams clp = (FrameLayout.LayoutParams) grid.getLayoutParams();
        clp.height = design.px(ROW0_TOP + rows * PITCH + 200); grid.setLayoutParams(clp);
    }

    /** Explicit D-pad neighbours: rows have different lengths, so geometry alone is ambiguous. */
    private void wireFocus() {
        for (int i = 0; i < ordered.size(); i++) {
            AppTile tile = ordered.get(i).tile;
            tile.setNextFocusLeftId(i > 0 && LauncherPolicy.row(i - 1) == LauncherPolicy.row(i) ? ordered.get(i - 1).tile.getId() : tile.getId());
            tile.setNextFocusRightId(i + 1 < ordered.size() && LauncherPolicy.row(i + 1) == LauncherPolicy.row(i) ? ordered.get(i + 1).tile.getId() : tile.getId());
            int up = neighbour(i, -1), down = neighbour(i, 1);
            tile.setNextFocusUpId(up >= 0 ? ordered.get(up).tile.getId() : tile.getId());
            tile.setNextFocusDownId(down >= 0 ? ordered.get(down).tile.getId() : tile.getId());
        }
    }

    /** Index in the row above/below, same column (or the row's last item), -1 if none. */
    private int neighbour(int index, int direction) {
        int row = LauncherPolicy.row(index) + direction, column = LauncherPolicy.column(index);
        if (row < 0 || ordered.isEmpty() || row > LauncherPolicy.row(ordered.size() - 1)) return -1;
        int start = row == 0 ? 0 : LauncherPolicy.TOP_ROW + (row - 1) * LauncherPolicy.COLUMNS;
        int width = row == 0 ? LauncherPolicy.TOP_ROW : LauncherPolicy.COLUMNS;
        return Math.min(ordered.size() - 1, start + Math.min(column, width - 1));
    }

    private void focused(Cell cell) {
        focusedId = cell.entry.id;
        int row = LauncherPolicy.row(cell.index);
        page.animateTo(row == 0 ? 0 : -design.px(slotY(cell.index) - FOCUS_LINE));
        if (row == 0) {
            if (cell.entry.id.equals(topShelf.app())) { topShelf.rest(); programBackdrop(topShelf.first()); }
            hero(cell.entry);
        }
    }

    private void restoreFocus() {
        Cell target = cells.get(focusedId);
        if (target == null && !ordered.isEmpty()) target = ordered.get(0);
        if (target != null) { target.tile.requestFocus(); focused(target); }
    }

    private void goTop() {
        if (ordered.isEmpty()) return;
        Cell current = cells.get(focusedId);
        if (current != null && LauncherPolicy.row(current.index) == 0 && page.target() == 0) return;
        Cell first = ordered.get(Math.min(current != null ? LauncherPolicy.column(current.index) : 0, ordered.size() - 1));
        first.tile.requestFocus();
    }

    // ---------------------------------------------------------------------------- Top Shelf

    private void hero(AppRepository.Entry entry) {
        if (entry.id.equals(heroId)) return;
        heroId = entry.id;
        if (pendingHero != null) main.removeCallbacks(pendingHero);
        // Debounce: sweeping across the row should not decode art for every icon passed.
        pendingHero = () -> {
            AppContent.Shelf shelf = prefs.flag("appContent", true) && entry.kind == AppRepository.APP ? content.shelf(entry.id) : null;
            Cell cell = cells.get(entry.id);
            if (shelf != null && !shelf.programs.isEmpty() && cell != null) {
                // tvOS Top Shelf: the app's own content replaces the title and becomes the backdrop.
                shelfTitle.setText(""); shelfDetail.setText("");
                topShelf.show(entry.id, shelf, cell.tile.getId());
                cell.tile.setNextFocusUpId(topShelf.cardIdAbove(LauncherPolicy.column(cell.index)));
                programBackdrop(shelf.programs.get(0));
                return;
            }
            topShelf.hide(); heroProgram = null;
            if (cell != null) cell.tile.setNextFocusUpId(cell.tile.getId());
            askForContentOnce(entry);
            if (!prefs.flag("contextArt", true)) { shelf(entry, false); backdrop.art(null, design.duration(320)); return; }
            repository.art(entry, true, (bitmap, bundled) -> {
                if (!entry.id.equals(heroId) || closed) return;
                shelf(entry, bundled);
                backdrop.art(bitmap, design.duration(420));
            });
        };
        main.postDelayed(pendingHero, 120);
    }

    private void reloadHero() { String id = heroId; heroId = ""; AppRepository.Entry entry = entry(id); if (entry != null) hero(entry); }

    /** Large poster of a program as the backdrop (the card's own art, at screen size). */
    private void programBackdrop(AppContent.Program program) {
        if (program == null) return;
        heroProgram = program;
        images.load(program.poster, 960, 540, bitmap -> {
            if (program != heroProgram || closed) return;
            if (bitmap != null) { backdrop.art(bitmap, design.duration(380)); return; }
            // Poster unavailable: the app's own Top Shelf art (bundled or Aurora) instead.
            AppRepository.Entry owner = entry(program.app);
            if (owner != null) repository.art(owner, true, (art, bundled) -> {
                if (program == heroProgram && art != null && !closed) backdrop.art(art, design.duration(380));
            });
        });
    }

    private void openProgram(AppContent.Program program) {
        Intent intent = AppContent.intent(this, program);
        if (intent != null) safeStart(intent); else message("Conteúdo indisponível");
    }

    /** Reads what apps publish for the TV home; refreshes the shelf when something new arrives. */
    void refreshContent() {
        content.refresh(prefs.flag("appContent", true), state -> { if (!closed) reloadHero(); });
    }

    /**
     * Ask for the TV listings permission at the right moment: the first time the user rests on an
     * app in the top row, once. The answer is the user's; the Control Center can ask again.
     */
    private void askForContentOnce(AppRepository.Entry entry) {
        if (entry.kind != AppRepository.APP || !prefs.flag("appContent", true) || prefs.flag("epgAsked", false)) return;
        if (!content.needsPermission()) return;
        prefs.setFlag("epgAsked", true);
        requestContentPermission();
    }

    void requestContentPermission() {
        if (Build.VERSION.SDK_INT >= 23 && content.needsPermission())
            requestPermissions(new String[]{AppContent.READ_EPG}, EPG_REQUEST);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != EPG_REQUEST) return;
        content.forceRefresh(); refreshContent();
    }

    /** Bundled art already carries the app's logo, so the title would only duplicate it. */
    private void shelf(AppRepository.Entry entry, boolean bundledArt) {
        shelfTitle.setText(bundledArt ? "" : entry.label);
        shelfDetail.setText(bundledArt ? "" : entry.input() ? "Entrada da TV" :
                entry.kind == AppRepository.CONTROL ? "Central de Controle PedroTv" : "Segure OK para mover");
        shelfTitle.setTranslationY(design.px(10)); shelfTitle.animate().translationY(0).setDuration(design.duration(260))
                .setInterpolator(Backdrop.EASE).start();
    }

    // ---------------------------------------------------------------------------- edit mode

    private boolean heldStart;

    private void startMove(Cell cell, boolean fromHold) {
        if (cell.entry.input()) { message("Entradas HDMI ficam sempre no fim da tela"); return; }
        if (movingId != null) endMove(true);
        movingId = cell.entry.id;
        heldStart = fromHold;
        cell.tile.jiggle(true);
        message("Use as setas para mover “" + cell.entry.label + "” · OK conclui · Menu: opções", 4200);
    }

    private void endMove(boolean save) {
        if (movingId == null) return;
        Cell cell = cells.get(movingId);
        movingId = null;
        if (cell != null) cell.tile.jiggle(false);
        if (save) hideBanner();
    }

    private boolean moveKey(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        Cell cell = cells.get(movingId);
        if (cell == null) { movingId = null; return false; }
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN:
                if (down) move(cell, code);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                // The release of the hold that started edit mode must not end it. Let that UP reach
                // the tile so it clears its pressed state (a performed long press never clicks).
                if (!down && heldStart) { heldStart = false; return false; }
                if (!down) endMove(true);
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (!down) endMove(true);
                return true;
            case KeyEvent.KEYCODE_MENU: case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_INFO:
                if (!down) { AppRepository.Entry entry = cell.entry; endMove(true); controls.appMenu(entry); }
                return true;
            default:
                return true; // edit mode owns the remote until it ends
        }
    }

    private void move(Cell cell, int code) {
        List<String> order = arranged();
        int index = order.indexOf(cell.entry.id);
        if (index < 0) return;
        int delta;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) delta = -1;
        else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) delta = 1;
        else {
            int target = neighbour(index, code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
            if (target < 0 && code == KeyEvent.KEYCODE_DPAD_DOWN && index < order.size() - 1) target = order.size() - 1;
            delta = target < 0 ? 0 : Math.min(target, order.size() - 1) - index;
        }
        List<String> next = LauncherPolicy.move(order, cell.entry.id, delta);
        if (next.equals(order)) {
            cell.tile.refuse();
            if (cell.entry.id.equals(LauncherPolicy.STORE)) message("A Play Store fica sempre na fileira de cima", 2200);
            return;
        }
        prefs.order(next);
        refreshApps();
        cell.tile.requestFocus();
        focused(cell);
    }

    // ---------------------------------------------------------------------------- actions

    void launch(AppRepository.Entry entry) {
        if (entry.kind == AppRepository.CONTROL) { controls.show(); return; }
        controls.dismiss();
        if (entry.launch == null) return;
        safeStart(new Intent(entry.launch).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    void safeStart(Intent intent) {
        try { startActivity(intent); } catch (ActivityNotFoundException | SecurityException error) { report("Recurso indisponível nesta TV", error); }
    }

    /** Runs a Remote Studio / registry action from inside the launcher. */
    void run(String action) {
        if (KeyMap.CONTROL_CENTER.equals(action)) { controls.toggle(); return; }
        if (Actions.HOME.equals(action)) { controls.dismiss(); goTop(); return; }
        if (!Actions.run(this, action)) message("Ação indisponível: " + Actions.label(this, action));
    }

    void startMoveFromMenu(AppRepository.Entry entry) {
        Cell cell = cells.get(entry.id);
        if (cell == null) return;
        controls.dismiss(); cell.tile.requestFocus(); startMove(cell, false);
    }

    void moveToTop(AppRepository.Entry entry) {
        List<String> order = arranged();
        int index = order.indexOf(entry.id);
        if (index <= 0) return;
        List<String> next = LauncherPolicy.move(order, entry.id, -index);
        prefs.order(next); refreshApps();
    }

    void refreshAppearance() {
        design.syncMotion();
        String theme = prefs.backdrop();
        backdrop.theme(theme.equals("local") ? "graphite" : theme);
        if (theme.equals("local")) controls.loadWallpaper(); else backdrop.photo(null);
        heroId = ""; reloadHeroFor(focusedId);
    }

    private void reloadHeroFor(String id) {
        Cell cell = cells.get(id);
        if (cell != null && LauncherPolicy.row(cell.index) == 0) hero(cell.entry);
        else if (!ordered.isEmpty()) hero(ordered.get(0).entry);
    }

    void showWallpaper(Bitmap bitmap) { backdrop.photo(bitmap); }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data); controls.result(request, result, data);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (movingId != null && moveKey(event)) return true;
        if (mappedKey(event)) return true;
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_MENU || key == KeyEvent.KEYCODE_BUTTON_Y) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                Cell cell = cells.get(focusedId);
                if (cell != null && key == KeyEvent.KEYCODE_MENU && cell.tile.isFocused()) controls.appMenu(cell.entry);
                else controls.toggle();
            }
            return true;
        }
        if (key == KeyEvent.KEYCODE_ASSIST || key == KeyEvent.KEYCODE_VOICE_ASSIST || key == KeyEvent.KEYCODE_SEARCH) {
            if (event.getAction() == KeyEvent.ACTION_UP) safeStart(new Intent(Intent.ACTION_ASSIST));
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /** Remote Studio mappings for keys that reach the launcher (the bridge service handles the
     *  rest system-wide). Also used by the Control Center window. */
    boolean mappedKey(KeyEvent event) { return router.handle(event, prefs.keyMap(), this::run); }

    // ---------------------------------------------------------------------------- feedback

    void message(String text) { message(text, 2800); }

    /** Apple-style notification pill: drops in from the top, leaves the way it came. */
    void message(String text, int millis) {
        if (controls.visible()) { Toast.makeText(this, text, Toast.LENGTH_SHORT).show(); return; }
        banner.setText(text);
        FrameLayout.LayoutParams bp = (FrameLayout.LayoutParams) banner.getLayoutParams();
        bp.topMargin = 0; banner.setLayoutParams(bp);
        bannerSpring.animateTo(1);
        if (hideBanner != null) main.removeCallbacks(hideBanner);
        hideBanner = () -> bannerSpring.animateTo(0);
        main.postDelayed(hideBanner, millis);
    }

    private void hideBanner() { if (hideBanner != null) main.removeCallbacks(hideBanner); bannerSpring.animateTo(0); }

    void report(String text, Throwable error) { Log.w("PedroTv", text + ": " + error.getClass().getSimpleName()); message(text); }
}
