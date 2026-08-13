# ReFra
> An Android Gallery app built with Jetpack Compose.
> 
> The goal of this project is to create and bring the Gallery app everyone wants, with the features everyone needs. FOSS

![Downloads](https://img.shields.io/github/downloads/IacobIonut01/Gallery/total?color=%23247EE0&label=Downloads)
[![CI](https://github.com/IacobIonut01/Gallery/actions/workflows/nightly.yml/badge.svg?branch=main)](https://github.com/IacobIonut01/Gallery/actions/workflows/nightly.yml)
![License](https://img.shields.io/github/license/IacobIonut01/Gallery?color=%23247EE0)
[![Crowdin](https://badges.crowdin.net/gallery-compose/localized.svg)](https://crowdin.com/project/gallery-compose)
![GitHub Repo stars](https://img.shields.io/github/stars/IacobIonut01/Gallery?color=%23247EE0)

![](./screenshots/preview.png)
[![Crowdin](./screenshots/items/support_banner.png)](https://crowdin.com/project/gallery-compose)
[![Community](./screenshots/items/community_banner.png)](https://t.me/GalleryCompose)

## Download
[<img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png"
    alt="Get it on F-Droid"
    height="80">](https://f-droid.org/packages/com.dot.gallery)
[<img 
    alt='Get it on Google Play'
    src='https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png'
    height="80" />](https://play.google.com/store/apps/details?id=com.dot.gallery.gplay&pcampaignid=pcampaignidMKT-Other-global-all-co-prtnr-py-PartBadge-Mar2515-1)
[<img 
    alt='Get it on GitHub'
    src='./screenshots/items/get-it-on-github.png'
    height="80" />](https://github.com/IacobIonut01/Gallery/releases/latest)

## Support
- Translate the project using the link from above
- Donations:
    - Use the links on the right side of the repo (Sponsor me)
    - More options available in-app (Settings -> Donate)
## Frequent Questions
- Why 'ReFra'?
    - Refra is a short form of 'refraction', which is the bending of light when it passes through different mediums. This app aims to refract our perception of media files, making them more accessible and easier to manage.
- What is the `offline` variant?
    - The `offline` variant is a version of the app with all online features removed — maps, cloud provider support (Immich, ownCloud, etc.), and any functionality that requires an internet connection, even on a local network. This is useful for users who want a fully self-contained gallery with no network permissions.
- Why Google Play version is 'Paid'?
    - It's just another way to support the project while getting back automatic updates via Google Play
- Why Android 11 is the minimum version required?
    - Some Media features and APIs require Android 11 as a minimum version [Trash feature, most APIs used in the app]
- Will you support lower android versions?
    - While this is not a priority right now, I do have in mind to include support for lower Android versions at a cost of reduced features. If anyone volntueers to do so before me can request a pull request.
- Can I verify the downloaded APK file?
    - Checksums of APKs are provided in the release notes. The signing certificate fingerprint is listed below:
      - SHA-256: `78:46:05:DD:50:75:BE:05:82:78:A5:42:5C:BD:E5:21:31:62:CB:B4:59:1B:44:28:F4:4E:75:E0:8C:C6:43:8A`
      - SHA-1: `AD:93:69:27:F2:3B:33:99:FC:C0:B2:8A:25:44:C8:1C:AA:42:B0:9A`
      - MD5: `73:FC:3C:60:14:D3:69:6D:1B:DA:34:F1:BF:5A:33:3C`
- Will you add [X] feature?
    - Please open a new feature request under 'Issues' tab and if the feature will be considered useful and possible can be added.
- Can you remove permission [X]?
    - Several permissions (e.g. Internet connectivity, location) are for showing a map preview of your current photo location data. If you do not need this feature, you can download an `offline` release from the [Releases page](https://github.com/IacobIonut01/ReFra/releases).

<!-- BEGIN REFRa DEPTH PHOTO FORK NOTES -->
## Depth Photo Fork Notes

This fork keeps the upstream ReFra gallery experience and adds an experimental,
on-device **3D Photo** feature for still images. It generates a relative depth
map, caches a layered depth package, and renders bounded motion parallax in the
media viewer. The AI Model Manager also exposes the 3D Photo Depth model with
its source, license metadata, file size, SHA-256 verification status, and
delete/install controls.

### Use

1. Open a still image in the media viewer and tap the cube-shaped **3D Photo** action.
2. Wait for the local depth package to be generated, or open a previously cached package.
3. Tilt the device or drag the image to view the parallax. Long-press to recenter motion.
4. Manage the model from **Settings > AI Model Manager > 3D Photo Depth**.
5. After a 3D photo has been generated, its thumbnail shows a 3D icon in the grid. Opening it
   again loads the validated cached package immediately.

### Technology

- ONNX Runtime with the verified Depth Anything V2 Small ONNX artifact
- Google Filament for the layered, sensor- and touch-controlled renderer
- Hash-validated, versioned on-device layered-depth cache packages

### Project Scope

This repository is a personal experimental and publishing project. Pull requests
and issue reports are not accepted. If you would like to use or modify this
code, please freely **fork** it and continue independently.
<!-- END REFRa DEPTH PHOTO FORK NOTES -->
