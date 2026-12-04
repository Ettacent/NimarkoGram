# Modifications Copyright (C) 2026 Ettacent

"""Structured logging for Python plugins."""

from collections.abc import Mapping
from enum import IntEnum
from functools import partialmethod
import reprlib
import sys
import threading
import time
import traceback as _traceback

__all__ = ["LogLevel", "LogRecord", "Logger", "get_logger", "dump"]


class LogLevel(IntEnum):
    VERBOSE = 2
    DEBUG = 3
    INFO = 4
    WARNING = 5
    ERROR = 6
    OFF = 100


def _level(value):
    try:
        if isinstance(value, str):
            return LogLevel[value.strip().upper()]
        return LogLevel(value)
    except (ValueError, KeyError, TypeError):
        raise ValueError(f"Unknown log level {value!r}") from None


def _default_level():
    from app.nimarkogram.messenger import AppConfig
    return LogLevel.DEBUG if AppConfig.pluginsDevMode else LogLevel.INFO


class LogRecord:
    def __init__(self, level, tag, message, location, tb, created):
        self.level = level
        self.tag = tag
        self.message = message
        self.location = location
        self.traceback = tb
        self.created = created

    @property
    def text(self):
        message = f"[{self.location}] {self.message}" if self.location else self.message
        return f"{message}\n{self.traceback}" if self.traceback else message


def dump(obj, depth=2, max_items=20):
    printer = reprlib.Repr()
    printer.maxlevel = max(0, int(depth))
    for name in ("maxdict", "maxlist", "maxtuple", "maxset", "maxfrozenset", "maxarray", "maxdeque"):
        setattr(printer, name, max(0, int(max_items)))
    return printer.repr(obj)


_lock = threading.RLock()
_dispatch = threading.local()


class Logger:
    def __init__(self, tag, *, show_location=True):
        if not isinstance(tag, str) or not tag:
            raise ValueError("A logger needs a non-empty tag")
        self._tag = tag
        self._show_location = show_location
        self._level = None
        self._parent = None
        self._children = {}
        self._handlers = ()
        self._tree = self
        self._owner = None
        self._retirement_registered = False
        self._closed = False

    @property
    def tag(self):
        return self._tag

    @property
    def level(self):
        return self._level

    @level.setter
    def level(self, value):
        self._level = None if value is None else _level(value)

    @property
    def effective_level(self):
        current = self
        while current is not None:
            if current.level is not None:
                return current.level
            current = current._parent
        return _default_level()

    def is_enabled_for(self, level):
        level = _level(level)
        return self.effective_level <= level < LogLevel.OFF

    def child(self, name):
        current = self
        with _lock:
            for part in str(name).split("."):
                if not part:
                    continue
                child = current._children.get(part)
                if child is None:
                    child = Logger(f"{current.tag}.{part}", show_location=self._show_location)
                    child._parent = current
                    child._tree = self._tree
                    current._children[part] = child
                current = child
        return current

    def add_handler(self, handler):
        if not callable(handler):
            raise TypeError("A log handler must be callable")
        with _lock:
            import plugin_runtime
            root = self._tree
            handler_owner = plugin_runtime.capture_callback_owner(handler)
            if root._owner is None:
                root._owner = handler_owner
            if handler_owner is not None and handler_owner != root._owner:
                raise RuntimeError("The handler belongs to a different plugin runtime")
            if root._closed:
                raise RuntimeError("The plugin logger has been retired")
            if root._owner is not None and not root._retirement_registered:
                plugin_runtime._register_cleanup(plugin_runtime._StopEvent(root._owner), root._retire)
                if root._closed:
                    raise RuntimeError("The plugin logger has been retired")
                root._retirement_registered = True
            if handler not in self._handlers:
                self._handlers += (handler,)

    def _retire(self):
        with _lock:
            self._closed = True
            pending = [self]
            while pending:
                node = pending.pop()
                pending.extend(node._children.values())
                node._children.clear()
                node._handlers = ()

    def remove_handler(self, handler):
        with _lock:
            if handler not in self._handlers:
                return False
            self._handlers = tuple(h for h in self._handlers if h != handler)
        return True

    def log(self, level, msg, *args, exc_info=None, stacklevel=1):
        level = _level(level)
        if not self.is_enabled_for(level):
            return
        from android_utils import log
        message = str(msg)
        if args:
            values = args[0] if len(args) == 1 and isinstance(args[0], Mapping) else args
            try:
                message = message % values
            except (TypeError, ValueError, KeyError, OverflowError) as error:
                message = f"{message} {values!r} ({error})"
        location = None
        if self._show_location:
            try:
                frame = sys._getframe(max(1, stacklevel))
                location = f"{frame.f_code.co_filename}:{frame.f_lineno}"
                del frame
            except ValueError:
                pass
        tb = None
        if exc_info:
            if isinstance(exc_info, BaseException):
                exc_info = (type(exc_info), exc_info, exc_info.__traceback__)
            if not isinstance(exc_info, tuple):
                exc_info = sys.exc_info()
            if len(exc_info) == 3 and exc_info[0] is not None:
                tb = "".join(_traceback.format_exception(*exc_info)).rstrip()
        record = LogRecord(level, self.tag, message, location, tb, time.time())
        log(f"[{record.tag}] {level.name} {record.text}")
        if getattr(_dispatch, "active", False) or self._tree._closed:
            return
        handlers = []
        current = self
        while current is not None:
            handlers.extend(current._handlers)
            current = current._parent
        if not handlers:
            return
        owner = self._tree._owner
        if owner is None:
            self._deliver(handlers, record)
        else:
            import plugin_runtime
            plugin_runtime.run_owned_callback(owner, self._deliver, handlers, record)

    @staticmethod
    def _deliver(handlers, record):
        from android_utils import log
        _dispatch.active = True
        try:
            for handler in handlers:
                try:
                    handler(record)
                except Exception:
                    log(f"[{record.tag}] log handler failed\n{_traceback.format_exc()}")
        finally:
            _dispatch.active = False

    verbose = partialmethod(log, LogLevel.VERBOSE)
    debug = partialmethod(log, LogLevel.DEBUG)
    info = partialmethod(log, LogLevel.INFO)
    warning = partialmethod(log, LogLevel.WARNING)
    error = partialmethod(log, LogLevel.ERROR)

    def exception(self, msg, *args, stacklevel=1):
        self.log(LogLevel.ERROR, msg, *args, exc_info=True, stacklevel=stacklevel + 1)

    def dump(self, obj, label=None, *, level=LogLevel.DEBUG, depth=2, max_items=20, stacklevel=1):
        if self.is_enabled_for(level):
            value = dump(obj, depth, max_items)
            self.log(level, value if label is None else f"{label}: {value}", stacklevel=stacklevel + 1)

    def timed(self, label, level=LogLevel.DEBUG):
        return _Timer(self, label, _level(level))


class _Timer:
    def __init__(self, logger, label, level):
        self.logger = logger
        self.label = label
        self.level = level

    def __enter__(self):
        self.started = time.perf_counter()
        return self

    def __exit__(self, exc_type, exc, tb):
        elapsed_ms = 1000 * (time.perf_counter() - self.started)
        self.logger.log(self.level, "%s took %.1f ms%s", self.label, elapsed_ms,
                        " (failed)" if exc_type is not None else "", stacklevel=2)


def _root(namespace, plugin_id, token):
    with _lock:
        cache = namespace.get("__nimarko_log_root__")
        if cache is None or cache[0] != token or cache[1] != plugin_id:
            logger = Logger(f"plugin.{plugin_id}")
            logger._owner = token
            cache = (token, plugin_id, logger)
            namespace["__nimarko_log_root__"] = cache
        return cache[2]


def _instance_logger(plugin):
    token = getattr(plugin, "_nimarko_runtime_token", None)
    if token is None:
        token = getattr(plugin, "_runtime_token", None)
    if token is None:
        import plugin_runtime
        token = plugin_runtime.capture_callback_owner(plugin)
    plugin_id = str(token.getPluginId()) if token is not None else getattr(plugin, "id", None) or type(plugin).__name__
    module = sys.modules.get(plugin_id) if token is not None else sys.modules.get(type(plugin).__module__)
    if module is not None and token is not None and vars(module).get("__nimarko_runtime_token__") == token:
        return _root(vars(module), plugin_id, token)
    return _root(vars(plugin), plugin_id, token)


def get_logger(name=None):
    frame = sys._getframe(1)
    try:
        while frame is not None:
            namespace = frame.f_globals
            token = namespace.get("__nimarko_runtime_token__")
            if token is not None:
                plugin_id = str(token.getPluginId())
                logger = _root(namespace, plugin_id, token)
                path = name or ""
                for prefix in (f"plugin.{plugin_id}", plugin_id):
                    if path == prefix:
                        return logger
                    if path.startswith(prefix + "."):
                        path = path[len(prefix) + 1:]
                        break
                return logger.child(path)
            frame = frame.f_back
    finally:
        del frame
    return Logger(name or "python")
