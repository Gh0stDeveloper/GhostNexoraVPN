//! Lightweight tamper detection for the native layer.
//!
//! The checks are conservative and read-only: a debugger attached to the
//! process, common rooting artefacts and known emulator markers. They never
//! abort the app on their own; the result is a bitmask the Kotlin layer can
//! react to, and the panic hook (installed in `JNI_OnLoad`) hides every real
//! panic message behind zeros so a reverse engineer learns nothing from a
//! crash.
//!
//! This is a first layer only. The deeper, cross-process protection is handled
//! by the separate Nexora-Shield project.

use std::fs;
use std::panic;
use std::path::Path;
use std::sync::Once;

/// A debugger or tracer is attached to the process.
pub const FLAG_DEBUGGER: u32 = 0b0000_0001;
/// The device shows common rooting artefacts.
pub const FLAG_ROOT: u32 = 0b0000_0010;
/// The process seems to run on an emulator.
pub const FLAG_EMULATOR: u32 = 0b0000_0100;

static PANIC_HOOK: Once = Once::new();

/// Installs a panic hook that prints only zeros, hiding file, line and reason.
/// Safe to call several times.
pub fn install_panic_hook() {
    PANIC_HOOK.call_once(|| {
        panic::set_hook(Box::new(|_info| {
            // No file, line or message: only zeros reach any attached tool.
            eprintln!("0");
        }));
    });
}

/// Bitmask of the detected tamper signals (0 when the environment looks clean).
pub fn status() -> u32 {
    let mut flags = 0u32;
    if debugger_attached() {
        flags |= FLAG_DEBUGGER;
    }
    if rooted() {
        flags |= FLAG_ROOT;
    }
    if emulator() {
        flags |= FLAG_EMULATOR;
    }
    flags
}

/// Reads TracerPid from /proc/self/status; a non-zero value means a tracer is attached.
fn debugger_attached() -> bool {
    match fs::read_to_string("/proc/self/status") {
        Ok(text) => text.lines().any(|line| {
            line.strip_prefix("TracerPid:")
                .map(|value| value.trim().parse::<i64>().unwrap_or(0) != 0)
                .unwrap_or(false)
        }),
        Err(_) => false,
    }
}

/// Looks for the usual rooting binaries and manager packages.
fn rooted() -> bool {
    const PATHS: &[&str] = &[
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su",
        "/system/app/Superuser.apk",
        "/data/adb/magisk",
        "/data/adb/ksu",
        "/data/adb/ap",
        "/dev/magisk",
        "/system/bin/magisk",
        "/data/local/tmp/frida-server",
    ];
    if PATHS.iter().any(|path| Path::new(path).exists()) {
        return true;
    }
    // A writable system partition is a strong rooting signal.
    matches!(fs::read_to_string("/proc/mounts"), Ok(mounts)
        if mounts.lines().any(|line| {
            let mut parts = line.split_whitespace();
            let point = parts.nth(1).unwrap_or("");
            (point == "/system" || point == "/")
                && parts.any(|opt| opt.split(',').any(|flag| flag == "rw"))
        }))
}

/// Recognises the markers left by the common Android emulators.
fn emulator() -> bool {
    const MARKERS: &[&str] = &[
        "/dev/socket/qemud",
        "/dev/qemu_pipe",
        "/dev/goldfish_pipe",
        "/system/lib/libc_malloc_debug_qemu.so",
        "/sys/qemu_trace",
        "/dev/socket/genyd",
    ];
    MARKERS.iter().any(|path| Path::new(path).exists())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn status_is_a_valid_bitmask() {
        let flags = status();
        assert_eq!(flags & !(FLAG_DEBUGGER | FLAG_ROOT | FLAG_EMULATOR), 0);
    }

    #[test]
    fn installing_the_hook_twice_is_safe() {
        install_panic_hook();
        install_panic_hook();
    }
}
