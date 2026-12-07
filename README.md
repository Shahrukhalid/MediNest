<div align="center">

# MediNest Professional

**Smarter. Kinder. More Caring.**

Offline-first clinical records for small clinics, with on-device AI.

[![Android CI](https://github.com/nexonic-technologies/MediNest/actions/workflows/android-build.yml/badge.svg)](https://github.com/nexonic-technologies/MediNest/actions/workflows/android-build.yml)
![Platform](https://img.shields.io/badge/platform-Android%208%2B-0EA5E9)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-10B981)
![Offline first](https://img.shields.io/badge/data-on%20device-EC4899)

**[⬇ Download the latest APK](https://github.com/nexonic-technologies/MediNest/releases/latest)**

<img src="docs/media/preview.gif" alt="MediNest app preview" width="300">

</div>

## Features
- **Patients** — directory, profiles, vitals, allergies, consultations, prescriptions, documents with OCR, lab reports, pediatric growth charts.
- **Activity and reminders** — per-patient feed, medication reminders and dose logs, daily patient and clinic reports.
- **Calendar** — day, week, month and agenda views with offline reminders.
- **MediNest Assist** — AI that can run fully on the phone (Gemma / MedGemma via LiteRT-LM) or through a clinic gateway. Always a draft, never a diagnosis.
- **Nearby care** — hospitals and pharmacies near you (Google Places, clinic's own key).
- **Security** — encrypted database (SQLCipher), biometric unlock, roles and access grants, audit log, encrypted backups, FHIR R4 export.
- **Design** — glassmorphism in Premium dark glass and Light glass themes, Manrope type, motion that respects reduced-motion settings.

## Screenshots
<table><tr>
<td><img src="docs/media/dashboard_light.png" width="200"></td>
<td><img src="docs/media/dashboard_dark.png" width="200"></td>
<td><img src="docs/media/patients.png" width="200"></td>
<td><img src="docs/media/assist.png" width="200"></td>
</tr></table>

## Build
```bash
git clone https://github.com/nexonic-technologies/MediNest.git
cd MediNest
git config core.hooksPath .githooks
./gradlew assembleDebug testDebugUnitTest
```
JDK 17, Android Studio (AGP 9.5). The APK is in `app/build/outputs/apk/debug/`.

## Project
- Current state and next steps: [docs/HANDOFF.md](docs/HANDOFF.md)
- Architecture: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) · Plan: [docs/MASTER_PLAN.md](docs/MASTER_PLAN.md) · [CHANGELOG](CHANGELOG.md)
- Contributing rules: [CONTRIBUTING.md](CONTRIBUTING.md)

MediNest is a record-keeping and decision-support tool. It is not a medical device and does not replace clinical judgement.

© Nexonic Technologies
