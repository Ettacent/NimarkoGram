/* Modifications Copyright (C) 2026 Ettacent */
const cache = new WeakMap();

function rgb(value) {
  if (typeof value !== 'string') return null;
  if (value === 'black') return [0, 0, 0];
  if (value === 'white') return [255, 255, 255];
  if (/^#[0-9a-f]{6}$/i.test(value)) {
    const n = parseInt(value.slice(1), 16);
    return [n >> 16, n >> 8 & 255, n & 255];
  }
  const match = /^rgba?\(\s*([\d.]+)\s*,\s*([\d.]+)\s*,\s*([\d.]+)\s*(?:,\s*1(?:\.0+)?\s*)?\)$/i.exec(value);
  if (!match) return null;
  const color = match.slice(1).map(Number);
  return color.every(v => v >= 0 && v <= 255) ? color : null;
}

function light(color, matrix) {
  const values = [0, 5, 10].map(i => {
    const channel = matrix[i] * color[0] + matrix[i + 1] * color[1] + matrix[i + 2] * color[2] +
      (matrix[i + 3] + matrix[i + 4]) * 255;
    const v = Math.max(0, Math.min(255, Math.round(channel))) / 255;
    return v <= .04045 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4;
  });
  return .05 + .2126 * values[0] + .7152 * values[1] + .0722 * values[2];
}

function adjust(ink, background, matrix) {
  const original = rgb(ink), paper = rgb(background);
  if (!original || !paper || original.every((v, i) => v === paper[i])) return ink;
  const ground = light(paper, matrix);
  const contrast = color => {
    const value = light(color, matrix);
    return Math.max(value / ground, ground / value);
  };
  if (contrast(original) >= 4.5) return ink;
  const white = contrast([255, 255, 255]), black = contrast([0, 0, 0]);
  if (Math.max(white, black) < contrast(original)) return ink;
  const target = white > black ? 255 : 0;
  for (let step = 1; step < 16; step++) {
    const mix = original.map(v => Math.round(v + (target - v) * step / 16));
    if (contrast(mix) >= 4.5) return 'rgb(' + mix.join(',') + ')';
  }
  return target ? '#ffffff' : '#000000';
}

export function officeReadableInk(ink, background, palette) {
  if (!palette || !background || typeof ink !== 'string' || typeof background !== 'string') return ink;
  let pairs = cache.get(palette);
  if (!pairs) cache.set(palette, pairs = new Map());
  const key = ink + '/' + background;
  if (pairs.has(key)) return pairs.get(key);
  const color = adjust(ink, background, palette.matrix);
  if (pairs.size < 512) pairs.set(key, color);
  return color;
}

export function officeCellPaper(fill, tableFill, style, css) {
  if (style?.dataBar || fill?.gradient) return null;
  if (!fill?.patternType || fill.patternType === 'none') fill = tableFill;
  return fill?.patternType === 'solid' && fill.fgColor && !fill.gradient ? css(fill.fgColor) : null;
}
