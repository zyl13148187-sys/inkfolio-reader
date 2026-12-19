<div align="center">

# InkFolio Reader (墨卷阅读)

**Native Android Offline Dual-Engine Comic & E-Book Reader**

[简体中文](README.md) | English

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-1F4D3F?style=flat-square)](https://github.com/zyl13148187-sys/inkfolio-reader/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose%20%2B%20M3-9A431D?style=flat-square)](#tech-stack)
[![Release](https://img.shields.io/github/v/release/zyl13148187-sys/inkfolio-reader?style=flat-square&color=1F4D3F)](https://github.com/zyl13148187-sys/inkfolio-reader/releases)

</div>

---

## Overview

**InkFolio Reader** is a 100% offline, native Android reader built with Kotlin, Jetpack Compose, and Material 3. Designed for heavy local comic and e-book collectors, it pairs a calm *"Quiet Paper & Pine Ink"* visual aesthetic with a fast dual-core reading engine and automatic multi-volume series organization.

## Key Features

1. **All-Format Dual-Core Reading Engine**
   - **Comic & Fixed-Layout Core**: Supports `CBZ`, `ZIP` (UTF-8 & GBK CJK filenames), `CBR`, `RAR`, `CB7`, `7Z`, `CBT`, `TAR`, **local image folders**, **image-heavy comic EPUB auto-routing**, and `PDF` with zero-temp-file streaming page decoding.
   - **Native 120Hz E-Book Core**: Powered by Android `StaticLayout` + Compose `HorizontalPager` for instant pagination, supporting `EPUB` (EPUB2/EPUB3 embedded images & nested TOC), `MOBI`, `AZW3 (KF8)`, `PRC`, `FB2`, `TXT` (auto charset detection for UTF-8/GBK/GB18030/Big5/UTF-16 + smart chapter splitting), `HTML`, and `Markdown`.
2. **Quiet Paper & Ink UI Craft (Refined in v1.2.0)**
   - **WCAG AA Calibrated Themes**: Warm Xuan Paper, Deep Pine Night, High-Contrast E-Ink, and Material You Dynamic Color.
   - **Procedural Thread-Bound Book Covers**: Coverless TXT/EPUB files automatically render authentic cloth/paper covers via Compose `Canvas`—complete with 4-hole side stitching and traditional vertical serif title slips.
   - **Optically Aligned Slipcase Stacks**: Multi-volume series folders and single books share identical grid baselines; unread titles stay clutter-free, active books show a subtle edge progress line, and completed works display a restrained cinnabar seal.
   - **Adaptive Floating Reader HUD**: Theme-harmonized floating top pill and bottom control dock with live chapter/page locator bubble and quick-glance state sublabels.
3. **Smart Local Scanning & Auto Series Grouping**
   - Automatically classifies comics vs. e-books by image-to-text ratio while filtering out system caches; supports quick folder scans and permission-free SAF multi-file import.
   - 3-tier series merging (`ComicInfo.xml` / EPUB series metadata → dedicated parent folder awareness → denoised regex clustering + natural sort) with manual merge, rename, local/online cover replacement, detach, and dissolve actions.
4. **In-Reader 3-Tab Drawer & Seamless Cross-Volume Reading**
   - Switch between sibling volumes, chapter TOC / comic page thumbnail grids, and bookmarks directly inside the reader, with automatic seamless transition to the next volume upon finishing the last page.

## Download & Install

Grab the latest `InkFolio-Reader-v*.apk` from [GitHub Releases](https://github.com/zyl13148187-sys/inkfolio-reader/releases) and install on Android 8.0+. Upgrading over an older version preserves your existing library index and reading progress.

## Tech Stack

- **UI & Architecture**: Kotlin, Jetpack Compose, Material 3, Coil
- **Persistence**: Room SQLite, DataStore Preferences
- **Archive & Document Parsers**: Apache Commons Compress, XZ, JunRAR, juniversalchardet, Jsoup

## Build from Source

Requires JDK 17, Android SDK (API 34), and Gradle 8.7+:

```bash
gradle testDebugUnitTest assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
