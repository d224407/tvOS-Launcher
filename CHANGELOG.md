# Changelog

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [Unreleased]

### Added

- GitHub Actions workflow that builds the debug APK.
- Signed release builds with R8, published as GitHub releases from version tags.
- Renamed the app to TV Home with application ID `app.tvhome`; updates come from this repository.

### Changed

- Moved the sources to the standard `app` module layout.
- Declared dependency versions in `gradle/libs.versions.toml`.
- Shortened the README.
- Upgraded to AGP 9.5.3, Gradle 9.9.4, Kotlin 2.5.0, Compose BOM 2026.12.00 and compile SDK 37.2.
- Split large Kotlin files by topic.
- Removed some explanatory notes from Settings.
- Raised the minimum Android version to 7.0 (API 24), required by Compose.
- Grouped the sources into packages by feature.

### Fixed

- Build errors from deprecated case conversion calls and broken `R` references.
- Build failure caused by `dispatchKeyEvent` not overriding the base method.

### Removed

- Outdated documentation, screenshots, Windows installer, build scripts and unused resources.
