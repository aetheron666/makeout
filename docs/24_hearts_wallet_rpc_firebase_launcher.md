# Hearts wallet RPC, launcher icon scale & Firebase configuration

Targeted production fix on top of v0.7.0. Nothing was rebuilt or redesigned: the
wallet contract, the reward rules, the icon artwork, the application ID, the
signing setup, Google OAuth and Nexconn messaging are all unchanged.

| # | Problem | Fix | Verified how |
|---|---------|-----|--------------|
| 1 | Hearts screen showed `Could not find the function public.get_heart_wallet without parameters in the schema cache` | The three pending migrations were applied to the linked project; no duplicate function was created | 23 checks against the deployed PostgREST API with two authenticated accounts |
| 2 | One failed read blanked the whole Hearts screen | Wallet, rewards, ads, store and ledger each own their loading and error state | Device screenshot of the populated screen |
| 3 | Launcher monogram looked small inside its mask | Artwork re-exported ~8dp larger at every density, inside the mask radius | Before/after masked previews |
| 4 | `google-services.json` was not picked up by the build | Config sits in the app module, plugin applied, debug variant added | Generated resources, Firebase heartbeat file, FCM token |

---

## 1. Hearts & Rewards RPC

### Root cause

The function was not missing from the codebase — it was missing from the
database. `supabase migration list --remote` showed the linked project at
`20261206`, with `20261207`, `20261208` and `20261209` pending:

```
   Local      | Remote     | Time (UTC)
  20261206    | 20261206   | 20261206
  20261207    |            | 20261207
  20261208    |            | 20261208
  20261209    |            | 20261209
```

`public.get_heart_wallet()` is created by `20261209_v0_7_0_hearts_rewards_center.sql`,
so PostgREST had nothing to resolve and answered `PGRST202`. This was **not** a
signature mismatch, a permission problem or a stale cache: a cache reload cannot
create a function.

### The contract (one canonical, zero-argument function)

| Side | Contract |
|------|----------|
| Kotlin | `api.rpc("get_heart_wallet", buildJsonObject { }, token)` — no arguments |
| PostgreSQL | `public.get_heart_wallet()` → `jsonb`, `security definer`, `set search_path = public` |
| Identity | `auth.uid()` inside the function; the client never sends a user id |
| First run | `ensure_heart_wallet(auth.uid())` inserts a zero-balance wallet; `heart_dev_starting_balance` defaults to `0`, so no Hearts are granted for a missing row |
| Privileges | `revoke all from public, anon` then `grant execute to authenticated` |

The wallet is read from the existing `heart_wallets` row and the existing
`heart_transactions` ledger. No second wallet, no new table, no RLS change and no
data reset.

### Deployment

```bash
supabase migration list --remote
supabase db push --dry-run --remote        # 20261207, 20261208, 20261209
supabase db push --remote --yes
```

```
Applying migration 20261207_v0_6_0_profile_prompts_superlike_hearts_deletion.sql...
Applying migration 20261208_v0_6_1_splash_prefetch_hearts.sql...
Applying migration 20261209_v0_7_0_hearts_rewards_center.sql...
Finished supabase db push.
```

Supabase's DDL event triggers reload the PostgREST schema cache, and the
endpoint was probed directly rather than trusting the SQL editor:

| Probe | Result |
|-------|--------|
| `POST /rest/v1/rpc/get_heart_wallet` with the anon key | `401`, `42501 permission denied for function get_heart_wallet` — the function exists, anon may not execute it |
| `POST /rest/v1/rpc/this_function_does_not_exist` (control) | `404`, `PGRST202` — the original error shape |
| `POST /rest/v1/rpc/get_heart_wallet` with a user token | `200` with the wallet JSON |

### Behavioural verification (deployed project, two accounts)

`tools/verify_wallet_rpc.mjs` mints two throwaway users through the Auth admin
API, calls the API as each of them, and deletes both afterwards. **23/23 passed:**

```
PASS  get_heart_wallet resolves for an authenticated user — HTTP 200
PASS  wallet returns a numeric balance — balance=0
PASS  first-time wallet has no invented Hearts — balance=0
PASS  wallet exposes ledger + feature metadata
PASS  second account wallet resolves — HTTP 200
PASS  each account has its own wallet row
PASS  client cannot target another user's wallet — HTTP 404
PASS  daily track resolves — HTTP 200
PASS  daily track is a 7-day 170-Heart schedule — total=170 days=7
PASS  Day 1 = 50 and Day 2 = 20
PASS  history resolves — HTTP 200
PASS  history reports a paging cursor
PASS  store products resolve — HTTP 200
PASS  five Heart packages are configured — count=5
PASS  test account can be marked onboarded — HTTP 204
PASS  onboarded account is eligible for the track
PASS  Day 1 is available before any claim
PASS  Day 1 claim credits exactly 50 Hearts — ok=true hearts=50
PASS  a second claim inside 24 hours is refused — code=too_early
PASS  wallet shows exactly one Day 1 credit — balance=50
PASS  the other account is untouched — B balance=0
PASS  ledger records the welcome reward with its balance after — ["daily_signup_reward"]
PASS  wallet RPC is refused for non-authenticated roles — HTTP 403
```

`client cannot target another user's wallet` passes because the attempt to pass
`p_user` / `user_id` returns `404` (no such overload): the contract is
zero-argument, so there is no id a client can spoof.

Run it yourself (needs the project's service key, which stays out of the repo):

```bash
KEYS=$(supabase projects api-keys --project-ref <ref> -o json)
SUPABASE_URL=... SUPABASE_SERVICE_KEY=... node tools/verify_wallet_rpc.mjs
```

The two accounts created by the harness are deleted in its `finally` block, so
the project keeps no test users.

---

## 2. Hearts screen: independent sections

`HeartsViewModel.UiState` now carries one failure field per backend read:
`walletError`, `dailyError`, `productsError`, `historyError`. `error` is left for
transient action failures (claim, purchase, ad), so a failed load can no longer
sit in the same slot as an action message.

`HeartsScreen` follows the same split:

| Section | Loading | Failure |
|---------|---------|---------|
| Balance | shimmer card | inline `WalletErrorCard` with **Try again**, further sections stay on screen |
| Balance (refresh) | small spinner on the card | the card keeps the last known number and relabels itself **"Last known balance · refresh failed, try again"** |
| 7-day track | shimmer cards | server reason or error text, other sections untouched |
| Watch & Earn | phase label | card stays visible; when the wallet is unavailable it shows the server-confirmed amount only after a session starts |
| Store | shimmer cards | **Retry packages**; previously loaded packages and Play prices are kept and labelled stale |
| History | shimmer rows | **Retry history** |

No balance, price or reward is ever invented: a cached number is explicitly
labelled as cached, and the amount of a rewarded video is only printed when the
server has supplied it (`heart_features` via the wallet, or the ad session).

---

## 3. Launcher icon

The adaptive canvas stays 108dp with the existing white background and the
existing transparent foreground. Only the artwork inside it changed, re-exported
from the 4x master (`mipmap-xxxhdpi`) so every density carries the same artwork
at the same size — the old mdpi/hdpi files were ~4dp narrower than xhdpi+.

| Density | Canvas | Before (artwork) | After (artwork) | Growth |
|---------|-------:|-----------------:|----------------:|-------:|
| mdpi | 108 | 46 × 33 dp | 54 × 37 dp | +8 dp |
| hdpi | 162 | 46.7 × 31.3 dp | 54 × 36 dp | +7.3 dp |
| xhdpi | 216 | 50.5 × 31.5 dp | 58 × 36.5 dp | +7.5 dp |
| xxhdpi | 324 | 50 × 32 dp | 58 × 36.3 dp | +8 dp |
| xxxhdpi | 432 | 50 × 31.8 dp | 58 × 36.5 dp | +8 dp |

+8dp at mdpi is +8px there and scales with density (+16px at xhdpi), which is the
requested ~8–10px enlargement. The monochrome themed icon was regenerated with
the same geometry.

Safety: the largest artwork corner sits **34.3dp** from the icon centre, inside
the 36dp radius of the 72dp launcher mask, so circle and squircle masks do not
cut it. (It is marginally outside the conservative 66dp/33dp "safe zone" circle,
which is a guideline for guaranteed visibility; the monogram's rounded strokes
never reach those corners — see the previews.)

Geometry and previews are generated, not hand-edited:

```bash
powershell -ExecutionPolicy Bypass -File tools/scale_launcher_icons.ps1   # + backup
powershell -ExecutionPolicy Bypass -File tools/icon_preview.ps1 \
  -ResBefore <backup> -ResAfter app/src/main/res \
  -Out docs/screenshots/v0_7_1/launcher_before_after.png
```

The in-app splash logo, the notification icon and the source artwork were not
touched. Change `-TargetDp` (default `58`) in `tools/scale_launcher_icons.ps1` to
tune the size.

---

## 4. Firebase

`google-services.json` is an Android **Firebase** config. It is not Google OAuth:
the OAuth client IDs, the Supabase Google provider and its client secret are a
separate configuration and were left alone.

### Placement and identity

| Item | Value |
|------|-------|
| App module | `:app` (the only `com.android.application` module in `settings.gradle.kts`) |
| Config | `app/google-services.json` (module root, not `assets`, `res` or a source dir) |
| Firebase project | `makeout-24f78` |
| `package_name` | `com.makeout.app` — matches `applicationId` exactly |
| Debug build | `applicationIdSuffix = ".debug"` |

Because debug builds install as `com.makeout.app.debug`, a single config for
`com.makeout.app` makes the Google Services task fail:

```
No matching client found for package name 'com.makeout.app.debug' in app/google-services.json
```

that also broke `assembleDebug`. The spec allows variant-specific placement, so
`app/src/debug/google-services.json` mirrors the same Firebase app for the debug
package. **Owner action:** register `com.makeout.app.debug` in Firebase and drop
the real download in that path — the mirror exists so debug builds work today,
not to replace the console registration.

### Gradle

The plugin and dependencies were already declared in the catalog; they are now
actually exercised:

* root `build.gradle.kts`: `alias(libs.plugins.google.services) apply false`
* `app/build.gradle.kts`: applied when `google-services.json` exists (keeps a
  config-less checkout buildable)
* `libs.versions.toml`: `googleServices = "4.4.2"`, `firebaseBom = "33.7.0"`,
  `firebase-messaging`
* Existing FCM pieces untouched: `MakeOutMessagingService`,
  `PushRegistrar`, `FCM_PUSH_ENABLE`, and the Nexconn push plugin (which enables
  push only when `FirebaseApp.getApps(context)` is non-empty)

### Evidence from the build and the device

Generated at build time (`app/build/generated/res/processDebugGoogleServices/values/values.xml`):

```xml
<string name="gcm_defaultSenderId">348744006263</string>
<string name="google_app_id">1:348744006263:android:6455bc18abf5ce86a22472</string>
<string name="project_id">makeout-24f78</string>
<string name="google_storage_bucket">makeout-24f78.firebasestorage.app</string>
```

* `:app:processDebugGoogleServices` and `:app:processReleaseGoogleServices` both succeed
* the app id string is present in the packaged `resources.arsc`
* on device, `FirebaseInitProvider` is registered for the app
* the app's data directory contains
  `shared_prefs/FirebaseHeartBeatW0RFRkFVTFRd+MTozNDg3NDQwMDYyNjM6YW5kcm9pZDo2NDU1YmMxOGFiZjVjZTg2YTIyNDcy.xml`
  and `files/PersistedInstallation.W0RFRkFVTFRd+….json` — both named after the
  default app `1:348744006263:android:…`, i.e. the resources were read and the
  default `FirebaseApp` initialised
* Google Play services holds a token entry for sender `348744006263` for this
  package at `appVersion 10`, so an FCM registration token was issued

Not verified: actual background notification delivery (no push was sent) and
token registration against the backend for a production account. Those need a
real send; a installed token alone does not prove delivery.

---

## 5. Build and device verification

```bash
export JAVA_HOME=...
./gradlew.bat :app:processDebugGoogleServices :app:processReleaseGoogleServices \
  :app:testDebugUnitTest :app:assembleDebug
./gradlew.bat :app:bundleRelease
```

| Check | Result |
|-------|--------|
| Unit tests | 204 tests, 29 suites, 0 failures, 0 errors, 0 skipped |
| Debug build | `BUILD SUCCESSFUL`; `app/build/outputs/apk/debug/app-debug.apk` (112,151,099 bytes) |
| Release bundle | see §Release artifact below |
| Install | `pm install -r -t` → `Success`; versionName 0.7.0, versionCode 10 |
| Hearts screen on device | balance `0`, `0 of 7 rewards claimed / 0 / 170`, Day 1 `+50`, Day 2 `+20`, Watch & Earn `+30` with `TEST AD`, all five packages, honest "Play price unavailable" note |

The device account is signed in but has not completed onboarding, so the server
correctly reports "Complete your profile to start earning welcome Hearts" on its
track. Claiming was therefore verified through the API harness with an onboarded
throwaway account rather than on the phone.

### Release artifact

`./gradlew :app:bundleRelease` → `BUILD SUCCESSFUL in 3m 37s`,
`app/build/outputs/bundle/release/app-release.aab` (43,508,404 bytes).

No `keystore.properties` exists, so `release` falls back to the debug signing
config: the bundle installs for review but Play will reject it. It is only
uploadable after a real keystore is added; see §Remaining owner steps.

---

## 6. Screenshots

* `docs/screenshots/v0_7_1/launcher_before_after.png` — before/after under circle and squircle masks
* `docs/screenshots/v0_7_1/hearts_live.png` — populated Hearts screen (balance, track, ad card)
* `docs/screenshots/v0_7_1/hearts_live_store.png` — packages, history entry point, unlock card, terms

---

## 7. Remaining owner steps

1. **Version code.** `versionCode` is still `10`; Play rejects a duplicate. Bump
   it (and `versionName`) before uploading a build.
2. **Release signing.** Add `keystore.properties` (`storeFile`, `storePassword`,
   `keyAlias`, `keyPassword`, git-ignored) and rebuild `bundleRelease` — only
   then is the AAB uploadable.
3. **Firebase debug app.** Register `com.makeout.app.debug` and replace
   `app/src/debug/google-services.json` with the console download. Emulator/
   release builds already match.
4. **Push delivery.** Deploy `send-push`/`nexconn-webhook` as required and send a
   real notification to confirm background delivery.
5. **AdMob.** Deploy `admob-ssv` (`--no-verify-jwt`) and point the AdMob SSV
   callback at `https://<project-ref>.functions.supabase.co/admob-ssv`. The build
   still ships Google's test app id and test rewarded unit
   (`ca-app-pub-3940256099942544/5224354917`), labelled `TEST AD`; set
   `makeout.admobTestMode=false` plus a real unit id for release. Production SSV
   credits only when `ADMOB_ENVIRONMENT=production`.
6. **Play products.** Create `makeout_hearts_300/650/999/2000/5000` as one-time
   products, add license testers, and deploy `verify-heart-purchase` with the
   Play Developer API service account. The screen honestly shows "Play price
   unavailable" until then.
7. **Onboarding.** The signed-in test account on this device has not completed
   onboarding, so its welcome track is correctly locked.
