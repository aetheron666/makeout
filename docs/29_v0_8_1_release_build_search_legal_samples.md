# MakeOut v0.8.1 — release build, search, Google Sign-In, legal and samples

This is a production bug-fix patch on top of v0.8.0. It keeps the package id
(`com.makeout.app`), the Supabase project/schema, the design tokens and the
existing screen structure. No library was upgraded except the Android Gradle
Plugin, which was required to make the release build work again.

## 1. Release build was broken (R8 vs Kotlin metadata)

### Symptom

`:app:assembleRelease` failed during `minifyReleaseWithR8` with

```
error occurred when parsing kotlin metadata
...
Should never be called
```

Debug builds were fine; only the minified release build failed. That is why the
release APK had not been produced.

### Cause

The project compiles with **Kotlin 2.2.21**, whose class files carry Kotlin
metadata version 2.2. AGP **8.9.2** bundles an R8 that cannot parse that metadata
version, so R8 aborted. This is a toolchain mismatch, not application code.

### Fix

`gradle/libs.versions.toml`: `agp = "8.10.1"`.

* Gradle stays at **8.11.1** (already compatible with AGP 8.10).
* Kotlin stays at **2.2.21**.
* No Compose, Ktor, Hilt, Supabase or Firebase version changed.
* No `@Keep`/`-dontwarn` shotgun was added; the real parser incompatibility was
  removed by using the R8 that supports the compiler in use.

### Result

`:app:assembleRelease` → **BUILD SUCCESSFUL**, with zero
`error occurred when parsing kotlin metadata` and zero `Should never be called`
lines. Output: `app/build/outputs/apk/release/app-release.apk`.

## 2. Search

### Server

`public.search_discoverable_profiles(query, limit, cursor)` (repaired in
migration `20261210_v0_7_3_discovery_search_repair.sql`, unchanged here):

* case-insensitive partial match on display name and interest names
  (`ilike '%q%'`), so `dev`, `DEV`, `na`, `aisha`, `reyan` all match;
* trims the query server-side (`btrim`) and rejects an empty one;
* only eligible profiles: onboarded, discoverable, not paused, not suspended,
  not deleted, at least one approved photo, not me, not blocked either way;
* still honours the demo gate (`demo_profiles_enabled`);
* keyset pagination on `(rank, id)` with an opaque `next_cursor`;
* returns `{ profiles, next_cursor, query }` and nothing from `auth.users`
  (no email, token, phone or private column is part of the JSON contract).

### Client

* `SearchViewModel.normalize()` trims and collapses internal whitespace, so
  `"  aisha  "` and `"aisha"` produce the same request.
* 2-character minimum, 40-character maximum, 320 ms debounce.
* Each request carries a `traceId`; a response whose trace no longer matches the
  active query is dropped, so a slow earlier request cannot overwrite newer
  results.
* Results are de-duplicated by profile id across pages.
* Explicit loading, empty ("No one found"), error with retry, and load-more
  states. No client-side filtering is used as a substitute for the server
  query, and no result is fabricated.

### New in v0.8.1

`SearchDiagnostics.kt` (debug only) logs one line per stage with the same
`traceId`: query normalisation, RPC start, HTTP/backend, row count, cursor,
empty/error. It is a diagnostic aid, not a behaviour change.

`supabase/tests/search_smoke.sql` re-runs the exact RPC as an authenticated
member and rolls back.

### Result

Server smoke test and on-device checks are recorded in §7. On the previously
attached device, `dev`, `DEV`, `na` (Naina/Sana/Vihaan) and `zzz` (honest empty)
all behaved correctly from the search screen, and a result opened the profile.

## 3. Google Sign-In (production path, no Firebase Auth)

Implemented with **Credential Manager**:

* `GetGoogleIdOption` with `serverClientId = BuildConfig.googleWebClientId`,
  `filterByAuthorizedAccounts = false`, `autoSelectEnabled = false`.
* A random raw nonce is generated per attempt; **Google receives the SHA-256
  hash** and **Supabase receives the raw nonce** for `signInWithIdToken`, which
  hashes it and compares. Passing the same value to both sides is the bug that
  makes Supabase reject Google tokens with a nonce mismatch.
* The ID token is exchanged with `supabase.auth.signInWithIdToken(...)`; tokens
  are stored through the existing session provider.
* No client secret in the app, no Firebase Authentication dependency, no
  account merge by email. If Supabase maps the Google identity to an existing
  email, that is Supabase's documented linking behaviour; the app itself never
  merges sessions.
* Email OTP is untouched and remains the default sign-in.
* With no `makeout.googleWebClientId` in `local.properties`, the button reports
  a clear "Google sign-in is not configured for this build" state instead of
  pretending to succeed.

Google Cloud / Supabase console actions still required are listed in
`docs/LEGAL_LAUNCH_REQUIREMENTS.md` §4.1 (OAuth clients, consent screen,
fingerprints).

## 4. UI fixes

### Text fields: full outline instead of an underline

Material 3's filled `TextField` draws a bottom indicator line whenever it is
focused. The app now uses one shared wrapper,
`core/designsystem/component/MakeOutTextField.kt`, which:

* keeps the same `TextField`, so input behaviour, validation, password
  transformation, keyboard types, icons and dimensions are unchanged;
* makes every indicator colour transparent in `makeOutTextFieldColors()`;
* draws a complete outline around the field with
  `Modifier.border(width, colour, shape)` — pink when focused, `Danger` when
  `isError`, the palette outline otherwise.

All app text fields were migrated: auth (email, OTP helper field), onboarding
(4), profile edit (5 plus the prompt editor), profile detail, settings/privacy,
and search. No raw Material `TextField` remains in `app/src/main`.

### Profile carousel respects the status bar

`ProfileDetailScreen` no longer uses a fixed top margin. The photo container is
`Modifier.fillMaxWidth().statusBarsPadding().height(520.dp)`, so the photograph
starts below the status bar on every device/notch, and the overlay controls use
the same consumed inset (no doubled top padding).

### Launcher icon crop

The artwork was not redesigned. `tools/adjust_launcher_icon.ps1` rescales the
existing foreground and monochrome layers by **0.94** about the canvas centre
(no vertical shift), and `tools/audit_launcher_icon.ps1` checks the result at
every density: maximum extent **31.95 dp** and **0 pixels** outside the adaptive
icon safe squircle. Backups of the pre-change layers are kept in
`tools/launcher-icon-backup/`.

## 5. Legal identity and privacy requests

* Operator is **Athros**, exactly, in the Privacy Policy and Terms.
* Version **1.1**, effective **9 December 2026**.
* `legal/legal.config.json` is the single source; `python tools/build_legal.py`
  renders `legal/dist/*.html` and `app/src/main/res/raw/legal_*.html`. The build
  fails on an empty referenced value or a surviving `{{token}}`, so a
  placeholder cannot ship.
* No address, registration number, phone number, email, DPO name or
  certification is invented. Everything genuinely unavailable is tracked in
  `docs/LEGAL_LAUNCH_REQUIREMENTS.md` as an owner/legal launch requirement
  (L1–L17).
* The documents publish no contact address on purpose: contact happens through
  the authenticated in-app flow, which also proves the requester controls the
  account.

### Privacy request flow

Migration `20261214_v0_8_1_privacy_requests.sql` (applied to the linked project)
adds `public.privacy_requests` with RLS. A member can choose **access**,
**correction**, **deletion**, **consent withdrawal** or **complaint**, add
4–8 lines of detail, and submit. The server:

* authenticates via `auth.uid()`, never accepts a user id from the client;
* issues a human-readable receipt (`MO-PRIV-…`);
* de-duplicates identical type+details submissions within 24 hours;
* stores status/history readable only by that member;
* exposes admin list/update functions to `service_role` only; a normal member
  calling them is refused;
* validates the request type and refuses anything else.

`PrivacySettingsScreen` renders the five categories, the detail field, the
receipt, the 30-day response copy and a "Your requests" history card.
`supabase/tests/privacy_requests_smoke.sql` covers submit, duplicate, readback,
admin denial, invalid type and cross-user isolation.

## 6. Fifty sample profiles

* **50** fixture profiles, ids `d0000000-0000-4000-8000-000000000001` … `…050`,
  **2 photos each (100 images)**, all 900×1200 JPEG.
* `is_demo = true`, `demo_seed_version = 'v0.8.1'`, and the app shows
  **"Sample profile - not a real member"** on discovery cards, search results
  and the profile page.
* The images are **generated synthetic illustrations** labelled
  `SYNTHETIC - NOT A REAL MEMBER`, not photographs of real people. There is no
  third-party licence and no personality right involved. Replacing them with
  licensed photographic portraits is tracked as owner item **L14** and needs no
  code change.
* `supabase/seed/demo_profiles.sql` is idempotent (upsert by id), writes no
  likes/matches/messages/views, and creates `@demo.makeout.invalid` auth rows
  with random passwords so nobody can sign in as a sample.
* `supabase/seed/cleanup_demo_profiles.sql` deletes only the reserved UUID range
  with `is_demo = true`, and aborts if any row in the range is not demo — it
  cannot remove a real account.
* `supabase/seed/sample_profiles_manifest.json` records SHA-256, byte size and
  provenance for all 100 files; `supabase/seed/SAMPLE_PROFILES.md` documents
  seeding, uploading, verifying, replacing and removing them.
* `supabase/tests/demo_profiles_verification.sql` returns the counts in one row.

## 7. Verification

| Check | Command | Result |
| --- | --- | --- |
| Release build | `./gradlew :app:assembleRelease` | BUILD SUCCESSFUL, no metadata errors |
| Debug build | `./gradlew :app:assembleDebug` | BUILD SUCCESSFUL |
| Unit tests | `./gradlew :app:testDebugUnitTest` | 234 tests, 0 failures |
| Legal render | `python tools/build_legal.py` | exit 0, operator `Athros`, no placeholders |
| Search smoke | `supabase/tests/search_smoke.sql` | `Aisha` (exact), `Aisha` (case-insensitive), `Aisha` (whitespace-trimmed), `Reyansh` (partial), `[]` (no such member) |
| Demo seed | `supabase/tests/demo_profiles_verification.sql` | 50 profiles, 50 discoverable, 100 approved photos, 50×2 photos, 226 interests, 0 matches, 0 demo swipes sent (11 received are pre-existing real test-account likes), demo gate on |
| Storage | recursive bucket listing vs `sample_profiles_manifest.json` | 100/100 demo objects present at `makeout-media/<id>/photos/`, 0 missing, 0 unexpected demo keys, no `<id>/<id>/photos` nesting, temporary `tmp-*` prefixes deleted; the bucket's other 24 objects are pre-existing real-member photos |
| Launcher audit | `tools/audit_launcher_icon.ps1` | 31.95 dp max, 0 px outside safe area |

## 8. Known gaps (honest status)

* **Device re-test was not possible at the end of this pass**: the previously
  attached device was not present (`adb devices` empty), so the new text-field
  outline, the carousel inset, the demo badge, the privacy form and the launcher
  icon were compiled and unit-tested but not re-seen on hardware in this final
  round. Earlier on-device search checks are recorded above.
* Google Sign-In cannot be exercised until an OAuth **Web** client id exists and
  the Android client fingerprints are registered; the code path and nonce
  handling are complete.
* Release is still **debug-signed** because no upload keystore exists (L17).
* Push/FCM and Nexconn realtime still need owner-side credentials; they were not
  part of this patch.
* `versionName`/`versionCode` fall back to `0.7.0`/`10` when `local.properties`
  does not set them. Set `makeout.versionName`/`makeout.versionCode` in the
  release configuration before publishing; this patch did not invent a version
  number.
