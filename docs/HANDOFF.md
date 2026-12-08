# Handoff — where work stopped (2026-12-07)

Read this first, then `CONTRIBUTING.md` (owner rules, no AI attribution in commits or PRs).

## State of the workspace
- **`main` baseline**: PR #38 merged (`c8a1124`), `v1.3.0` pre-release published.
- **Stacked expansion branches (`1.4.0`)**:
  - `phase-a-audit-bugfixes`: PDF style/vararg fixes, solid-food query/adherence fixes, WorkManager dose/appointment cleanup, SQLCipher/photo backup & restore, WHO HCFA 1826d coverage clamp, reduced-motion guards.
  - `phase-b-gap-closures` (**DB v19**): WHO 0–5y BMI & WHO 5–19y growth tables + prematurity correction (<37w & <24m), pediatric vital bands (AHA PALS / Fleming), consultation-linked documents & labs, recurring appointments + deep links, FHIR R4 Bundle import & extended export, SQLCipher DB key rotation (`PRAGMA rekey`), data-processing consent UI, regional formulary reference hook, Dashboard recent consultations/reports, Urdu (`values-ur`) RTL strings.
  - `phase-c-clinical-expansion` (**DB v22**): Chronic disease management targets & logs (doctor-approved targets, HbA1c/glucose/home BP/peak flow/ACT/LDL/CV cues), Preventive healthcare (screenings, checkups, immunization reminders, family history, risk checks), Family & caregiver links with explicit consent revocation, Specialist referrals & shareable letters, Clinic queue / triage acuity / pending lab inbox / discharge workflow, Physiotherapy & rehabilitation plans with mobility/pain sessions, and Advanced Clinical AI v2 (Voice-to-SOAP draft, Coding suggestions, Prescription OCR draft parser, Grounded CDS).
- **Deep Audit Report**: [docs/AUDIT_2026-12-07.md](AUDIT_2026-12-07.md).
- DB version **22** (all additive migrations v1 → v22 in `core/database/Migrations.kt`).
- Toolchain: AGP 9.5 (built-in Kotlin), Gradle 9.6, Kotlin 2.4.0, KSP 2.3.4, Hilt 2.60.1, Room 2.7.2, LiteRT-LM 0.20.1.

## Design system (use these, do not hand-roll styles)
`core/designsystem/`:
- `theme/Color.kt` — `BrandPalette` (Teal #17A89A, Mint #2DD4BF, Navy #14315A, Ink #07111F, AI violet #8B5CF6 …) and `BrandGradients` (Primary, Accent, Background, AiGlow).
- `theme/Type.kt` — Plus Jakarta Sans (bundled OFL, `docs/licenses/PlusJakartaSans-OFL.txt`).
- `component/Surfaces.kt` — `Modifier.glass()`, `GlassPanel`, `NeuCard`, `BrutalButton`, `GradientBackground`.
- `component/Clinical.kt` — `MediNestButton` (kinds Primary, Secondary, Critical, **Ai**), `StatusChip`, `StatCard`, `HeroCard`.
- `component/Premium.kt` — `GlassTabs`, `GlassSearchBar`, `TimeChip`, `LivePill`, `Modifier.shimmerSweep()`.
- `component/Overlays.kt` — `GlassAlertDialog`, glass `FilterChip`, `GlassBottomSheet`.
- `component/Forms.kt` — `FormField`, `GlassTextField`, `glassFieldColors()`.
- `component/Navigation.kt` / `Motion.kt` — `GlassTabBar`, `staggeredEnter`, `pressScale`, `AiOrb`, `AnimatedCount`.
All motion must check `MediNestTheme.reducedMotion`.

## Remaining verification on physical hardware
- Physical Android device benchmarking for LiteRT-LM `.litertlm` model load/tokens-per-second, microphone speech recognizer latency, and real clinic Google Places API checks (verified locally on emulator `NexonicTraceTest` API 34/14).
- Signed production releases require repository secrets (`MEDINEST_KEYSTORE_BASE64`, `MEDINEST_KEYSTORE_PASSWORD`, `MEDINEST_KEY_ALIAS`, `MEDINEST_KEY_PASSWORD`).
- Desktop app (Windows / Mac): **on hold** by owner decision.

## How we work
- One focused branch + PR per phase; CI (`android-build.yml`, `no-ai-attribution.yml`) must be green; owner approves merges.
- Never fabricate test results or add AI attribution to commits or PRs.
