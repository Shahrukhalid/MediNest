# MediNest security and privacy design

MediNest is designed to support healthcare privacy obligations. It does **not** claim HIPAA, GDPR or any local regulatory compliance; that requires a formal assessment of the whole deployment.

## Keys

| Key | Generated | Stored | Protects | Leaves the device? |
|---|---|---|---|---|
| Keystore wrapping key | First launch, AES-256 in Android Keystore (hardware-backed where available) | Android Keystore, non-exportable | The data key | Never |
| Data key | First launch, random AES-256 | `no_backup` storage, wrapped by the Keystore key | Documents, secret files (AI token, database key) | Never |
| Database key | First launch after Phase 12, random 256-bit | `no_backup` secret file, AES-256-GCM under the data key | The SQLCipher database | Never |
| Backup key | Each backup, PBKDF2-HMAC-SHA256 (600,000 iterations, random salt) from the backup password | Not stored | One backup file | Only the encrypted backup file leaves |

The Keystore does not encrypt the database itself. SQLCipher (AES-256, `net.zetetic:sqlcipher-android`) encrypts it with the database key, and the Keystore protects that key.

## Database encryption
- Room opens the database through SQLCipher's `SupportOpenHelperFactory` using a raw 256-bit key.
- Installs created before Phase 12 are encrypted once at startup with `sqlcipher_export`. The encrypted copy is fully written before the plaintext file is deleted.
- **Lost key:** if the Keystore is reset (for example after some device restores or a factory reset), the key cannot be recovered. MediNest moves the unreadable database aside (`medinest.db.unreadable-<time>`; never deleted) and starts empty, so the clinic can restore from an encrypted backup.
- **Rotation:** not automatic. Rotating means re-encrypting with a new key (`PRAGMA rekey`), which is planned with multi-device sync. For now, restoring a backup onto a fresh install produces new device keys.

## Documents
AES-256-GCM per file under the data key, in app-private `no_backup` storage. A SHA-256 of the original is verified on every read. Originals are never modified.

## Sessions and biometrics
- Sessions are in memory only and lock after 5 minutes without interaction. Passwords use PBKDF2 hashing with lockout after repeated failures.
- **Biometric unlock** is optional per device and requires strong (Class 3) biometrics.
  - It can only resume a session that was locked on this device within the last 12 hours, and only if the account is still active.
  - It is a presence check. After sign-out or an app restart, the password is always required.
  - Each biometric unlock is audited.
- Release builds set `FLAG_SECURE`, which blocks screenshots and the recent-apps preview.

## Backups
- **Contents:** a plaintext export of the database plus every original document, zipped with a manifest of SHA-256 hashes.
- **Encryption:** the whole file is encrypted with AES-256-GCM in 64 KiB chunks under the backup key. The chunk nonces and associated data bind each chunk's position and mark the last chunk, so editing, reordering, truncating or appending is detected.
- **Working files:** plaintext working files exist only in app-private `no_backup` storage during backup or restore and are deleted afterwards.
- **Restore steps:**
  1. Verify the password, every chunk and every manifest hash.
  2. Re-encrypt the documents and the database with this device's keys.
  3. Swap the database and restart the app.
  If anything fails before the swap, current data is untouched.
- **Who may restore:** on a clean installation (no accounts yet) anyone can restore. Otherwise only users with backup rights.
- **Not included:** device settings (theme, AI proxy settings and token, reference settings, biometric opt-in). Reconfigure them after a restore.
- **Recovery requirement:** keep the backup file and its password. MediNest cannot recover a forgotten backup password.

## Audit trail
- Every sign-in, sign-out, patient view and change, clinical entry, AI request and review, export, backup, restore and biometric unlock is logged with actor and time.
- The audit DAO has no update or delete methods. Administrators can view the log in Settings → Audit log.
- The log is not yet tamper-evident: there is no hash chain, so someone with the database key could alter it.

## Logging and third parties
- No analytics or crash-reporting SDKs. No patient data is logged.
- Release builds strip verbose, debug and info logs (`proguard-rules.pro`).
- AI and reference lookups follow `AI_INTEGRATION.md` and `REFERENCE_APIS.md`: explicit consent for AI, no identifiers sent, only medicine names sent for reference lookups.

## Exports
- CSV, FHIR JSON and printed or PDF history contain identifiable data and are **not encrypted**.
- Exports require clinical and demographic access (CSV needs backup rights), and every export is audited.
- CSV cells starting with `= + - @` are prefixed to prevent spreadsheet formula injection.

## Phase B hardening
- **Credential vault:**
  - API keys and gateway tokens are encrypted with Google Tink AES-256-GCM. The keyset is wrapped by an Android Keystore master key (`TinkCredentialVault`), and files live in `no_backup` storage.
  - Each secret is bound by associated data to its clinic, owning account and provider. A file copied into another slot does not decrypt.
  - Never stored in Room or plain DataStore, never logged, never in backups or exports.
  - The settings screen shows only a masked value.
  - The clinic gateway token from older versions is moved into the vault automatically.
  - Keys are decrypted in memory when used, so a rooted or compromised device can still expose them. High-security clinics should use the clinic gateway, which keeps provider keys off phones.
- **Provider-scoped consent:**
  - Each AI consent record names the provider it covers (`provider_scope`).
  - A consent for one provider never authorizes sending data to another.
  - Records from before this change cover only the clinic gateway, the only provider that existed when they were given.
  - The consent dialog names the recipient (provider and gateway host) and says that using one's own API key does not by itself guarantee privacy.
- **Tamper-evident audit log:**
  - Every new entry stores `prev_hash` and `hash` (SHA-256 over the previous hash and the entry's fields), written in one transaction so concurrent writers cannot fork the chain.
  - Settings → Audit log → "Verify integrity" recomputes the chain. Any edited, inserted or removed entry inside the chain is detected.
  - Limits: entries from before v13 are not chained. Someone with the database key and full control could rebuild the whole chain or truncate its newest entries; exporting hashes off the device would detect that, which is planned with the gateway.
- **Backend:** named client tokens, a daily cap per client, and a metadata-only audit log (see `backend/README.md`).
- **App source:** contains no logging calls. A unit test enforces this.
