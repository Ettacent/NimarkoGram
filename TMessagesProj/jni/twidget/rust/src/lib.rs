
#![deny(unsafe_op_in_unsafe_fn)]

mod backend;
#[doc(hidden)]
pub mod encode;
mod ffi;
mod render;
mod scan;
mod session;

pub use backend::{TwrBackend, TwsBytes, TwsHost, TwsPlatform, TwsSink};
pub use ffi::*;

#[global_allocator]
static METERED: nova_meter::Metered = nova_meter::Metered;

pub(crate) mod flags {
    use std::sync::atomic::{AtomicBool, Ordering};

    static CONFORMANCE: AtomicBool = AtomicBool::new(false);
    static ATTACK_SCAN: AtomicBool = AtomicBool::new(false);

    pub(crate) fn conformance() -> bool {
        CONFORMANCE.load(Ordering::Relaxed)
    }
    pub(crate) fn set_conformance(on: bool) {
        CONFORMANCE.store(on, Ordering::Relaxed);
    }

    pub(crate) fn attack_scan() -> bool {
        ATTACK_SCAN.load(Ordering::Relaxed)
    }
    pub(crate) fn set_attack_scan(on: bool) {
        ATTACK_SCAN.store(on, Ordering::Relaxed);
    }
}

#[cfg(target_os = "android")]
fn android_log(priority: i32, tag: &std::ffi::CStr, text: &str) {
    unsafe extern "C" {
        fn __android_log_write(prio: i32, tag: *const std::ffi::c_char, text: *const std::ffi::c_char) -> i32;
    }
    let mut bytes: Vec<u8> = text.bytes().filter(|&b| b != 0).collect();
    bytes.push(0);
    unsafe {
        __android_log_write(priority, tag.as_ptr(), bytes.as_ptr().cast());
    }
}

#[cfg(not(target_os = "android"))]
fn android_log(_priority: i32, tag: &std::ffi::CStr, text: &str) {
    eprintln!("{}: {text}", tag.to_string_lossy());
}

pub(crate) fn log_error(text: &str) {
    android_log(6, c"TwidgetRust", text);
}

pub(crate) fn log_info(text: &str) {
    android_log(4, c"WidgetEngine", text);
}

pub(crate) fn install_panic_log() {
    static ONCE: std::sync::Once = std::sync::Once::new();
    ONCE.call_once(|| {
        let previous = std::panic::take_hook();
        std::panic::set_hook(Box::new(move |info| {
            log_error(&format!("panic: {info}"));
            previous(info);
        }));
    });
}
