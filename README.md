# Nexora Tunnel VPN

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

## Configuration files (.nxt)

Exports are produced by the Rust library in `native/nexora-guard`
(`libnexoraguard.so`, format `NXT1`). Every file is sealed with a content key
derived from:

- the **application key**, always. It is a 32-character secret embedded in the
  native library as masked fragments stored in shuffled order; it never
  appears contiguously in the binary;
- an optional **creator password**, through Argon2id. The password is never
  stored: the file only carries a short verifier so a wrong password is
  reported clearly;
- an optional **device ID lock (HWID)**: the file opens only on the phone whose
  ID (Settings > Device ID) was entered when exporting.

The header is authenticated together with the content, so the password or
device flags cannot be removed. Older `.gnx` files (GNX4, GNX3, GNX2) can still
be imported.

### Application key

Set the `NEXORA_EXPORT_KEY` GitHub Actions secret to a 32-character value that
mixes letters, digits and symbols (non-ASCII characters are allowed), for
example `N7x#ñQ€L!v@9$Zr^2&Wm*e~Tp(5)K]h{` — but generate your own. Keep the
same value across releases: files exported by a build can only be opened by
builds made with the same key. Without the secret the build uses a public
development key and prints a warning.

**Limitation:** a key shipped inside an app can eventually be recovered by
someone who reverse engineers the library. The fragmentation makes casual
extraction hard; only the optional password adds a secret that is not in the
app.

## Repository layout

| Path | Content |
|---|---|
| `app/src/main/java/.../ui` | Compose screens, theme and shared components |
| `app/src/main/java/.../service` | `GhostVpnService` and notification handling (`:vpn` process) |
| `app/src/main/java/.../tunnel` | SSH engine, Xray core integration and config generation |
| `app/src/main/java/.../security` | Keystore secrets, GNX codecs, log and HTML sanitizers |
| `native/nexora-guard` | Rust protection of `.nxt` files (JNI library) |
| `app/src/main/cpp` | Native reader for older GNX4 files |
| `gradle/libs.versions.toml` | Single source of plugin and library versions |
| `docs/` | Technical documentation; release notes in `docs/releases/` |
| `scripts/` | Native core download, DNSTT build and emulator smoke tests |
