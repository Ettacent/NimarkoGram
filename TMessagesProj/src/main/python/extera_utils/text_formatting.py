# Modifications Copyright (C) 2026 Ettacent
"""
extera_utils.text_formatting — markdown / HTML helpers for plugins.

Re-exports NimarkoGram's markdown engine and adds an ``HTML`` parser, so a
plugin can turn formatted text into a ``ParsedMessage`` (text + RawEntity list)
ready to send. Each ``RawEntity`` exposes ``to_tlrpc_object()``.

    from extera_utils.text_formatting import Markdown, HTML
    parsed = Markdown.parse("**bold** and `code`")
    entities = [e.to_tlrpc_object() for e in parsed.entities]
"""

from html.parser import HTMLParser
from html import escape
from dataclasses import replace
import re

from markdown_utils import (
    parse_markdown,
    RawEntity,
    TLEntityType,
    ParsedMessage,
)

__all__ = ['parse_markdown', 'RawEntity', 'TLEntityType', 'ParsedMessage',
           'Markdown', 'HTML', 'parse_text']

def _utf16_len(text: str) -> int:
    n = 0
    for ch in text:
        n += 2 if ord(ch) > 0xFFFF else 1
    return n

class Markdown:
    """Thin namespace over NimarkoGram's markdown engine."""

    @staticmethod
    def parse(text: str, strict: bool = False) -> ParsedMessage:
        text = text or ''
        if not re.search(r'(?m)^(?:\*\*)?>', text):
            return _inline(text, strict)
        parts, entities = [], []
        offset = 0
        lines = text.split('\n')
        i = 0
        while i < len(lines):
            quote = lines[i].startswith(('>', '**>'))
            folded = lines[i].startswith('**>')
            group = []
            while i < len(lines) and lines[i].startswith(('>', '**>')) == quote:
                line = lines[i]
                if quote:
                    line = re.sub(r'^(?:\*\*)?> ?', '', line)
                group.append(line)
                i += 1
            if folded:
                group[-1] = group[-1].removesuffix('||')
            parsed = _inline('\n'.join(group), strict)
            length = _utf16_len(parsed.text)
            if quote and length:
                entities.append(RawEntity(TLEntityType.BLOCKQUOTE, offset, length, collapsed=folded))
            entities.extend(replace(e, offset=e.offset + offset) for e in parsed.entities)
            parts.append(parsed.text)
            offset += length + 1
        return ParsedMessage('\n'.join(parts), tuple(entities))

    @staticmethod
    def unparse(text, entities):
        return _unparse(text, entities, True)

_TAG_TO_TYPE = {
    'b': TLEntityType.BOLD, 'strong': TLEntityType.BOLD,
    'i': TLEntityType.ITALIC, 'em': TLEntityType.ITALIC,
    'u': TLEntityType.UNDERLINE, 'ins': TLEntityType.UNDERLINE,
    's': TLEntityType.STRIKETHROUGH, 'strike': TLEntityType.STRIKETHROUGH,
    'del': TLEntityType.STRIKETHROUGH,
    'code': TLEntityType.CODE, 'pre': TLEntityType.PRE,
    'blockquote': TLEntityType.BLOCKQUOTE,
    'tg-spoiler': TLEntityType.SPOILER,
    'tg-emoji': TLEntityType.CUSTOM_EMOJI,
}

class _HTMLToEntities(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.text_parts = []
        self.text_offset = 0
        self.entities = []
        self._open = []           

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        tag = tag.lower()
        if tag == 'br':
            self._emit('\n')
            return
        if tag == 'a':
            self._open.append((TLEntityType.TEXT_LINK, self.text_offset,
                               {'url': attrs.get('href')}))
        elif tag == 'span' and 'tg-spoiler' in (attrs.get('class') or ''):
            self._open.append((TLEntityType.SPOILER, self.text_offset, {}))
        elif tag in _TAG_TO_TYPE:
            extra = {}
            if tag == 'blockquote':
                extra['collapsed'] = 'expandable' in attrs or 'collapsed' in attrs
            if tag == 'tg-emoji':
                value = attrs.get('emoji-id') or attrs.get('id') or ''
                if not value.isdigit() or len(value) > 19:
                    return
                extra['document_id'] = int(value)
            if tag == 'pre' and attrs.get('language'):
                extra['language'] = attrs.get('language')
            self._open.append((_TAG_TO_TYPE[tag], self.text_offset, extra))

    def handle_endtag(self, tag):
        tag = tag.lower()
        if tag == 'br':
            return
        for i in range(len(self._open) - 1, -1, -1):
            etype, start, extra = self._open[i]
            matches = (
                (tag == 'a' and etype == TLEntityType.TEXT_LINK) or
                (tag == 'span' and etype == TLEntityType.SPOILER) or
                (_TAG_TO_TYPE.get(tag) == etype)
            )
            if matches:
                length = self.text_offset - start
                if length > 0:
                    self.entities.append(RawEntity(
                        type=etype, offset=start, length=length,
                        **extra))
                del self._open[i]
                break

    def handle_data(self, data):
        self._emit(data)

    def _emit(self, data):
        self.text_parts.append(data)
        self.text_offset += _utf16_len(data)

class HTML:
    """Parse a subset of Telegram-flavoured HTML into a ParsedMessage."""

    @staticmethod
    def parse(text: str) -> ParsedMessage:
        parser = _HTMLToEntities()
        parser.feed(text or '')
        parser.close()
        entities = sorted(parser.entities, key=lambda e: (e.offset, e.length))
        return ParsedMessage(text=''.join(parser.text_parts),
                             entities=tuple(entities))

    @staticmethod
    def unparse(text, entities):
        return _unparse(text, entities, False)


def _inline(text, strict):
    parsed = parse_markdown(text)
    if strict or not re.search(r'<(?:a |b>|strong>|u>|i>|s>|del>|em>|pre[ >]|code>|tg-|blockquote[ >])', parsed.text, re.I):
        return parsed
    if parsed.entities:
        return parsed
    return HTML.parse(parsed.text)


def parse_text(text, parse_mode='HTML', is_caption=False):
    key = 'caption' if is_caption else 'message'
    if not parse_mode:
        return {key: text, 'entities': []}
    parser = Markdown if parse_mode.lower() == 'markdown' else HTML
    result = parser.parse(text)
    return {key: result.text, 'entities': [e.to_tlrpc_object() for e in result.entities]}


_TAGS = {
    TLEntityType.BOLD: ('b', '*'), TLEntityType.ITALIC: ('i', '_'),
    TLEntityType.UNDERLINE: ('u', '__'), TLEntityType.STRIKETHROUGH: ('s', '~'),
    TLEntityType.CODE: ('code', chr(96)), TLEntityType.SPOILER: ('tg-spoiler', '||'),
}


def _wrappers(entity, kind, markdown):
    if kind in _TAGS:
        tag, mark = _TAGS[kind]
        return (mark, mark) if markdown else (f'<{tag}>', f'</{tag}>')
    if kind == TLEntityType.TEXT_LINK:
        url = str(entity.url or '')
        if markdown:
            return '[', '](' + url.replace('\\', '\\\\').replace(')', '\\)') + ')'
        return f'<a href="{escape(url)}">', '</a>'
    if kind == TLEntityType.CUSTOM_EMOJI:
        doc = int(entity.document_id)
        if markdown:
            return '![', f'](tg://emoji?id={doc})'
        return f'<tg-emoji emoji-id="{doc}">', '</tg-emoji>'
    if kind == TLEntityType.PRE:
        lang = str(entity.language or '')
        if markdown:
            return chr(96) * 3 + lang + '\n', chr(96) * 3
        return (f'<pre language="{escape(lang)}">' if lang else '<pre>'), '</pre>'
    if kind == TLEntityType.BLOCKQUOTE:
        if markdown:
            return ('**>', '||') if entity.collapsed else ('>', '')
        return ('<blockquote expandable>' if entity.collapsed else '<blockquote>'), '</blockquote>'
    return '', ''


def _unparse(text, entities, markdown):
    positions = {0: 0}
    offset = 0
    for i, char in enumerate(text, 1):
        offset += 2 if ord(char) > 65535 else 1
        positions[offset] = i
    events = {}
    for index, entity in enumerate(entities or ()):
        kind = TLEntityType.from_(entity)
        start = positions.get(entity.offset)
        end = positions.get(entity.offset + entity.length)
        if kind is None or start is None or end is None or end <= start:
            continue
        opening, closing = _wrappers(entity, kind, markdown)
        events.setdefault(start, []).append((1, -end, index, opening, kind))
        events.setdefault(end, []).append((0, -start, -index, closing, kind))
    output, last, code, quote = [], 0, 0, 0
    events.setdefault(len(text), [])
    for at in sorted(events):
        chunk = text[last:at]
        if not markdown:
            chunk = escape(chunk, quote=False)
        elif not code:
            chunk = re.sub(r'([\\*_~\x60\[\]|!>])', r'\\\1', chunk)
            if quote:
                chunk = chunk.replace('\n', '\n>')
        output.append(chunk)
        for opening, _, _, marker, kind in sorted(events[at]):
            output.append(marker)
            if kind in (TLEntityType.CODE, TLEntityType.PRE):
                code += 1 if opening else -1
            if kind == TLEntityType.BLOCKQUOTE:
                quote += 1 if opening else -1
        last = at
    return ''.join(output)
