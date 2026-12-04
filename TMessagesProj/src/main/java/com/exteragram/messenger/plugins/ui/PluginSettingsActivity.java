/* Modifications Copyright (C) 2026 Ettacent */
package com.exteragram.messenger.plugins.ui;

import android.content.Context;
import android.view.View;

import app.nimarkogram.messenger.plugins.Plugin;
import app.nimarkogram.messenger.plugins.models.SettingItem;

import com.chaquo.python.PyObject;

import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;
import java.util.List;

public class PluginSettingsActivity extends app.nimarkogram.messenger.plugins.ui.PluginSettingsActivity {
    public PluginSettingsActivity(Plugin plugin) {
        super(plugin);
    }

    public PluginSettingsActivity(Plugin plugin, String name) {
        super(plugin, name);
    }

    public PluginSettingsActivity(com.exteragram.messenger.plugins.Plugin plugin) {
        super(plugin);
    }

    public PluginSettingsActivity(com.exteragram.messenger.plugins.Plugin plugin, String name) {
        super(plugin, name);
    }

    public PluginSettingsActivity(Plugin plugin, String title, List<SettingItem> definitions, PyObject callback) {
        super(plugin, title, definitions, callback);
    }

    public PluginSettingsActivity(Plugin plugin, String title, List<SettingItem> definitions, PyObject callback,
                                  String target) {
        super(plugin, title, definitions, callback, target);
    }

    @Override
    public View createView(Context context) {
        return super.createView(context);
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        super.fillItems(items, adapter);
    }
}
