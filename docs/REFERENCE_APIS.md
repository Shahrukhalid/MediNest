# Medical reference APIs and FHIR (Phase 11)

## Principles
- Reference data is **not patient data**. It is cached in its own table (`reference_cache`) and never joined to or written into patient tables.
- Lookups are **off by default**. An administrator turns them on in Settings → Medical references and sets the clinic country (ISO 3166 code).
- Only a medicine name or an RxNorm concept ID leaves the device. No patient information is sent.
- Every result shows its **source** and **retrieval date**. If the device is offline, a saved copy is shown and labeled as one.
- Saved copies are refreshed after 30 days. Administrators can clear them.
- U.S. sources show a warning when the clinic country is not the U.S.: product names, strengths and availability may differ.
- Adverse reactions are shown with a notice that labeling or reports do not prove the medicine caused an event.

## Sources
| Interface | Implementation | Endpoint |
|---|---|---|
| `DrugTerminologyService` | `RxNormClient` | `https://rxnav.nlm.nih.gov/REST/drugs.json?name=…` (public, no key) |
| `DrugLabelService` | `OpenFdaLabelClient` | `https://api.fda.gov/drug/label.json?search=openfda.rxcui:"…"&limit=1` (public; a key is only needed for higher request rates) |

### Adding a regional catalog
1. Implement `DrugTerminologyService` (and `DrugLabelService` if the catalog publishes product information) for the national catalog.
2. Add a `ReferenceSource` entry with its country.
3. Return it from `ReferenceRepository.sourcesFor(settings)` for that country.

The clinic's own medicine catalog (Phase 5) stays the primary list for prescribing.

## HL7 FHIR R4 export
Patient profile → **Export FHIR** writes one `collection` Bundle (`application/fhir+json`) to a file the user chooses. It contains:

| Resource | Notes |
|---|---|
| `Patient` | Name, MediNest patient number, birth date, gender, phone and email |
| `AllergyIntolerance` | Active allergies |
| `Condition` | Active and resolved conditions |
| `Observation` (vital signs) | LOINC codes and UCUM units; blood pressure as panel 85354-9 with systolic and diastolic components |
| `Observation` (laboratory) | Verified results only, using the test name as printed by the laboratory (not mapped to LOINC), with the laboratory's reference range |
| `MedicationStatement` | Active and stopped medicines |

The export contains identifiers because it is meant for another clinical system. It requires both clinical and demographic access to the patient, and every export is recorded in the audit log.
FHIR import and consultations as `Encounter` resources are not included yet.
