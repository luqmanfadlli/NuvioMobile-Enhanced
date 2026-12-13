<div align="center">

<img src="composeApp/src/commonMain/composeResources/drawable/app_icon_original.png" alt="Nuvio Eren" width="128" height="128" />

# Nuvio Eren

**A personal fork of Nuvio Mobile Enhanced, with its own look, features and identity.**

[![Download](https://img.shields.io/badge/Download-Android%20APK-3DDC84?style=for-the-badge&logo=android&logoColor=white)](../../releases)
[![Platform](https://img.shields.io/badge/Platform-Android-1E88E5?style=for-the-badge)](#download-android)
[![Based on](https://img.shields.io/badge/Based%20on-Nuvio%20Mobile%20Enhanced-8E44AD?style=for-the-badge)](https://github.com/luqmanfadlli/NuvioMobile-Enhanced)

[Download](#download-android) ·
[Features](#features) ·
[Install guide](#install-on-your-phone) ·
[Updates](#updates) ·
[Credits](#credits)

</div>

> **Unofficial.** Nuvio Eren is not affiliated with or supported by the Nuvio team or by the Nuvio Enhanced maintainer. Report problems you find here to this repository.

---

## Download (Android)

1. Open the **[Releases](../../releases)** page of this repository.
2. Under the newest release, open **Assets** and tap the `.apk` file to download it.
3. Install it (see the steps below).

You do not need to build anything yourself.

### Install on your phone

1. Open the downloaded `.apk` from your notifications or your **Downloads** folder.
2. If Android asks, allow your browser or file manager to **install unknown apps**. This is a one-time permission in the prompt or in **Settings -> Apps -> Special access -> Install unknown apps**.
3. Tap **Install**, then **Open**.

The app installs as **Nuvio Eren** (`com.nuvioeren.app`). It has its own package name, so it can sit next to the original Nuvio apps on the same phone.

> **Updating:** if Android says the app cannot be installed over the old one, uninstall the old Nuvio Eren first and install the new file. This happens when two builds were signed with different keys.

---

## Features

Nuvio Eren includes everything from Nuvio Mobile Enhanced, plus what is listed under **Only in Nuvio Eren**.

### Only in Nuvio Eren

| Feature | Where to find it |
|---|---|
| **Custom interface font.** Add your own `.ttf` or `.otf` font (up to 10 MB). The whole app uses it, including the navigation bar. **Remove font** brings back the original one. | Settings -> Appearance -> Custom font |
| **Own identity.** Separate name, package id and project, so it never clashes with other Nuvio apps. | - |

More features are on the way.

### From Nuvio Mobile Enhanced

- Addons, catalogs and a library with artwork, ratings and your place saved on every screen
- Player with subtitles, subtitle auto-sync and audio sync
- Profiles with PIN lock, watch progress and release calendar
- Trakt, Simkl, MDBList and AniList integration
- Downloads, trailers and watch parties
- Live TV, media servers and many themes and colour options

Some of these need your own accounts or API keys.

---

## Updates

Nuvio Eren follows Nuvio Mobile Enhanced. New upstream versions are merged automatically with the **Merge upstream Nuvio Enhanced** workflow in the **Actions** tab, then a new APK is published to **Releases**.

The upstream version this project is on is written in [`UPSTREAM_VERSION`](UPSTREAM_VERSION).

---

## For developers

Everything is built on GitHub, no local setup needed.

| Workflow | What it does |
|---|---|
| **Build Android** | Builds the app and uploads the APK as an artifact |
| **Publish Android release** | Turns the latest successful build into a release others can download |
| **Merge upstream Nuvio Enhanced** | Merges a new upstream version into this project |

The Android build reads its settings from the `LOCAL_PROPERTIES_BASE64` secret (your `local.properties`, base64 encoded). A signed release build also needs `RELEASE_KEYSTORE_BASE64`.

---

## Credits

- [Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile): the original project
- [Nuvio Mobile Enhanced](https://github.com/luqmanfadlli/NuvioMobile-Enhanced) by luqmanfadlli: the base of this fork

See [LICENSE](LICENSE) for the license of the original code.
