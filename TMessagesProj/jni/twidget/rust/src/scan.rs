/* Modifications Copyright (C) 2026 Ettacent */

use twidget_json::Json;

fn lower(text: &[u8]) -> Vec<u8> {
    text.to_ascii_lowercase()
}

fn contains(haystack: &[u8], needle: &[u8]) -> bool {
    find(haystack, needle, 0).is_some()
}

fn find(haystack: &[u8], needle: &[u8], from: usize) -> Option<usize> {
    if needle.is_empty() || from > haystack.len() {
        return None;
    }
    haystack[from..].windows(needle.len()).position(|w| w == needle).map(|p| p + from)
}

fn cut(text: &[u8], from: usize, n: usize) -> &[u8] {
    let from = from.min(text.len());
    &text[from..(from + n).min(text.len())]
}

pub(crate) fn mentions_network(value: &[u8]) -> bool {
    let l = lower(value);
    contains(&l, b"127.0.0.1")
        || contains(&l, b"http://")
        || contains(&l, b"https://")
        || contains(&l, b"ws://")
        || contains(&l, b"wss://")
        || l.starts_with(b"//")
}

fn scan_css(place: &[u8], css: &[u8], leaks: &mut Vec<Vec<u8>>) {
    let l = lower(css);
    if contains(&l, b"@import") {
        leaks.push([place, b": @import survived: ", cut(css, 0, 160)].concat());
    }
    const FNS: [&[u8]; 5] = [b"url(", b"image-set(", b"image(", b"src(", b"cross-fade("];
    for f in FNS {
        let mut at = find(&l, f, 0);
        while let Some(pos) = at {
            at = find(&l, f, pos + f.len());
            if pos > 0 && (l[pos - 1].is_ascii_alphanumeric() || l[pos - 1] == b'-') {
                continue;
            }
            let mut a = pos + f.len();
            while a < l.len() && matches!(l[a], b' ' | b'\t' | b'\n' | b'"' | b'\'') {
                a += 1;
            }
            let arg = cut(&l, a, 12);
            if arg.starts_with(b"data:") || arg.starts_with(b"#") {
                continue;
            }
            if f == b"image-set(" && (arg.starts_with(b"url(") || arg.starts_with(b"image(")) {
                continue;
            }
            leaks.push([place, b": ", cut(css, pos, 160)].concat());
        }
    }
}

fn scan_op(op: &Json, leaks: &mut Vec<Vec<u8>>) {
    let attr = |place: &[u8], value: &[u8], leaks: &mut Vec<Vec<u8>>| {
        if !value.starts_with(b"data:") && mentions_network(value) {
            leaks.push([place, b": ", cut(value, 0, 160)].concat());
        }
    };
    match op.get("op").as_str() {
        b"el" => {
            for pair in op.get("attrs").arr() {
                let name = pair.at(0).as_str();
                if name == b"style" {
                    scan_css(b"el.style", pair.at(1).as_str(), leaks);
                } else {
                    attr(&[b"el.", name].concat(), pair.at(1).as_str(), leaks);
                }
            }
        }
        b"attr" => {
            if op.get("name").as_str() == b"style" {
                scan_css(b"attr style", op.get("value").as_str(), leaks);
            } else {
                attr(&[b"attr ", op.get("name").as_str()].concat(), op.get("value").as_str(), leaks);
            }
        }
        b"style" => scan_css(&[b"style ", op.get("name").as_str()].concat(), op.get("value").as_str(), leaks),
        b"css" => scan_css(b"css", op.get("text").as_str(), leaks),
        b"canvas" => {
            for cmd in op.get("cmds").arr() {
                for a in cmd.arr() {
                    if a.is_string() {
                        scan_css(b"canvas", a.as_str(), leaks);
                        attr(b"canvas", a.as_str(), leaks);
                    }
                }
            }
        }
        _ => {}
    }
}

pub(crate) fn scan_ops(json: &[u8]) -> Vec<Vec<u8>> {
    let mut leaks = Vec::new();
    if let Some(ops) = Json::parse(json) {
        for op in ops.arr() {
            scan_op(op, &mut leaks);
        }
    }
    leaks
}
