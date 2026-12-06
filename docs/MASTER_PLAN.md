# MediNest Professional — Master Plan & Status

Source: the original project specification (Parts 1–28). Status as of **6 Dec 2026**, after Phase 10.
Every "Done" item is merged or in an open PR **and** verified by GitHub Actions (build, unit tests, lint, emulator tests).

Legend: ✅ done · 🟡 partial · ⏳ not started

## 1. Phase overview (Part 26)

| # | Phase | Status | PR |
|---|---|---|---|
| 1 | Repository assessment, Android setup, architecture, design system | ✅ | #1 |
| 2 | Local authentication, clinic configuration, staff roles | ✅ | #2 |
| 3 | Patient registration, directory, profiles | ✅ | #3 |
| 4 | Medical history, consultations, diagnoses, vital signs | ✅ | #4 |
| 5 | Medication and prescription management | ✅ | #5 |
| 6 | Document storage, PDF viewer, OCR, laboratory reports | ✅ | #6 |
| 7 | Pediatric care and growth analytics (WHO) | ✅ | #7 |
| 8 | Calendar and appointments | ✅ | #8 |
| 9 | Clinical analytics and graphical reports | ✅ | #9 |
| 10 | OpenRouter AI assistant (+ backend proxy) | ✅ | #10 |
| 11 | AI report analysis + medical reference APIs | ✅ | #11 |
| 12 | Encryption, audit logs, backup and restore | ✅ awaiting merge | #12 |
| 13 | Motion graphics, UI polish, testing, release preparation | ⏳ | — |

**Progress: 12 of 13 phases (≈ 92%).** The remaining three include the heaviest security work (database encryption, backup and restore).

## 2. Requirement-by-requirement status

### Parts 3–5 — Stack, design system, architecture
| Requirement | Status | Notes |
|---|---|---|
| Kotlin, Compose, Material 3, MVVM, Navigation, Coroutines/Flow, Hilt | ✅ | |
| Room, DataStore, migrations, Keystore, app-private storage | ✅ | DB v9, 8 additive migrations, all tested on emulator |
| WorkManager, notifications, background processing | ✅ | OCR jobs, appointment reminders |
| OkHttp networking | ✅ | AI proxy only |
| Charts | ✅ | Custom Compose Canvas instead of Vico (no version risk) |
| Lottie Compose | ⏳ | Phase 13 |
| Glass / neumorphic / brutalist design, brand colours, semantic colours | ✅ | Matched to your reference images |
| Light / dark / system themes, centralized tokens, typography roles | ✅ | Plus Jakarta Sans bundled |
| Layered architecture (presentation / domain / data / DB / security / AI / network) | ✅ | Packages ready to split into Gradle modules |
| Separate Gradle feature modules | ⏳ | Phase 13 (single `:app` module today) |

### Part 6 — Clinic and staff
| Requirement | Status | Notes |
|---|---|---|
| Clinic info: name, address, phone, email, hours, timezone, practitioner info | ✅ | |
| Clinic logo | ⏳ | Storage exists (Phase 6); upload UI not wired |
| 5 roles + RBAC enforced in data layer | ✅ | Plus optional admin rights per account |
| Receptionists blocked from clinical notes | ✅ | Tested |
| Doctors limited to authorized patients | ✅ | Tested |
| Grant a doctor access to another doctor's patient | 🟡 | Works in code, no button yet |
| Single-device design, honest about multi-device | ✅ | Documented |

### Part 7 — Patients
| Requirement | Status |
|---|---|
| ID, name, DOB, sex, contact, address, emergency contact, blood group, allergies, conditions, registration date, responsible practitioner, notes | ✅ |
| Profile photo | ⏳ |
| Register, edit, search (name / ID / phone), filter, sort, profile | ✅ |
| History, consultations, documents, prescriptions, appointments, timeline on profile | ✅ |
| Duplicate warnings, never auto-merge | ✅ |
| Archive patient UI | ⏳ |

### Part 8 — Consultations
| Requirement | Status | Notes |
|---|---|---|
| All encounter fields, vitals, diagnosis, plan, follow-up, notes | ✅ | |
| Prescription from consultation | ✅ | |
| Attached documents inside a consultation | 🟡 | Documents live on the patient; not linked to a specific consultation |
| Draft / finalized / history / audited amendments | ✅ | Old value, reason and author kept |
| Printable summary (PDF) | ✅ | |

### Part 9 — Vital signs
| Requirement | Status | Notes |
|---|---|---|
| BP, HR, RR, temperature, SpO₂, weight, height, BMI | ✅ | |
| Value, unit, time, patient, recorder, source | ✅ | |
| No adult ranges for children | ✅ | Tested |
| Age-specific pediatric vital-sign references | ⏳ | Children currently show "not assessed" |

### Part 10 — Prescriptions
| Requirement | Status | Notes |
|---|---|---|
| All fields, multiple medicines, history, preview, PDF, reprint, catalog search | ✅ | |
| Allergy warnings, reconciliation | ✅ | Name/class-based, with override reasons |
| AI never prescribes | ✅ | |
| Drug-interaction / dose checking | ⏳ | Not in spec; would need a licensed database |

### Part 11 — Pediatrics
| Requirement | Status | Notes |
|---|---|---|
| Feeding, sleep, growth, digestion/diapers, temperature, vaccinations, milestones | ✅ | |
| WHO growth standards from verified data, source and interpretation shown | ✅ | Cross-verified tables, birth–5 years |
| WHO 5–19 references, BMI-for-age, prematurity correction | ⏳ | |
| Proper date/time pickers (typed today) | ⏳ | Phase 13 |

### Part 12 — Documents
| Requirement | Status |
|---|---|
| Upload PDF/images, all categories, encrypted storage, viewer, zoom, search, filters, annotations, original preserved | ✅ |
| OCR (on-device ML Kit) and text extraction | ✅ |
| Camera capture | ⏳ |

### Parts 13–14 — AI assistant and AI report analysis
| Requirement | Status | Notes |
|---|---|---|
| OpenRouter via secure backend proxy, key never in app | ✅ | `backend/` with tests |
| Configurable models, live (free) model list, fallbacks, streaming, cancel, rate limits, errors, history, token usage | ✅ | |
| Model capability checking | 🟡 | Context length shown; no capability matching yet |
| Consent, minimum-necessary, no identifiers, sources shown, no patient mixing | ✅ | Tested |
| AI drafts require clinician approval | ✅ | |
| Quick actions: summary, labs, vitals, meds, visit summary, patient-friendly, questions, terms | ✅ | |
| Summarize a chosen date range | ✅ | 30 days, 90 days, 12 months or all records |
| Report pipeline steps 1–12 (upload → extract → verify → compare) | ✅ | Phase 6 |
| Steps 13–16: AI explains verified report, summary, approval, attached to timeline | ✅ | Approved summaries appear in the patient history |

### Part 15 — Analytics
| Requirement | Status | Notes |
|---|---|---|
| Weight, BP, temperature, HR, labs, growth, feeding, sleep, medication history, visits, monthly activity | ✅ | |
| Daily/weekly/monthly, custom range, tooltips, units, legends, PDF export | ✅ | |
| Deterministic statistics only | ✅ | |
| Dashboard charts | 🟡 | Dashboard shows stat cards; charts live on the Analytics tab |

### Part 16 — Medical reference APIs
| Requirement | Status |
|---|---|
| RxNorm and openFDA lookups, HL7 FHIR R4 export | ✅ (FHIR import not included) |
| Country/region settings, pluggable regional catalogs | ✅ (interface only; no regional catalog connected yet) |

### Part 17 — Calendar
| Requirement | Status | Notes |
|---|---|---|
| Day/week/month/agenda, all event types, patient and practitioner, book from profile | ✅ | |
| Offline reminders, timezone-safe | ✅ | |
| Recurring appointments, open the appointment from the notification | ⏳ | |

### Part 18 — Dashboard
| Requirement | Status |
|---|---|
| Today's appointments, total/new patients, pending follow-ups, AI drafts to review, quick register, new consult, patient search via tab | ✅ |
| Recent consultations list, recent reports list, mini charts | ⏳ Phase 13 |

### Part 19 — Database
| Requirement | Status | Notes |
|---|---|---|
| All 29 listed entities | ✅ | Except separate `staff_roles` table (roles are a fixed enum, documented) and a separate `clinical_notes` table (notes live in consultations) |
| UUIDs, FKs, indexes, unique constraints, transactions, migrations | ✅ | |
| Files encrypted outside DB | ✅ | |
| Backup and restoration | ✅ | Phase 12 |

### Part 20 — Security and privacy
| Requirement | Status | Notes |
|---|---|---|
| Local auth, RBAC, session management, auto-lock, audit trails | ✅ | |
| Document encryption with Keystore | ✅ | |
| Consent management (AI) | ✅ | Data-processing consent capture still to add |
| AI optional, can be disabled; minimal data to providers; no analytics/crash SDKs | ✅ | |
| Database encryption | ✅ | SQLCipher; existing installs encrypted on upgrade |
| Optional biometric lock | ✅ | Resumes a locked session only |
| Encrypted backups, secure restore | ✅ | Tested on a clean install |
| Key generation, recovery, rotation documentation | ✅ | docs/SECURITY.md; automatic key rotation not implemented |
| Audit log viewer for admins | ✅ | Not tamper-evident yet (no hash chain) |
| No compliance claims | ✅ | |

### Part 21 — Motion
| Requirement | Status |
|---|---|
| Compose animations, AnimatedContent, spring, chart drawing, AI typing indicator, streaming, skeletons, reduced motion | ✅ |
| Lottie, onboarding animations, shared-element transitions, calendar/nav transitions, save effects, empty-state illustrations | ⏳ Phase 13 |

### Part 22 — Settings
| Requirement | Status |
|---|---|
| Themes, clinic info, staff, AI model and privacy settings | ✅ |
| Backup/restore, biometric, data export, audit log | ✅ |
| Language, notification settings, About, privacy policy, terms | ⏳ Phase 13 |

### Part 23 — Backup and export
| Requirement | Status |
|---|---|
| Consultation PDF, prescription PDF, trend/analytics PDF | ✅ |
| Lab comparison PDF | 🟡 (lab trends export covers it) |
| Encrypted DB + document backup, restore, integrity checks, patient history PDF, CSV and FHIR JSON export | ✅ |

### Part 24 — Testing
| Requirement | Status | Notes |
|---|---|---|
| Patients, duplicates, encounters, prescriptions, DB relations, RBAC, encryption, documents, OCR parsing, analytics, AI parsing and failures | ✅ | Unit + emulator tests run on every PR |
| Migration tests | ✅ | v1 → v9 |
| Backend tests | ✅ | `node --test` in CI |
| Backup restoration tests | ✅ | Emulator test restores onto a clean install |
| Compose UI, navigation, theme, screen-size tests | ⏳ | Phase 13 |

### Part 25 — Docs and GitHub
| Requirement | Status |
|---|---|
| README, architecture, DB plan, AI integration, backend README, `.env.example`, `.gitignore` | ✅ |
| Owner rules, no AI attribution, CODEOWNERS, branch protection, CI | ✅ |
| Security doc | ✅ docs/SECURITY.md |
| DB schema reference, testing guide, release guide | ⏳ Phase 13 |

## 3. Remaining work

### Phase 11 — AI report analysis and medical references ✅ (PR #11)
1. "Explain with AI" on a verified lab report: sends verified values, units, lab ranges and app-calculated changes; the answer is saved as a draft.
2. Clinician approval attaches the summary to the patient timeline, with origin labels: OCR, verified, calculated, AI, confirmed.
3. AI summary over a chosen date range.
4. Reference interfaces: RxNorm (terminology), openFDA (labels, with an adverse-event disclaimer), FHIR R4 export mappers.
   - Shown with source and retrieval date.
   - Kept apart from patient records.
5. Country/region settings and a pluggable regional medicine catalog.

### Phase 12 — Security, backup and restore ✅ (PR #12)
1. SQLCipher database encryption with a passphrase wrapped by Keystore; migration of the existing plain database.
2. Optional biometric unlock.
3. Encrypted full backup (database + documents) with a user passphrase, integrity checks, and restore tested on a clean install.
4. Exports: patient history PDF, CSV and JSON.
5. Audit log viewer for admins; key management and recovery documentation; logging review.

### Phase 13 — Polish and release
1. Lottie and onboarding animations, shared-element transitions, save effects, empty-state illustrations.
2. Proper date and time pickers everywhere; language and notification settings; About, privacy and terms screens.
3. Dashboard recent lists and mini charts; patient photos and clinic logo; archive UI; access-grant UI; camera capture.
4. Compose UI, navigation, theme and screen-size tests; accessibility pass.
5. Release preparation: signing setup (secrets outside the repo), R8 verification, versioning, release notes; optional module split.

### Known gaps to decide on
- Drug-interaction and dose checking needs a licensed database (not in the original spec).
- WHO 5–19 references and BMI-for-age (needs the same verification process as the 0–5 tables).
- Multi-device sync needs server-side identity; the current data model is ready for it.
