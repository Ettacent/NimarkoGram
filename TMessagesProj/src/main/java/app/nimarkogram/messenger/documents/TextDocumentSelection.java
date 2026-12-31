/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.documents;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Layout;
import android.text.Selection;
import android.text.Spannable;
import android.view.ActionMode;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.FloatingActionMode;
import org.telegram.ui.ActionBar.FloatingToolbar;

import java.text.BreakIterator;

final class TextDocumentSelection {
    interface Host {
        boolean allowCopy(BlockTextView view);
        String documentText();
        void invalidateSelectionRows();
        void stopScroll();
        default org.telegram.ui.ActionBar.Theme.ResourcesProvider resourcesProvider() { return null; }
        default boolean currentDocument(long owner) { return false; }
        default int attachedRowCount() { return 0; }
        default BlockTextView attachedRow(int index) { return null; }
        default int topInset() { return 0; }
        default int bottomInset() { return 0; }
        default boolean scrollSelectionBy(float dx, float dy) { return false; }
        boolean textToOverlay(BlockTextView view, float[] point);
        boolean overlayToText(BlockTextView view, float[] point);
    }

    private final Host host;
    private final FrameLayout overlay;
    private final Handle startHandle, endHandle;
    private final ValueAnimator handleEntrance = ValueAnimator.ofFloat(0f, 1f);
    private float handleScale = 1f;
    private final float[] point = new float[2];
    private final Matrix mapping = new Matrix();
    private final Matrix inverseMapping = new Matrix();
    private BlockTextView active;
    private BlockTextView focusTarget;
    private Spannable activeText;
    private long activeBinding;
    private FloatingActionMode mode;
    private FloatingToolbar toolbar;
    private final Rect visibleText = new Rect();
    private final Rect actionAnchor = new Rect();
    private final Rect previousAnchor = new Rect();
    private final Rect toolbarViewport = new Rect();
    private final Rect previousViewport = new Rect();
    private final RectF lineBounds = new RectF();
    private final int[] overlayLocation = new int[2];
    private boolean viewportScrolling;
    private boolean toolbarSuppressed;

    private ActionMode.Callback2 modeCallback;
    private boolean changing;
    private long documentOwner = -1;
    private int startOffset = -1, endOffset = -1;
    private int pressedWordStart, pressedWordEnd;
    private final TextDocumentSelectionDrawing drawing;
    private long selectionVersion;
    private Handle dragging;
    private int dragPointer = -1;
    private float grabX, grabY, pointerX, pointerY;
    private boolean framePosted, viewportDriving;
    private long lastScrollTime;
    private final Runnable scrollFrame = this::scrollDrag;
    private ViewTreeObserver observed;
    private final ViewTreeObserver.OnPreDrawListener preDraw = this::onPreDraw;

    private boolean onPreDraw() {
        final long version = selectionVersion;
        if (startOffset >= 0 && !valid()) cancelIfCurrent(version);
        if (startOffset >= 0 && selectionVersion == version) {
            if (readViewport()) {
                placeHandle(startHandle, startOffset);
                if (selectionVersion == version) placeHandle(endHandle, endOffset);
            } else {
                startHandle.setVisibility(View.INVISIBLE);
                endHandle.setVisibility(View.INVISIBLE);
            }
            if (mode != null && selectionVersion == version) updateToolbarGeometry();
        }
        return true;
    }

    TextDocumentSelection(Host host, FrameLayout overlay) {
        this.host = host;
        this.overlay = overlay;
        drawing = new TextDocumentSelectionDrawing(dp(6));
        overlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        startHandle = new Handle(true);
        endHandle = new Handle(false);
        OvershootInterpolator overshoot = new OvershootInterpolator();
        handleEntrance.setDuration(250);
        handleEntrance.addUpdateListener(animator -> {
            handleScale = overshoot.getInterpolation((float) animator.getAnimatedValue());
            startHandle.invalidate();
            endHandle.invalidate();
        });
        overlay.addView(startHandle, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.LEFT));
        overlay.addView(endHandle, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.LEFT));
        overlay.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {}
            @Override public void onViewDetachedFromWindow(View view) { cancel(); }
        });
    }

    void setColors(int paper, int text, int highlight, int cursor) {
        drawing.setColors(paper, text, highlight, cursor);
        startHandle.invalidate();
        endHandle.invalidate();
    }

    void beforeRebind(BlockTextView view) {
        view.cancelGesture();
        ++view.binding;
        if (active != view) return;
        if (documentOwner == -1) {
            cancel();
        } else {
            Spannable old = activeText;
            active = null;
            activeText = null;
            removeNativeSelection(old);
        }
    }

    void permissionsChanged() {
        if (startOffset >= 0 && !valid()) cancel();
    }


    boolean isTakingFocus(View child) {
        return focusTarget != null && child == focusTarget;
    }

    void cancel() {
        handleEntrance.cancel();
        handleScale = 1f;
        final long version = ++selectionVersion;
        BlockTextView oldView = active;
        Spannable oldText = activeText;
        boolean hadRange = startOffset >= 0;
        startOffset = endOffset = -1;
        documentOwner = -1;
        active = null;
        activeText = null;
        modeCallback = null;
        ActionMode oldMode = mode;
        mode = null;
        toolbar = null;
        previousAnchor.setEmpty();
        previousViewport.setEmpty();
        toolbarSuppressed = false;
        startHandle.setVisibility(View.INVISIBLE);
        endHandle.setVisibility(View.INVISIBLE);
        if (observed != null && observed.isAlive()) observed.removeOnPreDrawListener(preDraw);
        observed = null;
        final boolean wasChanging = changing;
        changing = true;
        try {
            endDrag();
            if (oldText != null && (selectionVersion == version || activeText != oldText)) {
                Selection.removeSelection(oldText);
            }
            if (hadRange) host.invalidateSelectionRows();
            if (oldView != null) oldView.invalidate();
            if (oldMode != null) oldMode.finish();
        } finally {
            changing = wasChanging;
        }
    }

    private boolean usable(BlockTextView view) {
        return view != null && host.allowCopy(view) && view.isEnabled() && view.isTextSelectable()
                && view.isAttachedToWindow() && view.isShown() && view.getWindowVisibility() == View.VISIBLE
                && overlay.isAttachedToWindow() && overlay.isShown() && view.getLayout() != null
                && view.getText() instanceof Spannable;
    }

    private boolean valid() {
        if (startOffset < 0 || !overlay.isAttachedToWindow() || !overlay.isShown()
                || overlay.getWindowVisibility() != View.VISIBLE) return false;
        long version = selectionVersion;
        boolean allowed = documentOwner == -1
                ? ownsSelection(active, activeText, activeBinding, version)
                : host.currentDocument(documentOwner);
        return allowed && selectionVersion == version;
    }

    private boolean ownsSelection(BlockTextView view, Spannable text, long binding, long version) {
        return text != null && usable(view) && selectionVersion == version
                && active == view && activeText == text && activeBinding == binding
                && view.binding == binding && view.getText() == text;
    }

    boolean suppressesNativeReveal(View child) {
        return startOffset >= 0 && child instanceof BlockTextView && localEnd((BlockTextView) child) > localStart((BlockTextView) child);
    }

    private boolean readViewport() {
        if (overlay.getLocalVisibleRect(visibleText) && visibleText.intersect(0, host.topInset(),
                overlay.getWidth(), overlay.getHeight() - host.bottomInset())) return true;
        visibleText.setEmpty();
        return false;
    }

    void setViewportScrolling(boolean scrolling) {
        if (viewportScrolling == scrolling) return;
        viewportScrolling = scrolling;
        if (scrolling) setToolbarSuppressed(true);
        if (mode != null) overlay.invalidate();
    }

    private void setToolbarSuppressed(boolean suppressed) {
        if (mode == null || toolbarSuppressed == suppressed) return;
        toolbarSuppressed = suppressed;
        mode.onWindowFocusChanged(!suppressed);
    }

    private void updateToolbarGeometry() {
        final FloatingActionMode current = mode;
        if (current == null) return;
        if (isDragging() || viewportScrolling || visibleText.isEmpty() || !computeActionAnchor()) {
            setToolbarSuppressed(true);
            return;
        }
        overlay.getLocationOnScreen(overlayLocation);
        toolbarViewport.set(visibleText);
        toolbarViewport.offset(overlayLocation[0], overlayLocation[1]);
        boolean viewportChanged = !previousViewport.equals(toolbarViewport);
        if (viewportChanged) {
            previousViewport.set(toolbarViewport);
            toolbar.setViewportBounds(toolbarViewport);
        }
        if (!actionAnchor.equals(previousAnchor) || viewportChanged) {
            previousAnchor.set(actionAnchor);
            current.invalidateContentRect();
        }
        if (mode != current) return;
        current.updateViewLocationInWindow();
        if (viewportChanged && mode == current) toolbar.updateLayout();
        if (mode == current) setToolbarSuppressed(false);
    }

    private boolean computeActionAnchor() {
        int earliestOffset = Integer.MAX_VALUE;
        final int count = host.attachedRowCount();
        for (int i = 0; i < Math.max(1, count); i++) {
            BlockTextView row = count == 0 ? active : host.attachedRow(i);
            if (row == null || row.getLayout() == null) continue;
            int first = localStart(row), end = localEnd(row);
            if (first < 0 || first >= end) continue;
            Layout layout = row.getLayout();
            int originX = row.getTotalPaddingLeft() - row.getScrollX();
            int originY = row.getTotalPaddingTop() - row.getScrollY();
            point[0] = visibleText.left;
            point[1] = visibleText.top;
            if (!host.overlayToText(row, point)) continue;
            float left = point[0] - originX;
            float top = point[1] - originY;
            point[0] = visibleText.right;
            point[1] = visibleText.bottom;
            if (!host.overlayToText(row, point)) continue;
            float right = point[0] - originX;
            float bottom = point[1] - originY;
            int firstLine = Math.max(layout.getLineForOffset(first), layout.getLineForVertical((int) Math.floor(top)));
            int lastLine = Math.min(layout.getLineForOffset(end - 1), layout.getLineForVertical((int) Math.ceil(bottom) - 1));
            for (int line = firstLine; line <= lastLine; line++) {
                int from = Math.max(first, layout.getLineStart(line)), to = Math.min(end, layout.getLineEnd(line));
                if (from >= to || layout.getLineBottom(line) <= top || layout.getLineTop(line) >= bottom) continue;
                int lineOffset = row.blockStart + from;
                if (lineOffset >= earliestOffset) break;
                if (!drawing.visibleLineBounds(layout, line, from, to, left, right, lineBounds)) continue;
                point[0] = lineBounds.left + originX;
                point[1] = lineBounds.top + originY;
                if (!host.textToOverlay(row, point)) continue;
                int x = Math.max(visibleText.left, (int) Math.floor(point[0]));
                int y = Math.max(visibleText.top, (int) Math.floor(point[1]));
                point[0] = lineBounds.right + originX;
                point[1] = lineBounds.bottom + originY;
                if (!host.textToOverlay(row, point)) continue;
                int rightEdge = Math.min(visibleText.right, (int) Math.ceil(point[0]));
                int bottomEdge = Math.min(visibleText.bottom, (int) Math.ceil(point[1]));
                if (rightEdge <= x || bottomEdge <= y) continue;
                actionAnchor.set(x, y, rightEdge, bottomEdge);
                if (lineOffset == startOffset) return true;
                earliestOffset = lineOffset;
                break;
            }
        }
        return earliestOffset != Integer.MAX_VALUE;
    }

    private void cancelIfCurrent(long version) {
        if (selectionVersion == version) cancel();
    }

    private boolean select(BlockTextView view, int start, int end) {
        return start >= 0 && end >= 0 && start <= view.length() && end <= view.length()
                && selectRange(view, view.blockStart + start, view.blockStart + end);
    }

    private boolean selectRange(BlockTextView view, int anchor, int extent) {
        long version = ++selectionVersion;
        final CharSequence value = view == null ? null : view.getText();
        final long binding = view == null ? -1 : view.binding;
        if (!(value instanceof Spannable) || !usable(view) || anchor < 0 || extent < 0 || anchor == extent
                || selectionVersion != version
                || view.binding != binding || view.getText() != value) return false;
        final Spannable text = (Spannable) value;
        if (active != view || activeText != text || activeBinding != binding) {
            cancel();
            if (selectionVersion != version + 1) return false;
            version = selectionVersion;
            if (!usable(view) || selectionVersion != version || view.binding != binding
                    || view.getText() != text) return false;
            active = view;
            activeText = text;
            activeBinding = binding;
        }
        documentOwner = view.documentOwner;
        startOffset = Math.min(anchor, extent);
        endOffset = Math.max(anchor, extent);
        int start = clampToRow(view, anchor), end = clampToRow(view, extent);
        host.invalidateSelectionRows();
        final long requestVersion = version;
        final boolean wasChanging = changing;
        changing = true;
        try {
            host.stopScroll();
            if (!ownsSelection(view, text, binding, requestVersion)) {
                cancelIfCurrent(requestVersion);
                return false;
            }
            final BlockTextView previousFocusTarget = focusTarget;
            focusTarget = view;
            try {
                view.requestFocus();
            } finally {
                focusTarget = previousFocusTarget;
            }
            if (!ownsSelection(view, text, binding, requestVersion)
                    || start > text.length() || end > text.length()) {
                cancelIfCurrent(requestVersion);
                return false;
            }
            Selection.setSelection(text, start, end);
        } finally {
            changing = wasChanging;
        }
        if (!ownsSelection(view, text, binding, requestVersion) || !valid()) {
            cancelIfCurrent(requestVersion);
            return false;
        }
        if (mode == null) {
            final ActionMode.Callback2 callback = new ActionMode.Callback2() {
                private boolean current() {
                    return modeCallback == this && valid() && modeCallback == this;
                }

                @Override public boolean onCreateActionMode(ActionMode action, Menu menu) {
                    if (!current()) return false;
                    menu.add(0, android.R.id.copy, 0, android.R.string.copy)
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
                    menu.add(0, android.R.id.selectAll, 1, android.R.string.selectAll)
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
                    return true;
                }

                @Override public boolean onPrepareActionMode(ActionMode action, Menu menu) {
                    if (!current()) return false;
                    String full = host.documentText();
                    menu.findItem(android.R.id.selectAll).setVisible(
                            full != null && (startOffset != 0 || endOffset != full.length()));
                    return true;
                }

                @Override public boolean onActionItemClicked(ActionMode action, MenuItem item) {
                    if (!current()) return false;
                    return documentAction(item.getItemId());
                }

                @Override public void onDestroyActionMode(ActionMode action) {
                    if (modeCallback == this && (mode == null || mode == action)) cancel();
                }

                @Override public void onGetContentRect(ActionMode action, View origin, Rect rect) {
                    if (current() && origin == overlay) rect.set(actionAnchor);
                    else rect.setEmpty();
                }
            };
            modeCallback = callback;
            toolbar = new FloatingToolbar(overlay.getContext(), overlay, FloatingToolbar.STYLE_THEME, host.resourcesProvider());
            toolbar.setPreserveForwardedTouch(true).setInstantExit(true);
            mode = new FloatingActionMode(overlay.getContext(), callback, overlay, toolbar);
            if (!callback.onCreateActionMode(mode, mode.getMenu()) || !valid()) {
                cancelIfCurrent(requestVersion);
                return false;
            }
            observed = overlay.getViewTreeObserver();
            observed.addOnPreDrawListener(preDraw);
        }
        final ActionMode currentMode = mode;
        if (currentMode == null || selectionVersion != requestVersion) return false;
        setToolbarSuppressed(true);
        if (mode != currentMode || selectionVersion != requestVersion) return false;
        currentMode.invalidate();
        return mode == currentMode && ownsSelection(view, text, binding, requestVersion) && valid();
    }

    private boolean selectWord(BlockTextView view, float x, float y) {
        long version = selectionVersion, binding = view.binding;
        if (!usable(view) || version != selectionVersion || binding != view.binding || view.length() == 0) return false;
        String full = host.documentText();
        if (full == null || version != selectionVersion || binding != view.binding) return false;
        int local = view.getOffsetForPosition(x, y);
        if (local < 0) return false;
        Layout layout = view.getLayout();
        if (local > 0 && layout != null) {
            int previous = Character.offsetByCodePoints(view.getText(), local, -1);
            int line = layout.getLineForVertical((int) y + view.getScrollY() - view.getTotalPaddingTop());
            float textX = x + view.getScrollX() - view.getTotalPaddingLeft();
            if (layout.getLineForOffset(previous) == line
                    && drawing.visibleLineBounds(layout, line, previous, local, 0, layout.getWidth(), lineBounds)
                    && textX >= lineBounds.left && textX < lineBounds.right) local = previous;
        }
        int offset = view.blockStart + Math.min(local, view.length() - 1);
        if (offset < 0 || offset >= full.length()) return false;
        BreakIterator words = BreakIterator.getWordInstance(view.getTextLocale());
        words.setText(full);
        int start = words.preceding(offset + 1);
        int end = words.following(offset);
        if (start == BreakIterator.DONE) start = 0;
        if (end == BreakIterator.DONE) end = full.length();
        if (!selectRange(view, start, end)) return false;
        handleEntrance.cancel();
        if (SharedConfig.animationsEnabled() && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())) {
            handleEntrance.start();
        } else {
            handleScale = 1f;
            startHandle.invalidate();
            endHandle.invalidate();
        }
        return true;
    }

    private void changed(BlockTextView view) {
        if (changing || view.bridge == null) return;
        int start = view.getSelectionStart(), end = view.getSelectionEnd();
        if (start >= 0 && end >= 0 && end != start && usable(view)) select(view, start, end);
        else if (active == view && view.hasFocus() && documentOwner == -1) cancel();
    }

    private boolean contextItem(BlockTextView view, int id) {
        long version = selectionVersion, binding = view.binding;
        if (!usable(view) || version != selectionVersion || binding != view.binding) return false;
        if (id == android.R.id.selectAll && !valid()) {
            String full = host.documentText();
            return full != null && !full.isEmpty() && version == selectionVersion && binding == view.binding
                    && selectRange(view, 0, full.length());
        }
        if (!valid() || view.documentOwner != documentOwner || version != selectionVersion || binding != view.binding)
            return false;
        if (id == android.R.id.copy && localEnd(view) <= localStart(view)) return false;
        return documentAction(id);
    }

    boolean documentAction(int id) {
        final long version = selectionVersion;
        String full = host.documentText();
        if (full == null || !valid() || version != selectionVersion || endOffset > full.length()) return false;
        if (id == android.R.id.selectAll) {
            updateRange(0, full.length());
            syncNativeRange();
            if (mode != null) {
                FloatingActionMode current = mode;
                onPreDraw();
                if (mode == current) current.invalidate();
            }
            return true;
        }
        if (id != android.R.id.copy) return false;
        DocumentTextClipboard.copy(overlay.getContext(), full.substring(startOffset, endOffset),
                () -> valid() && selectionVersion == version, copied -> {
                    if (copied) cancelIfCurrent(version);
                    else if (valid() && selectionVersion == version) android.widget.Toast.makeText(overlay.getContext(),
                            org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.ErrorOccurred),
                            android.widget.Toast.LENGTH_SHORT).show();
                });
        return true;
    }

    BlockTextView endpointRow(boolean start) {
        int offset = start ? startOffset : endOffset;
        if (offset < 0) return null;
        int character = start ? offset : offset - 1;
        int count = host.attachedRowCount();
        for (int i = 0; i < Math.max(1, count); i++) {
            BlockTextView row = count == 0 ? active : host.attachedRow(i);
            if (row == null) continue;
            long binding = row.binding;
            if (character >= row.blockStart && character < row.blockStart + row.length()
                    && row.documentOwner == documentOwner && usable(row) && row.binding == binding) return row;
        }
        return null;
    }

    private void placeHandle(Handle handle, int offset) {
        final long version = selectionVersion;
        BlockTextView view = endpointRow(handle.start);
        if (selectionVersion != version) return;
        if (view == null) {
            handle.setVisibility(View.INVISIBLE);
            return;
        }
        long binding = view.binding;
        offset -= view.blockStart;
        Layout layout = view.getLayout();
        int line = TextDocumentSelectionDrawing.endpointLine(layout, offset, handle.start);
        boolean left = TextDocumentSelectionDrawing.pointsLeft(layout, offset, handle.start);
        point[0] = drawing.endpointX(layout, offset, handle.start) + view.getTotalPaddingLeft() - view.getScrollX();
        point[1] = TextDocumentSelectionDrawing.textBottom(layout, line) + view.getTotalPaddingTop() - view.getScrollY();
        boolean visible = host.textToOverlay(view, point) && finite(point)
                && point[0] >= visibleText.left && point[0] <= visibleText.right
                && point[1] >= visibleText.top && point[1] + dp(22) <= visibleText.bottom;
        if (selectionVersion != version || view.binding != binding) return;
        handle.tipX = point[0];
        handle.tipY = point[1];
        handle.placeAtTip(left);
        handle.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
    }

    boolean beginHandleDrag(MotionEvent event) {
        if (startOffset < 0 || !readViewport()) return false;
        float x = event.getX(), y = event.getY();
        if (x < visibleText.left || x >= visibleText.right || y < visibleText.top || y >= visibleText.bottom) return false;
        float startDistance = startHandle.hitDistance(x, y), endDistance = endHandle.hitDistance(x, y);
        if (startDistance == Float.POSITIVE_INFINITY && endDistance == Float.POSITIVE_INFINITY) return false;
        Handle handle = startDistance <= endDistance ? startHandle : endHandle;
        return beginDrag(handle, event.getPointerId(0), x, y);
    }

    private boolean beginDrag(Handle handle, int pointer, float x, float y) {
        if (!valid()) {
            cancel();
            return false;
        }
        long version = selectionVersion;
        host.stopScroll();
        BlockTextView row = endpointRow(handle.start);
        if (row == null || version != selectionVersion) return false;
        long binding = row.binding;
        int local = (handle.start ? startOffset : endOffset) - row.blockStart;
        Layout layout = row.getLayout();
        int line = TextDocumentSelectionDrawing.endpointLine(layout, local, handle.start);
        point[0] = drawing.endpointX(layout, local, handle.start) + row.getTotalPaddingLeft() - row.getScrollX();
        point[1] = (layout.getLineTop(line) + TextDocumentSelectionDrawing.textBottom(layout, line)) / 2f
                + row.getTotalPaddingTop() - row.getScrollY();
        if (!host.textToOverlay(row, point) || !finite(point) || version != selectionVersion || row.binding != binding) return false;
        grabX = point[0] - x;
        grabY = point[1] - y;
        dragging = handle;
        capturePointer(pointer, x, y);
        return true;
    }

    private void beginWordDrag(BlockTextView row, MotionEvent event) {
        long version = selectionVersion, binding = row.binding;
        point[0] = event.getX();
        point[1] = event.getY();
        if (!host.textToOverlay(row, point) || !finite(point) || row.binding != binding
                || version != selectionVersion || row.getParent() == null) return;
        pressedWordStart = startOffset;
        pressedWordEnd = endOffset;
        grabX = grabY = 0;
        dragging = null;
        capturePointer(event.getPointerId(0), point[0], point[1]);
        row.getParent().requestDisallowInterceptTouchEvent(true);
    }

    private void capturePointer(int pointer, float x, float y) {
        dragPointer = pointer;
        pointerX = x;
        pointerY = y;
        overlay.getParent().requestDisallowInterceptTouchEvent(true);
        setToolbarSuppressed(true);
    }

    boolean isDragging() {
        return dragPointer >= 0;
    }

    boolean dispatchDrag(MotionEvent event) {
        if (!isDragging()) return false;
        viewportDriving = true;
        int action = event.getActionMasked(), index = event.findPointerIndex(dragPointer);
        if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1 || index < 0) {
            cancel();
            return action == MotionEvent.ACTION_CANCEL;
        }
        if (action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_UP) return false;
        dragTo(event.getX(index), event.getY(index));
        if (action == MotionEvent.ACTION_UP) endDrag();
        return true;
    }

    private void dragTo(float x, float y) {
        if (pointerX == x && pointerY == y) return;
        pointerX = x;
        pointerY = y;
        resolveDrag();
        if (isDragging() && !framePosted && (edgeX() != 0 || edgeY() != 0)) {
            lastScrollTime = SystemClock.uptimeMillis();
            postScrollFrame();
        }
    }

    private void resolveDrag() {
        final long version = selectionVersion;
        if (!valid()) {
            cancelIfCurrent(version);
            return;
        }
        float x = Math.max(0, Math.min(overlay.getWidth() - 1, pointerX + grabX));
        float y = Math.max(host.topInset(), Math.min(overlay.getHeight() - host.bottomInset() - 1, pointerY + grabY));
        int offset = hitOffset(x, y);
        if (offset < 0 || selectionVersion != version || !isDragging()) return;
        if (dragging == null) {
            updateRange(Math.min(pressedWordStart, offset), Math.max(pressedWordEnd, offset));
        } else {
            int fixed = dragging.start ? endOffset : startOffset;
            if (offset == fixed) return;
            dragging = offset < fixed ? startHandle : endHandle;
            updateRange(Math.min(offset, fixed), Math.max(offset, fixed));
        }
    }

    private int hitOffset(float x, float y) {
        float nearest = Float.MAX_VALUE;
        int offset = -1;
        int count = host.attachedRowCount();
        for (int i = 0; i < Math.max(1, count); i++) {
            BlockTextView row = count == 0 ? active : host.attachedRow(i);
            if (row == null || row.documentOwner != documentOwner) continue;
            long binding = row.binding;
            if (!usable(row) || row.binding != binding) continue;
            point[0] = x;
            point[1] = y;
            if (!host.overlayToText(row, point) || !finite(point) || row.binding != binding) continue;
            float distance = Math.max(0, Math.max(-point[1], point[1] - row.getHeight() + 1));
            if (distance < nearest) {
                int local = row.getOffsetForPosition(point[0], point[1]);
                if (local < 0 || local > row.length()) continue;
                offset = row.blockStart + local;
                if (distance == 0) return offset;
                nearest = distance;
            }
        }
        return offset;
    }

    private float edgeX() { return edgeSpeed(pointerX, 0, overlay.getWidth()); }
    private float edgeY() { return edgeSpeed(pointerY, host.topInset(), overlay.getHeight() - host.bottomInset()); }

    private float edgeSpeed(float value, int low, int high) {
        float zone = Math.min(dp(32), (high - low) / 4f);
        if (zone <= 0) return 0;
        if (value < low + zone) return -Math.min(1, (low + zone - value) / zone);
        if (value > high - zone) return Math.min(1, (value - high + zone) / zone);
        return 0;
    }

    private void postScrollFrame() {
        framePosted = true;
        overlay.postOnAnimationDelayed(scrollFrame, 8);
    }

    private void scrollDrag() {
        framePosted = false;
        if (!isDragging() || !valid()) return;
        long now = SystemClock.uptimeMillis();
        float step = dp(640) * Math.max(1, Math.min(32, now - lastScrollTime)) / 1000f;
        lastScrollTime = now;
        float dx = step * edgeX(), dy = step * edgeY();
        if ((dx != 0 || dy != 0) && host.scrollSelectionBy(dx, dy) && isDragging()) {
            resolveDrag();
            if (isDragging()) postScrollFrame();
        }
    }

    private void endDrag() {
        boolean captured = isDragging();
        dragging = null;
        dragPointer = -1;
        viewportDriving = false;
        overlay.removeCallbacks(scrollFrame);
        framePosted = false;
        if (!captured) return;
        ViewParent parent = overlay.getParent();
        if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
        if (mode != null && valid()) {
            syncNativeRange();
            if (mode != null) {
                mode.invalidate();
                onPreDraw();
            }
        }
    }

    private void updateRange(int start, int end) {
        if (start == startOffset && end == endOffset) return;
        ++selectionVersion;
        startOffset = start;
        endOffset = end;
        removeNativeSelection(activeText);
        host.invalidateSelectionRows();
    }

    private void removeNativeSelection(Spannable text) {
        if (text == null || Selection.getSelectionStart(text) < 0) return;
        boolean previous = changing;
        changing = true;
        try {
            Selection.removeSelection(text);
        } finally {
            changing = previous;
        }
    }

    private void syncNativeRange() {
        if (active == null || !ownsSelection(active, activeText, activeBinding, selectionVersion)) return;
        int start = localStart(active), end = localEnd(active);
        if (end <= start) return;
        boolean previous = changing;
        changing = true;
        try {
            Selection.setSelection(activeText, start, end);
        } finally {
            changing = previous;
        }
    }

    int selectionStart() { return startOffset; }
    int selectionEnd() { return endOffset; }

    private static int clampToRow(BlockTextView row, int offset) {
        return Math.max(0, Math.min(row.length(), offset - row.blockStart));
    }

    int localStart(BlockTextView row) {
        return startOffset < 0 || documentOwner != row.documentOwner ? -1 : clampToRow(row, startOffset);
    }

    int localEnd(BlockTextView row) {
        return startOffset < 0 || documentOwner != row.documentOwner ? -1 : clampToRow(row, endOffset);
    }


    private int dp(int value) {
        return Math.round(value * overlay.getResources().getDisplayMetrics().density);
    }

    private static boolean finite(float[] point) {
        return !Float.isNaN(point[0]) && !Float.isInfinite(point[0])
                && !Float.isNaN(point[1]) && !Float.isInfinite(point[1]);
    }

    boolean mapToAncestor(View view, ViewGroup ancestor, float[] point) {
        mapping.reset();
        if (!matrixToAncestor(view, ancestor, mapping)) return false;
        mapping.mapPoints(point);
        return finite(point);
    }

    boolean mapFromAncestor(View view, ViewGroup ancestor, float[] point) {
        mapping.reset();
        if (!matrixToAncestor(view, ancestor, mapping) || !mapping.invert(inverseMapping)) return false;
        inverseMapping.mapPoints(point);
        return finite(point);
    }

    private static boolean matrixToAncestor(View view, ViewGroup ancestor, Matrix matrix) {
        while (view != ancestor) {
            if (!(view.getParent() instanceof View)) return false;
            View parent = (View) view.getParent();
            matrix.postConcat(view.getMatrix());
            matrix.postTranslate(view.getLeft() - parent.getScrollX(), view.getTop() - parent.getScrollY());
            view = parent;
        }
        return true;
    }

    private final class Handle extends View {
        final boolean start;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float tipX, tipY;
        final Path drop = new Path();
        boolean lobeOnLeft;
        float localTipX, localTipY;

        Handle(boolean start) {
            super(overlay.getContext());
            this.start = start;
            setVisibility(View.INVISIBLE);
            setFocusable(false);
        }

        void placeAtTip(boolean left) {
            float radius = dp(22) / 2f;
            float x = Math.max(0, Math.min(tipX + (left ? -radius : radius) - dp(24), overlay.getWidth() - dp(48)));
            float y = Math.max(0, Math.min(tipY + radius - dp(24), overlay.getHeight() - dp(48)));
            setTranslationX(x);
            setTranslationY(y);
            if (lobeOnLeft != left || localTipX != tipX - x || localTipY != tipY - y || drop.isEmpty()) {
                lobeOnLeft = left;
                localTipX = tipX - x;
                localTipY = tipY - y;
                float center = localTipX + (left ? -radius : radius);
                drop.rewind();
                drop.addCircle(center, localTipY + radius, radius, Path.Direction.CCW);
                drop.addRect(Math.min(center, localTipX), localTipY, Math.max(center, localTipX),
                        localTipY + radius, Path.Direction.CCW);
                invalidate();
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            if (startOffset < 0) return;
            paint.setColor(drawing.handleColor);
            if (handleScale == 1f) {
                canvas.drawPath(drop, paint);
                return;
            }
            float radius = dp(22) / 2f;
            int save = canvas.save();
            canvas.scale(handleScale, handleScale, localTipX + (lobeOnLeft ? -radius : radius), localTipY + radius);
            canvas.drawPath(drop, paint);
            canvas.restoreToCount(save);
        }

        float hitDistance(float x, float y) {
            if (getVisibility() != View.VISIBLE || x < getX() || x >= getX() + getWidth()
                    || y < getY() || y >= getY() + getHeight()) return Float.POSITIVE_INFINITY;
            float radius = dp(22) / 2f;
            float dx = x - tipX + (lobeOnLeft ? radius : -radius);
            float dy = y - tipY - radius;
            return dx * dx + dy * dy;
        }
    }

    static class BlockTextView extends TextView {
        private final TextDocumentSelection bridge;
        private final GestureDetector gestures;
        private long binding;
        long documentOwner = -1;
        private float lastX, lastY;
        int blockStart;

        BlockTextView(android.content.Context context, TextDocumentSelection bridge) {
            super(context);
            this.bridge = bridge;
            setHighlightColor(Color.TRANSPARENT);
            gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent event) { return true; }
                @Override public void onLongPress(MotionEvent event) {
                    if (bridge.selectWord(BlockTextView.this, event.getX(), event.getY())) {
                        bridge.beginWordDrag(BlockTextView.this, event);
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    }
                }
                @Override public boolean onDoubleTap(MotionEvent event) {
                    return bridge.selectWord(BlockTextView.this, event.getX(), event.getY());
                }
                @Override public boolean onSingleTapUp(MotionEvent event) {
                    bridge.cancel();
                    performClick();
                    return true;
                }
            });
        }

        @Override protected void onDraw(Canvas canvas) {
            int start = bridge == null ? -1 : bridge.localStart(this);
            int end = bridge == null ? -1 : bridge.localEnd(this);
            if (start >= 0 && end > start && getLayout() != null) {
                int save = canvas.save();
                canvas.translate(getTotalPaddingLeft(), getTotalPaddingTop());
                bridge.drawing.draw(canvas, getLayout(), start, end,
                        blockStart + start == bridge.startOffset,
                        blockStart + end == bridge.endOffset);
                canvas.restoreToCount(save);
            }
            super.onDraw(canvas);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            lastX = event.getX();
            lastY = event.getY();
            if (event.getPointerCount() > 1 || !bridge.usable(this)) {
                cancelGesture();
                return false;
            }
            gestures.onTouchEvent(event);
            int action = event.getActionMasked();
            if (bridge.isDragging() && bridge.dragging == null && !bridge.viewportDriving) {
                if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
                    bridge.point[0] = lastX;
                    bridge.point[1] = lastY;
                    if (bridge.host.textToOverlay(this, bridge.point)) bridge.dragTo(bridge.point[0], bridge.point[1]);
                }
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) bridge.endDrag();
            }
            return true;
        }

        private void cancelGesture() {
            if (gestures == null) return;
            long now = SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
            gestures.onTouchEvent(cancel);
            cancel.recycle();
        }

        @Override public boolean performClick() { return super.performClick(); }

        @Override public boolean performLongClick() {
            return bridge.selectWord(this, lastX, lastY);
        }

        @Override public ActionMode startActionMode(ActionMode.Callback callback, int type) {
            return callback == bridge.modeCallback && type == ActionMode.TYPE_FLOATING
                    ? super.startActionMode(callback, type) : null;
        }

        @Override public ActionMode startActionMode(ActionMode.Callback callback) {
            return startActionMode(callback, ActionMode.TYPE_PRIMARY);
        }

        @Override protected void onSelectionChanged(int start, int end) {
            super.onSelectionChanged(start, end);
            if (bridge != null) bridge.changed(this);
        }

        @Override protected void onFocusChanged(boolean focused, int direction, Rect previous) {
            super.onFocusChanged(focused, direction, previous);
            if (!focused && bridge != null && bridge.active == this && documentOwner == -1) bridge.cancel();
        }

        @Override protected void onDetachedFromWindow() {
            bridge.beforeRebind(this);
            super.onDetachedFromWindow();
        }

        @Override public boolean onTextContextMenuItem(int id) {
            return bridge.contextItem(this, id);
        }

        private boolean accessibilitySelectionTarget(CharSequence text, long binding, long version) {
            return text instanceof Spannable && this.binding == binding && getText() == text
                    && bridge.selectionVersion == version && bridge.usable(this)
                    && this.binding == binding && getText() == text && bridge.selectionVersion == version;
        }

        @Override public boolean performAccessibilityAction(int action, Bundle arguments) {
            final CharSequence text = getText();
            final long binding = this.binding;
            long version = bridge.selectionVersion;
            if (!bridge.host.allowCopy(this)
                    && (isSelectionAction(action, arguments) || !isReadingAction(action))) return false;
            if (action == AccessibilityNodeInfo.ACTION_COPY) return bridge.contextItem(this, android.R.id.copy);
            if (action == AccessibilityNodeInfo.ACTION_CUT) return false;
            if (action == AccessibilityNodeInfo.ACTION_SET_SELECTION) {
                if (!accessibilitySelectionTarget(text, binding, version)) return false;
                int start = arguments == null ? -1 : arguments.getInt(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, -1);
                int end = arguments == null ? -1 : arguments.getInt(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, -1);
                final boolean clear = start == -1 && end == -1;
                if (!clear && (start < 0 || end < start || end > text.length())) return false;
                if (clear || start == end) {
                    final boolean wasChanging = bridge.changing;
                    bridge.changing = true;
                    try {
                        if (bridge.startOffset >= 0 && bridge.documentOwner == documentOwner) {
                            bridge.cancel();
                            ++version;
                        }
                        if (!accessibilitySelectionTarget(text, binding, version)
                                || !clear && start > text.length()) return false;
                        if (clear) Selection.removeSelection((Spannable) text);
                        else Selection.setSelection((Spannable) text, start);
                        return accessibilitySelectionTarget(text, binding, version);
                    } finally {
                        bridge.changing = wasChanging;
                    }
                }
                return bridge.select(this, start, end);
            }
            return super.performAccessibilityAction(action, arguments);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            int start = bridge.localStart(this), end = bridge.localEnd(this);
            if (start >= 0 && end > start && bridge.usable(this)) {
                info.setTextSelection(start, end);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_COPY);
            }
            if (!bridge.host.allowCopy(this)) {
                if (android.os.Build.VERSION.SDK_INT >= 33) info.setTextSelectable(false);
                info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_SELECTION);
                info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_COPY);
                info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CUT);
                for (AccessibilityNodeInfo.AccessibilityAction action
                        : new java.util.ArrayList<>(info.getActionList())) {
                    if (!isReadingAction(action.getId())) info.removeAction(action);
                }
            }
        }

        private static boolean isReadingAction(int action) {
            return action == AccessibilityNodeInfo.ACTION_FOCUS
                    || action == AccessibilityNodeInfo.ACTION_CLEAR_FOCUS
                    || action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS
                    || action == AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS
                    || action == AccessibilityNodeInfo.ACTION_CLICK
                    || action == AccessibilityNodeInfo.ACTION_LONG_CLICK
                    || action == AccessibilityNodeInfo.ACTION_NEXT_AT_MOVEMENT_GRANULARITY
                    || action == AccessibilityNodeInfo.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY
                    || action == AccessibilityNodeInfo.ACTION_NEXT_HTML_ELEMENT
                    || action == AccessibilityNodeInfo.ACTION_PREVIOUS_HTML_ELEMENT
                    || action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    || action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId();
        }

        private static boolean isSelectionAction(int action, Bundle arguments) {
            return action == AccessibilityNodeInfo.ACTION_SET_SELECTION
                    || action == AccessibilityNodeInfo.ACTION_COPY || action == AccessibilityNodeInfo.ACTION_CUT
                    || arguments != null && arguments.getBoolean(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_EXTEND_SELECTION_BOOLEAN)
                    && (action == AccessibilityNodeInfo.ACTION_NEXT_AT_MOVEMENT_GRANULARITY
                    || action == AccessibilityNodeInfo.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY);
        }
    }
}
