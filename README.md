# Ghost Nexora VPN

### Android SSH and Xray VPN client

**Project under construction**

Ghost Nexora VPN is a native Android VPN project built with Kotlin, Jetpack Compose, Android VpnService and an SSH/Xray transport stack. I am developing it with an emphasis on secure configuration storage, predictable routing behavior, clear diagnostics and strict connection-state reporting.

## Key engineering areas

- VPN service with isolated runtime and TUN routing.
- SSH connections with supported proxy, TLS/SNI and payload combinations.
- Xray-compatible transport configuration.
- Import and management of encrypted connection profiles.
- Known-host verification, platform TLS validation and protected credentials.
- Android Keystore with AES-256-GCM for sensitive locally stored data.
- Structured diagnostics with sensitive information removed from logs.
- CI checks for Android builds, native components and security regressions.

## Technology

Kotlin · Jetpack Compose · Android SDK · VpnService · Xray · SSH · C++ · GitHub Actions

## Development status

The Android client is still under active development. Code paths, test results and automated builds are not proof that every VPN protocol and recovery scenario works on every device. Connection compatibility must be validated with real servers, networks and devices before a production release.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Connection modes](docs/CONNECTION-MODES.md)
- [Security](docs/SECURITY.md)
- [SSH transport](docs/SSH-TRANSPORT.md)
- [GitHub Actions](https://github.com/Gh0stDeveloper/GhostNexoraVPN/actions)

## Build

Use the Android Gradle project with the required SDK and NDK components. Signing credentials are not stored in this repository.

---

**Ghost Nexora VPN — secure configuration and transparent connection behavior.**

## GNX4 profile export

Every individual or batch export produces a binary `.gnx` file with the same
GNX4 identifier. A fixed 32-byte application secret derives the key pair used
for hybrid ML-KEM-768 + X25519 encapsulation. Each export generates fresh
ephemeral encapsulation material and nonces. HKDF-SHA256 derives two subkeys
from the hybrid shared secret. AES-256-GCM encrypts the complete container and
XChaCha20-Poly1305 encrypts the full AES-GCM output, including its tag. Both
layers authenticate the header.

The base cryptographic flow runs in native code and works offline. The optional
user password and the installation binding keep their additional protection.
Import still accepts earlier GNX4 files and the historical formats. An older
build can only open files created with a scheme it knows.

For APKs signed with the persistent certificate, configure the
`GNX4_EXPORT_KEY` GitHub Actions secret with 32 random bytes encoded as 64
hexadecimal digits. Keep the same value across releases so existing exports
remain readable. For a local signed build, run
`python3 scripts/generate-gnx4-key-shares.py PRIVATE_DIRECTORY` with that secret
in the environment and pass the directory to the build through
`GNX4_KEY_SOURCE_DIR`. Development builds use public test shares.

**Limitation:** XOR splitting and native sections only make superficial APK
inspection harder. The distributed client can reconstruct the key, so the
application key alone is obfuscation, not confidentiality. Use the optional
password when a file must also depend on a user secret.

## Repository layout

| Path | Content |
|---|---|
| `app/src/main/java/.../ui` | Compose screens, theme and shared components |
| `app/src/main/java/.../service` | `GhostVpnService` and notification handling (`:vpn` process) |
| `app/src/main/java/.../tunnel` | SSH engine, Xray core integration and config generation |
| `app/src/main/java/.../security` | Keystore secrets, GNX codecs, log and HTML sanitizers |
| `app/src/main/cpp` | Native GNX4 envelope and vendored crypto (BearSSL, Monocypher, PQClean) |
| `gradle/libs.versions.toml` | Single source of plugin and library versions |
| `docs/` | Technical documentation; release notes in `docs/releases/` |
| `scripts/` | Native core download, DNSTT build and emulator smoke tests |
