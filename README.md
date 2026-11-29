# Meteor Slicer — Build & Setup Guide

Auto-slices meteors in the Slice app mini-game. Skips skulls. No root needed.

---

## Requirements
- Android Studio Hedgehog (2023.1.1) or newer
- Android SDK 36 (Android 16) installed
- Android phone with Android 11+ (non-root)
- USB cable (for sideloading the APK)

---

## Build Steps

1. **Open project in Android Studio**
   - File → Open → select the `meteor-slicer` folder

2. **Sync Gradle**
   - Click "Sync Now" if prompted
   - Wait for dependencies to download

3. **Build APK**
   - Build → Build Bundle(s) / APK(s) → Build APK(s)
   - APK will be at: `app/build/outputs/apk/debug/app-debug.apk`

4. **Install on phone**
   - Enable Developer Options: Settings → About Phone → tap Build Number 7 times
   - Enable USB Debugging: Settings → Developer Options → USB Debugging
   - Connect phone via USB
   - Run from Android Studio, OR: `adb install app/build/outputs/apk/debug/app-debug.apk`

---

## Setup on Phone (3 steps)

### Step 1 — Enable Accessibility Service
1. Open "Meteor Slicer" app
2. Tap "Open Accessibility Settings"
3. Find "Meteor Slicer" in the list → tap it → toggle ON
4. Accept the permission dialog
5. Go back to Meteor Slicer app — button should now be enabled

### Step 2 — Grant Screen Capture
1. Tap "START SLICER"
2. Android shows a system dialog: "Meteor Slicer will capture your screen" → tap "Start Now"

### Step 3 — Play
1. Switch to the Slice app
2. Open the meteor mini-game
3. The slicer runs automatically in the background
4. Meteors get sliced. Skulls are skipped.

To stop: open Meteor Slicer app → tap "STOP SLICER"

---

## How Detection Works

**Meteor head** — bright white/yellow glowing core (R>200, G>185, B>175).
Meteors in this game have a very bright near-white center — the highest luminance
objects on screen during gameplay.

**Skull** — dark center (all channels <70) surrounded by orange fire ring (R>170, G>70, B<90).
Two-step check: find the fire glow, then verify a dark core within 10px.

Captures screen at 540×1203 (half resolution) at 30fps for speed.
Scales detected positions back to 1080×2406 for gesture coordinates.

---

## Tuning (if detection is off)

Edit `MeteorDetector.java`:

- `METEOR_R_MIN / METEOR_G_MIN / METEOR_B_MIN` — lower these if meteors are missed
- `SKULL_FIRE_R_MIN` - raise if skulls are being sliced accidentally
- `CAPTURE_INTERVAL_MS` - lower for faster reaction (more CPU usage)
- `SWIPE_LENGTH_PX` in `SlicerAccessibilityService.java` - longer swipe = wider slice

---

## Package Name

The accessibility service config targets `com.slicepay.app`.
If the Slice app has a different package name on your device, update:
`app/src/main/res/xml/accessibility_service_config.xml` → `android:packageNames`

To find the real package name:
```
adb shell pm list packages | grep slice
```
