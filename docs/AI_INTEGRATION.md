# AI integration (Phase 10)

## Architecture
App → **clinic-hosted proxy** (`backend/`) → OpenRouter `https://openrouter.ai/api/v1/chat/completions`.

The app holds only:
- the proxy address (https only; cleartext is disabled by network security config);
- a per-install client token, encrypted with the Keystore-wrapped data key and never backed up.

## Safeguards (enforced in `AiRepository`, not just the UI)
- **Off by default.** Only administrators (`CONFIGURE_AI`) can enable it or change models. Users need `USE_AI` (doctors).
- **Consent:** patient data is sent only when the latest `AI_SHARING` consent record is *granted*. Recording or withdrawing consent is audited.
- **Minimum necessary, pseudonymized:**
  - The clinician selects categories (age/sex, allergies, conditions, medicines, recent vitals, verified labs with lab reference intervals, recent finalized consultations, WHO growth z-scores).
  - The context type (`PatientFacts`) has no fields for name, patient number, contact details or address.
  - A preview shows the exact text before sending.
- **No patient mixing:** each conversation is bound to one patient (or none, for general questions), and context is rebuilt per request from that patient only, after the access check.
- **Sources:** every answer stores the list of records used, which the clinician can expand.
- **Separation:** AI messages live in `ai_messages`. **Save as draft** creates an `ai_analyses` row with status `DRAFT`; only a user with `WRITE_CLINICAL_NOTES` can approve or reject it (audited). AI never prescribes, changes doses or alters records.
- **System prompt:** use only the provided data, never invent values, no diagnosis or prescribing, lab values only against supplied intervals, no adult ranges for children, structured headings, and a mandatory "AI-generated draft — requires clinician review" ending.

## Models and resilience
- **Model list:** comes live from the proxy (`/v1/models`); nothing assumes a free model stays available.
- **Model chain:** app default → app fallbacks → proxy `FALLBACK_MODELS`. If a model is unavailable before any text arrives, the next one is tried.
- **Rate limits:** shown with the retry delay.
- **Stop:** cancels the HTTP call; the proxy aborts upstream; partial answers are not saved.
- **Token usage:** recorded per answer from OpenRouter's usage block; totals appear in AI settings.

## Not included
- No working backend URL or credentials (each clinic deploys its own proxy).
- AI report analysis and medical reference APIs come in Phase 11.

## Lab report explanation and period summaries (Phase 11)
- **Explain verified results with AI** is available on a lab report only after its values are verified.
- What is sent: verified values, units, the laboratory's own reference interval and flag, the interval comparison and changes calculated by `LabMath`, plus age and sex.
- What is never sent: name, patient number, contact details or the laboratory's name.
- The answer is stored as a `DRAFT` row in `ai_analyses`, linked by `lab_report_id` and listing its sources (each result with page, and each calculated change). A clinician with note-writing rights approves or rejects it.
- Approved summaries appear under **Clinician-approved AI summaries** in the patient's History tab.
- **Period summaries:** the assistant can limit vitals, labs, consultations and growth to the last 30 days, 90 days or 12 months. Allergies, conditions and current medicines are always the current list, and the context says so.
