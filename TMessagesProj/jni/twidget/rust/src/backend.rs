
use std::ffi::c_void;
use std::sync::OnceLock;

use twidget_renderer::Backend;
use twidget_wire::{CanvasOp, FontMetrics};

use crate::encode;

#[repr(C)]
#[derive(Clone, Copy, Debug)]
pub struct TwsBytes {
    pub data: *const u8,
    pub size: usize,
}

impl TwsBytes {
    pub(crate) unsafe fn to_vec(self) -> Vec<u8> {
        if self.data.is_null() || self.size == 0 {
            return Vec::new();
        }
        unsafe { std::slice::from_raw_parts(self.data, self.size) }.to_vec()
    }
}

#[repr(C)]
#[derive(Clone, Copy, Debug)]
pub struct TwsSink {
    pub ctx: *mut c_void,
    pub put: Option<unsafe extern "C" fn(ctx: *mut c_void, bytes: *const u8, size: usize)>,
}

impl TwsSink {
    pub(crate) unsafe fn put(&self, bytes: &[u8]) {
        if let Some(put) = self.put {
            unsafe { put(self.ctx, bytes.as_ptr(), bytes.len()) }
        }
    }
}

#[repr(C)]
#[derive(Clone, Copy, Debug)]
pub struct TwrBackend {
    pub create_font: unsafe extern "C" fn(
        ctx: *mut c_void,
        families: *const u8,
        families_size: usize,
        size: f32,
        weight: i32,
        italic: i32,
        features: *const u8,
        features_size: usize,
        out: *mut f32,
    ) -> i32,
    pub delete_font: unsafe extern "C" fn(ctx: *mut c_void, font: i32),
    pub text_width: unsafe extern "C" fn(ctx: *mut c_void, font: i32, text: *const u8, size: usize) -> f32,
    pub load_image: unsafe extern "C" fn(ctx: *mut c_void, id: i32, url: *const u8, size: usize, w: *mut f32, h: *mut f32) -> i32,
    pub canvas_run: unsafe extern "C" fn(ctx: *mut c_void, id: i32, w: i32, h: i32, words: *const u8, size: usize),
    pub canvas_read: unsafe extern "C" fn(ctx: *mut c_void, id: i32, x: i32, y: i32, w: i32, h: i32, out: *mut u8) -> i32,
    pub canvas_release: unsafe extern "C" fn(ctx: *mut c_void, id: i32),
}

#[repr(C)]
#[derive(Clone, Copy, Debug)]
pub struct TwsHost {
    pub ctx: *mut c_void,
    pub renderer: TwrBackend,
    pub signal: unsafe extern "C" fn(ctx: *mut c_void, kind: i32, bytes: *const u8, size: usize),
    pub state: unsafe extern "C" fn(ctx: *mut c_void, bits: i32, delay: f32),
    pub layer: unsafe extern "C" fn(ctx: *mut c_void, index: i32, version: i32, bytes: *const u8, size: usize),
    pub selectable_text: unsafe extern "C" fn(ctx: *mut c_void, bytes: *const u8, size: usize),
    pub record: unsafe extern "C" fn(
        ctx: *mut c_void,
        list: *const u8,
        list_size: usize,
        composition: *const u8,
        composition_size: usize,
        clock: f64,
        width: i32,
        height: i32,
        dpr: f32,
        parse_ms: f64,
        passes: i32,
        builds: i32,
    ),
    pub intl: unsafe extern "C" fn(ctx: *mut c_void, request: *const u8, size: usize, answer: TwsSink),
    pub release: unsafe extern "C" fn(ctx: *mut c_void),
}

#[repr(C)]
#[derive(Clone, Copy, Debug)]
pub struct TwsPlatform {
    pub thread_cpu_seconds: unsafe extern "C" fn() -> f64,
    pub time_zone_offset: unsafe extern "C" fn(epoch_seconds: i64) -> i32,
    pub random: unsafe extern "C" fn(out: *mut u8, size: usize),
}

#[derive(Clone, Copy, Debug)]
pub(crate) struct Host {
    ctx: usize,
    table: TwsHost,
}

unsafe impl Send for Host {}
unsafe impl Sync for Host {}

impl Host {
    pub(crate) fn new(table: TwsHost) -> Host {
        Host { ctx: table.ctx as usize, table }
    }

    fn ctx(&self) -> *mut c_void {
        self.ctx as *mut c_void
    }

    pub(crate) fn signal(&self, kind: i32, text: &[u8]) {
        unsafe { (self.table.signal)(self.ctx(), kind, text.as_ptr(), text.len()) }
    }

    pub(crate) fn state(&self, bits: i32, delay: f32) {
        unsafe { (self.table.state)(self.ctx(), bits, delay) }
    }

    pub(crate) fn layer(&self, index: i32, version: i32, content: &[u8]) {
        unsafe { (self.table.layer)(self.ctx(), index, version, content.as_ptr(), content.len()) }
    }

    pub(crate) fn selectable_text(&self, runs: &[u8]) {
        unsafe { (self.table.selectable_text)(self.ctx(), runs.as_ptr(), runs.len()) }
    }

    #[allow(clippy::too_many_arguments)]
    pub(crate) fn record(&self, list: &[u8], composition: &[u8], clock: f64, width: i32, height: i32, dpr: f32, stats: Stats) {
        unsafe {
            (self.table.record)(
                self.ctx(),
                list.as_ptr(),
                list.len(),
                composition.as_ptr(),
                composition.len(),
                clock,
                width,
                height,
                dpr,
                stats.parse_ms,
                stats.passes,
                stats.builds,
            )
        }
    }

    pub(crate) fn intl(&self, request: &[u8]) -> Vec<u8> {
        unsafe extern "C" fn put(ctx: *mut c_void, bytes: *const u8, size: usize) {
            if bytes.is_null() || size == 0 {
                return;
            }
            unsafe { (*ctx.cast::<Vec<u8>>()).extend_from_slice(std::slice::from_raw_parts(bytes, size)) }
        }
        let mut answer = Vec::new();
        let sink = TwsSink { ctx: (&raw mut answer).cast(), put: Some(put) };
        unsafe { (self.table.intl)(self.ctx(), request.as_ptr(), request.len(), sink) };
        answer
    }

    pub(crate) fn backend(&self) -> CBackend {
        CBackend { ctx: self.ctx, table: self.table.renderer }
    }

    fn release(&self) {
        unsafe { (self.table.release)(self.ctx()) }
    }
}

#[derive(Clone, Copy, Debug, Default)]
pub(crate) struct Stats {
    pub parse_ms: f64,
    pub passes: i32,
    pub builds: i32,
}

#[derive(Debug)]
pub(crate) struct HostCell(Host);

impl HostCell {
    pub(crate) fn new(host: Host) -> HostCell {
        HostCell(host)
    }

    pub(crate) fn host(&self) -> &Host {
        &self.0
    }
}

impl Drop for HostCell {
    fn drop(&mut self) {
        self.0.release();
    }
}

#[derive(Clone, Copy, Debug)]
pub(crate) struct CBackend {
    ctx: usize,
    table: TwrBackend,
}

unsafe impl Send for CBackend {}
unsafe impl Sync for CBackend {}

impl CBackend {
    fn ctx(&self) -> *mut c_void {
        self.ctx as *mut c_void
    }
}

impl Backend for CBackend {
    fn create_font(&mut self, families: &[u8], size_px: f32, weight: i32, italic: bool, features: &[u8], out: &mut FontMetrics) -> i32 {
        let mut m = [0f32; 7];
        let font = unsafe {
            (self.table.create_font)(
                self.ctx(),
                families.as_ptr(),
                families.len(),
                size_px,
                weight,
                i32::from(italic),
                features.as_ptr(),
                features.len(),
                m.as_mut_ptr(),
            )
        };
        *out =
            FontMetrics { ascent: m[0], descent: m[1], height: m[2], x_height: m[3], zero_width: m[4], em_ascent: m[5], em_descent: m[6] };
        font
    }
    fn delete_font(&mut self, font: i32) {
        unsafe { (self.table.delete_font)(self.ctx(), font) }
    }
    fn text_width(&mut self, font: i32, text: &[u8]) -> f32 {
        unsafe { (self.table.text_width)(self.ctx(), font, text.as_ptr(), text.len()) }
    }
    fn load_image(&mut self, id: i32, url: &[u8], w: &mut f32, h: &mut f32) -> bool {
        unsafe { (self.table.load_image)(self.ctx(), id, url.as_ptr(), url.len(), w, h) != 0 }
    }
    fn canvas_run(&mut self, id: i32, w: i32, h: i32, ops: &[CanvasOp]) {
        let words = encode::canvas_batch(ops);
        unsafe { (self.table.canvas_run)(self.ctx(), id, w, h, words.as_ptr(), words.len()) }
    }
    fn canvas_read(&mut self, id: i32, x: i32, y: i32, w: i32, h: i32, rgba: &mut Vec<u8>) -> bool {
        if w <= 0 || h <= 0 {
            return false;
        }
        let Some(size) = (w as usize).checked_mul(h as usize).and_then(|n| n.checked_mul(4)) else {
            return false;
        };
        let mut buffer = Vec::new();
        if buffer.try_reserve_exact(size).is_err() {
            return false;
        }
        buffer.resize(size, 0u8);
        let ok = unsafe { (self.table.canvas_read)(self.ctx(), id, x, y, w, h, buffer.as_mut_ptr()) != 0 };
        if ok {
            *rgba = buffer;
        }
        ok
    }
    fn canvas_release(&mut self, id: i32) {
        unsafe { (self.table.canvas_release)(self.ctx(), id) }
    }
}

static PLATFORM: OnceLock<TwsPlatform> = OnceLock::new();

pub(crate) fn set_platform(table: TwsPlatform) {
    let _ = PLATFORM.set(table);
}

#[derive(Debug)]
pub(crate) struct OsPlatform(TwsPlatform);

impl OsPlatform {
    pub(crate) fn get() -> Option<OsPlatform> {
        PLATFORM.get().copied().map(OsPlatform)
    }
}

impl twidget_js::Platform for OsPlatform {
    fn thread_cpu_seconds(&self) -> f64 {
        unsafe { (self.0.thread_cpu_seconds)() }
    }
    fn time_zone_offset(&self, epoch_seconds: i64) -> i32 {
        unsafe { (self.0.time_zone_offset)(epoch_seconds) }
    }
    fn random(&self, bytes: &mut [u8]) {
        unsafe { (self.0.random)(bytes.as_mut_ptr(), bytes.len()) }
    }
}
