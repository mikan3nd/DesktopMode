# WinBrowser

- App name: WinBrowser
- Developer: mikan3nd
- Android application ID: `com.mikan3nd.winbrowser`
- Build: GitHub Actions (`:app:assembleDebug`)

WinBrowser is an Android WebView-based browser project. Debug APKs are signed automatically with the Android debug signing configuration during CI builds. No custom signing keystore or certificate is configured.
## screen shot

| pixel11(emulator) - 1 | pixel11(emulator) - 2 |
| :---: | :---: |
| <img src="https://images.microcms-assets.io/assets/09cd841fd45c4c17bd646a48f0707059/2612ce304ae54db0b872ccb1dfed8790/win_browser_screenshot_1-1.png" width="280" alt="pixel11(emulator)"> | <img src="https://images.microcms-assets.io/assets/09cd841fd45c4c17bd646a48f0707059/3a11a41d368545d89d4dcdebf91bb6f3/win_browser_screenshot_1-2.png" width="280" alt="pixel11(emulator)"> |

## Browser features

- Desktop mode builds a Windows Chrome-compatible user agent from the Chromium version installed on the device instead of using a stale, hard-coded version.
- Links opened in a new window are kept in the app as tabs. Long-press an HTTP(S) link to open it in a new tab or copy its URL.
- On relaunch, the browser reopens up to eight tabs from their saved URLs and restores the selected tab. Up to ten recently closed tabs can be reopened during the current session.
- Tab overview and close-all actions are available from the organized browser menu.
- Page actions include print, text zoom, find-next/find-previous, share, and fullscreen controls.
- Choose Google, Bing, DuckDuckGo, or Yahoo! JAPAN as the search engine; the choice is used by the address bar and new-tab search.
- Bookmarks can be renamed or deleted individually, with confirmation for deleting all bookmarks.
- Mail, phone, SMS, and map links are handed to matching Android apps; unsupported or unknown schemes remain blocked.
- Site-data clearing removes cookies, cache, form data, and Web Storage. Text zoom is saved and applied across tabs and launches.
- Tabs closed individually or by the close-all action can be reopened from the recent-closed list (up to ten entries during the current session).
- With a hardware keyboard, shortcuts include Ctrl+L/T/W/R/F/D/P/G, Ctrl+Shift+T/G, Ctrl+Plus/Minus/0, and Alt+Left/Right.
- File upload requests use the website's accepted file types and multiple-selection setting. The Cookie preference also controls third-party cookies.
- The native toolbar uses density-independent sizing, a blue-accent theme, larger search area, and modern touch feedback. The new-tab page includes a live clock, quick links, and dark-mode styling; on narrow screens the clock/date stack, while short landscape layouts reduce vertical spacing so content does not overlap.

## Build

```bash
gradle --no-daemon :app:assembleDebug
```
