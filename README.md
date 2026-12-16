# Vistaar for Windows

An installable desktop build of the [Vistaar TV player](https://github.com/fortysev-en/vistaar), based on upstream commit [`5fb3760`](https://github.com/fortysev-en/vistaar/commit/5fb376041cd8f5bdea7209ba0c0fbad9e13b3c33). It packages the upstream web app, not the Android APK or the LG TV installer.

## Windows 10 (64-bit)

Once the EXE has been built, extract it if it came in a ZIP and double-click `Vistaar-Setup-Windows-x64.exe`. No Node.js or Android emulator is needed on the playback PC. The EXE is unsigned, so Windows SmartScreen may warn about it. Only use a build from a source you trust. Live TV requires an internet connection. Jio login and protected channels have not been verified on Windows; an installer does not guarantee Widevine playback.

## Build with GitHub Actions

After pushing this branch, go to **Actions → Windows EXE** and open its successful run. Download the **Vistaar-Windows-x64** artifact and extract the EXE from its ZIP.

## Build locally on Windows

Install Node.js 22 and run these commands in PowerShell from the repository folder:

```powershell
$env:ELECTRON_SKIP_BINARY_DOWNLOAD = '1'
npm.cmd ci
npm.cmd --prefix web ci
npm.cmd run build:windows
```

The result is `artifacts/Vistaar-Setup-Windows-x64.exe`. The packaging step downloads the Windows Electron runtime and packaging tools, so it needs internet access. Launch the EXE on Windows 10 x64 and try a Free TV channel to verify playback on your machine.

## Android mobile APK

The `android/` app is based on the upstream Android source at `5fb376041cd8f5bdea7209ba0c0fbad9e13b3c33`, with a phone-friendly Home screen. It uses a separate package ID (`com.vistaar.mobile`) and installs alongside the upstream TV APK. Requires Android 6.0 or newer. To build with JDK 17 and Android SDK 34: `cd android && ./gradlew :app:assembleDebug`. Windows-only features are not included.
