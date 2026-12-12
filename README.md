# WinBrowser

- App name: WinBrowser
- Developer: mikan3nd
- Android application ID: `com.mikan3nd.winbrowser`
- Build: GitHub Actions (`:app:assembleDebug`)

WinBrowser is an Android WebView-based browser project. Debug APKs are signed automatically with the Android debug signing configuration during CI builds. No custom signing keystore or certificate is configured.

## Build

```bash
gradle --no-daemon :app:assembleDebug
```
