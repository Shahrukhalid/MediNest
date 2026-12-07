# Handoff — where work stopped (2026-12-07)

Read this first, then `CONTRIBUTING.md` (owner rules, no AI attribution in commits or PRs).

## State of `main`
- All PRs up to **#35** are merged. CI (build, release, instrumented, backend, check) is green on main.
- DB version **17** (migrations in `core/database/Migrations.kt`).
- Toolchain: AGP 9.5 (built-in Kotlin), Gradle 9.6, Kotlin 2.4.0, KSP 2.3.4, Hilt 2.60.1, Room 2.7.2, LiteRT-LM 0.20.1.
- No hosted database: the app is offline-first (Room + SQLCipher on the device); `backend/` is an optional self-hosted AI proxy (Docker). Nothing needs migrating when the repo moves.

## Design system (use these, do not hand-roll styles)
`core/designsystem/`:
- `theme/Color.kt` — `BrandPalette` (Ocean #0EA5E9, Mint #10B981, Rose #EC4899, Deep Navy #0B1E3F …) and `BrandGradients` (Primary, Accent, Background, AiGlow).
- `theme/Type.kt` — Manrope (bundled OFL, `docs/licenses/Manrope-OFL.txt`).
- `component/Surfaces.kt` — `Modifier.glass()`, `GlassPanel`, `NeuCard`, `BrutalButton`, `GradientBackground`.
- `component/Clinical.kt` — `MediNestButton` (kinds Primary, Secondary, Critical, **Ai**), `StatusChip`, `StatCard`, `HeroCard`.
- `component/Premium.kt` — `GlassTabs`, `GlassSearchBar`, `TimeChip`, `LivePill`, `Modifier.shimmerSweep()`.
- `component/Overlays.kt` — `GlassAlertDialog`, glass `FilterChip`, `GlassBottomSheet`.
- `component/Forms.kt` — `FormField`, `GlassTextField`, `glassFieldColors()`.
- `component/Navigation.kt` / `Motion.kt` — `GlassTabBar`, `staggeredEnter`, `pressScale`, `AiOrb`, `AnimatedCount`.
All motion must check `MediNestTheme.reducedMotion`.

## Open items (in order)
1. **Repo moved to `nexonic-technologies/MediNest`** (2026-12-07). Old links redirect. Everyone runs once:
   `git remote set-url origin https://github.com/nexonic-technologies/MediNest.git`
2. **README refresh** — local branch `readme-refresh` (push it and open a PR): animated screenshot preview, download link, release workflow (`.github/workflows/release.yml`, publishes an APK on tags `v*`).
3. **Signed releases** — add repo secrets `MEDINEST_KEYSTORE_BASE64`, `MEDINEST_KEYSTORE_PASSWORD`, `MEDINEST_KEY_ALIAS`, `MEDINEST_KEY_PASSWORD`; without them the release workflow publishes a debug-signed *preview* APK. Then tag: `git tag v1.2.0 && git push origin v1.2.0`.
4. **Not yet verified on real devices**: on-device model load and speed, record-search quality, Google Places with a real key, and screens that need patient data (recent patients, vitals tiles, profile tabs, sheets). The CI emulator has no patient data.
5. Desktop app (Windows / Mac): **on hold** by owner decision.

## How we work
- One branch + PR per change; CI must be green; owner approves merges.
- Screenshots: copy a commit's tree onto branch `preview-screenshots` (keep its `screenshots.yml` and `scripts/capture_screens.py`); results are force-pushed to branch `preview-screens`.
- Never fabricate test results or claim production readiness.
