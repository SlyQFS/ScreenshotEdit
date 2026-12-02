# ScreenshotEdit 1.0.1 for LineageOS 24

Take screenshots back to back without capturing the previous thumbnail or its action buttons. Each new screenshot gets its own preview, and tapping the thumbnail or **Edit** opens the built-in editor.

## What you can do

- Crop screenshots, draw with a pen or highlighter, add text, or cover details with mosaic. Undo and redo edits as you go.
- Tap **Done** to update the original screenshot when Android grants write access. For read-only screenshots and images opened from the photo picker, the editor saves a PNG copy in `Pictures/Screenshots`.
- Share the edited PNG through Android’s share sheet. **Capture more** still opens the system’s scrolling screenshot editor.

## Install

1. Download and install `ScreenshotEdit-1.0.1.apk` from the release assets.
2. In JingMatrix Vector 2.2, enable **ScreenshotEdit** and select **System UI** in its scope. [Vector 2.2 release](https://github.com/JingMatrix/Vector/releases/tag/v2.2)
3. Reboot. Take two screenshots in quick succession, then tap **Edit** on the latest preview.

The APK uses a new release signing key. If you installed the earlier debug build, uninstall it before installing this version.

## Tested on

| Device | LineageOS build | Vector |
| --- | --- | --- |
| Realme GT Neo6 | `24.0-20261124-UNOFFICIAL-bale` (Android 17) | 2.2 |

On-device checks covered a three-shot burst, both ways to open the editor, saving edits in place, and opening **Capture more**.

## Credits

The editor is based on AviumUI’s ScreenshotEdit and retains its Apache 2.0 license. [AviumUI ScreenshotEdit source](https://github.com/AviumUI/android_packages_apps_ScreenshotEdit/tree/a4090dd4e3b5105f15eceecef358f73673bbec9a)
