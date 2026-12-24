# FloatHeads

Messenger-style floating overlay bubble app for Android (Kotlin, Material 3, Android 8.0–15 / API 26–35).

## Features
- **Draggable chat head bubble** over any app with smooth spring edge-snapping and idle dimming
- **Bottom magnetic dismiss target (`×`)** with haptic feedback when dragging a bubble to close it
- **Expandable floating card window** with a Messenger-style horizontal shortcut switcher strip
- **Cached mini WebView sessions** for Messenger, Gmail, WhatsApp Web, Google, YouTube, or any custom URL you add (keeps scroll/session state when switching bubbles)
- **Inline URL / search bar** with Back, Reload, Open in Browser, Resize (`⤢`/`⤡`), Minimize, and Close controls
- **Built-in Quick Notes** scratchpad (auto-saved with Copy and Clear)
- **Built-in Mini Calculator** for quick math over any app
- **Customizable appearance**: Small/Medium/Large bubble size, idle opacity slider, auto-dim toggle, and desktop mode for web apps

## Project Structure
- `app/src/main/java/com/floatheads/app/data/` — `BubbleModels.kt`, `BubbleRepository.kt`
- `app/src/main/java/com/floatheads/app/overlay/` — `FloatingBubbleService.kt`, `BubbleWindowManager.kt`, `ExpandedPanelView.kt`, `MiniCalculatorView.kt`
- `app/src/main/java/com/floatheads/app/ui/` — `MainActivity.kt`, `ShortcutAdapter.kt`, `AddShortcutDialog.kt`
- `app/src/main/java/com/floatheads/app/util/` — `UiUtils.kt`

## Build & Test
```bash
gradle testDebugUnitTest assembleDebug
```
The compiled debug APK is generated at:
`app/build/outputs/apk/debug/app-debug.apk`

## First-Time Android Setup
1. Install `app-debug.apk` on your Android phone (API 26+).
2. Open **FloatHeads** and grant **Display over other apps** (and **Notifications** on Android 13+).
3. Tap **Start Floating Bubble** (or tap any shortcut row to pop it out immediately).
4. Drag the bubble to either screen edge, tap to expand/switch mini apps, or drag down to `×` to dismiss.
