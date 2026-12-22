# Build from source

## Windows companion

Requirements are a Rust toolchain and the Microsoft C++ build tools for the x64 Windows target.

From the repository root:

```powershell
cargo test --locked --manifest-path windows/Cargo.toml
cargo build --release --locked --manifest-path windows/Cargo.toml
```

The release executable is located at `windows/target/release/powerlink.exe`.

## Android

Requirements are JDK 17, Android SDK Platform 35, and a compatible Gradle installation (or Android Studio).

Open the `android` directory in Android Studio and let it synchronize the Gradle project. Use **Build > Build App Bundle(s) / APK(s) > Build APK(s)**, or run the equivalent Gradle task:

```shell
cd android
gradle assembleDebug
```

The debug APK is written to `android/app/build/outputs/apk/debug/`.

The included APK is signed with a development signing key. An APK signed with your own key cannot update an existing installation signed by a different key. For distribution, generate and safeguard your own release signing key and configure release signing in Android Studio.

No signing key, live pairing configuration, or developer-specific SDK path is included in the repository.
