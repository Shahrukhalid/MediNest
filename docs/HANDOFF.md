# Handoff — where work stopped (2026-12-08)

Read this first, then `CONTRIBUTING.md` (owner rules, no AI attribution in commits or PRs).

## State of the workspace
- **`main`**: everything merged through PR #60; latest release **v2.5.0** (signed APK + AAB).
- **DB version 24** — additive migrations v1 → v24 in `core/database/Migrations.kt`:
  - v23: patient emergency info, tags/alerts, surgical and social history (`PatientProfileRepository`).
  - v24: insurance, invoices, line items and payments (`BillingRepository`, `InvoicePrinter`).
  - Every exported schema (`app/schemas/.../<version>.json`) must be committed; CI fails if one is missing
    (download the `room-schemas` artifact from the build job and commit it).
- **Workspaces**: Clinic, Doctor (individual) and Personal & family (`WorkspaceMode`), chosen on first launch.
  Personal setups may skip the password (random secret in `SecretStore`, auto sign-in).
- **MediNest Cloud** (Google Cloud project `medinest-nexonic`, Firestore in Doha `me-central1`):
  - `core/cloud/CloudClient.kt` (Firebase Auth REST + Firestore REST), `core/data/CloudSyncRepository.kt`.
  - Email/password and Continue with Google (Credential Manager → `signInWithIdp`).
  - End-to-end encrypted snapshots (same AES-256 backup format), 700 KB chunks, newest 3 kept; optional auto
    sync when the app goes to the background (15 min minimum gap).
  - `firestore.rules`: each account reaches only `users/{uid}/snapshots`; deployed by `scripts/firebase-setup.sh`.
  - API key restricted to the release-signed app (package + release SHA-1) and to Identity Toolkit, Secure Token
    and Firestore (`scripts/firebase-harden.sh`). **Debug builds cannot use Cloud** unless their SHA-1 is added.
  - `scripts/cloud-selftest.sh` checks the rules live (run in Cloud Shell).
- **Google Drive backup** (`DriveBackupRepository`, scope `drive.appdata`) and password-protected exports
  (`ProtectedExport.kt`, AES-256 ZIP).
- **AI**: MediNest Assist (`feature/ai`); bring-your-own-key providers, clinic gateway, optional on-device model.
- **Releases**: per-chip-type APKs (`-arm64`, `-arm32`, `-x86_64`) plus a universal `MediNest-vX.apk`, and the AAB for
  Google Play. Published from the GitHub Releases page; `release.yml` builds and attaches them.
- Toolchain: AGP 9.5 (built-in Kotlin), Gradle 9.6, Kotlin 2.4.0, KSP 2.3.4, Hilt 2.60.1, Room 2.7.2, LiteRT-LM 0.20.1.
- Open items: Play app-signing SHA-1 must be added to Firebase and the Android OAuth client after the first Play
  upload; OAuth consent screen is in Testing (publish before launch); Firestore daily backups need billing.

## Design system (use these, do not hand-roll styles)
`core/designsystem/`:
- `theme/Color.kt` — `BrandPalette` (Teal #17A89A, Mint #2DD4BF, Navy #14315A, Ink #07111F, AI violet #8B5CF6 …) and `BrandGradients` (Primary, Accent, Background, AiGlow).
- `theme/Type.kt` — Instrument Serif for titles and Instrument Sans for text (bundled OFL, `docs/licenses/`).
- `component/Surfaces.kt` — `Modifier.glass()`, `GlassPanel`, `NeuCard`, `BrutalButton`, `GradientBackground`.
- `component/Clinical.kt` — `MediNestButton` (kinds Primary, Secondary, Critical, **Ai**), `StatusChip`, `StatCard`, `HeroCard`.
- `component/Premium.kt` — `GlassTabs`, `GlassSearchBar`, `TimeChip`, `LivePill`, `Modifier.shimmerSweep()`.
- `component/Overlays.kt` — `GlassAlertDialog`, glass `FilterChip`, `GlassBottomSheet`.
- `component/Forms.kt` — `FormField`, `GlassTextField`, `glassFieldColors()`.
- `component/Navigation.kt` / `Motion.kt` — `GlassTabBar` (magic orb bar), `staggeredEnter`, `pressScale`, `pressTilt`, `AiOrb`, `AnimatedCount`.
- `component/Heroes.kt` — `PageHero`, `heroSurface`, `HeroButton`, `DateStrip`; `feature/ai/AssistPresence.kt` — assistant presence.
All motion must check `MediNestTheme.reducedMotion`.

## Remaining verification on physical hardware
- Physical Android device benchmarking for LiteRT-LM `.litertlm` model load/tokens-per-second, microphone speech recognizer latency, and real clinic Google Places API checks (verified locally on emulator `NexonicTraceTest` API 34/14).
- Signed production releases require repository secrets (`MEDINEST_KEYSTORE_BASE64`, `MEDINEST_KEYSTORE_PASSWORD`, `MEDINEST_KEY_ALIAS`, `MEDINEST_KEY_PASSWORD`).
- Desktop app (Windows / Mac): **on hold** by owner decision.

## How we work
- One focused branch + PR per phase; CI (`android-build.yml`, `no-ai-attribution.yml`) must be green; owner approves merges.
- Never fabricate test results or add AI attribution to commits or PRs.
