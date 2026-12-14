# Modifications Copyright (C) 2026 Ettacent

from utils import metadata_parser as _mp
from extera_utils.get_caller import get_plugin_id

def _resolve_path(plugin):
    
    if plugin and ('/' in plugin or plugin.endswith('.py')):
        return plugin
    pid = plugin or get_plugin_id()
    if not pid:
        return None
    try:
        from app.nimarkogram.messenger.plugins import PluginsController
        return PluginsController.getInstance().getPluginPath(pid)
    except Exception:
        return None

def get_metadata(plugin=None):
    path = _resolve_path(plugin)
    if not path:
        return {}
    try:
        return _mp.get_metadata(path)
    except Exception:
        return {}
