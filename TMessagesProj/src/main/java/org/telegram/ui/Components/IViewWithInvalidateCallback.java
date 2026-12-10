package org.telegram.ui.Components;

public interface IViewWithInvalidateCallback {
    void listenInvalidate(Runnable callback);
}
