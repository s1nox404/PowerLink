# PowerLink

PowerLink is a lightweight Android app and a native Windows companion for controlling your own PC. It uses Wake-on-LAN for local startup and Tailscale for authenticated remote power actions.

## Features

| Action | Home Wi-Fi | Mobile data or another network |
|---|---|---|
| Wake PC | Yes | No |
| Shut down | Yes, with Tailscale | Yes, with Tailscale |
| Restart | Yes, with Tailscale | Yes, with Tailscale |
| Sleep | Yes, with Tailscale | Yes, with Tailscale |

- Native Android interface in English.
- Windows companion written in Rust.
- Private HTTPS connections through Tailscale Serve.
- Device pairing, Android Keystore credential storage, and confirmation dialogs for power actions.
- No additional home server, gateway device, or Python runtime required.

## Download

The archive includes the signed [Android APK](PowerLink.apk) and the [Windows x64 executable](PowerLink.exe).

## Requirements

- Android 8 (API 26) or later.
- 64-bit Windows 10 or 11.
- Tailscale installed and connected on both devices for remote actions.
- A Wake-on-LAN-capable Ethernet adapter and supported firmware for local startup.

## Documentation

- [Installation](docs/INSTALLATION.md)
- [Usage and troubleshooting](docs/USAGE.md)
- [Building from source](docs/BUILDING.md)

## Architecture

```mermaid
flowchart LR
    A[PowerLink Android] -->|Local Wi-Fi / Wake-on-LAN| N[PC Ethernet adapter]
    A -->|Private HTTPS / Tailscale| T[Tailscale Serve]
    T -->|Loopback| W[PowerLink Windows]
    W --> P[Windows power actions]
```

PowerLink accepts only the paired Tailscale account and pairing code. The Windows companion listens locally, with Tailscale Serve acting as its HTTPS gateway. PowerLink controls the local PC only.

## Repository layout

```text
PowerLink/
├── android/          Android Java source and Gradle project
├── windows/          Rust source and Cargo manifest
├── docs/             Installation, usage and build documentation
├── PowerLink.apk     Android 1.2
├── PowerLink.exe     Windows companion 1.1.0
└── README.md
```

## Validation

The Windows unit and local HTTP dispatch tests passed. The Android APK was compiled, signed and verified. An authenticated phone-to-PC status request succeeded through Tailscale with the previous Android interface. The actual sleep, restart and shutdown transitions and wake from a fully powered-off PC have not been independently verified.

## Privacy

Pairing credentials are generated on the PC during setup and stored locally. The Android app stores the pairing code using Android Keystore. Account credentials and signing keys are excluded from this repository.
