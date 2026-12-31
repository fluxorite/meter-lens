# ⚡ Meter Lens

An Android app that reads electricity meter values from a photo using on-device OCR and estimates your bill.

![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B-green)
![Language](https://img.shields.io/badge/Language-Kotlin-purple)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose-blue)
![Version](https://img.shields.io/badge/Version-1.0-orange)
[![License](https://img.shields.io/badge/License-MIT-yellow)](LICENSE)

## ✨ Features

- 📷 **Camera capture**: Supports portrait and landscape angles with a framing guide box and accept/discard controls
- 🔍 **On-device OCR**: Detects reading, serial number, and year with ML Kit
- 🏷️ **Smart chips**: Tap a detected value to fill the right field
- 🧾 **Meter proof**: Serial number and year are saved with every reading
- 🔒 **Locked bills**: Past bills do not change when the rate changes
- 🗂️ **Offline history**: Local JSON storage; delete single entries or clear all
- 🖼️ **Large photo support**: Scaled preview with OCR run on the full image and orientation handled via `ExifInterface`

## 🧮 Bill Calculation

Units = Current Reading - Previous Reading
Bill  = (Units × Price per Unit) + Fixed Charge

## 📱 How to Use

1. Tap **Camera** or **Gallery** and select a meter photo.
2. Verify the detected reading, serial number, and year.
3. Enter the price per unit and an optional fixed charge.
4. Tap **Save Reading**.

## 🛠️ Tech Stack

- **Package / App ID:** `in.meterlens.app`
- **Language & UI:** Kotlin, Jetpack Compose, Material 3
- **OCR:** ML Kit Text Recognition (on-device)
- **Image Metadata:** AndroidX ExifInterface (orientation/rotation)
- **SDK:** Min SDK 24, Target SDK 36, Compile SDK 36 (Build-Tools 36.0.0)
- **Version:** 1.0 (`versionCode = 1`)

## 🏗️ Building from Source

- **Environment:** Recent Android Studio with JDK 17/21.
- **Testing scope:** Verified on newer Android builds; local SDK/Gradle mismatches may require build adjustments.

## ⚠️ Notes

- Camera runtime permission is required; ML Kit / Play Services may require network access for initial model availability.
- Always verify OCR results before saving; glare or lighting can cause partial detection or manual entry.
- Reading history is shared, so use it for one meter at a time.
- The estimated bill may differ from your official electricity bill.

## 👨‍💻 Developer

**HANSRAJ**

## 📄 License

This project is licensed under the [MIT License](LICENSE).
