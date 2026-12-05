# MediNest

## Setup (every contributor, once after cloning)
```bash
git config core.hooksPath .githooks
```
See [CONTRIBUTING.md](CONTRIBUTING.md) for rules.

## MediNest Professional
Offline-first Android clinical records app (Kotlin, Jetpack Compose, Room, Hilt).
*Smarter Patient Records. Better Clinical Insights.*

- Architecture, design system, database and security plans: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
- Build: open in Android Studio (JDK 17), or `./gradlew assembleDebug testDebugUnitTest`
- CI: every PR runs the Android build, unit tests and lint; the debug APK is attached to the run.
