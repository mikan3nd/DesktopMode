# WinBrowser

- App name: WinBrowser
- Developer: mikan3nd
- Android application ID: `com.mikan3nd.winbrowser`
- Build: GitHub Actions (`:app:assembleDebug`)

WinBrowser is an Android WebView-based browser project. Debug APKs are signed automatically with the Android debug signing configuration during CI builds. No custom signing keystore or certificate is configured.

## Browser features

- Desktop mode builds a Windows Chrome-compatible user agent from the Chromium version installed on the device instead of using a stale, hard-coded version.
- Links opened in a new window are kept in the app as tabs. Long-press an HTTP(S) link to open it in a new tab or copy its URL.
- The address bar supports common desktop-browser shortcuts when a hardware keyboard is connected: Ctrl+L/T/W/R/F/D and Alt+Left/Right.
- File upload requests use the website's accepted file types and multiple-selection setting. The Cookie preference also controls third-party cookies.
- The toolbar uses compact touch targets, and the new-tab page adapts to narrow phone screens and dark mode.

## Build

```bash
gradle --no-daemon :app:assembleDebug
```
