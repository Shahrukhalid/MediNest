<div align="center">

# MediNest Professional

<p align="center">
  <a href="https://github.com/nexonic-technologies"><img src="https://img.shields.io/github/followers/nexonic-technologies?label=Follow%20Nexonic&style=social" alt="Follow Nexonic Technologies on GitHub"></a>
  <a href="https://github.com/nexonic-technologies/MediNest"><img src="https://img.shields.io/github/stars/nexonic-technologies/MediNest?style=social" alt="Star MediNest on GitHub"></a>
</p>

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
- **Patients & Contextual Profiles** — directory, overview, clinical history, vitals (adult + AHA PALS / Fleming pediatric cues), allergies, consultations, prescriptions, chronic care, preventive health, family caregivers, rehabilitation, referrals, documents with OCR, verified lab reports, and WHO 0–19y pediatric growth charts (with prematurity correction).
- **Clinic Workflow** — patient check-in, acuity-sorted triage queue, visit staging, pending lab review inbox, and discharge summaries.
- **Activity and reminders** — feeding, sleep, nutrition, hydration, symptoms, physical activity, maternal health, private mental wellness, clinician-approved care plans, offline WorkManager medication/appointment reminders, recurring appointments, and daily reports.
- **Calendar** — day, week, month, and agenda views with offline recurring reminders and notification deep links.
- **MediNest Assist** — AI that runs on-device (Gemma / MedGemma via LiteRT-LM) or via clinic proxy/BYOK. Includes Voice-to-SOAP drafts, coding suggestions, Prescription OCR draft parsing, lab explanations, and grounded clinical checks — always drafts, never diagnoses or prescribes.
- **Interoperability & Nearby Care** — HL7 FHIR R4 Bundle export & import, plus nearby hospitals/pharmacies (Google Places).
- **Security & Localization** — SQLCipher encrypted DB (with `PRAGMA rekey` rotation), biometric unlock, RBAC & explicit consent tracking, tamper-evident hash-chained audit logs, encrypted backups, and Urdu (`values-ur`) RTL localization.
- **Design** — glassmorphism in Light and Dark themes, Manrope typography, reduced-motion support.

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
- Architecture: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) · [CHANGELOG](CHANGELOG.md)
- Contributing rules: [CONTRIBUTING.md](CONTRIBUTING.md)

MediNest is a record-keeping and decision-support tool. It is not a medical device and does not replace clinical judgement.

© Nexonic Technologies

---

<p align="center"><sub>Made by <a href="https://nexonictechnologies.com">Nexonic Technologies</a> · <a href="https://github.com/nexonic-technologies"><b>Follow us on GitHub</b></a> for new releases · <a href="https://github.com/nexonic-technologies/MediNest">⭐ Star MediNest</a> if it helps you</sub></p>
