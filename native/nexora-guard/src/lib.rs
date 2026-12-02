//! Nexora Tunnel VPN configuration file protection (`.nxt`, format NXT1).
//!
//! Every exported file is sealed with a content key derived from:
//! - the application key embedded in this library (always);
//! - the creator password through Argon2id (optional);
//! - the recipient device ID (optional HWID lock).
//!
//! A file can also carry an expiry date. It is part of the authenticated
//! header and of the content key derivation, and it is checked against the
//! trusted current time supplied by the caller before any key is derived or
//! anything is decrypted: an expired file is never opened.
//!
//! The password is never stored: the file only carries a short verifier
//! derived from the Argon2id output, so a wrong password is reported without
//! attempting decryption. The whole header is authenticated as associated
//! data of XChaCha20-Poly1305, so flags and verifiers cannot be altered.
//!
//! The embedded application key protects files against casual inspection and
//! against other apps. Anyone able to reverse engineer the distributed library
//! can eventually recover it; only the optional password adds a secret that
//! is not present in the application.

#![forbid(unsafe_op_in_unsafe_fn)]

mod jni_bridge;
mod key;

use argon2::{Algorithm, Argon2, Params, Version};
use chacha20poly1305::aead::{Aead, KeyInit, Payload};
use chacha20poly1305::{XChaCha20Poly1305, XNonce};
use hkdf::Hkdf;
use sha2::{Digest, Sha256};
use subtle::ConstantTimeEq;
use zeroize::{Zeroize, Zeroizing};

pub const MAGIC: &[u8; 4] = b"NXT1";
pub const VERSION: u8 = 1;
pub const FLAG_PASSWORD: u8 = 0b0000_0001;
pub const FLAG_DEVICE: u8 = 0b0000_0010;
pub const FLAG_EXPIRY: u8 = 0b0000_0100;
const EXPIRY_LEN: usize = 8;

const SALT_LEN: usize = 16;
const NONCE_LEN: usize = 24;
const CHECK_LEN: usize = 16;
const FIXED_HEADER_LEN: usize = 4 + 1 + 1 + 4 + 1 + 1 + SALT_LEN + NONCE_LEN;
const TAG_LEN: usize = 16;

/// Argon2id cost: 19 MiB, 2 passes, 1 lane (OWASP minimum for Argon2id).
const ARGON_M_COST_KIB: u32 = 19 * 1024;
const ARGON_T_COST: u8 = 2;
const ARGON_P_COST: u8 = 1;
/// Upper bounds accepted when opening a file, to refuse hostile parameters.
const MAX_M_COST_KIB: u32 = 64 * 1024;
const MAX_T_COST: u8 = 8;
const MAX_P_COST: u8 = 4;

pub const MAX_PLAINTEXT: usize = 8 * 1024 * 1024;
pub const MIN_PASSWORD_LEN: usize = 6;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum GuardError {
    /// Not an NXT1 file or the header is malformed.
    Format = 1,
    /// The file is password protected and no password was supplied.
    PasswordRequired = 2,
    /// The supplied password does not match the file.
    WrongPassword = 3,
    /// The file is locked to another device.
    DeviceMismatch = 4,
    /// Authentication failed: the file was altered or sealed with another key.
    Corrupted = 5,
    /// Invalid input when sealing (empty content, short password, bad device ID).
    InvalidInput = 6,
    /// The system random generator is unavailable.
    Random = 7,
    /// The file expired before the trusted current time.
    Expired = 8,
    /// The file expires and no trusted current time was supplied.
    TimeUnavailable = 9,
}

/// Parsed header of an NXT1 file.
#[derive(Debug, Clone)]
pub struct Header {
    pub flags: u8,
    m_cost: u32,
    t_cost: u8,
    p_cost: u8,
    salt: [u8; SALT_LEN],
    nonce: [u8; NONCE_LEN],
    /// Expiry as Unix time in seconds, when [FLAG_EXPIRY] is set.
    pub expires_at: Option<u64>,
    password_check: Option<[u8; CHECK_LEN]>,
    device_check: Option<[u8; CHECK_LEN]>,
    len: usize,
}

impl Header {
    pub fn requires_password(&self) -> bool {
        self.flags & FLAG_PASSWORD != 0
    }

    pub fn device_locked(&self) -> bool {
        self.flags & FLAG_DEVICE != 0
    }

    pub fn expires(&self) -> bool {
        self.flags & FLAG_EXPIRY != 0
    }

    fn encode(&self) -> Vec<u8> {
        let mut out = Vec::with_capacity(self.len);
        out.extend_from_slice(MAGIC);
        out.push(VERSION);
        out.push(self.flags);
        out.extend_from_slice(&self.m_cost.to_le_bytes());
        out.push(self.t_cost);
        out.push(self.p_cost);
        out.extend_from_slice(&self.salt);
        out.extend_from_slice(&self.nonce);
        if let Some(expiry) = self.expires_at {
            out.extend_from_slice(&expiry.to_le_bytes());
        }
        if let Some(check) = &self.password_check {
            out.extend_from_slice(check);
        }
        if let Some(check) = &self.device_check {
            out.extend_from_slice(check);
        }
        out
    }
}

/// Returns the header when `data` is an NXT1 file.
pub fn inspect(data: &[u8]) -> Result<Header, GuardError> {
    if data.len() < FIXED_HEADER_LEN + TAG_LEN || &data[..4] != MAGIC || data[4] != VERSION {
        return Err(GuardError::Format);
    }
    let flags = data[5];
    if flags & !(FLAG_PASSWORD | FLAG_DEVICE | FLAG_EXPIRY) != 0 {
        return Err(GuardError::Format);
    }
    let m_cost = u32::from_le_bytes([data[6], data[7], data[8], data[9]]);
    let t_cost = data[10];
    let p_cost = data[11];
    let mut salt = [0u8; SALT_LEN];
    salt.copy_from_slice(&data[12..12 + SALT_LEN]);
    let mut nonce = [0u8; NONCE_LEN];
    nonce.copy_from_slice(&data[12 + SALT_LEN..FIXED_HEADER_LEN]);
    let mut cursor = FIXED_HEADER_LEN;
    let expires_at = if flags & FLAG_EXPIRY != 0 {
        if data.len() < cursor + EXPIRY_LEN + TAG_LEN {
            return Err(GuardError::Format);
        }
        let mut raw = [0u8; EXPIRY_LEN];
        raw.copy_from_slice(&data[cursor..cursor + EXPIRY_LEN]);
        cursor += EXPIRY_LEN;
        Some(u64::from_le_bytes(raw))
    } else {
        None
    };
    let mut take_check = |enabled: bool| -> Result<Option<[u8; CHECK_LEN]>, GuardError> {
        if !enabled {
            return Ok(None);
        }
        if data.len() < cursor + CHECK_LEN + TAG_LEN {
            return Err(GuardError::Format);
        }
        let mut check = [0u8; CHECK_LEN];
        check.copy_from_slice(&data[cursor..cursor + CHECK_LEN]);
        cursor += CHECK_LEN;
        Ok(Some(check))
    };
    let password_check = take_check(flags & FLAG_PASSWORD != 0)?;
    let device_check = take_check(flags & FLAG_DEVICE != 0)?;
    if flags & FLAG_PASSWORD != 0
        && (m_cost < 8 * 1024 || m_cost > MAX_M_COST_KIB || t_cost == 0 || t_cost > MAX_T_COST
            || p_cost == 0 || p_cost > MAX_P_COST)
    {
        return Err(GuardError::Format);
    }
    Ok(Header {
        flags,
        m_cost,
        t_cost,
        p_cost,
        salt,
        nonce,
        expires_at,
        password_check,
        device_check,
        len: cursor,
    })
}

/// Seals `plaintext`. `password`, `device_id` and `expires_at` (Unix seconds)
/// are optional.
pub fn seal(
    plaintext: &[u8],
    password: Option<&[u8]>,
    device_id: Option<&str>,
    expires_at: Option<u64>,
) -> Result<Vec<u8>, GuardError> {
    if plaintext.is_empty() || plaintext.len() > MAX_PLAINTEXT {
        return Err(GuardError::InvalidInput);
    }
    let password = password.filter(|value| !value.is_empty());
    if let Some(value) = password {
        if core::str::from_utf8(value).map(|text| text.chars().count()).unwrap_or(0) < MIN_PASSWORD_LEN {
            return Err(GuardError::InvalidInput);
        }
    }
    let device = match device_id {
        Some(value) if !value.trim().is_empty() => Some(normalize_device_id(value)?),
        _ => None,
    };

    let mut salt = [0u8; SALT_LEN];
    let mut nonce = [0u8; NONCE_LEN];
    getrandom::getrandom(&mut salt).map_err(|_| GuardError::Random)?;
    getrandom::getrandom(&mut nonce).map_err(|_| GuardError::Random)?;

    let mut flags = 0u8;
    if password.is_some() {
        flags |= FLAG_PASSWORD;
    }
    if device.is_some() {
        flags |= FLAG_DEVICE;
    }
    if let Some(expiry) = expires_at {
        if expiry == 0 {
            return Err(GuardError::InvalidInput);
        }
        flags |= FLAG_EXPIRY;
    }

    let password_key = match password {
        Some(value) => Some(password_key(value, &salt, ARGON_M_COST_KIB, ARGON_T_COST, ARGON_P_COST)?),
        None => None,
    };
    let device_key = device.as_deref().map(device_key);

    let mut header = Header {
        flags,
        m_cost: ARGON_M_COST_KIB,
        t_cost: ARGON_T_COST,
        p_cost: ARGON_P_COST,
        salt,
        nonce,
        expires_at,
        password_check: password_key.as_ref().map(|k| check_value(&salt, k, b"nxt1/password-check")),
        device_check: device_key.as_ref().map(|k| check_value(&salt, k, b"nxt1/device-check")),
        len: 0,
    };
    header.len = FIXED_HEADER_LEN
        + header.expires_at.map_or(0, |_| EXPIRY_LEN)
        + header.password_check.map_or(0, |_| CHECK_LEN)
        + header.device_check.map_or(0, |_| CHECK_LEN);
    let header_bytes = header.encode();

    let content_key = content_key(&salt, flags, password_key.as_deref(), device_key.as_deref());
    let cipher = XChaCha20Poly1305::new_from_slice(content_key.as_slice()).map_err(|_| GuardError::InvalidInput)?;
    let ciphertext = cipher
        .encrypt(XNonce::from_slice(&nonce), Payload { msg: plaintext, aad: &header_bytes })
        .map_err(|_| GuardError::InvalidInput)?;

    let mut out = header_bytes;
    out.extend_from_slice(&ciphertext);
    Ok(out)
}

/// Opens an NXT1 file. `device_id` is the ID of the device performing the
/// import and `now` the trusted current Unix time in seconds (0 = unknown).
pub fn open(
    data: &[u8],
    password: Option<&[u8]>,
    device_id: Option<&str>,
    now: u64,
) -> Result<Zeroizing<Vec<u8>>, GuardError> {
    let header = inspect(data)?;
    let salt = header.salt;

    // The expiry is checked before deriving any key. Its value is
    // authenticated below: a modified date makes decryption fail.
    if let Some(expiry) = header.expires_at {
        if now == 0 {
            return Err(GuardError::TimeUnavailable);
        }
        if now >= expiry {
            return Err(GuardError::Expired);
        }
    }

    let device_key = if header.device_locked() {
        let own = match device_id {
            Some(value) if !value.trim().is_empty() => normalize_device_id(value).map_err(|_| GuardError::DeviceMismatch)?,
            _ => return Err(GuardError::DeviceMismatch),
        };
        let key = device_key(&own);
        let expected = header.device_check.ok_or(GuardError::Format)?;
        if !bool::from(check_value(&salt, &key, b"nxt1/device-check").ct_eq(&expected)) {
            return Err(GuardError::DeviceMismatch);
        }
        Some(key)
    } else {
        None
    };

    let password_key = if header.requires_password() {
        let value = password.filter(|value| !value.is_empty()).ok_or(GuardError::PasswordRequired)?;
        let key = password_key(value, &salt, header.m_cost, header.t_cost, header.p_cost)?;
        let expected = header.password_check.ok_or(GuardError::Format)?;
        if !bool::from(check_value(&salt, &key, b"nxt1/password-check").ct_eq(&expected)) {
            return Err(GuardError::WrongPassword);
        }
        Some(key)
    } else {
        None
    };

    let content_key = content_key(&salt, header.flags, password_key.as_deref(), device_key.as_deref());
    let cipher = XChaCha20Poly1305::new_from_slice(content_key.as_slice()).map_err(|_| GuardError::Corrupted)?;
    let aad = &data[..header.len];
    let plaintext = cipher
        .decrypt(XNonce::from_slice(&header.nonce), Payload { msg: &data[header.len..], aad })
        .map_err(|_| GuardError::Corrupted)?;
    Ok(Zeroizing::new(plaintext))
}

/// Canonical form of a device ID: lowercase hexadecimal, 16 to 64 digits.
pub fn normalize_device_id(value: &str) -> Result<String, GuardError> {
    let normalized: String = value
        .chars()
        .filter(|c| !c.is_whitespace() && *c != '-' && *c != ':')
        .map(|c| c.to_ascii_lowercase())
        .collect();
    if normalized.len() < 16 || normalized.len() > 64 || !normalized.chars().all(|c| c.is_ascii_hexdigit()) {
        return Err(GuardError::InvalidInput);
    }
    Ok(normalized)
}

fn password_key(password: &[u8], salt: &[u8; SALT_LEN], m: u32, t: u8, p: u8) -> Result<Zeroizing<[u8; 32]>, GuardError> {
    let params = Params::new(m, u32::from(t), u32::from(p), Some(32)).map_err(|_| GuardError::Format)?;
    let argon = Argon2::new(Algorithm::Argon2id, Version::V0x13, params);
    let mut out = Zeroizing::new([0u8; 32]);
    argon
        .hash_password_into(password, salt, out.as_mut())
        .map_err(|_| GuardError::InvalidInput)?;
    Ok(out)
}

fn device_key(normalized: &str) -> Zeroizing<[u8; 32]> {
    let mut hasher = Sha256::new();
    hasher.update(b"nexora-tunnel/device/v1");
    hasher.update(normalized.as_bytes());
    Zeroizing::new(hasher.finalize().into())
}

fn check_value(salt: &[u8; SALT_LEN], key: &[u8; 32], label: &[u8]) -> [u8; CHECK_LEN] {
    let hk = Hkdf::<Sha256>::new(Some(salt), key);
    let mut out = [0u8; CHECK_LEN];
    // A 16-byte output is always a valid HKDF-SHA256 length.
    let _ = hk.expand(label, &mut out);
    out
}

fn content_key(salt: &[u8; SALT_LEN], flags: u8, password: Option<&[u8; 32]>, device: Option<&[u8; 32]>) -> Zeroizing<[u8; 32]> {
    let mut ikm = Zeroizing::new(Vec::with_capacity(96));
    let app = key::application_key();
    ikm.extend_from_slice(app.as_slice());
    if let Some(value) = password {
        ikm.extend_from_slice(value);
    }
    if let Some(value) = device {
        ikm.extend_from_slice(value);
    }
    let hk = Hkdf::<Sha256>::new(Some(salt), ikm.as_slice());
    let mut info = b"nexora-tunnel/nxt1/content-key".to_vec();
    info.push(flags);
    let mut out = Zeroizing::new([0u8; 32]);
    let _ = hk.expand(&info, out.as_mut());
    info.zeroize();
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    const DEVICE_A: &str = "70e6d682c80f9660d52db1ab5fddc2a5";
    const DEVICE_B: &str = "0123456789abcdef0123456789abcdef";

    #[test]
    fn plain_file_round_trip_and_is_not_readable() {
        let sealed = seal(b"{\"profiles\":[]}", None, None, None).unwrap();
        assert_eq!(&sealed[..4], MAGIC);
        assert!(!sealed.windows(8).any(|w| w == b"profiles"));
        let header = inspect(&sealed).unwrap();
        assert!(!header.requires_password() && !header.device_locked());
        assert_eq!(open(&sealed, None, None, 0).unwrap().as_slice(), b"{\"profiles\":[]}");
    }

    #[test]
    fn two_exports_of_the_same_content_differ() {
        assert_ne!(seal(b"same", None, None, None).unwrap(), seal(b"same", None, None, None).unwrap());
    }

    #[test]
    fn password_is_required_verified_and_not_stored() {
        let sealed = seal(b"secret profile", Some("clave-segura".as_bytes()), None, None).unwrap();
        assert!(!sealed.windows(12).any(|w| w == b"clave-segura"));
        assert_eq!(open(&sealed, None, None, 0).unwrap_err(), GuardError::PasswordRequired);
        assert_eq!(open(&sealed, Some(b"otra-clave"), None, 0).unwrap_err(), GuardError::WrongPassword);
        assert_eq!(open(&sealed, Some("clave-segura".as_bytes()), None, 0).unwrap().as_slice(), b"secret profile");
    }

    #[test]
    fn device_lock_only_opens_on_the_target_device() {
        let sealed = seal(b"device profile", None, Some("70E6-D682-C80F-9660-D52D-B1AB-5FDD-C2A5"), None).unwrap();
        assert!(inspect(&sealed).unwrap().device_locked());
        assert_eq!(open(&sealed, None, Some(DEVICE_B), 0).unwrap_err(), GuardError::DeviceMismatch);
        assert_eq!(open(&sealed, None, None, 0).unwrap_err(), GuardError::DeviceMismatch);
        assert_eq!(open(&sealed, None, Some(DEVICE_A), 0).unwrap().as_slice(), b"device profile");
    }

    #[test]
    fn password_and_device_combine() {
        let sealed = seal(b"both", Some(b"123456"), Some(DEVICE_A), None).unwrap();
        assert_eq!(open(&sealed, Some(b"123456"), Some(DEVICE_B), 0).unwrap_err(), GuardError::DeviceMismatch);
        assert_eq!(open(&sealed, None, Some(DEVICE_A), 0).unwrap_err(), GuardError::PasswordRequired);
        assert_eq!(open(&sealed, Some(b"123456"), Some(DEVICE_A), 0).unwrap().as_slice(), b"both");
    }

    #[test]
    fn any_modification_is_rejected() {
        let sealed = seal(b"integrity", Some(b"123456"), None, None).unwrap();
        for index in [5usize, 20, sealed.len() - 1] {
            let mut altered = sealed.clone();
            altered[index] ^= 0x01;
            assert!(open(&altered, Some(b"123456"), None, 0).is_err(), "byte {index}");
        }
        // Removing the password flag must not bypass the password.
        let mut stripped = sealed.clone();
        stripped[5] = 0;
        assert!(open(&stripped, None, None, 0).is_err());
    }

    #[test]
    fn invalid_inputs_are_refused() {
        assert_eq!(seal(b"", None, None, None).unwrap_err(), GuardError::InvalidInput);
        assert_eq!(seal(b"x", Some(b"123"), None, None).unwrap_err(), GuardError::InvalidInput);
        assert_eq!(seal(b"x", None, Some("not-a-device"), None).unwrap_err(), GuardError::InvalidInput);
        assert_eq!(inspect(b"GNX4 something").unwrap_err(), GuardError::Format);
    }

    #[test]
    fn expiry_is_checked_before_decrypting_and_authenticated() {
        let sealed = seal(b"expiring", None, None, Some(2_000_000_000)).unwrap();
        let header = inspect(&sealed).unwrap();
        assert!(header.expires());
        assert_eq!(header.expires_at, Some(2_000_000_000));
        assert_eq!(open(&sealed, None, None, 0).unwrap_err(), GuardError::TimeUnavailable);
        assert_eq!(open(&sealed, None, None, 2_000_000_000).unwrap_err(), GuardError::Expired);
        assert_eq!(open(&sealed, None, None, 2_100_000_000).unwrap_err(), GuardError::Expired);
        assert_eq!(open(&sealed, None, None, 1_900_000_000).unwrap().as_slice(), b"expiring");
        // Extending the date in the header breaks authentication.
        let mut extended = sealed.clone();
        let offset = FIXED_HEADER_LEN;
        extended[offset..offset + 8].copy_from_slice(&4_000_000_000u64.to_le_bytes());
        assert_eq!(open(&extended, None, None, 3_000_000_000).unwrap_err(), GuardError::Corrupted);
        // Removing the expiry flag is rejected as well.
        let mut stripped = sealed.clone();
        stripped[5] &= !FLAG_EXPIRY;
        assert!(open(&stripped, None, None, 3_000_000_000).is_err());
        // Expiry combines with password and device lock.
        let both = seal(b"all", Some(b"123456"), Some(DEVICE_A), Some(2_000_000_000)).unwrap();
        assert_eq!(open(&both, Some(b"123456"), Some(DEVICE_A), 1_900_000_000).unwrap().as_slice(), b"all");
        assert_eq!(open(&both, Some(b"123456"), Some(DEVICE_A), 2_000_000_001).unwrap_err(), GuardError::Expired);
    }

    #[test]
    fn embedded_key_is_reassembled() {
        let key = key::application_key();
        assert_eq!(key.len(), 32);
        assert!(key.iter().any(|b| *b != 0));
    }
}
