package org.telegram.ui.ActionBar;

import android.graphics.Paint;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;

public final class ServiceFill {

    private final Paint[] paints = new Paint[ServiceType.values().length];

    {
        for (int i = 0; i < paints.length; i++) {
            paints[i] = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        }
    }

    private @Nullable Theme.ResourcesProvider resourcesProvider;
    private float width, height, x, y;

    public ServiceFill(@Nullable Theme.ResourcesProvider resourcesProvider) {
        this.resourcesProvider = resourcesProvider;
    }

    public void setResourcesProvider(@Nullable Theme.ResourcesProvider resourcesProvider) {
        this.resourcesProvider = resourcesProvider;
    }

    public @NonNull ServiceBackground getBackground() {
        return Theme.getServiceBackground(resourcesProvider);
    }

    public void setPosition(float width, float height, float x, float y) {
        this.width = width;
        this.height = height;
        this.x = x;
        this.y = y;
    }

    public @NonNull Paint getPaint(@NonNull ServiceType type, float alpha) {
        final Paint paint = paints[type.ordinal()];
        apply(type, paint, alpha);
        return paint;
    }

    public void apply(@NonNull ServiceType type, @NonNull Paint paint, float alpha) {
        getBackground().apply(type, paint, placeWidth(), placeHeight(), x, y, alpha);
    }

    public void applyRaw(@NonNull ServiceType type, @NonNull Paint paint, float alpha) {
        getBackground().applyRaw(type, paint, placeWidth(), placeHeight(), x, y, alpha);
    }

    private float placeWidth() {
        return width > 0 ? width : AndroidUtilities.displaySize.x;
    }

    private float placeHeight() {
        return height > 0 ? height : AndroidUtilities.displaySize.y;
    }
}
