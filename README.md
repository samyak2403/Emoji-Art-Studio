# Photo from Emoji

![Emoji Art Studio banner](fastlane/metadata/android/en-US/images/featureGraphic.png)

Android app that turns photos into emoji and multicolor heart mosaics, processed on the device.

## What it does

- **Two mosaic modes**: **Emojis** (matched emoji tiles) and **Multicolor** (tinted heart shapes).
- **Face auto-framing**: uses Android's built-in `android.media.FaceDetector` (offline FOSS) to frame upright frontal faces (hair, face, and neck), with manual crop, rotate, and scale controls.
- **Interactive viewer**: magnifying loupe to inspect individual tiles and a compare view against the original photo.
- **High-res export**: saves PNGs up to 7680 px (40 MP cap) to `Pictures/PhotoFromEmoji` and shares via `FileProvider`.
- **On-device processing**: no backend or image uploads.

## Requirements

- Android Studio (with JDK 11+)
- Android SDK `compileSdk` / `targetSdk` 37, `minSdk` 24

## Build & test

Clone the repo and run Gradle from the project root:

```bash
git clone https://github.com/samyak2403/Emoji-Art-Studio.git
cd Emoji-Art-Studio
./gradlew assembleDebug
./gradlew test
```

On Windows PowerShell, use `.\gradlew.bat` instead of `./gradlew`.

## Project structure

```text
app/src/main/java/com/samyak/emojiartstudio/
  engine/       Color space math, emoji atlas, matcher, heart & mosaic renderers
  model/        UI state, mosaic modes, results, particle/banner models
  ui/
    components/ Banner hero, icons, loupe, canvas viewer, processing overlay
    screen/     Home, auto face crop, and mosaic screens
    state/      MosaicViewModel
    theme/      Colors, typography, Material 3 theme
  util/         Face detection, image loading, haptics, export, crop helper
```

## Stack

- Kotlin 2.2.10, Jetpack Compose (BOM `2026.02.01`), Material 3
- AGP 9.5.3, Gradle Kotlin DSL
- Built-in `android.media.FaceDetector` (zero proprietary ML dependencies)
- JEmoji `1.7.6`
- uCrop `2.2.11` (via JitPack)
