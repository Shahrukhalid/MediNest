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
- AI Copilot: reads every new verified lab report and scanned report, removing identifiers first. Sends a daily report notification (counts only) with draft daily patient reports. Off by default; consent and clinician approval are still required.
- Design refresh from the MediNest design showcase: personal dashboard header, hero card with "View schedule", three stat cards, AI Copilot card with a living AI orb, and a redesigned AI assistant (orb, greeting, suggestion pills, round send button).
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
