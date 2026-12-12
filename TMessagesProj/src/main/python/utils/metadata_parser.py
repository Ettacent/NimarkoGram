# Modifications Copyright (C) 2026 Ettacent

import ast
import re
import traceback


_COMPATIBILITY_KEYS = {
    '__host__', '__app_version__', '__required_apis__',
}
_ALLOWED_KEYS = _COMPATIBILITY_KEYS | {
    '__min_version__', '__version__', '__id__', '__icon__', '__name__',
    '__description__', '__author__', '__requirements__',
}
_UNRESOLVED = object()


def get_metadata_from_source(source, filename):
    metadata = {}
    aliases = {}
    for node in ast.parse(source, filename=filename).body:
        if isinstance(node, ast.Assign):
            targets = node.targets
        elif isinstance(node, ast.AnnAssign) and node.value is not None:
            targets = (node.target,)
        else:
            aliases.clear()
            continue
        names = [target.id for target in targets if isinstance(target, ast.Name)]
        literal = _UNRESOLVED
        if _ALLOWED_KEYS.intersection(names):
            try:
                literal = ast.literal_eval(node.value)
            except (ValueError, TypeError):
                pass
        alias_value = (aliases.get(node.value.id, _UNRESOLVED)
                       if isinstance(node.value, ast.Name) else _UNRESOLVED)
        for key in names:
            if key == '__sdk_version__':
                sdk = node.value.value if isinstance(node.value, ast.Constant) else None
                if isinstance(sdk, str) and sdk.strip():
                    metadata['sdk_version'] = sdk.strip()
                else:
                    metadata.pop('sdk_version', None)
                continue
            if key not in _ALLOWED_KEYS:
                continue
            value = literal
            if key == '__min_version__' and value is _UNRESOLVED:
                value = alias_value
            if value is _UNRESOLVED:
                if key in _COMPATIBILITY_KEYS:
                    raise ValueError(f'Plugin {key} must be a literal.')
                continue
            if key == '__required_apis__':
                if not isinstance(value, (list, tuple)) or any(
                        not isinstance(method, str)
                        or not re.fullmatch(r'[A-Za-z][A-Za-z0-9_]*', method)
                        for method in value):
                    raise ValueError(f'Plugin {key} must list public BasePlugin method names.')
            elif key in _COMPATIBILITY_KEYS or key == '__min_version__':
                if key == '__min_version__' and type(value) in (int, float):
                    value = str(value)
                if not isinstance(value, str) or not value.strip():
                    raise ValueError(f'Plugin {key} must be a non-empty string.')
                value = value.strip()
            elif key == '__requirements__' and isinstance(value, (list, tuple)):
                value = [str(item).strip() for item in value if str(item).strip()]
            metadata[key[2:-2]] = value
        if len(names) != len(targets) or (
                literal is _UNRESOLVED and not isinstance(node.value, (ast.Constant, ast.Name))):
            aliases.clear()
        else:
            binding = node.value.value if isinstance(node.value, ast.Constant) else alias_value
            for name in names:
                if type(binding) in (str, int, float):
                    aliases[name] = binding
                else:
                    aliases.pop(name, None)
            if isinstance(node, ast.AnnAssign) and not isinstance(node.annotation, (ast.Name, ast.Constant)):
                aliases.clear()
    return metadata


def get_metadata(file_path):
    try:
        with open(file_path, 'r', encoding='utf-8') as f:
            source = f.read()
    except Exception as e:
        raise Exception(f'Failed to parse metadata: {e}\n{traceback.format_exc()}')
    return get_metadata_from_source(source, file_path)
