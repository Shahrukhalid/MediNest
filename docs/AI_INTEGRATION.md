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

## AI Copilot (Phase 14)
The copilot is off by default. An administrator who can also use the AI assistant turns it on in Settings → AI assistant settings → AI Copilot. Background work then runs with **that person's permissions**, and every request is audited under their name.

| Feature | What it does |
|---|---|
| Read every new report | When a lab report is verified, the copilot explains it, using the same pipeline as the manual button. When a scanned report's text extraction finishes (radiology, ultrasound, letters; not lab reports), it summarizes the text. Work starts as soon as the device is online and only covers items created after the copilot was turned on (at most 7 days back). Each item is analyzed once. |
| Daily patient report | A WorkManager job runs at the chosen hour. It writes a draft daily report for each patient with new results, finalized visits or vitals in the last 24 h (at most 10 patients). It then posts a notification with counts only: appointments today, reports analyzed, drafts to review. Patient names never appear, and the lock screen shows only "MediNest daily report ready". |

Safeguards:
- **Consent:** patients without recorded AI consent are skipped silently.
- **Identifiers:** before scanned-report text is sent, `Redactor` removes the identifiers MediNest knows: name tokens, patient number, date of birth in common formats, address, email, and any run of 10 or more digits (phones, national IDs). Lab values and reference ranges are kept. Redaction is best effort; it cannot remove identifiers MediNest doesn't know, such as a relative's name.
- **Review:** everything the copilot writes is a `DRAFT` that a clinician must approve before it appears in the patient history.

## AI Hub provider layer (Phase C)
`core/ai/AiHub.kt` defines one interface for every inference mode:

```
AiOrchestrator ── active provider (user's choice, stored as an id)
    └── AiProvider: status · validateCredentials · models · capabilities · modelChain · stream · recipientDescription
          └── ClinicGatewayProvider (Mode D, the existing proxy; behaviour unchanged)
          (next: OpenRouterProvider with the user's key, Gemini, OpenAI, Anthropic, custom endpoint, offline)
```

- Providers are registered with Hilt `@IntoSet`. Request and response conversion stays inside each adapter, so there are no switches on provider names elsewhere.
- **No silent switching:** the orchestrator uses only the provider the user selected. Fallback is limited to that provider's own configured models, and changing provider is an explicit action (`select`).
- **Consent:** checked against the active provider's id (`provider_scope`). Each AI message records the provider that produced it (DB v14), so a conversation's history stays attributable after switching.
- **Capabilities:** unknown capabilities are `null`, never guessed. The gateway reports only streaming and context length.
- **Errors:** providers report problems as `AiError` (disabled, not configured, unauthorized, rate limited, model unavailable, network, upstream), which the UI shows as messages.

## OpenRouter with your own key (Phase D, Mode B)
Settings → AI assistant settings → **AI provider** is available to every user who can use AI. The choice is per account.

| Step | What happens |
|---|---|
| Save key | The key is checked first with `GET https://openrouter.ai/api/v1/key` and stored only if OpenRouter accepts it. It goes into the Tink credential vault, bound to this clinic and account. The screen shows only a masked value. Replacing and deleting are supported, and deleting returns the account to the clinic gateway. |
| Key status | Shows label, free tier, credit limit, remaining credit, usage and rate limit, whatever OpenRouter reports for the key. |
| Models | The live catalogue comes from `GET /api/v1/models`. It is cached for 24 h and can be refreshed, and is searchable. Each model shows free or paid (only when both prices are listed as 0, or not), context length, image and audio input, tools and JSON output, all from OpenRouter's metadata. Unknown values are not shown. |
| Model choice | The first selected model is used and up to three more act as fallbacks, all within OpenRouter. MediNest never switches to another provider. |
| Test | Sends a fixed prompt with no patient data and shows the reply, tokens and cost. |
| Chat | Streams over SSE with cancellation. Requests ask for usage accounting, so the token counts and the cost OpenRouter reports are stored with each answer and shown under it. |
| Errors | 401 means invalid key, 402 means no credits or key limit reached, 429 means rate limited (Retry-After is honoured), and 403 or 404 means the model is unavailable. These are shown as messages. |
| Consent | Patient consent is recorded per provider. Consent for the clinic gateway does not cover OpenRouter. The consent dialog names OpenRouter and says it forwards the request to the company that runs the chosen model. |

- The administrator can switch personal keys off for the clinic ("Allow staff to use their own AI keys").
- Background copilot work has no signed-in user, so it always uses the clinic gateway.
- JSON mode is passed through only when requested; the app does not use tool calling yet.

## Direct providers with your own key (Phase E, Mode C)
Each provider has its own adapter in `core/network/ProviderApis.kt`, built from the provider's official API reference (checked 6 Dec 2026). Each one plugs into the AI Hub as a `ByokProvider`, with the same per-account vault key, validation, model list, model choice, test and consent handling as OpenRouter.

| Provider | Authentication | Chat (streaming) | Models / key check | Capabilities shown |
|---|---|---|---|---|
| Google Gemini | `x-goog-api-key` header | `POST v1beta/models/{id}:streamGenerateContent?alt=sse`. The system prompt is sent as `systemInstruction`, assistant turns use role `model`, and JSON mode sets `responseMimeType` | `GET v1beta/models` (only models supporting `generateContent`). An invalid key returns 400 or 403 | Context window (`inputTokenLimit`), streaming |
| OpenAI | `Authorization: Bearer` | `POST v1/chat/completions` with `stream_options.include_usage` | `GET v1/models`. Ids that are clearly not chat models (embeddings, speech, image, moderation, realtime) are hidden | Streaming only. The endpoint reports nothing else, so other capabilities stay unknown |
| Anthropic | `x-api-key` and `anthropic-version: 2023-06-01` | `POST v1/messages` with `stream: true`, the system prompt as top-level `system`, and `max_tokens` (required). Reads `message_start`, `content_block_delta`, `message_delta` and `error` events | `GET v1/models` | Streaming |
| Custom endpoint | `Authorization: Bearer` | Same as OpenAI | Same as OpenAI | Same as OpenAI |

- Usage: token counts are stored when the provider reports them. Cost is shown only when the provider reports it, which today means OpenRouter only.
- Custom endpoints are checked by `EndpointGuard`:
  - https only, with no credentials in the URL;
  - `localhost`, `.local`, loopback, private, link-local, unique-local and multicast addresses are refused (DNS is resolved when the address is saved);
  - DNS rebinding after saving is not handled.
  - Clinics that need an internal server should use the clinic gateway.
- Consent: each provider has its own consent scope (`gemini`, `openai`, `anthropic`, `custom`).

## AI settings screens (Phase F)
- **AI settings (hub):**
  - The active provider and model, with the AI orb.
  - Every provider with its status: In use, Ready, Set up, Off, or Off by admin. Each provider is labelled "Online" or "On this device".
  - Offline medical AI shown as "Not available yet". Nothing is faked.
  - 30-day usage per provider: answers and tokens, plus cost when the provider reports it.
  - A privacy and safety summary.
  - For administrators: the personal-key policy and a link to the clinic gateway and Copilot settings.
- **Provider page** (`ai-provider/{id}`):
  - Connection: the endpoint for custom providers; the masked key with Check and Remove; the last check result with its time; replacing the key.
  - "Use this provider", which never switches automatically.
  - Models: search; filters for free, images, tools and JSON (only on values the provider reports); ordered selection where the first is used and the rest are fallbacks within this provider; a test with no patient data showing tokens and cost.
- The clinic gateway page keeps the administrator configuration and the Copilot.

## Offline model installation (Phase G, Mode A, first part)
The model is **not bundled** in the APK. MedGemma 2 E4B is about 4.7 GB, larger than Play's 1.5 GB limit per AI pack. An AI administrator installs it from Settings → AI settings → **Offline medical AI**.

1. **Device check:**
   - Shows memory, free memory, free storage, CPU ABI and thermal state.
   - Tiers: Recommended (12 GB or more), Minimum (8 GB, MedGemma may be slow), Unsupported (not 64-bit ARM, low-RAM device, or under 8 GB). Installation is blocked on Unsupported phones.
   - This is a hardware check only. Speed must be benchmarked on real phones.
2. **Install from a direct HTTPS link:**
   - The link can be the clinic's own server or a Hugging Face `resolve` link. Hugging Face needs the user's access token after accepting the model licence.
   - The link must pass the same public-HTTPS guard as custom endpoints.
   - The download runs as a WorkManager foreground job (data-sync type, progress notification). It can be set to Wi-Fi only, retries with backoff, and resumes interrupted downloads with HTTP Range. If the server does not support ranges, the file restarts from zero.
   - The token is stored in the vault, sent only to the link's own host (OkHttp drops it on cross-host redirects), and deleted after installation.
3. **Or import a file already on the phone** through the system file picker.
4. **Integrity:** every file must match a SHA-256 checksum before it is installed: the one the admin enters, or Hugging Face's published checksum (`X-Linked-Etag`). Files that cannot be verified, or do not match, are refused and deleted.
5. **Storage:** files go in `noBackupFilesDir/models` (private, not backed up), with a manifest recording size, SHA-256, source host and install time. The admin can cancel, remove or replace the model.

## On-device answers (Phase G, Mode A, second part)
- Provider `on_device` ("On this phone (MedGemma)"). `sendsDataOffDevice = false`. It appears in the AI hub list and opens the Offline medical AI page.
- **Runtime:** LiteRT-LM Android (`com.google.ai.edge.litertlm:litertlm-android`, pinned in the version catalog).
  - The engine loads the verified `.litertlm` file, trying the GPU first and then the CPU. It keeps a kernel cache in `cacheDir/litertlm`. Loading is done once and kept while the app runs; removing the model unloads it.
  - Each request creates a new conversation: system turns become the system instruction, earlier turns the history, and the last user turn the prompt. Sampling is low temperature (0.3, top-k 40, top-p 0.95). Output is streamed and cancelling the request cancels generation.
- **Refusals:** no model installed (Not configured), unsupported phone (Disabled), phone too hot (busy, try later). It never switches provider silently.
- **Speed test:** "Test speed on this phone" runs a fixed non-patient prompt and shows the time to first text (including the first load) and characters per second. These are measurements on that phone, not claims.
- **Limits:**
  - Not clinically validated.
  - No image input yet.
  - The context window of the converted model limits how much patient history fits.
  - Behaviour on 8 GB phones must be checked on real devices; a lighter fallback model is still planned.
  - LiteRT-LM 0.20.1 (December 2026), on AGP 9.5, Gradle 9.6 and Kotlin 2.4 (PR #25). Earlier phases used 0.10.2 because the old toolchain could not compile or dex newer releases.

## Lighter offline model (Phase G, part 3)
- **Model catalogue** (`OfflineModels`), with one model installed at a time:
  - **MedGemma 2 E4B:** medical; minimum 8 GB of memory, 12 GB recommended. Health AI Developer Foundations terms.
  - **Gemma 4 E2B:** general, not medically tuned; minimum 6 GB, 8 GB recommended. Apache 2.0. The public Hugging Face link (`litert-community/gemma-4-E2B-it-litert-lm`) can be filled in with one tap; its checksum comes from Hugging Face.
- **Recommendation per phone:** MedGemma where it is recommended (12 GB or more), otherwise Gemma 4 E2B. MedGemma stays installable on 8 GB phones, with a "may be slow" warning.
- **Gating:** each install and each answer is gated by the chosen model's own memory rule.
- **Warning for the general model:** when it is installed, the app says it is not trained for medicine and is for drafting and summaries only, with every clinical statement to be checked.
- **Still to do on real phones:**
  - Run "Test speed on this phone" on an 8 GB and a 12 GB device for each model and record the results here.
  - Confirm that both `.litertlm` files load on the pinned LiteRT-LM version.

## Search in patient records (Phase H)
- **Purpose:** before the on-device model answers in a patient conversation, MediNest searches that patient's own records on the phone and adds the most relevant passages, labelled `[P1]`, `[P2]`… so the answer can cite them.
- **What is searched:** finalized consultations (all note fields) and the text of non-archived documents (OCR pages and notes).
- **Passages:** records are split into passages of about 700 characters with a small overlap. They are stored in the encrypted database (`record_chunks`, DB v16, migration 15→16) and refreshed per patient on each question. Only new or changed passages are embedded again.
- **Ranking:**
  - **Meaning-based:** EmbeddingGemma 2 through LiteRT-LM `EmbeddingEngine`, ranked by cosine similarity. Google's task prefixes are used: `task: search result | text:` for passages and `task: search query | text:` for questions.
  - **Keyword:** BM25 when the embedding model is not installed.
- **Installing the embedding model:** it has its own storage slot next to the chat model, from the public `litert-community/embeddinggemma-2-740m-litert-lm` link. The checksum comes from Hugging Face and the download is resumable, as for the chat model. Size is about 1 GB, an estimate not yet confirmed.
- **Privacy rule:** passages contain raw record text, which may include names or other identifiers. They are therefore only added when the active provider keeps data on the phone (`sendsDataOffDevice = false`). They are never sent to online providers, which still receive only the pseudonymized, clinician-selected context.
- **Not yet measured:** retrieval quality on real clinical records, and how long embedding takes on phones.

## Advanced Clinical AI Tools (v1.4.0)
- **Voice-to-SOAP & Dictation Drafts:** Android `RecognizerIntent` dictation (with offline text dictation dialog fallback) pre-fills a structured Subjective/Objective/Assessment/Plan draft prompt. Saved outputs remain `DRAFT` rows in `ai_analyses`.
- **Medical Coding & Grounded CDS Checks:** Dedicated `QuickAction` prompts generate non-authoritative candidate ICD-10 / SNOMED CT code lists and source-grounded monitoring cues bounded strictly to clinician-selected patient context.
- **Prescription OCR Draft Parsing:** `PrescriptionOcrParser` extracts candidate medication names, strengths, and frequency cues locally from OCR text with explicit `"OCR-extracted draft — verify against original prescription before prescribing"` provenance; nothing is written into `prescriptions` or `patient_medications` without clinician review.
