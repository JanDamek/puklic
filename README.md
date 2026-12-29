# Puklic

> **Puklic is discontinued.** No further updates or security fixes will be provided, and the installers have been withdrawn. Puklic was an independent project, not affiliated with or endorsed by Discord Inc. Discord's Terms of Service do not permit unauthorised client software; if you still run a copy, stop using it. To remove the stored sign-in token, sign out in the application before uninstalling it and change your Discord password.

[![License: Apache 2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Contributor Covenant](https://img.shields.io/badge/Contributor%20Covenant-2.1-4baaaa.svg)](CODE_OF_CONDUCT.md)
![Status](https://img.shields.io/badge/status-discontinued-red.svg)

![Puklic](docs/00_overview/puklic-showcase.png)

> A lightweight Kotlin Multiplatform desktop chat client focused on native UI, low memory usage, coroutine-first architecture, and first-class Linux Wayland support.

**Status:** discontinued. The source code is kept as a read-only archive.

## Name

**Puklic** is derived from the Czech word *puklík* — a small cover / hub cap / trinket. The name deliberately **does not contain** "Discord" (trademark) and leaves room for future support of other protocols. Short, Czech-sounding, technically neutral.

- **App name:** Puklic
- **Package:** `cz.damek.puklic`
- **Repository:** `puklic`

## What it is

A native Discord desktop client without Electron. Kotlin + Compose Multiplatform. Target: < 150 MB RAM idle, < 2 s cold start.

## What it is not

Puklic is **not** a bot, automation, AI agent, or plugin for the official Discord client. See [docs/00_overview/product-vision.md](docs/00_overview/product-vision.md).

## ⚠️ Disclaimer

Discord ToS prohibits third-party user clients. Using Puklic is at your own risk — Discord could theoretically ban your account. Puklic behaves like a real user (no automation, no self-bot features), which minimizes the risk but does not guarantee anything.

**Your account token = full access to everything.** Never share it.

## Documentation

Architecture and the domain model live in [`docs/`](docs/). Start at [docs/README.md](docs/README.md).

## Build

TBD — the Gradle multimodule scaffold is in place (Steps 1–2 landed). Run `./gradlew help` to validate. Application entry points (`:desktop:app`) come online in Phase 1 implementation steps.

### Voice prerequisites (Phase 3)

None — the `:shared:voice` module bundles its native dependencies via JavaCPP. The Opus
encoder/decoder are loaded from the FFmpeg GPL build
(`org.bytedeco:ffmpeg-platform-gpl:7.1-1.5.11`, which ships `libopus` inside). Natives are
extracted to a per-user cache (`$HOME/.javacpp/cache/` by default) on first use; tests use
the project `build/javacpp-cache/` to keep them hermetic. No `brew install opus` / `apt
install libopus0` is needed.

GPL note: because `ffmpeg-platform-gpl` bundles libx264 (GPL-2.0), distributed binaries
that include it must comply with GPL-2.0+. The Puklic source itself stays Apache-2.0; see
`docs/06_ops/licensing.md` (to be added) for the bundle disclosure.

## Contributing and security

The project is closed: contributions, bug reports and security reports are no longer handled.

## License

Apache License 2.0 — see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE).

Puklic is an independent project, **not affiliated with Discord Inc.** "Discord" is a trademark of Discord Inc., used here only descriptively.
