# Changelog

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [1.0.10] - 2026-12-24

### Added

* The build now verifies the checksums of Gradle and all dependencies.

### Changed

* Tapping the Quick Settings tile when the settings are already applied now just opens the app. Before, it applied them again.
* If the phone is locked, tapping the tile to apply the settings asks you to unlock it first.
* The app now borrows only the three shell permissions it needs while applying the settings, instead of all of them.
* Reworded the app's text in English and Korean to make it clearer.

## [1.0.9] - 2026-12-14

This was the first version released on GitHub.

### Added

* The About screen now shows the copyright notice and a link to the source code.

## 1.0.8 - 2026-12-12

### Added

* The **About & licences** screen, with credits and the full licence texts.

## 1.0.7 - 2026-12-12

### Changed

* Times now follow the phone's language and time format.
* The app now says more clearly whether KT's own settings on the phone mean that you still need it.

## 1.0.6 - 2026-12-12

### Added

* A status line at the top of the screen that shows whether VoLTE is ready and what to do if it isn't.
* A step-by-step setup checklist.
* A Quick Settings tile.
* A Korean translation.
* A check after each reboot for whether KT's own settings already support VoLTE. The app tells you if you no longer need it.
* A button for sharing the diagnostic log.

### Changed

* Notifications are now split into two channels: *Needs your action* and a silent *Status* channel.

## 1.0.5 - 2026-12-12

### Added

* The settings can now be applied on a Wi-Fi network that isn't trusted. Tap **Allow** when Android asks, or use the **Apply on this Wi-Fi** button in the notification.

## 1.0.4 - 2026-12-11

### Changed

* The application ID is now `net.suhock.ktvolte`. Android treats this as a new app, so it has to be paired and set up again.

### Fixed

* After a reboot on an untrusted Wi-Fi network, the settings are now restored soon after you connect to a trusted one. Before, this could take up to an hour, and the app gave up after about a day.
* The launcher icon was too small and off-centre.

## 1.0.3 - 2026-12-11

### Fixed

* A crash that could happen just after the settings were applied and leave wireless debugging on.

## 1.0.2 - 2026-12-11

### Fixed

* Setup failed on Android 17 because the app thought that Developer options were off even when they were on.

## 1.0.1 - 2026-12-11

### Fixed

* A crash when pairing with only the six-digit code.

## 1.0.0 - 2026-12-11

### Added

* First version. Applies the KT VoLTE settings and restores them after every reboot.

[1.0.10]: https://github.com/suhock/ktvolte/compare/v1.0.9...v1.0.10
[1.0.9]: https://github.com/suhock/ktvolte/releases/tag/v1.0.9
