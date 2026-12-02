//! Embeds the application export key as scattered, masked fragments.
//!
//! The key is read from NEXORA_EXPORT_KEY at build time. It must contain
//! exactly 32 characters mixing letters, digits and symbols. The key never
//! appears contiguously in the binary: its UTF-8 bytes are split into small
//! fragments, each fragment is XOR-masked with a mask generated for this
//! build, and the fragments are stored in shuffled order under unrelated
//! symbol names. Without the variable a public development key is used so
//! that local and CI test builds work; files exported by those builds can
//! only be opened by builds made with the same key.

use std::env;
use std::fmt::Write as _;
use std::fs;
use std::path::Path;

const DEVELOPMENT_KEY: &str = "N7x#ñQ€L!v@9$Zr^2&Wm*e~Tp(5)K]h{";

fn main() {
    println!("cargo:rerun-if-env-changed=NEXORA_EXPORT_KEY");
    println!("cargo:rerun-if-changed=build.rs");

    let key = match env::var("NEXORA_EXPORT_KEY") {
        Ok(value) if !value.is_empty() => value,
        _ => {
            println!("cargo:warning=NEXORA_EXPORT_KEY is not set; using the public development key");
            DEVELOPMENT_KEY.to_owned()
        }
    };
    validate(&key);

    let bytes = key.as_bytes();
    let mut entropy = [0u8; 512];
    getrandom::getrandom(&mut entropy).expect("build entropy");

    // Split into fragments of 3 bytes (the last may be shorter).
    let fragments: Vec<&[u8]> = bytes.chunks(3).collect();
    let count = fragments.len();

    // Fisher-Yates shuffle of storage slots driven by build entropy.
    let mut slots: Vec<usize> = (0..count).collect();
    for i in (1..count).rev() {
        let j = (entropy[i] as usize) % (i + 1);
        slots.swap(i, j);
    }

    let mut code = String::new();
    let mut cursor = 64usize;
    // Storage: slot s holds fragment `order[s]`.
    let mut order = vec![0usize; count];
    for (fragment_index, slot) in slots.iter().enumerate() {
        order[*slot] = fragment_index;
    }
    for (slot, fragment_index) in order.iter().enumerate() {
        let fragment = fragments[*fragment_index];
        let mask: Vec<u8> = (0..fragment.len())
            .map(|k| entropy[(cursor + k) % entropy.len()] | 1)
            .collect();
        cursor += fragment.len() + 7;
        let masked: Vec<u8> = fragment.iter().zip(&mask).map(|(b, m)| b ^ m).collect();
        let _ = writeln!(code, "#[used] static NG_D{slot}: [u8; {}] = {:?};", masked.len(), masked);
        let _ = writeln!(code, "#[used] static NG_K{slot}: [u8; {}] = {:?};", mask.len(), mask);
    }
    // Position table: the fragment stored in each slot.
    let positions: Vec<u8> = order.iter().map(|value| *value as u8).collect();
    let _ = writeln!(code, "#[used] static NG_P: [u8; {count}] = {:?};", positions);
    let _ = writeln!(code, "const NG_SLOTS: usize = {count};");
    let _ = writeln!(code, "const NG_LEN: usize = {};", bytes.len());

    // Accessor arrays referencing the scattered statics.
    let data_refs: Vec<String> = (0..count).map(|slot| format!("&NG_D{slot}")).collect();
    let mask_refs: Vec<String> = (0..count).map(|slot| format!("&NG_K{slot}")).collect();
    let _ = writeln!(code, "static NG_DATA: [&[u8]; {count}] = [{}];", data_refs.join(", "));
    let _ = writeln!(code, "static NG_MASK: [&[u8]; {count}] = [{}];", mask_refs.join(", "));

    let out = Path::new(&env::var("OUT_DIR").expect("OUT_DIR")).join("key_fragments.rs");
    fs::write(out, code).expect("write key fragments");
}

fn validate(key: &str) {
    let count = key.chars().count();
    assert!(count == 32, "NEXORA_EXPORT_KEY must have exactly 32 characters, found {count}");
    assert!(key.chars().any(|c| c.is_alphabetic()), "NEXORA_EXPORT_KEY needs letters");
    assert!(key.chars().any(|c| c.is_ascii_digit()), "NEXORA_EXPORT_KEY needs digits");
    assert!(
        key.chars().any(|c| !c.is_alphanumeric() && !c.is_whitespace()),
        "NEXORA_EXPORT_KEY needs symbols"
    );
    assert!(!key.chars().any(char::is_whitespace), "NEXORA_EXPORT_KEY must not contain spaces");
}
