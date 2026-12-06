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
- **Pediatrics:** WHO LMS z-scores checked against published values.
- **Analytics:** deterministic aggregation and statistics.
- **AI:** SSE parsing, error mapping, consent, no identifiers sent, model fallback, drafts and approval, lab explanation, period filter.
- **References:** parsers, clients (MockWebServer), cache, offline copy, permissions.
- **Security:** password hashing, session lock and resume, SQLCipher migration, backup crypto (tampering, truncation, wrong password), and full restore onto a clean install.
- **UI:** light and dark themes, date picker, save confirmation, onboarding flow.

## Not automated yet
Screen-size screenshot tests and end-to-end navigation through Hilt-injected screens.
