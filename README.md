# ⚡ Meter Lens

An Android app that reads electricity meter values from photos using on-device OCR and calculates your bill.

![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B-green)
![Language](https://img.shields.io/badge/Language-Kotlin-purple)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose-blue)
![Version](https://img.shields.io/badge/Version-1.0-orange)
[![License](https://img.shields.io/badge/License-MIT-yellow)](LICENSE)

## ✨ Features

- 📷 **Camera & Gallery**: Capture photos in portrait or landscape using your device camera (with accept/discard review controls), or pick an image from your gallery
- 🔍 **On-device OCR**: Automatically detects meter readings, serial numbers, and meter years using ML Kit
- 🏷️ **Smart chips**: Tap any detected number to quickly fill **Reading**, **Serial No**, or **Meter Year**
- 🧾 **Meter proof**: Saves Meter Serial No and Meter Year alongside every reading
- 🔒 **Locked bills**: Previously saved bills remain unchanged even if you update the rate later
- 🗂️ **Unlimited offline history**: Saves all your meter readings locally on your device
- 🗑️ **Manage history**: Delete individual entries or clear all history anytime with confirmation
- 🖼️ **Photo handling**: Automatically fixes photo orientation, shows a clean preview, and cleans up temporary camera files
- 🎨 **Material You**: Adapts to your phone's Dynamic Color theme (Android 12+) with automatic Light/Dark mode
- 🛑 **Quick Exit**: Saves your current inputs and closes the app without leaving it running in the background

## 🧮 Bill Calculation

```text
Units = Current Reading - Previous Reading
Bill  = (Units × Price per Unit) + Fixed Charge
```

*(The first reading or a reset meter starts at `0 units`.)*

## 📱 How to Use

1. Tap **Camera** to take a photo or **Gallery** to pick an existing image (or type the reading manually).
2. Verify the detected **Reading**, **Meter Serial No**, and **Meter Year** (or tap the detected chips to fill them).
3. Enter your **Price/Unit (₹)** and an optional **Fixed Charge (₹)**.
4. Tap **Save Reading** to calculate units and save the entry to history.

## 🛠️ Tech Stack

- **Package / App ID:** `in.meterlens.app`
- **Language & UI:** Kotlin, Jetpack Compose, Material 3 (Material You)
- **OCR:** ML Kit Text Recognition (on-device)
- **Image Metadata:** AndroidX ExifInterface (orientation/rotation)
- **Storage:** On-device offline storage
- **SDK:** Min SDK 24, Target SDK 36, Compile SDK 36 (Build-Tools 36.0.0)
- **Version:** `1.0` (`versionCode = 1`)

## 🏗️ Building from Source

- **Environment:** Android Studio or Gradle with **JDK 21**.
- **Release Builds:** ProGuard/R8 minification enabled via `app/proguard-rules.pro`.
- **Testing scope:** Verified on Android 12+ devices; local SDK or Gradle setups may require adjustments.

## ⚠️ Notes

- **Local Processing:** Text recognition, bill calculations, and reading history are handled locally on your device.
- **Camera Permission:** Camera permission is only needed once when you open the camera for the first time (or you can pick existing photos from your gallery instead).
- **OCR Accuracy:** Lighting, glare, or display contrast can affect text recognition, so review the detected reading before saving—you can tap any of the detected chips below the photo or edit it manually.
- **Continuous Tracking:** Each new reading calculates consumed units from the previous entry in your history, so track one meter at a time for accurate unit counts.
- **Bill Calculation:** Totals are calculated strictly from the reading, Price/Unit, and Fixed Charge you enter—verify your entered values if any bill amount looks off.

## 👨‍💻 Developer

**HANSRAJ**

## 📄 License

This project is licensed under the [MIT License](LICENSE).