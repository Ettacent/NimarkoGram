/* Modifications Copyright (C) 2026 Ettacent */

#![deny(unsafe_op_in_unsafe_fn)]

use std::collections::BTreeMap;
use std::sync::Mutex;
use std::sync::atomic::{AtomicI64, Ordering};

use twidget_filters::try_filter_pixels;
use twidget_gesture::{GestureArbiter, GestureVerdict, PointerKind, WidgetGestureClaim};
use twidget_wire::{Color, Filter, FilterKind};

static ARBITERS: Mutex<BTreeMap<i64, GestureArbiter>> = Mutex::new(BTreeMap::new());
static NEXT_ARBITER: AtomicI64 = AtomicI64::new(1);

fn verdict_bits(v: GestureVerdict) -> i32 {
    v.owner as i32
        | (v.gesture as i32) << 2
        | i32::from(v.cancel) << 5
        | v.action.map_or(0, |a| a as i32 + 1) << 6
        | v.event.map_or(0, |e| e as i32 + 1) << 9
        | i32::from(v.edge) << 11
}

fn maybe_bits(v: Option<GestureVerdict>) -> i32 {
    v.map_or(-1, verdict_bits)
}

fn with_arbiter<T>(id: i64, failed: T, body: impl FnOnce(&mut GestureArbiter) -> T) -> T {
    let mut arbiters = ARBITERS.lock().unwrap_or_else(|poisoned| poisoned.into_inner());
    arbiters.get_mut(&id).map_or(failed, body)
}

#[unsafe(no_mangle)]
pub extern "C" fn twc_arbiter_create() -> i64 {
    let id = NEXT_ARBITER.fetch_add(1, Ordering::Relaxed);
    ARBITERS.lock().unwrap_or_else(|poisoned| poisoned.into_inner()).insert(id, GestureArbiter::new());
    id
}

#[unsafe(no_mangle)]
pub extern "C" fn twc_arbiter_destroy(id: i64) {
    ARBITERS.lock().unwrap_or_else(|poisoned| poisoned.into_inner()).remove(&id);
}

#[unsafe(no_mangle)]
#[allow(clippy::too_many_arguments)]
pub extern "C" fn twc_arbiter_down(id: i64, t: f64, x: f64, y: f64, claim_x: i32, claim_y: i32, hold: i32, mouse: i32, button: i32) -> i32 {
    let claim = WidgetGestureClaim { x: claim_x != 0, y: claim_y != 0, hold: hold != 0 };
    let pointer = if mouse != 0 { PointerKind::Mouse } else { PointerKind::Touch };
    with_arbiter(id, -1, |a| verdict_bits(a.down(t, x, y, claim, pointer, button)))
}

#[unsafe(no_mangle)]
pub extern "C" fn twc_arbiter_move(id: i64, t: f64, x: f64, y: f64) -> i32 {
    with_arbiter(id, -1, |a| maybe_bits(a.move_to(t, x, y)))
}

#[unsafe(no_mangle)]
pub extern "C" fn twc_arbiter_tick(id: i64, t: f64) -> i32 {
    with_arbiter(id, -1, |a| maybe_bits(a.tick(t)))
}

#[unsafe(no_mangle)]
pub extern "C" fn twc_arbiter_up(id: i64, t: f64, x: f64, y: f64) -> i32 {
    with_arbiter(id, -1, |a| maybe_bits(a.up(t, x, y)))
}

#[unsafe(no_mangle)]
pub extern "C" fn twc_arbiter_cancel(id: i64) {
    with_arbiter(id, (), |a| a.cancel());
}

#[unsafe(no_mangle)]
pub extern "C" fn twc_arbiter_hold_deadline(id: i64) -> f64 {
    with_arbiter(id, -1.0, |a| a.hold_deadline().unwrap_or(-1.0))
}

fn filter(pixels: &mut [u8], w: i32, h: i32, stride: usize, steps: (&[i32], &[f32], &[f32], &[f32], &[i32]), scale: f32) -> bool {
    let (kinds, amounts, xs, ys, colors) = steps;
    let mut filters = Vec::new();
    if filters.try_reserve_exact(kinds.len()).is_err() {
        return false;
    }
    for k in 0..kinds.len() {
        let Some(kind) = u8::try_from(kinds[k]).ok().and_then(FilterKind::from_u8) else {
            continue;
        };
        let argb = colors[k] as u32;
        let color = Color { r: (argb >> 16) as u8, g: (argb >> 8) as u8, b: argb as u8, a: (argb >> 24) as u8 };
        filters.push(Filter { kind, amount: amounts[k], x: xs[k], y: ys[k], color });
    }
    filters.is_empty() || try_filter_pixels(pixels, w, h, stride, false, &filters, scale)
}

#[unsafe(no_mangle)]
#[allow(clippy::too_many_arguments)]
pub unsafe extern "C" fn twc_filter_pixels(
    pixels: *mut u8,
    width: i32,
    height: i32,
    stride: usize,
    kinds: *const i32,
    amounts: *const f32,
    xs: *const f32,
    ys: *const f32,
    colors: *const i32,
    count: usize,
    scale: f32,
) -> i32 {
    if pixels.is_null() || width <= 0 || height <= 0 || count == 0 {
        return 1;
    }
    if kinds.is_null() || amounts.is_null() || xs.is_null() || ys.is_null() || colors.is_null() {
        return 1;
    }
    let Some(size) = stride.checked_mul(height as usize) else {
        return 1;
    };
    let (pixels, steps) = unsafe {
        (
            std::slice::from_raw_parts_mut(pixels, size),
            (
                std::slice::from_raw_parts(kinds, count),
                std::slice::from_raw_parts(amounts, count),
                std::slice::from_raw_parts(xs, count),
                std::slice::from_raw_parts(ys, count),
                std::slice::from_raw_parts(colors, count),
            ),
        )
    };
    i32::from(filter(pixels, width, height, stride, steps, scale))
}
