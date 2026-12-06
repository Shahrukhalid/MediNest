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
- Plus Jakarta Sans everywhere: every Material text style, chart labels and printed PDFs.
- Fix: dark-theme titles and headings were dark-on-dark.
- New app icon.
