# MakeOut

A native Android dating and friendship app built with Kotlin, Jetpack Compose
and a real Supabase backend. Dark, neon, gesture-first discovery; real accounts,
real matching, real messaging, real moderation.

![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF) ![Compose](https://img.shields.io/badge/Compose-BOM%202025.01-4285F4) ![Supabase](https://img.shields.io/badge/Backend-Supabase-3ECF8E)

## v0.8.0 highlights — paid Super Likes, GitHub updates, consent and location

* Super Likes now follow the real price: one free per rolling seven days, then
  exactly 30 Hearts from the server-side wallet. The transaction locks the wallet,
  is idempotent, and refuses a repeat Super Like to the same person without a
  second charge. Incoming Like unlocks cost 30 Hearts once per Like.
* A GitHub Releases update manager checks on launch, blocks mandatory updates
  with no skip or back escape, downloads and verifies SHA-256 plus the signing
  certificate, then hands the APK to Android's installer through a FileProvider.
  It is disabled until the owner sets the repository, because none is present in
  this workspace.
* Privacy and Terms now describe the actual prices, Hearts, location audiences
  and GitHub. A new Privacy & consent screen records versioned acceptance and
  withdrawal, and controls optional approximate-location sharing.
* Location sharing is off by default with three audiences (everyone, matches,
  selected people). The server enforces the audience on every map request; the
  client cannot bypass it. Turning it off clears the selected list.
* Live backend harness: 40/40 checks against the deployed project, including two
  concurrent paid Super Likes and every location audience. No device or emulator
  was attached, so the update dialog, the new screen and the install flow were
  not seen on hardware.
* Nexconn remains configured but disabled (`chat_provider = supabase`); real
  two-account Nexconn delivery is not claimed. See `docs/28_v0_8_0_super_like_update_privacy_location.md`.

## v0.5.0 highlights — brand, production auth, legal pages, strict Nearby, search

* New adaptive launcher icon (white background, gradient monogram, monochrome
  themed layer), one white branded splash that continues the Android system
  splash instead of a second page, and a monochrome `ic_stat_makeout` status-bar
  icon for every notification.
* Sign in with Google now uses the standard identity button (official G, white
  surface, black label) with its own loading state. The Credential Manager +
  nonce + `signInWithIdToken` flow is unchanged.
* White is the default theme for new installs; an existing saved choice,
  including Dark, is preserved.
* Complete Privacy Policy and Terms & Conditions drafts ship with the app and are
  generated from one HTML source (`legal/`); links appear under sign-in and in a
  new Profile → Settings → Legal section.
* Location is requested only when Nearby is used. Camera, microphone and contacts
  are not declared at all, because those features do not exist.
* Nearby is now a strict server-side 20 km PostGIS query — no cached deck, no
  fallback, no widening, and an honest "No one nearby right now" empty state.
* A privacy-preserving approximate map: a ~2.2 km grid cell plus a deterministic
  per-viewer, per-day offset, so repeated requests cannot triangulate a position.
* Search from Discover with debounce, pagination and Send Request on the existing
  like path, plus a per-member server rate limit.
* Google UMP consent is refreshed every launch and ads are never requested before
  it permits them.

Details: [`docs/20_release_v0_5_0.md`](docs/20_release_v0_5_0.md).
Owner credential guide: [`docs/PRODUCTION_CREDENTIALS_AND_SETUP.md`](docs/PRODUCTION_CREDENTIALS_AND_SETUP.md).

## v0.4.0 highlights — discovery fixed, honest demo data, push outbox, Nexconn chat

* Discovery loads again. `public_profile_json` was declared with an `integer`
  third argument while the feed passes `count(*)` (`bigint`), and PostgreSQL has
  no implicit `bigint → integer` cast — so PostgREST answered "function … does
  not exist". A versioned migration deploys the `bigint` signature, drops the
  stale overload and reloads the PostgREST schema cache.
* A successful empty feed is an empty state, not an error: refresh, adjust
  filters, widen distance, explore nearby or invite a friend. "Couldn't load
  profiles" is only reachable from a real failure.
* 18 deterministic, idempotent demo profiles (2 approved photos each) can be
  switched on with `application_configuration.demo_profiles_enabled`; they are
  excluded from ordinary discovery when the flag is off and never fabricate
  likes, matches, messages or views.
* Every like/match/message notification is written to a transactional outbox
  with a dedupe key, claimed atomically by `send-push`, filtered by the
  recipient's preferences, and announced in-app from badge deltas. One sender
  per event type: Nexconn owns chat pushes, the custom FCM sender owns
  likes/matches.
* Nexconn Chat SDK `ai.nexconn.chat:chat:26.4.2` is integrated behind the
  existing chat UI with a server-issued token, a stable UUID mapping and a full
  fallback to Supabase whenever it is disconnected.
* 154 JVM/Robolectric tests pass (15 new); debug APK, release APK and release
  AAB build clean.

Details: [`docs/19_release_v0_4_0.md`](docs/19_release_v0_4_0.md).
Previous release: [`docs/18_release_v0_3_3.md`](docs/18_release_v0_3_3.md)
(theme propagation, onboarding RPC, idempotent photo upload).
Screenshots: [`docs/screenshots/`](docs/screenshots/) (v0.2 device captures).

## What is in the box

* **Welcome / auth** — guest read-only browsing, Google via Credential Manager,
  email OTP through Supabase Auth (custom SMTP required for production
  delivery).
* **9-step onboarding** — identity, intent, photos with captions and upload
  progress, interests, prompts, filters, consent.
* **Discovery** — swipe deck (For you / Nearby), drag+rotate physics, like/pass
  stamps, inline match celebration, filter sheet, server-driven native ads.
* **Likes & views** — blurred locked cards, rewarded-video unlock verified
  server-side (AdMob SSV).
* **Matches** — grid with presence, full-screen match celebration, deep links.
* **Inbox & chat** — search, story rail, optimistic idempotent sends, retry,
  read receipts, typing, realtime, push with preview preferences.
* **Profile & settings** — photo management, privacy, notifications, blocking,
  reporting, account deletion.
* **Safety** — 18+ enforcement, no public email/phone/exact location, blocking
  effective immediately, moderation and audit tables.

## Stack

Kotlin 2.1 · Compose + Material 3 · Navigation Compose · Hilt · Coroutines/Flow ·
Room · DataStore (encrypted) · Paging 3 · Coil 3 · WorkManager · Credential
Manager · Firebase Messaging · AdMob · Ktor · kotlinx.serialization · version
catalog.

Backend: Supabase Auth/Postgres/Realtime/Storage/Edge Functions, RLS everywhere,
`SECURITY DEFINER` RPCs, append-only migrations.

## Build

```bash
# 1. point at your SDK and project
cat > local.properties <<'EOF'
sdk.dir=C:\\Users\\you\\AppData\\Local\\Android\\Sdk
makeout.supabaseUrl=https://<ref>.supabase.co
makeout.supabaseAnonKey=<anon-key>
makeout.googleWebClientId=<web-client-id>
EOF

# 2. build and test
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
./gradlew :app:bundleRelease
```

JDK 17+, Android SDK 35. Without Supabase values the app still builds and runs;
it reports that the backend is not configured instead of showing fake data.

Full backend setup: [`docs/10_deployment.md`](docs/10_deployment.md).
Configuration template: [`.env.example`](.env.example).

## Project layout

```
app/src/main/java/com/makeout/app/
  core/{designsystem,common,network,datastore,database,session}
  domain/{model,repository,usecase}
  data/{repository,remote}
  media/ ads/ feature/ navigation/ di/
app/src/test/                       JVM unit tests
supabase/migrations/               schema, RLS, RPCs, storage, triggers
supabase/functions/                media-read, SSV, push, delete-account, janitor
supabase/seed.sql                  interest catalogue
docs/                               architecture, testing and release notes (18 documents)
```

## Documentation

| # | Document |
| --- | --- |
| 01 | [System architecture](docs/01_architecture.md) |
| 02 | [Data model / ER](docs/02_database_er.md) |
| 03 | [Authentication](docs/03_auth_flow.md) |
| 04 | [Media pipeline](docs/04_media_pipeline.md) |
| 05 | [Discovery & matching](docs/05_discovery_matching.md) |
| 06 | [Messaging & realtime](docs/06_realtime_messaging.md) |
| 07 | [Ads & reward verification](docs/07_ads_rewards.md) |
| 08 | [Security & RLS](docs/08_security_rls.md) |
| 09 | [Cost & free tier](docs/09_cost_free_tier.md) |
| 10 | [Deployment](docs/10_deployment.md) |
| 11 | [Backup & DR](docs/11_backup_dr.md) |
| 12 | [Testing](docs/12_testing.md) |
| 13 | [Performance](docs/13_performance.md) |
| 14 | [Release v0.2.0](docs/14_release_v0_2_0.md) |
| 15 | [Release v0.3.0](docs/15_release_v0_3_0.md) |
| 16 | [Release v0.3.1](docs/16_release_v0_3_1.md) |
| 17 | [Release v0.3.2](docs/17_release_v0_3_2.md) |
| 18 | [Release v0.3.3](docs/18_release_v0_3_3.md) |
| 19 | [Release v0.4.0](docs/19_release_v0_4_0.md) |
| 20 | [Release v0.5.0](docs/20_release_v0_5_0.md) |
| 21 | [Release v0.6.0](docs/21_release_v0_6_0.md) |
| 22 | [Release v0.6.1](docs/22_v0_6_1_splash_prefetch_hearts.md) |
| 23 | [Release v0.7.0 — Hearts Rewards Center](docs/23_v0_7_0_hearts_rewards_center.md) |
| 24 | [Hearts wallet RPC, launcher icon & Firebase config](docs/24_hearts_wallet_rpc_firebase_launcher.md) |
| 25 | [Sign-out fix, Profile app bar & launcher stroke](docs/25_v0_7_2_sign_out_profile_bar_launcher_stroke.md) |
| 26 | [Discovery & search repair, guest removal, branding, Billing](docs/26_v0_7_3_discovery_search_guest_branding.md) |
| 27 | [Discoverability, incoming requests, double-tap Super Like, one splash](docs/27_v0_7_4_discoverability_requests_gestures.md) |
| 28 | [Release v0.8.0 — Super Like, updates, consent, location](docs/28_v0_8_0_super_like_update_privacy_location.md) |
| 29 | [Release v0.8.1 — release build, search, Google Sign-In, legal, samples](docs/29_v0_8_1_release_build_search_legal_samples.md) |
| — | [Legal launch requirements](docs/LEGAL_LAUNCH_REQUIREMENTS.md) |
| — | [Sample profiles: seed, provenance, removal](supabase/seed/SAMPLE_PROFILES.md) |
| — | [Google Play Heart products setup](docs/MAKEOUT_HEART_PRODUCTS_SETUP.md) |
| — | [Production credentials and setup](docs/PRODUCTION_CREDENTIALS_AND_SETUP.md) |
| — | [Nexconn production setup](docs/NEXCONN_PRODUCTION_SETUP.md) |

## Honest status

* v0.8.1: the release build works again — AGP 8.10.1 replaces 8.9.2 so R8 can parse Kotlin 2.2.21 metadata (no library upgrades, Gradle 8.11.1 unchanged). Search is normalised and trace-instrumented and the server RPC is covered by a rollback smoke test; the text fields now draw a full focus/error outline, the profile carousel respects the status bar and the launcher artwork is rescaled 0.94 inside the adaptive safe area. The legal documents are regenerated for operator **Athros** (version 1.1, 9 December 2026) and the app has a working authenticated privacy-request flow with RLS and a 24-hour duplicate guard. 50 demo profiles (100 synthetic images) are labelled "Sample profile - not a real member" in discovery, search and profile detail, write no social graph, and can be removed only by a demo-guarded script. 234 unit tests and the release build pass. Google Sign-In code is complete but cannot run until an OAuth Web client id and Android fingerprints are configured; the release is still debug-signed; no device was attached for the final UI pass. See `docs/29_v0_8_1_release_build_search_legal_samples.md`.
* v0.8.0: the paid Super Like and 30-Heart unlock rules are live and 40/40 backend checks pass, including concurrency. The GitHub updater is implemented but disabled until an owner/repository and release secrets are configured; no release was published from this workspace. Location sharing is enforced server-side and off by default. No device was attached, so the blocking update dialog, the installer hand-off, the Privacy & consent screen and the map audience UI were not seen on hardware. The legal documents are engineering drafts with operator placeholders and need lawyer review. Nexconn is not enabled, so no Nexconn message was delivered.
* v0.7.0: the Hearts rewards center compiles, its pure rules are unit-tested (204 tests) and the migration has been executed against a real Postgres engine with 55 behavioural checks passing, but no live welcome claim, rewarded video, SSV callback or Google Play purchase has been verified. The v0.7.0 migration is not applied to the linked project, so the Hearts screen shows its retry state there, and Play products plus the Developer API service account are not configured. See `docs/23_v0_7_0_hearts_rewards_center.md` §Verification status.
* Hearts wallet fix: the linked project was missing migrations 20261207–20261209, which is why the screen failed with `Could not find the function public.get_heart_wallet`. They are now applied and 23 checks against the deployed API pass (wallet, 7-day track, Day 1 = 50, the 24-hour refusal, five packages, per-account isolation). Firebase config now lives in the app module (with a debug-variant mirror) and the launcher artwork is ~8dp larger. Purchases, AdMob SSV and push delivery still need owner-side setup, and the release AAB is debug-signed because no keystore exists. See `docs/24_hearts_wallet_rpc_firebase_launcher.md`.
* v0.7.4: Alex (age 22) was not missing — the account had deleted itself, and `complete_onboarding` could not clear the tombstone, so it stayed excluded while the app looked healthy. A trigger now revives a self-deleted account when the member finishes onboarding again. `get_profile_likes` was failing with `missing FROM-clause entry for table "photo"`, so incoming requests could not be read at all; it is rewritten and the Matches screen now lists requests with in-place Like/Pass. Super Like moved from an upward swipe to a double tap on the photograph, and the platform starting window no longer draws a second logo. Verified live: 24/24 backend checks, 226 unit tests, debug APK built. Alex still needs one real approved photo (the pending uploads are app screenshots).
* v0.7.3: Discover and search were failing with `relation "paged" does not exist`: all three cursor RPCs read their `paged` CTE after the statement that declared it had ended, so any full batch errored. One additive migration repairs pagination, makes the search cursor match its sort key and adds the filter indexes; 19 live checks against the deployed project now pass with two real accounts (feed, 20 km Nearby, partial search, block exclusion, anonymous refusal, unique pages, five Heart product ids). Guest login and preview are removed end to end, the system starting window now carries the monogram so launch is one branded experience, the sign-in screen uses the current gradient monogram, the launcher stroke is another 4 px thicker at master scale with the footprint unchanged, the legal headers sit below the status bar, and Heart prices come only from Play's eligible one-time option. See `docs/26_v0_7_3_discovery_search_guest_branding.md`.
* v0.7.2: Sign out now revokes the Supabase session before clearing anything, unbinds this device's push token, disconnects Nexconn, clears account-scoped Room/DataStore caches and resets navigation to Welcome — the old build cleared the tokens but a navigation guard kept the signed-in screens on top. Ten backend checks against the deployed project pass (logout revocation, device-token unbind, cross-account delete refused). The Profile bar no longer shows the logo, and the launcher stroke is ~4px thicker at source scale with the artwork footprint unchanged. The on-device sign-out pass and the Profile screenshots are still pending: no phone or emulator was attached. See `docs/25_v0_7_2_sign_out_profile_bar_launcher_stroke.md`.

* v0.5.0: the launcher icon, monochrome layer, notification icon and splash are
  generated from the supplied artwork by `tools/generate_brand_assets.py`, and
  were inspected as rendered PNGs — not on a physical launcher. Google sign-in,
  Nexconn chat and FCM are still unverified end to end: there is no OAuth client
  id, no Nexconn App Key/Secret, no FCM service account and no device. The legal
  documents are drafts that need the operator's identity fields filled in and a
  lawyer's review before public release. See `docs/20_release_v0_5_0.md` §12.

* v0.4.0: 154 JVM/Robolectric tests pass; debug APK, release APK and release
  AAB build clean (`versionCode 7`). Both APKs are debug-signed because no
  `keystore.properties` is present, and the release APK grew to 88 MB with the
  Nexconn SDK.
* v0.4.0 migrations `20261202`–`20261205` were applied to the linked project
  (`evznvxajasgbqrsqcibf`), and `send-push`, `media-read` and `nexconn-token`
  were deployed. Discovery was verified through an authenticated RPC that
  returned 7 demo profiles for a real member's filters (and 0 with the demo
  flag off).
* No FCM push was delivered and no Nexconn token was issued: there is no FCM
  service account, no `google-services.json`, no Nexconn App Key/Secret, and
  `push_function_url` is empty on purpose. `nexconn_enabled` is `false`, so chat
  still runs on Supabase. See `docs/19_release_v0_4_0.md` §7.
* No device was attached (`adb devices` empty), so the discovery empty state and
  the foreground activity banner were not captured on hardware; the empty/error
  split and the banner rule are covered by unit tests.
* v0.3.3: 139 JVM/Robolectric tests pass; debug APK, release APK and release
  AAB build clean. Both APKs are debug-signed because no `keystore.properties`
  is present.
* v0.3.3 migration `20261201_v0_3_3_onboarding_photo_integrity.sql` was applied
  to the linked project (`evznvxajasgbqrsqcibf`) and both new RPCs answer
  through PostgREST (unauthenticated probes return the functions' own 401).
  A full authenticated onboarding run on a device has **not** been executed;
  see `docs/18_release_v0_3_3.md` §7.
* The live project still has **no custom SMTP**. Its built-in provider allows
  only 2 emails per hour project-wide (`rate_limit_email_sent=2`), and the
  templates still render a magic link rather than `{{ .Token }}`
  (`mailer_templates_custom_contents=false`). Until the owner configures SMTP,
  raises that limit deliberately and applies the code templates, production OTP
  delivery cannot be accepted. The client now reports those limits accurately
  instead of retrying or claiming success. See `docs/16_release_v0_3_1.md` and
  `supabase/EMAIL_TEMPLATES.md`.
* No device was attached during the v0.3.2 pass, so the physical inset matrix
  (light/dark, gesture/three-button navigation, cutout, rotation, keyboard) and
  the real-inbox checklist (A–I) have not been run on hardware. Client
  behaviour and synthetic inset unions are covered by JVM/Robolectric tests.
* The v0.3.0 discovery layout and story cards are unchanged. AdMob, FCM and
  Google sign-in still require project-specific credentials; missing values are
  reported instead of faked.

## License

Proprietary. All rights reserved.
