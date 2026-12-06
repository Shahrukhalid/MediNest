# Release guide

1. Set `versionCode` (integer, always increasing) and `versionName` in `app/build.gradle.kts`. Update `CHANGELOG.md`.
2. **Signing.** Create an upload keystore once and keep it outside the repository; `*.jks` and `*.keystore` are git-ignored. Provide these environment variables on the release machine, or as GitHub Actions secrets mapped to the same names:
   - `MEDINEST_KEYSTORE_FILE`
   - `MEDINEST_KEYSTORE_PASSWORD`
   - `MEDINEST_KEY_ALIAS`
   - `MEDINEST_KEY_PASSWORD`

   Without them, `assembleRelease` produces an unsigned APK (CI does this to verify R8).
3. Build with `./gradlew assembleRelease` (APK) or `./gradlew bundleRelease` (AAB for Google Play).
4. Before publishing, check:
   - The CI `release` job is green.
   - Install the release build on a test phone and try: first-run onboarding, setup, registering a patient, upgrading from the previous version (data kept, database still encrypted), and backup then restore on a second phone.
   - The privacy policy and terms (Settings → About) have been reviewed by the clinic's legal adviser. They ship as templates.
   - If AI is used, the AI proxy is deployed with HTTPS (`backend/README.md`).
5. Release builds remove debug logging and block screenshots.
