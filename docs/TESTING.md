# Testing

All builds and tests run on GitHub Actions (`.github/workflows/android-build.yml`) for every pull request:

| Job | What it runs |
|---|---|
| `build` | `assembleDebug testDebugUnitTest lintDebug assembleDebugAndroidTest` |
| `instrumented` | `connectedDebugAndroidTest` on an API 30 emulator: Room DAOs, migrations v1 to latest, repositories with permission checks, encryption, backup/restore, Compose UI tests |
| `release` | `assembleRelease`: R8 minification, resource shrinking, lint vital |
| `backend` | `node --test` for the AI proxy |
| `check` (separate workflow) | Rejects AI attribution in commits and pull requests |

Locally: `./gradlew testDebugUnitTest` (JVM) and `./gradlew connectedDebugAndroidTest` (device or emulator).

## Coverage by area
- **Patients and RBAC:** registration, editing, duplicate warnings, doctor-only access, receptionist restrictions.
- **Clinical records:** encounters (draft, finalize, amendments), diagnoses, vitals with pediatric guards, prescriptions with allergy warnings.
- **Documents and labs:** encryption at rest, original preserved, OCR parsing, verification, calculated changes.
- **Pediatrics:** WHO LMS z-scores checked against published WHO 2006 & 2007 reference values (`survey_who2007_z.csv`), BMI-for-age 0–19y, prematurity-corrected age, and age-specific AHA PALS / Fleming pediatric vital cues.
- **Clinical workflows (Phase 3):** Chronic care targets requiring doctor approval, preventive screenings & completion, caregiver links requiring explicit consent & revocation, specialist referrals & outcomes, triage-sorted clinic waiting queue & discharge, physiotherapy rehab approval & session scoring.
- **Analytics:** deterministic aggregation and statistics, adherence computation, and private mental-wellness exclusion from shared clinic stats.
- **AI:** SSE parsing, error mapping, consent, no identifiers sent, model fallback, drafts and approval, lab explanation, period filter, `PrescriptionOcrParser` candidate extraction, and `RecordText` BM25/cosine scoring.
- **References & Interop:** parsers, clients (MockWebServer), cache, offline copy, FHIR R4 Bundle export & import, permissions.
- **Security:** password hashing, session lock and resume, SQLCipher migration (v1→v22), DB key rotation, backup crypto (tampering, truncation, wrong password), and full restore (including patient photos & clinic logos) onto a clean install.
- **UI:** light and dark themes, date picker, save confirmation, onboarding flow, patient care tabs & refill dialog, RTL (`LayoutDirection.Rtl`) & compact vs. expanded widths.

## Not automated yet
Physical hardware benchmarking for on-device LiteRT-LM models and end-to-end screenshot regression across every Hilt route.
