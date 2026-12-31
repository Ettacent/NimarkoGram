# Modifications Copyright (C) 2026 Ettacent


from functools import lru_cache

from java import jclass
from _tl_names import ALIASES, ENUM_IDS, NEW_CLASSES


_jclass = getattr(jclass, "__nimarko_original_jclass__", jclass)
_NET = "org.telegram.tgnet."
_GEN = "org.telegram.tlgen."
_NATIVE = ("TL_stories", "TL_account", "TL_chatlists", "TL_stars", "TL_bots",
           "TL_phone", "TL_stats", "TL_iv")
_OWNERS = {(_NET if key in ("TLRPC", "TL_smsjobs") else _NET + "tl.") + key: key
           for key in ALIASES}
_GENERATED = frozenset(target.partition(".")[0]
                       for group in ALIASES.values() for target in group.values()
                       if target.startswith(("TLMethod_", "TLGen_"))).union(NEW_CLASSES)


def _unique_names():
    result = {}
    for group in ALIASES.values():
        for name, target in group.items():
            if name in result and result[name] != target:
                result[name] = None
            else:
                result[name] = target
    return result


_UNQUALIFIED = _unique_names()


def _load(qualified):
    try:
        return _jclass(qualified)
    except Exception:
        return None


class _EnumAlias(type):

    def __call__(cls):
        return cls._box(cls._value) if cls._box is not None else cls._value

    def __instancecheck__(cls, value):
        if cls._box is not None:
            return isinstance(value, cls._box) and value.value == cls._value
        return isinstance(value, cls._enum) and value == cls._value


@lru_cache(maxsize=None)
def _generated(target):
    if target == "TLEnumObject":
        return _jclass(_NET + target)
    name, _, field = target.partition(".")
    enum_or_class = _jclass(_GEN + name)
    if not field:
        return enum_or_class
    box = _generated("TLEnumObject") if name == "TLGen_Bool" else None
    return _EnumAlias(field, (), {
        "_enum": enum_or_class,
        "_box": box,
        "_value": getattr(enum_or_class, field),
        "constructor": ENUM_IDS[target],
    })


def _lookup(target):
    if target is not None:
        try:
            return _generated(target)
        except Exception:
            pass
    return None


def _member(owner, name):
    target = ALIASES[owner].get(name)
    if target is None and owner == "TLRPC":
        if name in _GENERATED:
            target = name
        elif name.startswith("TL_"):
            target = _UNQUALIFIED.get(name)
    return _lookup(target)


def class_alias(qualified):
    outer, sep, member = qualified.partition("$")
    if not sep:
        outer, _, member = qualified.rpartition(".")
    key = _OWNERS.get(outer)
    return _member(key, member) if key else None


@lru_cache(maxsize=256)
def _native_member(name):
    for owner in _NATIVE:
        item = _load(_NET + "tl." + owner + "$" + name)
        if item is not None:
            return item
    return None


class _Container:
    def __init__(self, qualified):
        self._owner = _OWNERS[qualified]
        self._native = _load(qualified)

    def __getattr__(self, name):
        if self._native is not None:
            try:
                return getattr(self._native, name)
            except Exception:
                pass
        item = _member(self._owner, name)
        if item is None and self._owner == "TLRPC" and name.startswith("TL_") and name.isidentifier():
            item = _native_member(name)
        if item is None:
            raise AttributeError(name)
        return item

    def __dir__(self):
        names = set(ALIASES[self._owner])
        if self._owner == "TLRPC":
            names.update(_GENERATED)
        if self._native is not None:
            names.update(dir(self._native))
        return sorted(names)


@lru_cache(maxsize=None)
def _container(qualified):
    return _Container(qualified)


TLRPC = _container(_NET + "TLRPC")


def get_moved_class(name):
    if not isinstance(name, str):
        return None
    if name.startswith(_NET):
        return class_alias(name)
    if name.startswith(_GEN):
        name = name[len(_GEN):]
    if name in _GENERATED:
        return _lookup(name)
    if "." in name:
        owner, _, member = name.partition(".")
        return _member(owner, member) if owner in ALIASES else None
    item = _lookup(_UNQUALIFIED.get(name))
    if item is None and name.startswith("TL_") and name.isidentifier():
        return _native_member(name)
    return item


def import_members(package, members):
    if package in _OWNERS:
        owner = _container(package)
        try:
            return {name: getattr(owner, name) for name in members}
        except AttributeError:
            return None
    if not any(package + "." + name in _OWNERS for name in members):
        return None
    resolved = {}
    for name in members:
        qualified = package + "." + name
        item = _container(qualified) if qualified in _OWNERS else _load(qualified)
        if item is None:
            return None
        resolved[name] = item
    return resolved
