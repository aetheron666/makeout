# 12 · Testing strategy

## What exists in the repository

JVM unit tests (`app/src/test/java/com/makeout/app`), run with:

```bash
./gradlew :app:testDebugUnitTest
```

| Suite | Covers |
| --- | --- |
| `ValidationTest` | Display-name rules (length, digits, punctuation, blocked terms), 18+ boundary to the day, age arithmetic, bio limits, contact-detail detection, age range and height sanity. |
| `FormattersTest` | Distance rounding (never sub-100 m), dual-unit height, relative time buckets, presence labels, zodiac boundaries, initials, truncation. |
| `DiscoveryRulesTest` | Intent compatibility, discovery eligibility (adult + approved photo + onboarding), filter exclusion, defensive feed sanitising, canonical match pair/conversation key. |
| `QuotaTest` | Likes remaining with bonus, non-negative floor, tolerant intent parsing. |
| `AppErrorServerTest` | 429 quota vs per-address cooldown, `Retry-After`, IP/verify buckets, invalid/expired OTP, SMTP 5xx, 401/RLS, non-JSON bodies. |
| `AuthErrorMapperTest` | Distinct user copy/scopes, timeout uncertainty, offline vs delivered, no cooldown for validation. |
| `OtpCooldownManagerTest` | Per-email isolation, absolute expiry, global delivery/network, independent verify, restored in-flight window. |
| `OtpRequestCoordinatorTest` | One send per tap/window, other-email isolation, global quota/IP, timeout not retried, single-flight. |
| `AuthViewModelTest` | Synchronous loading, duplicate taps, all auth states, timeout uncertainty, process recreation, persisted cooldown, resume expiry, wrong/rate-limited/timed-out verification, Google outcomes. |
| `EmailKeyHasherTest` | Stable HMAC keying, salt separation, no plaintext address, normalisation and validation. |
| `InterestIdsTest` | Slug↔UUID resolution, de-duplication, unknown-key reporting, catalogue remap of offline picks. |
| `OnboardingViewModelTest` | Chip toggle/deselect/multi-select/cap, category and search independence, catalogue-failure retry, refresh failure keeps the existing catalogue, slug→UUID submit, persistence failure + retry, unresolved-slug refusal, duplicate-submit guard, retained `ViewModelStore`, photo-upload failure, stable upload ids across retries, retried Finish not re-uploading committed photos. |
| `ThemePropagationTest` | Every surface token is light in light mode and dark in dark mode (and actually differs), text tokens invert, brand accents unchanged, the shared text-field palette follows `MakeOutTheme`, and the persisted theme mode round-trips. |
| `OnboardingPayloadDtoTest` | RPC wire contract: snake_case argument set exactly matching `complete_onboarding`, `birth_date` (not `birthDate`), UUID array shape, explicit nulls. |
| `SelectableChipTest` | Compose semantics (`Selected`, `Role.Checkbox`), tap toggling, 48 dp minimum target, light/dark rendering. |
| `InterestsStepTest` | Real step rendering: immediate toggle and counter, minimum-pick messaging, collapse/expand persistence, search filtering, scrolling to off-screen chips, load-failure retry. |
| `SafeDrawingPaddingTest` | Synthetic `WindowInsets` unions (status bar, navigation bar, cutout, IME) applied once; nested padding does not compound. |

These run on the JVM with no emulator, so they are part of every CI run. v0.5.0
has 168 tests, all passing (154 carried from v0.4.0, plus 14 for the
new client logic: `MapPlacementTest` ×4, `SearchViewModelTest` ×5,
`LegalTextTest` ×5). The Compose/UI suites run under Robolectric 4.14.1
(API 34) because they need a real `android.net.Uri` and a real composition
host; `unitTests.isIncludeAndroidResources = true` supplies the resources.

The tests exercise client behaviour with fakes; they do not prove Supabase
delivery. The real-inbox/device checklist (A–I) is in
`docs/16_release_v0_3_1.md`, and the v0.3.2 physical inset matrix is in
`docs/17_release_v0_3_2.md`.

## What must be tested against a real backend

Unit tests cannot prove SQL or RLS. The following integration suite runs against
a disposable Supabase branch (or local `supabase start`):

### Database / RLS (pgTAP or SQL scripts)

1. `profiles` select as user B for user A without a match → 0 rows.
2. After a match → 1 row, and `birth_date` / `last_lat` are not selectable.
3. `submit_swipe` twice for the same pair → one match row (idempotent).
4. Two concurrent reciprocal likes → exactly one match.
5. `send_message` with the same `client_id` five times → one row.
6. Block A↔B → `get_messages`, `send_message`, `get_discovery_feed` all return
   nothing/raise for the pair.
7. `grant_ad_reward` as `authenticated` → permission denied; replay with the
   same `transaction_id` → no second grant.
8. Under-18 insert into `profiles` → check violation.
9. `delete_my_account` → profile anonymised, no readable media keys remain.
10. `get_discovery_feed` never returns a suspended, photo-less or blocked user.

### Edge Functions

* `verify-admob-ssv`: valid signature → 200 + reward; tampered query → 401;
  unknown key id → 401; replayed transaction → 200 without a second grant.
* `media-read`: own key → URL; stranger's key → omitted; matched user's key →
  URL; blocked user's key → omitted.
* `delete-account`: JWT required; after success the old token cannot refresh.

### Android instrumented / UI

* Onboarding: age picker rejects a date that makes the user 17.
* Onboarding: interest chips toggle with TalkBack announcing selected state;
  minimum 3 enables Continue; rotation keeps every pick.
* Safe area: run the matrix in `docs/17_release_v0_3_2.md` on a cutout device,
  a gesture-navigation device and a three-button device, in light and dark.
* Discovery: drag past threshold commits, under threshold springs back.
* Chat: airplane mode → message shows `FAILED`; retry sends once.
* Rewarded ad: claim → mocked SSV poll → grid unlocks only on `verified`.
* Guest: every mutating action lands on Auth.

## Manual smoke pass (before release)

Use the checklist in `docs/10_deployment.md` §8 on a physical device, signed
with the release keystore, against the production project. Include one
low-RAM/reduced-motion device to confirm motion fallbacks.

## CI

```
lint → assembleDebug → testDebugUnitTest → (optional) instrumented on emulator
```

Integration tests need a Supabase branch URL and keys supplied as CI secrets;
they are skipped when the secrets are absent rather than failing the build.

## Known gaps

* SQL/RLS tests are specified above but require a live project; they are not part
  of the offline unit suite.
* AdMob fill and SSV round-trip cannot be automated without a real ad unit; they
  are verified manually with test units.
* No native screenshot/visual-regression tests: Robolectric renders layout and
  semantics reliably, but its software text rasterisation is not faithful
  enough to publish as design evidence. Device screenshots remain manual.
* No Android device or emulator was available for v0.3.2, so the physical
  inset/navigation matrix is documented but unexecuted.
