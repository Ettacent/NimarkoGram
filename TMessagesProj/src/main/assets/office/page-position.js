/* Modifications Copyright (C) 2026 Ettacent */
'use strict';

window.OfficePagePosition = (() => {
  function selection(index, top, bottom, page, rectScale = 1) {
    const vv = window.visualViewport;
    if (!vv) return null;
    return { index, page, rectScale, x: vv.pageLeft, y: vv.pageTop, viewportScale: vv.scale, viewportWidth: vv.width,
      viewportHeight: vv.height, top, bottom, extent: document.documentElement.scrollHeight };
  }

  function unchanged(request, top, bottom) {
    const vv = window.visualViewport;
    if (!vv || request.viewportScale !== vv.scale || Math.abs(vv.pageLeft - request.x) > 1 ||
        Math.abs(vv.pageTop - request.y) > 1) return false;
    if (request.viewportWidth === vv.width && request.viewportHeight === vv.height &&
        top === request.top && bottom === request.bottom && request.extent === document.documentElement.scrollHeight) return true;
    const r = request.page?.getBoundingClientRect();
    if (!r || r.bottom / request.rectScale <= vv.offsetTop + top / vv.scale ||
        r.top / request.rectScale >= vv.offsetTop + vv.height - bottom / vv.scale ||
        r.right / request.rectScale <= vv.offsetLeft || r.left / request.rectScale >= vv.offsetLeft + vv.width) return false;
    Object.assign(request, selection(request.index, top, bottom, request.page, request.rectScale));
    return true;
  }

  function capture(page, index, scale, top, rectScale = 1) {
    const vv = window.visualViewport, r = page?.getBoundingClientRect();
    if (!vv || !r?.width || !r.height || !(vv.scale > 0)) return null;
    return { index, scale,
      x: ((vv.offsetLeft + vv.width / 2) * rectScale - r.left) / r.width,
      y: ((vv.offsetTop + top / vv.scale) * rectScale - r.top) / r.height };
  }

  let confirmed = null;

  function restore(page, position, top, rectScale = 1) {
    const vv = window.visualViewport, r = page?.getBoundingClientRect();
    if (!vv || !r?.width || !r.height || !(vv.scale > 0 && vv.width > 0 && vv.height > 0)) {
      confirmed = null;
      return false;
    }
    const root = document.scrollingElement, factor = vv.scale * devicePixelRatio;
    const x = scrollX + (r.left + position.x * r.width) / rectScale - vv.width / 2;
    const y = scrollY + (r.top + position.y * r.height) / rectScale - top / vv.scale;
    const left = Math.round(Math.max(0, Math.min(root.scrollWidth - vv.width, x)) * factor);
    const upper = Math.round(Math.max(0, Math.min(root.scrollHeight - vv.height, y)) * factor);
    const tolerance = Math.max(2, factor);
    if (Math.abs(vv.pageLeft * factor - left) > tolerance || Math.abs(vv.pageTop * factor - upper) > tolerance) {
      confirmed = null;
      return [left, upper];
    }
    if (confirmed && confirmed.index === position.index && confirmed.width === vv.width &&
        confirmed.height === vv.height && Math.abs(confirmed.left - left) <= 1 && Math.abs(confirmed.upper - upper) <= 1) {
      return confirmed.presented;
    }
    const next = confirmed = { index: position.index, width: vv.width, height: vv.height, left, upper, presented: false };
    requestAnimationFrame(() => {next.presented = true;});
    return false;
  }

  return Object.freeze({ selection, unchanged, capture, restore });
})();
