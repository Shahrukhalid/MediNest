# MediNest Professional — Architecture (Phase 1)

## 1. Repository assessment (5 Dec 2026)
- Repo contained only governance files (README, CONTRIBUTING, CODEOWNERS, AI-attribution hook and CI check, AI-tool rule files). **No Android code existed**, so the project was initialised from scratch; all governance files were kept unchanged.
- Build environment: the development sandbox cannot reach Google Maven or Maven Central, so **builds run on GitHub Actions** (`.github/workflows/android-build.yml`). That job is the authoritative build status.

## 2. Stack and versions (stable, mutually compatible)
| Area | Choice | Version |
|---|---|---|
| Build | AGP / Gradle wrapper | 8.7.3 / 8.11.1 |
| Language | Kotlin (+ Compose compiler plugin), JVM 17 | 2.0.21 |
| UI | Compose BOM, Material 3 | 2024.12.01 |
| DI | Hilt (KSP) | 2.52 |
| DB | Room (KSP, schemas exported to `app/schemas`) | 2.6.1 |
| Prefs | DataStore Preferences | 1.1.1 |
| Nav | Navigation Compose | 2.8.5 |
| Tests | JUnit4, MockK, coroutines-test, Compose UI test | — |

SDK: min 26, target/compile 35. Later phases add WorkManager, Lottie, Vico, Retrofit/OkHttp, SQLCipher, ML Kit OCR, biometric — each only when its phase starts.

## 3. Layers and packages
Single `:app` module for now, organised so each package can become a Gradle module without code changes:

```
com.medinest.professional
├─ core/
│  ├─ designsystem/  theme tokens + reusable components (no business logic)
│  ├─ model/         shared domain models (pure Kotlin)
│  ├─ domain/        use cases, permission policy           (Phase 2+)
│  ├─ data/          repositories (single access path to data)
│  ├─ database/      Room entities, DAOs, migrations
│  ├─ security/      Keystore, encryption, session lock     (Phase 2/12)
│  ├─ network/       HTTP clients                           (Phase 10)
│  └─ di/            Hilt modules
├─ feature/<name>/   Screen (stateless UI) + ViewModel (state) per feature
└─ ui/               app shell, navigation, shared screens
```
Rules: Composables render state and emit events only. ViewModels expose `StateFlow<UiState>` with explicit Loading / Ready / Error. Repositories are the only code that touches DAOs/DataStore. Role-based permission checks live in domain use cases and are re-checked in repositories (Phase 2).

Planned module split (when build time warrants it): `:core:designsystem`, `:core:database`, `:core:security`, `:core:ai`, `:feature:*`.

## 4. Design system
Reference datasheets: `docs/design/*.png` (owner-supplied). The tokens and components below follow them.

All values live in `core/designsystem/theme`; screens access them only via `MediNestTheme.*`.
- **Colors:** brand palette from the spec mapped to Material 3 light and dark schemes, plus `MediNestExtendedColors` for success / warning / info / critical, AI-generated content, glass, neumorphic shadows and brutalist borders. Status colors are always paired with an icon or label.
- **Typography:** Manrope, bundled in `res/font` (latin subset; OFL licence in `docs/licenses`). Scale from the reference: H1 32/40 Bold, H2 24/32 Semibold/Bold, Body 16/24 Regular, Caption 14/20 Medium. Clinical roles: `pageTitle`, `sectionHeading`, `patientName`, `medicalValue` (tabular figures), `medicalUnit`, `fieldLabel`, `document`.
- **Spacing/shape/depth:** 4dp grid, 48dp minimum touch targets, rounded shapes 6–30dp.
- **One style language: glassmorphism.** Every surface is a translucent glass sheet: a fill, a faint top sheen, a hairline edge light and a soft ambient shadow. Sheets float over `GradientBackground`, a quiet base gradient lit by three wide, static light fields (accent, cool blue, warm coral).
  - `GlassPanel`: large sheets for headers, forms and grouped content.
  - `NeuCard` / `GlassCard`: glass tiles for rows, statistics and tappable cards. The old name is kept so call sites didn't change.
  - `HeroCard`: accent-tinted glass for a screen's one headline block.
  - `BrutalButton`: tinted glass pill for the one primary action (the name is historical).
  - `AiOrb`: a quiet accent glass bead with a slow pulse ring while working.
- **Reference components:** `MediNestButton` (teal gradient primary, outlined secondary, coral critical pills), `StatusChip` (Healthy / Follow-up / Critical, always icon + text), `StatCard` with an icon badge, `HeroCard` accent glass, `QuickAction`.
- **States:** `EmptyState`, `ErrorState`, `SkeletonBlock`; `AiGeneratedBadge` marks AI drafts.
- **Themes:** Light / Dark / System, persisted in DataStore, switchable in Settings.
- **Motion:** `LocalReducedMotion` follows the system animator scale; all animation must check it.

## 5. Database plan (Room = source of truth)
UUID string primary keys, `created_at` / `created_by` / `updated_at` / `updated_by` on clinical tables, foreign keys with indexes, no destructive migrations. Version 1 ships `audit_logs` (append-only). Each phase adds its tables with a numbered migration and a migration test.

| Phase | Tables |
|---|---|
| 2 | clinics, staff_users, staff_roles, staff_patient_access, sessions |
| 3 | patients, patient_contacts, patient_allergies, medical_conditions, consent_records |
| 4 | clinical_encounters, encounter_amendments, clinical_notes, diagnoses, vital_signs |
| 5 | medications, prescriptions, prescription_items |
| 6 | medical_documents (metadata only; encrypted files in app-private storage), lab_reports, lab_results |
| 7 | feeding_logs, sleep_logs, growth_measurements, digestion_logs, vaccinations, milestones |
| 8 | appointments, reminders |
| 10–11 | ai_conversations, ai_messages, ai_analyses (separate from clinician-confirmed data) |

Finalised encounters are immutable; changes create `encounter_amendments` rows plus an audit entry.

## 6. Security architecture
- **At rest:** SQLCipher-encrypted Room DB (Phase 12; tracked as a known gap until then). The DB passphrase is random, wrapped by an AES-GCM key held in Android Keystore. The Keystore protects the key, not the data. Documents are encrypted per file with AES-GCM (Jetpack Security / Tink).
- **Access:** local staff accounts with salted PBKDF2/Argon2 PIN or password hashes, role-based permission policy, automatic session lock, optional biometric unlock (Phase 2).
- **Leak prevention:** `allowBackup=false` and data-extraction rules exclude all data from Android cloud backup and device transfer. Release builds strip verbose logging. No analytics or crash SDKs.
- **AI:** off by default, needs explicit consent, minimum-necessary context, and goes only through a server-side proxy holding the OpenRouter key (Phase 10). No API key ever ships in the APK or the repo.
- **Backups:** encrypted with a user passphrase-derived key and integrity-checked (Phase 12).
- No HIPAA or GDPR compliance is claimed.

## 7. Roadmap
Phases 1–13 as in the spec; each ends with a build-verified PR and a phase report.

## 8. Phase 2 — authentication, clinic and staff (implemented)
- **Roles:** Administrator, Doctor, Nurse, Medical assistant, Receptionist, stored as text (fixed enum; permissions live in code in `RolePolicy`, so a lookup table would add nothing). Any account can also hold **administrator rights**, so an independent doctor can run the clinic. Receptionists get no clinical-note or prescribing permissions. Only doctors prescribe.
- **Enforcement:** UI hides actions, and repositories re-check every call with `SessionManager.require(permission)` (data layer). Doctor-to-patient assignment (`staff_patient_access`) arrives with patients in Phase 3.
- **Credentials:** PBKDF2-HMAC-SHA256, 120,000 iterations, 16-byte random salt, constant-time comparison. Per-account iteration count; accounts are re-hashed on login when it is raised. Unknown usernames take the same time as real ones, and errors are generic.
- **Lockout:** 5 free attempts, then 30 s doubling up to 15 min. An admin password reset clears it.
- **Sessions:** in memory only (process death requires signing in again). Auto-lock after 5 min without interaction, checked every 15 s and on app start. "Lock" keeps the username, and "Sign out" is audited. Release builds set FLAG_SECURE.
- **Safeguards:** setup runs once, atomically. Admins cannot deactivate themselves or the last active administrator. Every change writes an audit entry (identifiers only).
- **Database v2:** `clinics`, `staff_users` (unique username, FK to clinic, RESTRICT on delete). Migration 1→2 is additive and tested on an emulator in CI.
- **Scope note:** this is single-device, multi-account access control. It is not secure multi-device collaboration; that needs server-side identity (future sync work).
- **Deferred:** biometric unlock and database encryption (Phase 12), clinic logo upload (Phase 6 file storage).

## 9. Phase 3 — patients (implemented)
- **Database v3:** `patients` (per-clinic sequential number shown as `MN-000123`, normalized name, phone digits, DOB as epoch day, archive flag; never hard-deleted), `patient_contacts`, `patient_allergies`, `medical_conditions`, `staff_patient_access`, `consent_records`. Migration 2→3 is additive.
- **Access:** every role with demographics permission sees clinic patients, **except non-admin doctors**, who see only patients they are responsible for or were granted (`staff_patient_access`). A doctor who registers a patient for a colleague keeps access. Allergies and conditions require clinical permissions, so receptionists can't see them. Allergies can be recorded by doctors and nurses; conditions by doctors.
- **Duplicate warnings:** same name + DOB, similar name (edit distance ≤ 2 or reordered words) + DOB, same phone, or same name. Nothing is saved until the user explicitly confirms "Register as new patient". Records are never merged. Matches the user may not open show only their ID.
- **Directory:** search by name (accent- and case-insensitive), patient ID (`MN-000123`, `mn123`, `123`) or phone digits. Filters: children/adults, sex. Sort: name, newest, ID. All parameters are bound in SQL, never concatenated.
- **Profile:** header (age in days/months/years for children), overview, clinical tab (allergies, conditions), history tab (audit timeline, including record views), records tab (pending later phases).
- **Audit:** create, update, view, allergy and condition changes, and access grants are logged against the patient.
- **Dashboard:** total patients and new in last 30 days computed from records the user can see.
- **Deferred:** patient photos (Phase 6 encrypted file storage), archive UI, access-grant UI (repository method exists), consent capture UI (Phase 10 for AI sharing).

## 10. Phase 4 — consultations, diagnoses and vital signs (implemented)
- **Database v4:** `clinical_encounters`, `encounter_amendments`, `diagnoses`, `vital_signs`. Migration 3→4 is additive. No clinical row is ever deleted.
- **Consultation lifecycle:** a doctor starts a draft (with patient access). Only the author edits or finalizes it, and a chief complaint is required to finalize. After that the record is immutable except through **amendments**: each changed field stores old value, new value, reason, author and time, and the version increments. Diagnoses added to or marked *entered in error* on a finalized consultation also need a reason and create amendment rows.
- **Diagnoses:** free-text description, optional code (e.g. ICD-10), certainty (confirmed/provisional/differential), one primary. Always clinician-entered.
- **Vital signs:** BP (systolic/diastolic), heart rate, respiratory rate, temperature (°C), SpO₂, weight (kg), height/length (cm). Each row stores value, unit, time, patient, recorder, source and optional consultation link.
  - Plausibility limits reject typos (e.g. 98.6 typed as °C) with no partial saves.
  - Entries made in error are flagged, not deleted.
- **Reference cues:** typical adult resting ranges are shown as "within / above / below adult range" for patients aged 18 and over only. **Children are never assessed with adult ranges**; age-specific pediatric references come with the pediatric module. BMI is computed by app code; WHO adult categories are shown only for adults.
- **Permissions:** doctors write and finalize consultations. Nurses view consultations and record vitals. Medical assistants record and view vitals but not consultation notes. Receptionists see neither.
- **Printing:** finalized consultations print or save as PDF via the Android print framework (no files written by the app). Entered-in-error diagnoses are excluded, and amendments are listed.
- **Dashboard:** "Pending follow-ups" counts finalized consultations with a follow-up date from today, within the user's patient access.
- **Deferred:** prescriptions inside consultations (Phase 5), attached documents (Phase 6), trend charts (Phase 9), a separate standalone clinical-notes table (consultation notes cover it for now).

## 11. Phase 5 — medications and prescriptions (implemented)
- **Database v5:** `medications` (clinic catalog), `prescriptions`, `prescription_items`, `patient_medications`. Migration 4→5 is additive.
- **Prescription lifecycle:** only doctors (PRESCRIBE) with patient access write prescriptions, optionally linked to a consultation. A draft holds multiple medicines (name, ingredient, strength, dose, route, frequency, duration, quantity, instructions) plus pharmacy notes.
  - **Issuing** re-runs safety checks; every item with a warning needs a recorded clinical reason. Issued prescriptions are immutable.
  - A mistake is **cancelled with a reason** (its medicines are stopped) and a new prescription is written.
  - AI never prescribes or changes doses.
- **Safety checks (name-based, shown with a disclaimer):** direct allergy match; same drug class (penicillins, cephalosporins, sulfonamides, NSAIDs, macrolides, fluoroquinolones, tetracyclines, opioids); penicillin↔cephalosporin *possible* cross-reactivity; duplicate active ingredient. They are not an interaction or dose checker, and no warning ≠ safe.
- **Medication list:** issued medicines are added as *prescribed here*. Nurses and doctors can record *external* or *patient-reported* medicines. Doctors stop or complete medicines with a reason, and **reconciliation** reviews every active medicine in one step (stop with reason / continue), stamping the review time and reviewer.
- **Printing:** issued prescriptions print or save as PDF with clinic header, patient (age, latest weight), numbered medicines, pharmacy notes and a signature line; reprint any time. Printing is audited.
- **Catalog:** clinic-maintained list for quick entry (More → Medicine catalog). RxNorm, openFDA and regional catalogs are Phase 11.
- **Shared printing:** `core/print/TextDocumentPrinter` now renders both consultation summaries and prescriptions.

## 12. Phase 6 — documents, OCR and laboratory reports (implemented)
- **Encrypted file storage:** uploads (PDF, JPEG, PNG, WebP; max 25 MB) are encrypted with AES-256-GCM into app-private, non-backed-up storage. Envelope keys: a random data key encrypts files, and that data key is stored only wrapped by a non-exportable Android Keystore key. (Keystore protects the key; GCM provides confidentiality and tamper detection.) The Phase 12 backup will also wrap the data key with a passphrase-derived key. Room keeps metadata only.
- **Original preservation:** the SHA-256 of the original bytes is stored and re-checked every time a document is opened. Files are never modified or hard-deleted. Annotations are separate records.
- **Viewer:** PDFs are rendered page by page with `PdfRenderer` from a private cache file that exists only while the viewer is open (and is purged at app start after a crash). Images are decoded in memory. Pinch-to-zoom is supported. Every opening is audited.
- **Text extraction:** a WorkManager job (`TextExtractionWorker`) renders each page (up to 30) and runs **on-device ML Kit OCR**. This covers scanned reports and also digital PDFs, since Android has no portable PDF text API. Extracted text is searchable, shown per page with an accuracy disclaimer, and can be retried if it fails. Nothing leaves the device.
- **Lab report pipeline:** choose a patient → upload → encrypted save → extract text → a deterministic parser proposes rows (test, value, unit, lab reference interval, lab flag, source page and raw line) → the user verifies, corrects, removes or adds rows → **Verify and save** (immutable, records verifier and time).
  - Unparseable lines are skipped, never guessed.
  - Status compares values only with the interval printed by the lab.
  - Change versus the previous verified value of the same test (matching unit) is computed by app code.
  - Manual reports without a document are supported.
- **Data origin is always distinguishable:** original file, OCR text, rows read from OCR vs entered manually, verified values, and app-calculated changes. AI explanations come in Phases 10–11.
- **Permissions:** view documents (doctors, nurses), upload (doctors, nurses, medical assistants), lab entry and verification (doctors, nurses). Receptionists have no document access.
- **Database v6:** `medical_documents`, `document_text`, `document_annotations`, `lab_reports`, `lab_results`. Migration 5→6 is additive.
- **Limitations:** extracted text and lab values sit in the Room database, which is not yet encrypted (Phase 12). Camera capture, patient photos and clinic logos are not yet wired to this storage.

## 13. Phase 7 — pediatric care and WHO growth (implemented)
- **WHO reference data** (`app/src/main/assets/who/`): WHO Child Growth Standards (2006) LMS parameters.
  - Daily tables (0–1856 days) for weight-for-age and length/height-for-age (length to 730 days, height after).
  - Head circumference-for-age is weekly to 13 weeks, then monthly.
  - **Verification:** the daily tables (packaged in cgmzscore 3.3.1) were cross-checked against an independent monthly copy (pygrowup 0.8.2); all 1,104 printed SD values matched the LMS-derived values within 0.05, the printed rounding. Unit tests pin published WHO medians and independently computed z-scores.
- **Engine** (`WhoGrowth`): WHO LMS z-scores, WHO restricted application for weight beyond ±3 SD, and the ±0.7 cm length/height adjustment. Percentiles come from the normal CDF. Only birth–5 years and female/male sex are assessed; otherwise "not assessed" is shown, never an estimate. Ages are not corrected for prematurity (stated on screen). The 2007 WHO 5–19 references and BMI-for-age are not included yet.
- **Growth charts:** custom Canvas with WHO −3/−2/median/+2/+3 SD curves and the child's recorded values. The source and an interpretation note are shown below the chart.
- **Logs:** feeding (breast side/duration, expressed milk, formula, solids, quantity), sleep (nap/night with start and end), digestion (stool consistency/colour, wet diapers, vomiting, gas, constipation, diarrhea). 24-hour and 7-day summaries are computed by app code. Errors are flagged, never deleted.
- **Vaccinations:** given, due, missed or declined, with lot and site. No national schedule is assumed (it is configurable per country later).
- **Milestones:** domain, description and observed date. No developmental norms are embedded.
- **Temperature history:** the vital-signs tab (Phase 4) already records temperature and shows no adult range cues for children.
- **Permissions:** doctors, nurses and medical assistants record; clinical staff view; receptionists have no access. The Pediatric tab appears for patients under 18.
- **Database v7:** `feeding_logs`, `sleep_logs`, `growth_measurements`, `digestion_logs`, `vaccinations`, `developmental_milestones`. Migration 6→7 is additive.

## 14. Phase 8 — calendar and appointments (implemented)
- **Database v8:** `appointments` (patient optional for custom reminders, practitioner, type, title, `start_utc`/`end_utc` instants, `zone_id`, status, reminder offset, notes, cancel reason, audit columns). Migration 7→8 is additive.
- **Timezones:** times are entered as clinic-local wall time (clinic timezone from Phase 2 settings), converted once to absolute instants, and displayed in the clinic timezone (with a note when the device zone differs). A device timezone change therefore never moves an appointment. DST gaps resolve forward per `java.time`.
- **Types:** appointment, follow-up, medical test, vaccination, consultation reminder, custom reminder. Statuses: scheduled, completed, cancelled (reason required), no-show. Changes are audited against the patient.
- **Double-booking:** overlaps for the same practitioner are shown and nothing is saved until the user explicitly books anyway.
- **Visibility:** patient appointments follow patient access (non-admin doctors see their own and granted patients, or appointments where they are the practitioner). Patient-less reminders are visible only to their creator and practitioner. Booking needs MANAGE_APPOINTMENTS (all roles except none).
- **Reminders:** offline WorkManager jobs post a local notification (lock-screen version hides patient details; Android 13+ notification permission requested on the calendar screen). Cancelling or completing removes the reminder; rescheduling moves it. A `TIMEZONE_CHANGED`/`TIME_SET` receiver recomputes delays from the stored instants.
- **Views:** day, week, month (grid with counts) and 30-day agenda. Booking is available from the calendar and from the patient's Appointments tab, and the dashboard shows today's scheduled count.

## 15. Phase 9 — clinical analytics and charts (implemented)
- **Engine** (`core/model/Analytics.kt`): pure, unit-tested functions.
  - Bucket means (day / ISO week / month in the clinic timezone).
  - Count buckets with explicit zeros for empty periods.
  - Min / max / mean / first / last / change.
  - Sleep minutes per day, split at local midnight.
  - Top-N by normalized name.
  - Nothing is interpolated or estimated; empty input gives empty output.
- **Data access** (`AnalyticsDao`): raw rows only, scoped with the same patient-access rule as the directory.
- **Patient trends** (profile → *Trends and charts*):
  - **Metrics:** weight (vital signs + growth measurements), blood pressure (systolic/diastolic), heart rate, temperature, SpO₂, respiratory rate, verified lab results per test, feeding frequency, sleep per day, consultations.
  - **Range:** 7 d, 30 d, 90 d, 1 y, all, or custom.
  - **Granularity:** each value, daily, weekly or monthly.
  - **Lab series:** keep a single unit (others are counted and excluded, never converted) and shade the reference interval printed on the latest report.
  - A medication history timeline is shown below.
- **Clinic analytics** (Analytics tab):
  - **Counts:** consultations, prescriptions and new patients per month (12 months), appointments by status, top recorded diagnoses, age bands and sex.
  - **Who sees what:** clinical metrics need clinical permission. Non-admin doctors see their assigned patients only.
  - **Audit:** views of these screens are logged.
- **Charts:** custom Compose Canvas line and bar charts (no extra dependency) with tap-to-read tooltips, legends, units, axis labels, an optional reference band, and draw animation that respects reduced motion.
- **PDF export:** the print framework renders charts (vector polylines) plus statistics and the full data table, with sources stated. `TextDocumentPrinter` now accepts `PrintBlock.Text` and `PrintBlock.Chart`.
- **AI** may explain these numbers in Phase 10 but never produces or alters them.

## 16. Phase 10 — OpenRouter AI assistant (implemented)
See [AI_INTEGRATION.md](AI_INTEGRATION.md) and [backend/README.md](../backend/README.md). Database v9 adds `ai_conversations`, `ai_messages` and `ai_analyses` (migration 8→9, additive). New dependencies: OkHttp 4.12.0 (plus MockWebServer and org.json for JVM tests only).

## 17. v1.4.0 Clinical & Care Expansion (DB v19–v22)
- **Pediatric & Vitals Extensions (v19):** WHO 0–19y growth tables (including `BMI_FOR_AGE_0_5`, `HEIGHT_FOR_AGE_5_19`, `BMI_FOR_AGE_5_19`, `WEIGHT_FOR_AGE_5_10`), prematurity age correction (`gestational_age_weeks`), and pediatric vital ranges (`PediatricVitalReference`).
- **Clinical Programs (`core/data/ClinicalProgramsRepository`, v20–v22):** Chronic disease targets & metrics, preventive screenings & family history, family/caregiver consent delegation, specialist referrals, clinic queue / triage / pending lab review / discharge workflow, and physiotherapy rehabilitation plans/sessions. All target/rehab approvals and clinical mutations enforce `SessionManager` RBAC and audit logging.
