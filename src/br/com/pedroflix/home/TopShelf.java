package br.com.pedroflix.home;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * tvOS Top Shelf with app content: when a top-row app is focused and that app publishes rows for
 * the TV home (recommended videos, continue watching…), its items appear here as 16:9 cards.
 * Up from the app icon enters the shelf, Left/Right browse it, Down returns to the icon, OK plays.
 *
 * Cards reuse {@link AppTile}: the same lift, specular sheen and press response as the icons, so
 * things that look the same behave the same.
 */
final class TopShelf extends FrameLayout {
    interface Host {
        void open(AppContent.Program program);
        void focusCard(AppContent.Program program);
    }

    static final int CARD_W = 320, CARD_H = 180, CARD_GAP = 30, SHOWN = 5; // never name this VISIBLE: it would shadow View.VISIBLE
    private final TvDesign design;
    private final RemoteImages images;
    private final Host host;
    private final FrameLayout body, strip;
    private final TextView label, caption, detail;
    private final List<AppTile> cards = new ArrayList<>();
    private final Spring presence, scroll;
    private String app;
    private AppContent.Shelf shelf;
    private int left;

    TopShelf(Context context, TvDesign design, RemoteImages images, Host host, int left) {
        super(context);
        this.design = design; this.images = images; this.host = host; this.left = left;
        setClipChildren(false); setClipToPadding(false);
        body = new FrameLayout(context); body.setClipChildren(false); body.setClipToPadding(false);
        addView(body, new LayoutParams(-1, -1));
        label = design.text("", 24, 600); label.setTextColor(0xD9FFFFFF);
        label.setShadowLayer(design.px(10), 0, design.px(2), 0x80000000);
        body.addView(label, at(left + 4, 0, 1200, 34));
        strip = new FrameLayout(context); strip.setClipChildren(false); strip.setClipToPadding(false);
        body.addView(strip, at(0, 48, 4000, CARD_H + 20));
        caption = design.text("", 28, 600); caption.setSingleLine(true); caption.setEllipsize(TextUtils.TruncateAt.END);
        caption.setShadowLayer(design.px(12), 0, design.px(2), 0x99000000);
        body.addView(caption, at(left + 4, 48 + CARD_H + 30, 1500, 38));
        detail = design.text("", 20, 500); detail.setTextColor(TvDesign.SECONDARY); detail.setSingleLine(true);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        body.addView(detail, at(left + 4, 48 + CARD_H + 72, 1500, 30));
        presence = new Spring(0, Spring.CALM, .36f, .002f, value -> {
            body.setAlpha(value); body.setTranslationY((1 - value) * design.px(18));
        });
        scroll = new Spring(0, Spring.CALM, .42f, .5f, strip::setTranslationX);
        setVisibility(INVISIBLE);
    }

    private LayoutParams at(int x, int y, int w, int h) {
        LayoutParams p = new LayoutParams(design.px(w), design.px(h));
        p.leftMargin = Math.round(x * design.scale); p.topMargin = Math.round(y * design.scale);
        return p;
    }

    String app() { return app; }
    boolean showing() { return app != null && !cards.isEmpty(); }
    AppContent.Program first() { return shelf == null || shelf.programs.isEmpty() ? null : shelf.programs.get(0); }

    /** The card straight above a given icon column, for the icon's "up" neighbour. */
    int cardIdAbove(int column) {
        if (cards.isEmpty()) return View.NO_ID;
        return cards.get(Math.max(0, Math.min(column, cards.size() - 1))).getId();
    }

    /** Fills the shelf for an app. The same app again only refreshes what changed. */
    void show(String appId, AppContent.Shelf content, int iconId) {
        if (appId.equals(app) && content == shelf) { wireDown(iconId); return; }
        app = appId; shelf = content;
        strip.removeAllViews(); cards.clear(); scroll.snapTo(0);
        label.setText(content.label);
        caption.setText(""); detail.setText("");
        for (int i = 0; i < content.programs.size(); i++) {
            final AppContent.Program program = content.programs.get(i);
            final int index = i;
            AppTile card = new AppTile(getContext(), design.px(TvDesign.TILE_RADIUS));
            card.setId(View.generateViewId());
            card.setContentDescription(program.title);
            card.playback(program.progress);
            card.placeholder(program.title);
            strip.addView(card, at(left + i * (CARD_W + CARD_GAP), 0, CARD_W, CARD_H));
            card.setOnFocusChangeListener((v, focused) -> {
                if (!focused) return;
                caption.setText(program.title); detail.setText(program.detail);
                int first = Math.max(0, Math.min(index - (SHOWN - 2), cards.size() - SHOWN));
                scroll.animateTo(-first * design.px(CARD_W + CARD_GAP));
                host.focusCard(program);
            });
            card.setOnClickListener(v -> host.open(program));
            card.setOnKeyListener((v, code, event) -> {
                if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) card.press(true);
                    else if (event.getAction() == KeyEvent.ACTION_UP) card.press(false);
                }
                return false;
            });
            cards.add(card);
            images.load(program.poster, design.px(CARD_W), design.px(CARD_H), bitmap -> {
                if (bitmap != null && program == programAt(index)) card.art(bitmap);
            });
        }
        for (int i = 0; i < cards.size(); i++) {
            AppTile card = cards.get(i);
            card.setNextFocusLeftId(cards.get(Math.max(0, i - 1)).getId());
            card.setNextFocusRightId(cards.get(Math.min(cards.size() - 1, i + 1)).getId());
            card.setNextFocusUpId(card.getId());
        }
        wireDown(iconId);
        setVisibility(VISIBLE);
        presence.snapTo(0); presence.animateTo(1); // materialise: rise and fade in together
    }

    private AppContent.Program programAt(int index) {
        return shelf != null && index < shelf.programs.size() ? shelf.programs.get(index) : null;
    }

    private void wireDown(int iconId) { for (AppTile card : cards) card.setNextFocusDownId(iconId); }

    /** Focus went back to the icon: keep the cards, drop the caption. */
    void rest() { caption.setText(""); detail.setText(""); scroll.animateTo(0); }

    void hide() {
        if (app == null) return;
        app = null; shelf = null;
        presence.animateTo(0);
        postDelayed(() -> { if (app == null) { strip.removeAllViews(); cards.clear(); setVisibility(INVISIBLE); } }, 420);
    }
}
