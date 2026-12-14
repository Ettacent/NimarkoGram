# Modifications Copyright (C) 2026 Ettacent

"""NimarkoGram stub for the third-party `nimarko-blocker` package on PyPI (author: shareui)."""

def _noop(*_args, **_kwargs):
    return None

def block_nimarko(*_args, **_kwargs):
    return None

def __getattr__(_name):
    return _noop
