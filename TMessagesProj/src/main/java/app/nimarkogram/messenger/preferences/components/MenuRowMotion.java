/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.lerp;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;

import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow.ActionBarPopupWindowLayout;

import java.util.ArrayList;

import app.nimarkogram.messenger.ui.MessageMenuCompactView;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;

final class MenuRowMotion {
    private static final int PANEL = Integer.MIN_VALUE;

    private static final class Face {
        View view;
        float startX, startY, startAlpha, startWidth, startInset;
        float endX, endY;
        float x, y, alpha, width, bottomInset, limit, halfLabel;
        float revealAt = .83f;
        boolean leaving, crossing;

        Face(View view) {
            this.view = view;
            width = startWidth = view.getWidth();
        }

        float inkHalf() {
            if (!(view instanceof ActionBarMenuSubItem row)) return view.getHeight() * .5f;
            int text = row.getTextView().getLayout() != null ? row.getTextView().getLayout().getHeight() : dp(20);
            Drawable icon = row.getImageView() == null ? null : row.getImageView().getDrawable();
            int h = icon == null ? 0 : Math.min(icon.getIntrinsicHeight(), row.getImageView().getHeight());
            return Math.max(h, text) * .5f + dp(1);
        }

        boolean stable() { return !leaving && !crossing && startAlpha > 0f; }

        void position(float t) {
            if (crossing) {
                x = t < .5f ? startX : endX;
                y = t < .5f ? startY : endY;
            } else {
                x = lerp(startX, endX, t);
                y = lerp(startY, endY, t);
            }
            limit = leaving || crossing && t < .5f ? alpha : 1f;
            if (leaving || crossing && t < .5f) {
                alpha = startAlpha * clamp(1f - t / .18f);
            } else if (crossing || startAlpha == 0f) {
                alpha = clamp((t - revealAt) / Math.min(.5f, 1f - revealAt));
            } else {
                alpha = lerp(startAlpha, 1f, t);
            }
        }

        void draw(Canvas canvas, float left, float top) {
            if (alpha <= 0f) return;
            int save = canvas.save();
            canvas.translate(left, top);
            if (alpha < 1f) canvas.saveLayerAlpha(0f, 0f, view.getWidth(), view.getHeight(), Math.round(255 * alpha));
            view.draw(canvas);
            canvas.restoreToCount(save);
        }
    }

    private static final class Slot {
        final Rect start = new Rect();
        final Rect current = new Rect();
        final Rect end = new Rect();
        View from, shown, to;
        int fromId, shownId, toId;
        float startPress, press;

        void capture() {
            start.set(current);
            from = shown;
            fromId = shownId;
            startPress = press;
        }

        void bind(int id, View view, Rect bounds, boolean initial) {
            toId = id;
            to = view;
            end.set(bounds);
            if (initial) {
                current.set(bounds);
                shown = view;
                shownId = id;
            }
        }

        void draw(Canvas canvas, float progress, boolean button) {
            float t = travel(clamp((float) Math.sqrt(progress) * 2.45f));
            float horizontal = button ? t : progress;
            current.set(Math.round(lerp(start.left, (float) end.left, horizontal)),
                    Math.round(lerp(start.top, (float) end.top, progress)),
                    Math.round(lerp(start.right, (float) end.right, horizontal)),
                    Math.round(lerp(start.bottom, (float) end.bottom, progress)));
            boolean change = fromId != toId;
            boolean outgoing = change && t < .5f;
            shown = outgoing ? from : to;
            shownId = outgoing ? fromId : toId;
            press = change ? (outgoing ? lerp(startPress, 1f, 2f * t) : 2f * (1f - t))
                    : startPress * (1f - t);
            float x = current.exactCenterX();
            float y = current.exactCenterY();
            float left = x - shown.getWidth() * .5f;
            if (!button) left = LocaleController.isRTL ? current.right - shown.getWidth() : current.left;
            float scale = 1f - .085f * press;
            int save = canvas.save();
            canvas.clipRect(current);
            canvas.scale(scale, scale, button ? x : LocaleController.isRTL ? current.right : current.left, y);
            canvas.translate(left, y - shown.getHeight() * .5f);
            shown.draw(canvas);
            canvas.restoreToCount(save);
        }
    }

    private final ArrayList<Slot> orderRows = new ArrayList<>(4);
    private final ArrayList<Slot> orderButtons = new ArrayList<>(4);
    private boolean orderTransition;

    private void clearOrder() {
        orderTransition = false;
        orderRows.clear();
        orderButtons.clear();
    }

    private void syncOrder() {
        Face panel = faces.get(PANEL);
        faces.clear();
        tiles.clear();
        for (int i = 0; i < orderRows.size(); i++) {
            Slot slot = orderRows.get(i);
            Face face = new Face(slot.shown);
            face.alpha = 1f;
            face.x = LocaleController.isRTL ? slot.current.right : slot.current.left;
            face.y = slot.current.exactCenterY();
            faces.put(slot.shownId, face);
        }
        if (panel == null || orderButtons.isEmpty()) return;
        faces.put(PANEL, panel);
        for (int i = 0; i < orderButtons.size(); i++) {
            Slot slot = orderButtons.get(i);
            Face tile = new Face(slot.shown);
            tile.alpha = 1f;
            tile.x = slot.current.exactCenterX() - frame.exactCenterX();
            tile.y = slot.current.exactCenterY() - panel.y;
            if (slot.shown.getParent() instanceof MessageMenuCompactView source) {
                tile.halfLabel = source.getButtonContentWidth(slot.shown) * .5f;
            }
            tiles.put(slot.shownId, tile);
        }
    }

    private void captureOrder(boolean dragging) {
        if (!dragging) {
            clearOrder();
            return;
        }
        if (!orderTransition) {
            orderTransition = bindSlots(true);
            if (!orderTransition) {
                clearOrder();
                return;
            }
        }
        for (int i = 0; i < orderRows.size(); i++) orderRows.get(i).capture();
        for (int i = 0; i < orderButtons.size(); i++) orderButtons.get(i).capture();
    }

    private boolean bindSlots(boolean initial) {
        MessageMenuCompactView panel = (MessageMenuCompactView) items.get(PANEL);
        int rows = 0, buttons = 0;
        for (int i = 0; i < items.size(); i++) {
            View row = items.valueAt(i);
            if (!(row instanceof ActionBarMenuSubItem)) continue;
            boolean compact = panel != null && panel.getVisibility() == View.VISIBLE && panel.containsSource(row);
            View view = compact ? panel.buttonForSource(row) : row;
            if (view == null || view.getVisibility() != View.VISIBLE || view.getWidth() == 0 || view.getHeight() == 0) continue;
            ArrayList<Slot> slots = compact ? orderButtons : orderRows;
            int index = 0;
            for (int j = 0; j < items.size(); j++) {
                if (i == j) continue;
                View other = items.valueAt(j);
                if (!(other instanceof ActionBarMenuSubItem)) continue;
                if (compact) other = panel.buttonForSource(other);
                if (other != null && other.getVisibility() == View.VISIBLE && other.getWidth() > 0 && other.getHeight() > 0
                        && (compact ? other.getLeft() < view.getLeft() : other.getTop() < view.getTop())) index++;
            }
            if (initial) {
                while (slots.size() <= index) slots.add(new Slot());
            } else if (index >= slots.size()) return false;
            bounds(view, rect);
            slots.get(index).bind(visualKey(items.keyAt(i), row), view, rect, initial);
            if (compact) buttons++; else rows++;
        }
        return rows == orderRows.size() && buttons == orderButtons.size() && rows + buttons > 0;
    }

    private final ViewGroup host;
    private final Rect rect = new Rect();
    private final Rect previous = new Rect();
    private final Rect target = new Rect();
    private final Rect frame = new Rect();
    private final SparseArray<View> items = new SparseArray<>();
    private final SparseArray<Face> faces = new SparseArray<>();
    private final SparseArray<Face> tiles = new SparseArray<>();
    private final Paint mixPaint = new Paint();
    private Drawable classic, glass, overlay;
    private final Face[] shared = new Face[4];
    private int focusedOption = -1;

    void setFocusedOption(int option) {
        focusedOption = option;
    }

    private boolean running;
    private boolean modern;

    MenuRowMotion(ViewGroup host) {
        this.host = host;
        mixPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
    }

    private static float clamp(float value) { return Math.min(1f, Math.max(0f, value)); }

    private static int visualKey(int option, View row) {
        if (option == app.nimarkogram.messenger.utils.chats.ChatActivityHelper.OPTION_DETAILS
                && row instanceof ActionBarMenuSubItem item && "JSON".contentEquals(item.getTextView().getText())) {
            return app.nimarkogram.messenger.MessageMenuInjector.OPTION_DETAILS_JSON;
        }
        return option;
    }

    void register(int option, View view) { items.put(option, view); }

    void setPopup(ActionBarPopupWindowLayout popup, boolean modern) {
        this.modern = modern;
        if (modern) {
            glass = popup.getBackgroundDrawable();
            overlay = popup.getPopupOverlayDrawable();
        } else {
            classic = popup.getBackgroundDrawable();
        }
        for (int i = 0; i < popup.getItemsCount(); i++) {
            View view = popup.getItemAt(i);
            if (view instanceof MessageMenuCompactView) items.put(PANEL, view);
            else if (!(view instanceof ActionBarMenuSubItem)) items.put(PANEL + i + 1, view);
        }
    }

    private void bounds(View view, Rect out) {
        out.set(0, 0, view.getWidth(), view.getHeight());
        host.offsetDescendantRectToMyCoords(view, out);
    }

    private static float travel(float t) {
        return t * t * (3f - 2f * t);
    }

    private static void anchor(SparseArray<Face> parts) {
        for (int i = parts.size() - 1; i >= 0; i--) {
            Face face = parts.valueAt(i);
            if (face.alpha <= 0f) {
                parts.removeAt(i);
                continue;
            }
            face.crossing = false;
            face.leaving = true;
            face.startX = face.endX = face.x;
            face.startY = face.endY = face.y;
            face.startAlpha = face.alpha;
            face.startWidth = face.width;
        }
    }

    void capture(View popup, boolean dragging) {
        if (orderTransition) syncOrder();
        captureOrder(dragging);
        if (!running || frame.isEmpty()) {
            bounds(popup, frame);
            faces.clear();
            tiles.clear();
            for (int i = 0; i < items.size(); i++) {
                View view = items.valueAt(i);
                if (view.getVisibility() != View.VISIBLE || view.getWidth() == 0 || view.getHeight() == 0) continue;
                bounds(view, rect);
                Face item = new Face(view);
                item.alpha = 1;
                item.x = LocaleController.isRTL ? rect.right : rect.left;
                item.bottomInset = frame.bottom - rect.bottom;
                item.y = rect.exactCenterY();
                faces.put(visualKey(items.keyAt(i), view), item);
                if (view instanceof MessageMenuCompactView panel) updateTiles(panel, true);
            }
        }
        previous.set(frame);
        anchor(faces);
        Face panel = faces.get(PANEL);
        if (panel != null) panel.startInset = frame.bottom - panel.y - panel.inkHalf();
        if (panel == null) tiles.clear();
        anchor(tiles);
        running = true;
    }

    void resetItems() { items.clear(); }

    private void updateTiles(MessageMenuCompactView panel, boolean initial) {
        for (int i = 0; i < items.size(); ++i) {
            View child = panel.buttonForSource(items.valueAt(i));
            if (child == null || child.getWidth() == 0) continue;
            float x = (child.getLeft() + child.getRight() - panel.getWidth()) * .5f;
            float y = (child.getTop() + child.getBottom() - panel.getHeight()) * .5f;
            int id = items.keyAt(i);
            Face tile = tiles.get(id);
            if (tile == null) {
                tile = new Face(child);
                tile.startX = tile.x = x;
                tile.startY = tile.y = y;
                if (initial) tile.startAlpha = tile.alpha = 1f;
                tiles.put(id, tile);
            }
            tile.halfLabel = panel.getButtonContentWidth(child) * .5f;
            tile.view = child;
            tile.leaving = false;
            tile.endX = x;
            tile.endY = y;
        }
        int count = 0;
        int focus = 0;
        for (int i = 0; i < tiles.size(); i++) {
            Face tile = tiles.valueAt(i);
            if (tile.leaving || tile.startAlpha <= 0f) continue;
            if (tiles.keyAt(i) == focusedOption) focus = 1 << count;
            shared[count++] = tile;
        }
        int keep = 0, bestScore = 0;
        outer: for (int mask = 1; mask < (1 << count); mask++) {
            int score = 2 * Integer.bitCount(mask) + ((mask & focus) == 0 ? 0 : 1);
            if (score <= bestScore) continue;
            for (int i = 0; i < count; i++) {
                if ((mask & (1 << i)) == 0) continue;
                Face a = shared[i];
                for (int j = 0; j < i; j++) {
                    if ((mask & (1 << j)) == 0) continue;
                    Face b = shared[j];
                    if ((a.startX - b.startX) * (a.endX - b.endX) < 0f) continue outer;
                }
            }
            keep = mask;
            bestScore = score;
        }
        for (int i = 0; i < count; i++) {
            shared[i].crossing = (keep & (1 << i)) == 0;
            shared[i] = null;
        }
    }

    void layout(View menu) {
        bounds(menu, target);
        if (orderTransition && !bindSlots(false)) clearOrder();
        for (int i = 0; i < items.size(); i++) {
            View view = items.valueAt(i);
            if (view.getVisibility() != View.VISIBLE || view.getWidth() == 0 || view.getHeight() == 0) continue;
            bounds(view, rect);
            float x = LocaleController.isRTL ? rect.right : rect.left;
            float y = rect.exactCenterY();
            int key = visualKey(items.keyAt(i), view);
            Face face = faces.get(key);
            if (face == null) {
                face = new Face(view);
                face.x = face.startX = x;
                face.y = face.startY = y + dp(5);
                faces.put(key, face);
            }
            face.view = view;
            face.leaving = false;
            face.bottomInset = target.bottom - rect.bottom;
            face.endX = x;
            face.endY = y;
            if (view instanceof MessageMenuCompactView panel) updateTiles(panel, face.startAlpha == 0f);
        }
        for (int i = 0; i < faces.size(); i++) {
            Face a = faces.valueAt(i);
            if (!a.stable() || !(a.view instanceof ActionBarMenuSubItem)) continue;
            for (int j = i + 1; j < faces.size(); j++) {
                Face b = faces.valueAt(j);
                if (!b.stable() || !(b.view instanceof ActionBarMenuSubItem)) continue;
                if ((a.startY - b.startY) * (a.endY - b.endY) >= 0f) continue;
                if (faces.keyAt(j) == focusedOption || faces.keyAt(i) != focusedOption
                        && Math.abs(a.endY - a.startY) >= Math.abs(b.endY - b.startY)) {
                    a.crossing = true;
                    break;
                }
                b.crossing = true;
            }
        }
    }

    private void surface(Canvas canvas, Drawable drawable, int alpha) {
        if (drawable == null || alpha <= 0) return;
        int save = canvas.save();
        canvas.translate(frame.left, frame.top);
        drawable.setBounds(0, 0, frame.width(), frame.height());
        if (alpha < 255) canvas.saveLayerAlpha(0, 0, frame.width(), frame.height(), alpha);
        drawable.draw(canvas);
        canvas.restoreToCount(save);
    }

    private void background(Canvas canvas, int ratio) {
        if (ratio == 0 || glass == null) surface(canvas, classic, 255);
        else if (ratio == 255 || classic == null) surface(canvas, glass, 255);
        else {
            int save = canvas.saveLayer(frame.left, frame.top, frame.right, frame.bottom, null);
            surface(canvas, classic, 255 - ratio);
            mixPaint.setAlpha(ratio);
            canvas.saveLayer(frame.left, frame.top, frame.right, frame.bottom, mixPaint);
            surface(canvas, glass, 255);
            canvas.restoreToCount(save);
        }
    }

    private void drawPanel(Canvas canvas, Face panel, float t) {
        if (panel.alpha <= 0f) return;
        int save = canvas.save();
        canvas.translate(frame.exactCenterX(), panel.y);
        float w = panel.width * .5f;
        float h = panel.inkHalf();
        if (w <= 0f) {
            canvas.restoreToCount(save);
            return;
        }
        canvas.clipRect(-w, -h, w, h);
        if (panel.alpha < 1f) canvas.saveLayerAlpha(-w, -h, w, h, Math.round(255 * panel.alpha));
        Drawable material = panel.view.getBackground();
        if (material != null) {
            int layer = canvas.save();
            canvas.translate(-w, -h);
            rect.set(material.getBounds());
            material.setBounds(0, 0, Math.round(panel.width), panel.view.getHeight());
            material.draw(canvas);
            material.setBounds(rect);
            canvas.restoreToCount(layer);
        }
        if (orderTransition) {
            canvas.restoreToCount(save);
            for (int i = 0; i < orderButtons.size(); i++) orderButtons.get(i).draw(canvas, t, true);
            return;
        }
        float fit = Math.min(1f, panel.width / Math.max(1f, panel.view.getWidth()));
        Face moving = tiles.get(focusedOption);
        Face row = faces.get(focusedOption);
        boolean handoff = panel.stable() && moving != null && row != null && row.leaving != moving.leaving;
        if (handoff) {
            moving.x = moving.leaving ? moving.startX : moving.endX;
            moving.y = moving.leaving ? moving.startY : moving.endY;
            moving.alpha = moving.leaving ? moving.startAlpha * (1f - row.alpha)
                    : lerp(moving.startAlpha, 1f, clamp((t - .08f) / .16f));
        }
        canvas.scale(fit, fit);
        if (!panel.leaving) {
            for (int i = 0; i < tiles.size(); i++) {
                Face tile = tiles.valueAt(i);
                if (tile.stable()) tile.position(t);
            }
            for (int i = 0; i < tiles.size(); i++) {
                Face tile = tiles.valueAt(i);
                if (tile.stable() || handoff && tile == moving) continue;
                boolean before = t < .5f;
                tile.x = before ? tile.startX : tile.endX;
                tile.y = before ? tile.startY - dp(5) * 2f * t : tile.endY + dp(5) * 2f * (1f - t);
                float alpha = before ? tile.startAlpha * (1f - 2f * t)
                        : tile.leaving ? 0f : 2f * t - 1f;
                for (int j = 0; alpha > 0f && j < tiles.size(); j++) {
                    Face other = tiles.valueAt(j);
                    if (!other.stable() && !(handoff && other == moving && other.alpha > .03f)) continue;
                    float gap = Math.abs(other.x - tile.x) - other.halfLabel - tile.halfLabel;
                    alpha = Math.min(alpha, clamp(gap / dp(4)));
                }
                tile.alpha = alpha;
            }
        }
        for (int i = 0; i < tiles.size(); ++i) {
            Face tile = tiles.valueAt(i);
            if (handoff && tile != moving && moving.alpha > .03f) {
                float gap = Math.abs(moving.x - tile.x) - moving.halfLabel - tile.halfLabel;
                tile.alpha = Math.min(tile.alpha, clamp(gap / dp(4)));
            }
            tile.draw(canvas, tile.x - tile.view.getWidth() * .5f, tile.y - tile.view.getHeight() * .5f);
        }
        canvas.restoreToCount(save);
    }

    void draw(Canvas canvas, float progress, float style) {
        frame.set(Math.round(lerp(previous.left, (float) target.left, progress)),
                Math.round(lerp(previous.top, (float) target.top, progress)),
                Math.round(lerp(previous.right, (float) target.right, progress)),
                Math.round(lerp(previous.bottom, (float) target.bottom, progress)));
        int ratio = Math.round(255 * style);
        background(canvas, ratio);
        int save = canvas.save();
        int padding = dp(MessageMenuTelegramPlus.BACKGROUND_PADDING_DP);
        canvas.clipRect(frame.left + padding, frame.top + padding, frame.right - padding, frame.bottom - padding);
        Face panel = faces.get(PANEL);
        if (orderTransition) {
            for (int i = 0; i < orderRows.size(); i++) orderRows.get(i).draw(canvas, progress, false);
            if (panel != null && !panel.leaving) {
                panel.position(progress);
                panel.width = lerp(panel.startWidth, (float) panel.view.getWidth(), progress);
                drawPanel(canvas, panel, progress);
            }
            canvas.restoreToCount(save);
            surface(canvas, overlay, ratio);
            return;
        }
        float lastInk = frame.top + padding;
        boolean adding = panel != null && panel.startAlpha == 0f;
        for (int i = 0; i < faces.size(); i++) {
            Face item = faces.valueAt(i);
            if (item == panel) continue;
            item.position(item.stable() ? travel(progress) : progress);
            float anchor = LocaleController.isRTL ? frame.right : frame.left;
            float from = LocaleController.isRTL ? previous.right : previous.left;
            float to = LocaleController.isRTL ? target.right : target.left;
            float start = item.startAlpha == 0 ? item.endX - to : item.startX - from;
            item.x = anchor + lerp(start, item.leaving ? start : item.endX - to, progress);
            if (item.stable() && item.view instanceof ActionBarMenuSubItem) {
                lastInk = Math.max(lastInk, item.y + item.inkHalf());
            }
        }
        if (panel != null) {
            float half = panel.inkHalf();
            panel.position(progress);
            float maxWidth = frame.width() - 2f * (padding + dp(4));
            panel.width = Math.min(maxWidth, lerp(panel.startWidth, (float) panel.view.getWidth(), progress));
            float inset = adding ? panel.bottomInset : lerp(panel.startInset, panel.bottomInset, progress);
            panel.y = frame.bottom - inset - half;
            float free = panel.y - half - lastInk;
            if (adding) {
                if (free >= 0f) panel.revealAt = Math.min(panel.revealAt, Math.max(.18f, progress));
                panel.alpha = free < 0f ? 0f : clamp((progress - panel.revealAt) / Math.min(.5f, 1f - panel.revealAt));
            } else if (panel.leaving) {
                panel.alpha = panel.startAlpha * clamp(1f - progress / .28f) * clamp(free / dp(4));
            }
        }
        for (int i = 0; i < faces.size(); i++) {
            Face item = faces.valueAt(i);
            if (item == panel) continue;
            boolean entering = !item.leaving && (item.crossing ? progress >= .5f : item.startAlpha == 0f);
            if (!item.stable() && (item.alpha > 0f || entering)) {
                float half = item.inkHalf();
                float room = Math.min(item.y - frame.top - padding, frame.bottom - padding - item.y) - half;
                boolean arriving = !item.leaving && (!item.crossing || progress >= .5f);
                for (int j = 0; j < faces.size(); j++) {
                    Face other = faces.valueAt(j);
                    if (other == item || !other.stable() && other != panel || other.alpha <= 0f) continue;
                    float delta = item.y - other.y;
                    if (arriving && !other.leaving && delta * (item.endY - other.endY) < 0) {
                        room = 0;
                        break;
                    }
                    room = Math.min(room, Math.abs(delta) - half - other.inkHalf());
                }
                if (entering && progress >= .265f && room >= dp(6)) {
                    item.revealAt = Math.min(item.revealAt, progress);
                }
                item.alpha = Math.min(item.limit, item.alpha * clamp(room / dp(6)));
            }
            item.draw(canvas, item.x - (LocaleController.isRTL ? item.view.getWidth() : 0), item.y - item.view.getHeight() * .5f);
        }
        if (panel != null) drawPanel(canvas, panel, progress);
        canvas.restoreToCount(save);
        surface(canvas, overlay, ratio);
    }

    void finish() {
        clearOrder();
        running = false;
        if (modern) classic = null;
        else glass = overlay = null;
        faces.clear();
        tiles.clear();
        frame.setEmpty();
    }
}
