/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components.blur3;

import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.utils.glass.source.GlassSource;
import org.telegram.ui.Components.chat.ViewPositionWatcher;
import org.telegram.utils.glass.GlassEngine;
import java.lang.ref.WeakReference;
import java.util.IdentityHashMap;
import java.util.WeakHashMap;

import me.vkryl.core.reference.ReferenceList;

public class BlurredBackgroundDrawableViewFactory {
    private static final ReferenceList<BlurredBackgroundDrawableViewFactory> factories = new ReferenceList<>();
    private final ReferenceList<BlurredBackgroundDrawable> createdDrawables = new ReferenceList<>();
    private static final WeakHashMap<ReferenceList<View>, WeakHashMap<Binding, Boolean>> linkedOwners = new WeakHashMap<>();

    private static final class Binding extends WeakReference<View> {
        final ReferenceList<View> views;
        final ReferenceList<BlurredBackgroundDrawable> drawables;
        WeakReference<ViewPositionWatcher.OnChangedListener> listener;
        WeakReference<?> tracker;

        Binding(View view, ReferenceList<View> views, ReferenceList<BlurredBackgroundDrawable> drawables) {
            super(view);
            this.views = views;
            this.drawables = drawables;
        }
    }

    private final WeakHashMap<BlurredBackgroundDrawable, Binding> drawableViews = new WeakHashMap<>();
    private final GlassSource glassSource;
    private final GlassSource frostedSource;
    private final GlassSource staticSource;
    private int outsetX, outsetY;

    public BlurredBackgroundDrawableViewFactory(GlassSource source) {
        this(source, source, source);
    }
    public static void invalidateGlassSettings() {
        IdentityHashMap<View, Boolean> views = new IdentityHashMap<>();
        IdentityHashMap<ReferenceList<View>, Boolean> linked = new IdentityHashMap<>();
        for (BlurredBackgroundDrawableViewFactory factory : factories) {
            for (BlurredBackgroundDrawable drawable : factory.createdDrawables) {
                drawable.invalidateDisplayList();
                drawable.updateColors();
                if (drawable.getColorProvider() == null) drawable.invalidateSelf();
                final WeakReference<View> viewRef = factory.drawableViews.get(drawable);
                final View view = viewRef != null ? viewRef.get() : null;
                if (view != null) views.put(view, Boolean.TRUE);
            }
            if (factory.linkedViews != null && linked.put(factory.linkedViews, Boolean.TRUE) == null) {
                for (View view : factory.linkedViews) views.put(view, Boolean.TRUE);
            }
            factory.dispatchSourcePositionChange();
            if (factory.engine != null) {
                factory.engine.invalidate();
            }
        }
        for (View view : views.keySet()) view.invalidate();
    }

    public static boolean isLiquidGlassEnabled() {
        return GlassEngine.getCurrentGlassSettings().isLiquidGlassEnabled;
    }

    public BlurredBackgroundDrawableViewFactory(GlassSource glassSource, GlassSource frostedSource, GlassSource staticSource) {
        this.glassSource = glassSource;
        this.frostedSource = frostedSource;
        this.staticSource = staticSource;
        factories.add(this);
    }

    public GlassSource getSource() {
        return glassSource;
    }

    public GlassSource getFrostedSource() {
        return frostedSource;
    }

    public GlassSource getStaticSource() {
        return staticSource;
    }

    public BlurredBackgroundDrawableViewFactory(ViewPositionWatcher watcher, ViewGroup parent, GlassSource source) {
        this(source);
        setSourceRootView(watcher, parent);
    }

    public void setSourceRootView(ViewPositionWatcher watcher, ViewGroup parent) {
        this.viewPositionWatcher = watcher;
        this.parent = parent;
    }
    public void setGlassEngine(GlassEngine engine) {
        this.engine = engine;
    }
    public void setOutset(int outset) {
        setOutset(outset, outset);
    }
    public void setOutset(int dx, int dy) {
        outsetX = dx;
        outsetY = dy;
    }

    private @Nullable ReferenceList<BlurredBackgroundDrawable> linkedDrawables;
    private @Nullable ReferenceList<View> linkedViews;
    private @Nullable ViewPositionWatcher viewPositionWatcher;
    private @Nullable ViewGroup parent;
    private @Nullable GlassEngine engine;
    public View getSourceRootView() {
        return parent;
    }

    public void setLinkedViewsRef(@Nullable ReferenceList<View> linkedViews) {
        this.linkedViews = linkedViews;
    }

    public void setLinkedDrawablesRef(@Nullable ReferenceList<BlurredBackgroundDrawable> linkedDrawables) {
        this.linkedDrawables = linkedDrawables;
    }

    public void invalidateAllLinkedViews() {
        if (linkedViews != null) {
            for (View v : linkedViews) {
                v.invalidate();
            }
        }
    }
    private static void unlink(Binding binding, View owner) {
        if (binding.views == null) return;
        WeakHashMap<Binding, Boolean> owners = linkedOwners.get(binding.views);
        if (owners == null) return;
        owners.remove(binding);
        if (owner == null) return;
        for (Binding other : owners.keySet()) {
            if (other.get() == owner) return;
        }
        binding.views.remove(owner);
    }

    public void release(View view, BlurredBackgroundDrawable drawable) {
        Binding binding = drawableViews.remove(drawable);
        if (binding == null) return;
        createdDrawables.remove(drawable);
        View owner = binding.get();
        binding.clear();
        Object tracker = binding.tracker == null ? null : binding.tracker.get();
        if (tracker instanceof ViewPositionWatcher watcher) {
            ViewPositionWatcher.OnChangedListener listener = binding.listener.get();
            if (owner != null && listener != null) watcher.unsubscribe(owner, listener);
        } else if (tracker instanceof GlassEngine registered) {
            if (owner != null) registered.unregisterDrawable(owner, drawable);
            else registered.unregisterDrawable(drawable);
            registered.invalidate();
        }
        unlink(binding, owner);
        if (binding.drawables != null) binding.drawables.remove(drawable);
        drawable.setAlpha(0);
        drawable.setCallback(null);
        dispatchSourcePositionChange();
    }

    private void dispatchSourcePositionChange() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        if (glassSource instanceof org.telegram.utils.glass.source.GlassSourceRenderNode) {
            ((org.telegram.utils.glass.source.GlassSourceRenderNode) glassSource).dispatchOnDrawablesRelativePositionChange();
        }
        if (frostedSource != glassSource && frostedSource instanceof org.telegram.utils.glass.source.GlassSourceRenderNode) {
            ((org.telegram.utils.glass.source.GlassSourceRenderNode) frostedSource).dispatchOnDrawablesRelativePositionChange();
        }
    }

    private boolean isLiquidGlassEffectAllowed;

    public void setLiquidGlassEffectAllowed(boolean liquidGlassEffectAllowed) {
        isLiquidGlassEffectAllowed = liquidGlassEffectAllowed;
    }
    public boolean supportsLiquidGlass() {
        return isLiquidGlassEffectAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && glassSource instanceof DrawableOwner;
    }

    public BlurredBackgroundDrawable create() {
        return create(null);
    }

    public BlurredBackgroundDrawable create(View view) {
        return create(view, null);
    }

    public interface DrawableOwner {
        BlurredBackgroundDrawable createDrawable();

        default void attachDrawable(BlurredBackgroundDrawable drawable) {

        }
    }

    public static BlurredBackgroundDrawable createDrawable(GlassSource source) {
        if (source instanceof DrawableOwner) {
            return ((DrawableOwner) source).createDrawable();
        }
        return new BlurredBackgroundDrawable(source);
    }

    private BlurredBackgroundDrawable createDrawable() {
        if (glassSource == frostedSource && frostedSource == staticSource) {
            return createDrawable(glassSource);
        }
        final BlurredBackgroundDrawable drawable = new BlurredBackgroundDrawable(glassSource, frostedSource, staticSource);
        attach(glassSource, drawable);
        if (frostedSource != glassSource) {
            attach(frostedSource, drawable);
        }
        if (staticSource != glassSource && staticSource != frostedSource) {
            attach(staticSource, drawable);
        }
        return drawable;
    }

    private static void attach(GlassSource source, BlurredBackgroundDrawable drawable) {
        if (source instanceof DrawableOwner) {
            ((DrawableOwner) source).attachDrawable(drawable);
        }
    }
    public BlurredBackgroundDrawable create(View view, boolean multiwindow) {
        return create(view, null, multiwindow);
    }

    public BlurredBackgroundDrawable create(View view, BlurredBackgroundColorProvider provider) {
        return create(view, provider, false);
    }

    public BlurredBackgroundDrawable create(View view, BlurredBackgroundColorProvider provider, boolean multiwindow) {
        return create(view, provider, multiwindow, true);
    }
    public BlurredBackgroundDrawable createForOverlay(View view, BlurredBackgroundColorProvider provider) {
        return create(view, provider, false, false);
    }
    protected BlurredBackgroundDrawable decorateDrawable(View view, BlurredBackgroundDrawable drawable) {
        return drawable;
    }
    private BlurredBackgroundDrawable create(View view, BlurredBackgroundColorProvider provider, boolean multiwindow, boolean trackPosition) {
        final BlurredBackgroundDrawable drawable = decorateDrawable(view, createDrawable());
        createdDrawables.add(drawable);
        Binding binding = new Binding(view, linkedViews, linkedDrawables);
        drawableViews.put(drawable, binding);
        if (isLiquidGlassEffectAllowed) {
            drawable.setLiquidGlassEffectAllowed();
        }

        drawable.setColorProvider(provider);
        drawable.setOutset(outsetX, outsetY);

        if (linkedViews != null && view != null) {
            linkedOwners.computeIfAbsent(linkedViews, key -> new WeakHashMap<>()).put(binding, Boolean.TRUE);
            linkedViews.add(view);
        }

        if (!multiwindow && engine != null && view != null) {
            binding.tracker = new WeakReference<>(engine);
            if (trackPosition) {
            engine.registerDrawable(view, drawable);
            } else {
                engine.registerDrawableWithExplicitSourceOffset(view, drawable);
            }
        }
        if (trackPosition && (engine == null || multiwindow) && viewPositionWatcher != null && parent != null && view != null) {
            binding.tracker = new WeakReference<>(viewPositionWatcher);
            ViewPositionWatcher.OnChangedListener listener = (v, pos) -> {
                if (binding.get() != v) return;
                float x = pos.left + ViewPositionWatcher.glassSourceCorrectionX(v);
                if (binding.get() != v) return;
                drawable.setSourceOffset(x, pos.top);
                if (binding.get() == v && drawable.getAlpha() != 0) v.invalidate();
            };
            binding.listener = new WeakReference<>(listener);
            viewPositionWatcher.subscribe(view, parent, listener, multiwindow);
        }

        if (linkedDrawables != null) {
            linkedDrawables.add(drawable);
        }

        return drawable;
    }
}
