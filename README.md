<div align="center">

# ScreenshotEdit

A screenshot editor and Vector module for LineageOS 24, built on AviumUI's ScreenshotEdit.

[Features](#features) · [Installation](#installation) · [Build](#build) · [Credits](#credits)

</div>

---

Take another screenshot while the previous preview is still on screen. ScreenshotEdit dismisses the old preview before capture, then shows the new screenshot with its usual actions. Tap the thumbnail or **Edit** to open the editor.

## Features

- **Quick successive screenshots** — the previous thumbnail and action buttons stay out of the next image.
- **Built-in editor** — crop, draw, highlight, add text, use mosaic or erase marks, and undo or redo edits.
- **Save and share** — save changes to a writable screenshot or share the edited PNG. Read-only images and images chosen with the photo picker are saved as copies in `Pictures/Screenshots`.
- **System integration** — open the editor from the screenshot thumbnail or **Edit** button. **Capture more** opens the system's scrolling screenshot editor.

## Requirements

- LineageOS 24 on Android 17
- Root and [JingMatrix Vector 2.2](https://github.com/JingMatrix/Vector/releases/tag/v2.2)

The integration was tested on a **Realme GT Neo6** running `24.0-20261124-UNOFFICIAL-bale` with Vector 2.2. SystemUI implementations can differ across builds.

## Installation

1. Install the APK from the project's release assets.
2. Open Vector, enable **ScreenshotEdit**, and select **System UI** in its scope.
3. Reboot, then take a screenshot and tap its thumbnail or **Edit**.

For screenshots in another Android profile, install or enable the app in that profile too. To disable the integration, turn off the module in Vector and reboot.

You can also open ScreenshotEdit from the app drawer and choose an image using the system photo picker.

## Saving and recovery

**Done** replaces a writable SystemUI screenshot. If write access is unavailable, the editor saves a copy and leaves the original in place.

If Android closes the app during an in-place save, reopen that screenshot from SystemUI to restore its original bytes. Opening the app from the launcher instead exports pending backups to `Pictures/Screenshots`.

## Build

Use JDK 17, Android SDK Platform 37.0 and Build Tools 36.0.0. Set `ANDROID_HOME` to your SDK directory.

```sh
sdkmanager 'platforms;android-37.0' 'build-tools;36.0.0'
./gradlew :app:assembleDebug
```

The signed debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Run the storage tests on a connected device or emulator with `./gradlew :app:connectedDebugAndroidTest`.

## Troubleshooting

Vector logs hook installation under `ScreenshotEdit`. If an integration point is unavailable, the log records the failure. When reporting an issue, include the device model, LineageOS build, Vector version and relevant log lines.

## Credits

ScreenshotEdit's editor is based on [AviumUI ScreenshotEdit](https://github.com/AviumUI/android_packages_apps_ScreenshotEdit/tree/a4090dd4e3b5105f15eceecef358f73673bbec9a). The project retains the [Apache 2.0 license](LICENSE).
