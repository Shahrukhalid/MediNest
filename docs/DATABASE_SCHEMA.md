# Database schema

Room is the source of truth. It runs over SQLCipher, so the whole file is encrypted (see SECURITY.md). IDs are UUID strings. Clinical rows are never deleted: they are marked entered-in-error, archived, or amended. Room exports the full schema JSON to `app/schemas/` during the build. Every version step has a hand-written, additive migration in `core/database/Migrations.kt`, tested from v1 to the current version on an emulator.

| Version | Phase | Tables or columns added |
|---|---|---|
| 1 | 1 | `audit_logs` (insert and read only) |
| 2 | 2 | `clinics`, `staff_users` |
| 3 | 3 | `patients`, `patient_contacts`, `patient_allergies`, `medical_conditions`, `staff_patient_access`, `consent_records` |
| 4 | 4 | `clinical_encounters`, `encounter_amendments`, `diagnoses`, `vital_signs` |
| 5 | 5 | `medications` (clinic catalog), `prescriptions`, `prescription_items`, `patient_medications` |
| 6 | 6 | `medical_documents` (metadata only; encrypted files live in app-private storage), `document_text`, `document_annotations`, `lab_reports`, `lab_results` |
| 7 | 7 | `feeding_logs`, `sleep_logs`, `growth_measurements`, `digestion_logs`, `vaccinations`, `developmental_milestones` |
| 8 | 8 | `appointments` (UTC instants plus IANA zone) |
| 9 | 10 | `ai_conversations`, `ai_messages`, `ai_analyses` |
| 10 | 11 | `ai_analyses.lab_report_id`, `ai_analyses.sources`, `reference_cache` (public reference data, no patient data) |
| 11 | 13 | `patients.photo_ref` (encrypted photo as `path\|sha256`) |
| 12–17 | 14–I | AI document summaries, audit hash chain, provider-scoped consent, provider/cost per message, `record_chunks`, `medication_reminders`, `medication_dose_logs`, `patient_alert_prefs` |
| 18 | Care expansion | Additive columns on `feeding_logs`, `sleep_logs`, `patient_medications`, `medication_reminders`, `medication_dose_logs`, `patient_alert_prefs`; new tables `active_sleep_timers`, `nutrition_logs`, `dietary_restrictions`, `hydration_logs`, `symptom_logs`, `physical_activity_logs`, `maternal_health_records`, `mental_wellness_logs`, `care_plans`, `care_plan_tasks` |
| 19 | Gap closures | `patients.gestational_age_weeks`, `medical_documents.encounter_id`, `lab_reports.encounter_id`, `appointments.series_id` / `recurrence_rule` / `recurrence_end_utc` |
| 20 | Chronic & preventive | `chronic_care_targets`, `chronic_metric_logs`, `preventive_items` |
| 21 | Caregivers & referrals | `family_caregiver_links`, `referrals` |
| 22 | Queue & rehabilitation | `clinic_visits`, `rehab_plans`, `rehab_exercises`, `rehab_sessions` |

## Key relationships
- `patients.clinic_id` → `clinics`. `patients.responsible_staff_id` → `staff_users`. Extra doctors are granted access through `staff_patient_access`.
- Encounters, vitals, diagnoses, prescriptions, documents, lab reports, pediatric logs, appointments and AI conversations all reference `patients(id)` with `ON DELETE RESTRICT`.
- `encounter_amendments` keep the previous value, the reason and the author for every change made after finalization.
- `lab_results` → `lab_reports`. A verified report is immutable.
- `ai_analyses` → `ai_messages`, and optionally to a lab report. Status is `DRAFT`, `APPROVED` or `REJECTED`. Only approved analyses appear in the patient history.
