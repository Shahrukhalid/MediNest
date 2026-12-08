# Changelog

## 1.0.0-rc1
First complete release candidate. It covers all 13 phases of the specification.
- Phase 1–3: architecture, design system, local authentication, clinic and staff roles, patient directory and profiles.
- Phase 4–5: consultations with audited amendments, diagnoses, vital signs, medications and prescriptions with allergy warnings.
- Phase 6–7: encrypted documents, OCR, verified lab reports, pediatric care with WHO growth standards.
- Phase 8–9: calendar with offline reminders; analytics and PDF reports.
- Phase 10–11: optional AI assistant through a clinic-hosted proxy, lab explanations, period summaries, RxNorm and openFDA references, FHIR R4 export.
- Phase 12: SQLCipher database encryption, biometric unlock, encrypted backup and restore, CSV export, audit log viewer.
- Phase 13: date and time pickers, onboarding, save animation, dashboard trends, patient photos, clinic logo, archiving, access grants, camera capture, About, privacy and terms screens, Compose UI tests, release build configuration.

## 1.1.0-beta1 (Phase 14)
- Report review: reads every new verified lab report and scanned report, removing identifiers first. Sends a daily report notification (counts only) with draft daily patient reports. Off by default; consent and clinician approval are still required.
- Design refresh from the MediNest design showcase: personal dashboard header, hero card with "View schedule", three stat cards, Report review card with a living AI orb, and a redesigned AI assistant (orb, greeting, suggestion pills, round send button).
- Colour themes: Emerald, Medical blue, Royal purple, Sunset orange, each in light and dark.
- Interactive motion: spring press on cards and quick actions, counting statistics, AI orb that swirls while working. All of it respects reduced motion.
- Plus Jakarta Sans everywhere (replaced by Manrope in 1.2.0).
- Fix: dark-theme titles and headings were dark-on-dark.
- New app icon.

## 1.2.0 (unreleased, on main)
- On-device AI (LiteRT-LM): MedGemma / Gemma offline models, benchmark, device tier detection (PRs #22, #24, toolchain #23, #25).
- On-device record search with EmbeddingGemma; passages are only added for on-device providers (PR #26).
- Glassmorphism UI, motion, "MediNest Assist" floating assistant everywhere (PRs #27, #28).
- Patient activity feed, medication reminders and dose logs, per-patient alerts, DB v17 (PR #29).
- Animated charts and medication / record timelines (PR #30). Daily patient and clinic reports (PR #31).
- Nearby hospitals and pharmacies via Google Places with the clinic's own key (PR #32).
- MediNest Professional redesign: Manrope, Ocean Blue / Green Mint / Rose Pink on Deep Navy, brand gradients, gradient pills, glass edges, 0.97 press, 280 ms screen transitions (PR #33).
- Screen layouts: dashboard search and recent patients, sliding profile tabs, vitals tiles, live Offline mode pill, animated lists (PR #34).
- Glass dialogs (31), bottom sheet, filter chips (39), text fields, calendar polish, empty / loading / error states (PR #35).

## 1.4.0 (Clinical & Patient Care Expansion)
- **Phase A (Reliability & Audit Fixes):** Fixed `TextDocumentPrinter` small-print style, daily report SQL chunking & solid-food/diastolic queries, WorkManager reminder cancellation on medication discontinue/cancel, transactional dose-log decrement, photo/logo encrypted backup & restore, WHO head-circumference table bounds, and reduced-motion guards.
- **Phase B (Gap Closures, DB v19):** Bundled WHO BMI-for-age (0–5y) and WHO Reference (5–19y height, BMI, weight 5–10y) tables; prematurity-corrected growth (<37w gestation under 24 months); age-specific AHA PALS / Fleming pediatric vital bands; consultation-linked documents & lab reports; recurring appointment series + reminder deep links; HL7 FHIR R4 Bundle import; SQLCipher `PRAGMA rekey` database key rotation; explicit `DATA_PROCESSING` consent management; Dashboard recent consultations/reports; Urdu (`values-ur`) RTL string support.
- **Phase C (Clinical Workflows, DB v20–v22):** Chronic disease targets (clinician-approved) & metric tracking (diabetes, hypertension, asthma, CV risk cues); Preventive healthcare schedules, screenings & family history; Family & authorized caregiver links with explicit consent revocation; Specialist referrals with priority & outcome tracking; Clinic queue, triage acuity, pending lab review inbox & discharge workflow; Physiotherapy & rehabilitation plans (clinician-approved) with mobility/pain scoring; Advanced Clinical AI v2 (Voice-to-SOAP drafts, coding suggestions, Prescription OCR parser draft, grounded CDS checks).

## 1.4.1
- Phase C hardening: rehab sessions and chronic metrics must reference the same patient's active plan or target; no re-approval of targets or rehab plans; discharge requires a summary and discharged visits are locked; archived patients stay read-only for referrals and rehab exercises.
- Exported Room schemas (v18, v19, v22) are now tracked.

## 1.7.0
- Redesign, part 4: statistic cards are centred with a solid coloured icon disc and count up; hero cards use the full teal gradient with soft light discs; the AI assistant header takes the violet assistant identity.
- Redesign, part 3: the AI assistant replaces the "AI is turned off" dead end with a one-step setup card: run a private model on this phone (recommended), or connect a key (Gemini, OpenAI, Claude, OpenRouter or the clinic gateway). The card disappears once the chosen provider is ready.
- Redesign, part 2: first launch offers three ways to start, shown as animated cards: Clinic or hospital, Doctor (independent), and Personal & family. Family mode names the Patients tab "Family", hides the clinic queue, staff and billing, and uses family wording during setup. Switch any time in Settings > Workspace.
- Searchable time-zone and country pickers replace typing a time-zone ID (setup and clinic settings). Picking a country suggests its time zone and sets the default invoice currency.
- Redesign, part 1 (design system): Plus Jakarta Sans replaces Manrope; teal-and-navy palette with mint highlights and violet reserved for AI; lighter light-theme backdrop and a deep ocean glow in the dark theme; teal-to-navy primary buttons and teal hero cards.
- New Nest logo (home outline holding a one-stroke heart that ends in a stethoscope bell) as the launcher icon (with a themed-icon layer), sign-in header and splash.
- First-run intro opens on a branded splash: pulsing logo, wordmark, tagline and a stethoscope that draws itself in.

## 1.6.0
- Optional Google Drive backup and restore (Settings > Backup, and on the first-launch screen): uses Google's AuthorizationClient with the `drive.appdata` scope only, uploads the same password-encrypted backup as a local backup, keeps the newest 5, and never stores the access token. Can be skipped entirely.
- About page: contact and queries go to info@nexonictechnologies.com; the privacy notice lists the same address and explains the Drive backup.

## 1.5.1
- Google Play readiness: compile and target SDK raised to 36 (Android 16), which Google Play requires for new apps and updates since 31 August 2026.
- Signed releases now also attach an Android App Bundle (`.aab`) for Play Console uploads, next to the APK.
- `.signing/` is ignored by git so the upload keystore and its passwords can never be committed.

## 1.5.0
- Insurance and billing (DB v24): patient insurance coverage with validity and a primary payer; invoices with line items, discount, per-clinic invoice numbers (INV-000001), payments (cash, card, bank, mobile wallet, insurance) with partial/paid status, admin-only void with reason, and printable invoices. Amounts are stored in minor units.
- Patient visit summary: a plain-language printout for the patient after a finalized consultation, with English or Urdu headings; leaves out examination findings, assessment, internal notes, codes and unconfirmed diagnoses.
- Patient profile (DB v23): emergency information and identifiers (national ID/CNIC, passport, masked by default), preferred language, organ donor, advance directive and a critical alert banner; patient tags and red alert flags; surgical history with entered-in-error; social history (smoking with pack-years, alcohol, substances, occupation, activity, diet, living situation).
- Security: FHIR and patient CSV exports are written as AES-256 password-protected ZIP files (zip4j); the password is never stored and is cleared from memory after the write.
- Security: front-desk check-in no longer stores clinical triage notes; completed or cancelled referrals can't change status; backend audit log records rate-limit rejections; removed unsafe `!!` in config parsing, model state and staff screen.
- First-launch setup asks how MediNest will be used: **Clinic or practice** (clinic details, administrator, staff roles, clinic queue) or **Individual practitioner** (one doctor account with administrator rights, practice named after the user unless given a name, staff management and clinic queue hidden). The mode can be switched in Settings > Workspace. Existing installs default to clinic mode.
