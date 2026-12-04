/* Modifications Copyright (C) 2026 Ettacent */
package com.exteragram.messenger.plugins.models;

import android.view.View;

import com.chaquo.python.PyObject;

import app.nimarkogram.messenger.plugins.Plugin;

import org.telegram.ui.Components.UItem;

public class CustomSetting extends app.nimarkogram.messenger.plugins.models.CustomSetting {
    public CustomSetting(UItem item, PyObject click, PyObject page, PyObject longClick, String alias) {
        super(item, click, page, longClick, alias);
    }

    public CustomSetting(View view, PyObject click, PyObject page, PyObject longClick, String alias) {
        super(view, click, page, longClick, alias);
    }

    public CustomSetting(Factory<?> factory, PyObject click, PyObject page, PyObject longClick, String alias) {
        super(factory, click, page, longClick, alias);
    }

    public CustomSetting(Factory<?> factory, PyObject args, PyObject click, PyObject page, PyObject longClick, String alias) {
        super(factory, args, click, page, longClick, alias);
    }

    @Override public PyObject getOnClickCallback() { return super.getOnClickCallback(); }
    @Override public void setOnClickCallback(PyObject callback) { super.setOnClickCallback(callback); }
    @Override public PyObject getCreateSubFragmentCallback() { return super.getCreateSubFragmentCallback(); }
    @Override public void setCreateSubFragmentCallback(PyObject callback) { super.setCreateSubFragmentCallback(callback); }
    @Override public UItem getItem() { return super.getItem(); }
    @Override public void setItem(UItem item) { super.setItem(item); }
    @Override public PyObject getFactoryArgs() { return super.getFactoryArgs(); }
    @Override public void setFactoryArgs(PyObject args) { super.setFactoryArgs(args); }

    @Override public Factory<?> getFactory() {
        return (Factory<?>) super.getFactory();
    }

    public void setFactory(Factory<?> factory) {
        super.setFactory(factory);
    }

    public static abstract class Factory<V extends View>
            extends app.nimarkogram.messenger.plugins.models.CustomSetting.Factory<V> {

        @Override
        public UItem create(Plugin plugin, app.nimarkogram.messenger.plugins.models.CustomSetting setting, PyObject args) {
            return create(plugin, (CustomSetting) setting, args);
        }

        public UItem create(Plugin plugin, CustomSetting setting, PyObject args) {
            return create(com.exteragram.messenger.plugins.Plugin.fromReal(plugin), setting, args);
        }

        public UItem create(com.exteragram.messenger.plugins.Plugin plugin, CustomSetting setting, PyObject args) {
            return null;
        }

        @Override public void onClick(Plugin plugin, UItem item, View view) {
            onClick(com.exteragram.messenger.plugins.Plugin.fromReal(plugin), item, view);
        }

        public void onClick(com.exteragram.messenger.plugins.Plugin plugin, UItem item, View view) {}

        @Override public void onLongClick(Plugin plugin, UItem item, View view) {
            onLongClick(com.exteragram.messenger.plugins.Plugin.fromReal(plugin), item, view);
        }

        public void onLongClick(com.exteragram.messenger.plugins.Plugin plugin, UItem item, View view) {}
    }
}
