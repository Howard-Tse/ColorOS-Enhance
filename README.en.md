# ColorOS++

[简体中文](README.md) · [Stable 1.34.2](https://github.com/Howard-Tse/ColorOS-Enhance/releases/tag/96-1.34.2) · [Preview 1.34.6](https://github.com/Howard-Tse/ColorOS-Enhance/releases/tag/100-1.34.6) · [Report an issue](https://github.com/Howard-Tse/ColorOS-Enhance/issues)

An LSPosed module by [Howard](https://github.com/Howard-Tse) for **ColorOS 16 (Android 16)** and **ColorOS 17 (Android 17)**. Customize the status bar, Fluid Cloud, Control Center, home screen and navigation gestures. Availability varies by device, system component version and theme.

## Choose a build

- **Stable 1.34.2** is listed as **ColorOS 增强**. It uses the same package ID as ColorOS++. The stable app is in Chinese.
- **Preview 1.34.6** adds English, notification folders, independent landscape layouts and custom tile icons. The preview APK is available from the [source repository](https://github.com/Howard-Tse/ColorOS-Enhance/releases/tag/100-1.34.6). Use the preview update channel in the app to receive preview notifications.

## Install or update

1. Download the APK for your channel. Use an LSPosed build that supports **libxposed API 102**. Older API-only frameworks cannot load this module.
2. Install over your current public build to keep your settings. If you still use the old package ID, complete [migration with 1.34.5](https://github.com/Howard-Tse/ColorOS-Enhance/blob/99-1.34.5/docs/MIGRATION.md) before upgrading. Version 1.34.6 no longer includes the migration tool.
3. Enable the module in LSPosed, select the scopes needed for the features you want and reboot. On stable 1.34.2, open the app once before rebooting. Preview 1.34.6 skips this step.
4. Open the standalone app or its page under **Settings → System & updates**. Enable features individually. If a change requires a process restart or a reboot, follow the instructions on that page.

**Language in the preview** follows the phone’s primary language. If it is Chinese, the module uses Simplified Chinese. Otherwise it uses English. Choose **More → Language** (管理 → 语言) to save a preference or return to **System default**. This affects the module’s own pages, including those inside Settings. Reopen a page if it still shows the previous language.

## Features in stable and preview builds

| Area | What you can change |
| --- | --- |
| Status bar | Reorder or hide icons, customize the clock, carrier name and network speed, and adjust battery percentages. Import icons and choose network and battery styles, including stacked dual-SIM signals. |
| Fluid Cloud | Convert selected notifications into capsules, filter by app and channel, customize grouped cards and paging, and adjust scrolling and automatic hiding. Lock-screen content respects system privacy controls. |
| Media | Customize the live audio visualizer, frequency bands and beat response. Some audio effects and output devices limit access to playback data. |
| Control Center | Scroll through tiles vertically and adjust panel background zoom. |
| Navigation | Customize the gesture bar, app transitions, back indicator, screen search and per-app bottom spacing. |
| Always-on display | Adjust brightness and accidental-touch protection on supported panoramic AOD builds. |
| System tools | Choose an APK installer, configure automatic SIM PIN entry separately for each slot, back up settings and review diagnostics. SIM PINs are excluded from backups. |

## Preview features

### Notification folders and Fluid Cloud

Open **Notification folders** to organize notifications by app, cloned app, channel, text or notification properties. Rules run in order. Choose a list at the bottom or a left sidebar. Tap the indicator or drag to select a folder. Rename folders, choose icons and decide which empty folders stay on the sidebar. Custom folders work independently of Fluid Cloud.

The preview can also keep capsules on the lock screen or AOD and convert selected system notifications on supported firmware. **Fluid Cloud card tint** changes the extra tint on cards in the notification center. Set it to 0% to remove the tint or 100% to keep the system color. This option is currently limited to the primary user on PLG110 running Android 17.

### Control Center

- Under **Tiles & media**, enable free editing to move and resize tiles, group switches and change the orientation of the brightness and volume sliders. Choose a 2×2 or 4×2 media card on supported systems.
- In landscape, mirror portrait, use a separate two-panel layout or keep the system layout. The first independent layout starts as a copy of portrait. Hide tiles for one layout without removing them from the shared system list. Open Control Center once before backing up both layouts.
- Choose iOS 27-style tile icons and animations, or import images by tile state and size. Open Control Center again to refresh the tile list.
- Under **Appearance**, customize the pull-down background and preserve third-party themes in dark mode. Control Center Liquid Glass requires Control Center enhancements and free editing. It supports portrait and dual-panel landscape on compatible ColorOS 17 devices.

### Home screen and gestures

Customize the Dock, folder backgrounds, search bar and page indicators. Desktop glass targets portrait mode on ColorOS 17 with System Launcher 17.6.3 or 17.6.4. Support for 17.6.4 still needs device verification. **Glass effects for the Dock, home screen and Control Center are experimental** and may increase power use or reduce frame rates. Turn them off individually if needed.

You can also limit the height of the back gesture’s activation area and preview it on both edges. The optional ADB installation prompt setting is off by default. Enable it only for trusted debugging hosts. Ordinary APK installations still require confirmation.

## Scopes and troubleshooting

- **System UI** handles notifications, Control Center and the status bar. **System Launcher** handles the home screen and Dock. Select **Settings** for the embedded pages. Some navigation transitions also require **System Framework** and **System Launcher**.
- Reboot after updating the module or changing framework-level features. Restarting System UI alone will not reload the framework.
- Check **Status** for the configuration service, scope access and runtime reports. An enabled setting does not guarantee that the corresponding system feature has run.
- Before sharing a backup or diagnostic report, check for private app names, folder rules, images and other personal details. Never include a SIM PIN. When [reporting a problem](https://github.com/Howard-Tse/ColorOS-Enhance/issues), include your device model, full firmware version, module version and steps to reproduce it.

## Build from source

Use JDK 21, Android SDK 37 and Build Tools 37.0.0 with the checked-in Gradle Wrapper. On Windows, configure the JDK and Android SDK and run `.\scripts\build.ps1` from the repository root. It tries the offline dependency cache first and runs tests, lint and a debug build. Private release signing material is not included.

## Project documents

- [Change log](CHANGELOG.md) with Chinese followed by English for each new entry starting at 1.34.6
- [Notification conversion and folders](docs/NOTIFICATION_CLOUD.md) and [privacy information](docs/PRIVACY.md) in Chinese
- [MIT license](LICENSE) for original code and [third-party notices](THIRD_PARTY_NOTICES.md) for external components and resources
