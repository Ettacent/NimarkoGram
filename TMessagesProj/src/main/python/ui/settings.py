# Modifications Copyright (C) 2026 Ettacent
from dataclasses import dataclass, field
from typing import List, Callable, Any, Optional
from android.view import View
from app.nimarkogram.messenger.plugins import PluginsConstants

@dataclass
class Switch:
    key: str
    text: str
    default: bool
    subtext: str = None
    icon: str = None
    on_change: Callable[[bool], None] = field(default=None, compare=False, repr=False)
    type: str = field(default=PluginsConstants.Settings.TYPE_SWITCH, init=False)
    on_long_click: Callable[[View], None] = field(default=None, compare=False, repr=False)
    link_alias: str = None

@dataclass
class Selector:
    key: str
    text: str
    default: int
    items: List[str]
    icon: str = None
    on_change: Callable[[int], None] = field(default=None, compare=False, repr=False)
    type: str = field(default=PluginsConstants.Settings.TYPE_SELECTOR, init=False)
    on_long_click: Callable[[View], None] = field(default=None, compare=False, repr=False)
    link_alias: str = None

@dataclass
class Input:
    key: str
    text: str
    default: str = ''
    subtext: str = None
    icon: str = None
    on_change: Callable[[str], None] = field(default=None, compare=False, repr=False)
    type: str = field(default=PluginsConstants.Settings.TYPE_INPUT, init=False)
    on_long_click: Callable[[View], None] = field(default=None, compare=False, repr=False)
    link_alias: str = None

@dataclass
class Text:
    text: str
    subtext: str = None
    icon: str = None
    accent: bool = False
    red: bool = False
    on_click: Callable[[View], None] = field(default=None, compare=False, repr=False)
    create_sub_fragment: Callable[[], List[Any]] = field(default=None, compare=False, repr=False)
    type: str = field(default=PluginsConstants.Settings.TYPE_TEXT, init=False)
    on_long_click: Callable[[View], None] = field(default=None, compare=False, repr=False)
    link_alias: str = None

@dataclass
class Header:
    text: str
    type: str = field(default=PluginsConstants.Settings.TYPE_HEADER, init=False)

@dataclass
class Divider:
    text: str = None
    type: str = field(default=PluginsConstants.Settings.TYPE_DIVIDER, init=False)
    
@dataclass
class EditText:
    key: str
    hint: str
    default: str = ''
    multiline: bool = False
    max_length: int = 256
    mask: str = None
    on_change: Callable[[str], None] = field(default=None, compare=False, repr=False)
    type: str = field(default=PluginsConstants.Settings.TYPE_EDIT_TEXT, init=False)

@dataclass
class _CustomRow:
    """
    A settings row that renders a plugin-supplied Android View.

    ``create_view(context)`` must return an ``android.view.View`` and is called
    when the row is bound. ``bind_view(view)`` (optional) runs afterwards to
    (re)populate it. ``on_click`` / ``on_long_click`` fire on row interaction.
    """
    create_view: Callable[[Any], View] = field(default=None, compare=False, repr=False)
    bind_view: Callable[[View], None] = field(default=None, compare=False, repr=False)
    
    view: View = field(default=None, compare=False, repr=False)
    item: Any = None
    text: str = None
    subtext: str = None
    divider: bool = False
    on_click: Callable[[View], None] = field(default=None, compare=False, repr=False)
    on_long_click: Callable[[View], None] = field(default=None, compare=False, repr=False)
    link_alias: str = None
    type: str = field(default=PluginsConstants.Settings.TYPE_CUSTOM, init=False)

    factory: Any = field(default=None, compare=False, repr=False)
    factory_args: Any = field(default=None, compare=False, repr=False)
    create_sub_fragment: Optional[Callable] = field(default=None, compare=False, repr=False)

    def __post_init__(self):
        
        if self.view is not None and self.create_view is None and self.item is None and self.factory is None:
            _prebuilt = self.view
            self.create_view = lambda context, _v=_prebuilt: _v
        if self.factory is not None:
            from app.nimarkogram.messenger.plugins.models import CustomSetting
            if not isinstance(getattr(self.factory, "java", self.factory), CustomSetting.Factory):
                raise ValueError("factory must supply a native CustomSetting.Factory")


class Custom(_CustomRow):
    """Custom row with native item/view/factory or legacy create/bind callbacks."""

    def __init__(self, *args, **kwargs):
        if args and self._native_positional(args):
            self._init_native(*args, **kwargs)
        else:
            super().__init__(*args, **kwargs)

    @staticmethod
    def _native_positional(args):
        from org.telegram.ui.Components import UItem
        if isinstance(args[0], UItem) or (len(args) > 1 and isinstance(args[1], View)):
            return True
        if len(args) > 2 and args[2] is not None:
            from app.nimarkogram.messenger.plugins.models import CustomSetting
            return isinstance(getattr(args[2], "java", args[2]), CustomSetting.Factory)
        return False

    def _init_native(self, item=None, view=None, factory=None, factory_args=None, on_click=None,
                     on_long_click=None, create_sub_fragment=None, link_alias=None):
        super().__init__(item=item, view=view, factory=factory, factory_args=factory_args, on_click=on_click,
                         on_long_click=on_long_click, create_sub_fragment=create_sub_fragment, link_alias=link_alias)


def _handler_property(name):
    def get(peer):
        return getattr(peer.java, "get" + name + "Handler")()

    def set_value(peer, callback):
        getattr(peer.java, "set" + name + "Handler")(callback)

    return property(get, set_value)


class _FactoryPeer:
    attached_view_handler = _handler_property("AttachedView")
    equals_handler = _handler_property("Equals")
    content_equals_handler = _handler_property("ContentEquals")
    on_click_handler = _handler_property("OnClick")
    on_long_click_handler = _handler_property("OnLongClick")

    def __init__(self, factory, item, view, bind):
        self.java = factory
        self.create_item_fn, self.create_view_fn, self.bind_view_fn = item, view, bind

    def jrelease(self):
        released = self.java.release()
        self.create_item_fn = self.create_view_fn = self.bind_view_fn = None
        return released

    def __getattr__(self, name):
        return getattr(self.java, name)


def _legacy_callback(fn, first, args, kwargs):
    if fn is None:
        return None
    if args or kwargs:
        from inspect import signature
        try:
            sig = signature(fn)
        except (ValueError, TypeError):
            try:
                return fn(first, *args, **kwargs)
            except TypeError:
                return fn(first)
        try:
            sig.bind(first, *args, **kwargs)
        except TypeError:
            sig.bind(first)
            return fn(first)
    return fn(first, *args, **kwargs)


class SimpleSettingFactory:
    """Reusable native row. Accepts full adapter callbacks or the legacy named factory."""

    def __init__(self, *args, **kwargs):
        self._legacy = not (
            (args and callable(args[0])) or "create_view" in kwargs or "bind_view" in kwargs
        )
        if self._legacy:
            self._init_legacy(*args, **kwargs)
        else:
            self._init_adapter(*args, **kwargs)
        from app.nimarkogram.messenger.plugins.models import RuntimeSettingsFactory
        from plugin_runtime import capture_callback_owner
        self.instance = _FactoryPeer(RuntimeSettingsFactory(
            capture_callback_owner(), self, self._legacy, self.is_clickable, self.is_shadow),
            self.create_item, self.create_view, self.bind_view)
        self.instance.setAttachedViewHandler(self.attached_view)
        self.instance.setEqualsHandler(self.equals)
        self.instance.setContentEqualsHandler(self.content_equals)
        self.instance.setOnClickHandler(self.on_click)
        self.instance.setOnLongClickHandler(self.on_long_click)

    def _init_adapter(self, create_view, bind_view, *, is_clickable=False, is_shadow=False,
                      create_item=None, on_click=None, on_long_click=None, attached_view=None,
                      equals=None, content_equals=None):
        self.create_view, self.bind_view = create_view, bind_view
        self.create_item = create_item
        self.is_clickable, self.is_shadow = is_clickable, is_shadow
        self.on_click, self.on_long_click = on_click, on_long_click
        self.attached_view = attached_view
        self.equals, self.content_equals = equals, content_equals

    def _init_legacy(self, custom_name=None, create_view_fn=None, bind_view_fn=None,
                     attached_view_handler=None, equals_handler=None, content_equals_handler=None,
                     is_clickable=True, is_shadow=False, on_click_handler=None,
                     on_long_click_handler=None, link_alias=None):
        self.custom_name, self.link_alias = custom_name, link_alias
        self.create_view_fn, self.bind_view_fn = create_view_fn, bind_view_fn
        self.on_click_handler, self.on_long_click_handler = on_click_handler, on_long_click_handler
        self.attached_view_handler = attached_view_handler
        self.equals_handler, self.content_equals_handler = equals_handler, content_equals_handler
        self._init_adapter(create_view_fn, bind_view_fn, is_clickable=is_clickable, is_shadow=is_shadow,
                           on_click=on_click_handler, on_long_click=on_long_click_handler,
                           attached_view=attached_view_handler, equals=equals_handler,
                           content_equals=content_equals_handler)

    def release(self):
        return self.instance.jrelease()

    def __call__(self, *args, **kwargs):
        if self.instance.java.isReleased():
            raise RuntimeError("Settings factory has been released")
        options = kwargs.copy() if self._legacy else kwargs
        create_sub_fragment = options.pop("create_sub_fragment", None)
        link_alias = options.pop("link_alias", None)
        if not self._legacy and options:
            raise TypeError("Unexpected row keyword: " + next(iter(options)))
        if self._legacy:
            if not callable(create_sub_fragment):
                create_sub_fragment = None
            if not isinstance(link_alias, str):
                link_alias = None
        row = Custom(factory=self.instance.java,
                     factory_args=self.instance.java.packArgs(args) if args else None,
                     create_sub_fragment=create_sub_fragment, link_alias=link_alias)
        if self._legacy:
            row.create_view = lambda context: _legacy_callback(self.create_view_fn, context, args, kwargs)
            if self.bind_view_fn is not None:
                row.bind_view = lambda view: _legacy_callback(self.bind_view_fn, view, args, kwargs)
            row.link_alias = self.link_alias if link_alias is None else link_alias
            row.on_click = self.on_click_handler if self.is_clickable else None
            row.on_long_click = self.on_long_click_handler
            row.divider = not self.is_shadow
            for name in ("custom_name", "attached_view_handler", "equals_handler",
                         "content_equals_handler", "is_clickable", "is_shadow"):
                setattr(row, name, getattr(self, name))
        return row

    def create(self, *args, **kwargs):
        return self(*args, **kwargs)

    def _item(self, plugin, setting, args):
        create_item = self.instance.create_item_fn
        if create_item is not None:
            return create_item(plugin, setting, args)
        from org.telegram.ui.Components import UItem
        item = UItem(self.instance.java.viewType, False)
        item.object = args
        return item

    def _legacy_view(self, context, item):
        return item.settingItem.getCreateViewCallback()(context)

    def _legacy_bind(self, view, item):
        bind = item.settingItem.getBindViewCallback()
        if bind is not None:
            bind(view)
