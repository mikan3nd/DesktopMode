# WinBrowser

- App name: WinBrowser
- Developer: mikan3nd
- Android application ID: `com.mikan3nd.winbrowser`
- Build: GitHub Actions (`:app:assembleDebug`)

WinBrowser is an Android WebView-based browser project. Debug APKs are signed automatically with the Android debug signing configuration during CI builds. No custom signing keystore or certificate is configured.

## Browser features

- Desktop mode builds a Windows Chrome-compatible user agent from the Chromium version installed on the device instead of using a stale, hard-coded version.
- Links opened in a new window are kept in the app as tabs. Long-press an HTTP(S) link to open it in a new tab or copy its URL.
- On relaunch, the browser reopens up to eight tabs from their saved URLs and restores the selected tab. Up to ten recently closed tabs can be reopened during the current session.
- Tab overview and close-all actions are available from the organized browser menu.
- Page actions include print, text zoom, find-next/find-previous, share, and fullscreen controls.
- With a hardware keyboard, shortcuts include Ctrl+L/T/W/R/F/D/P/G, Ctrl+Shift+T/G, Ctrl+Plus/Minus/0, and Alt+Left/Right.
- File upload requests use the website's accepted file types and multiple-selection setting. The Cookie preference also controls third-party cookies.
- The native toolbar uses density-independent sizing, a blue-accent theme, larger search area, and modern touch feedback. The new-tab page includes a live clock, quick links, responsive layout, and dark-mode styling.

## Build

```bash
gradle --no-daemon :app:assembleDebug
```
