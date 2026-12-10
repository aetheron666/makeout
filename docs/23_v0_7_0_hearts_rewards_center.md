# Release v0.7.0 — Hearts Rewards Center

The Hearts screen is now a rewards economy on the existing wallet and ledger:
a one-time seven-day welcome track (170 Hearts), a 30-Heart rewarded video, and
five Google Play consumable Heart packages. There is still exactly one balance
(`heart_wallets`) and one append-only ledger (`heart_transactions`).

## What changed

### Hearts & Rewards screen

`feature/hearts/HeartsScreen.kt` is a scrolling rewards store:

1. Header with back and a server-balance refresh control.
2. **Your Hearts** gradient balance card. The number is the authenticated
   member's server balance and animates to the new value after a confirmed
   credit. Lifetime earned/spent are read from the same RPC.
3. **Your 7-Day Welcome Rewards** — progress bar, `n of 7 rewards claimed`, and
   seven day cards with Available / Collected / Locked / Complete states.
   The next window shows a countdown; a missed day pauses, never resets.
4. **Watch & Earn** — `+30 ❤️`, the live daily-video count and explicit loading,
   verifying, unavailable, failed and limit states. Debug builds label the
   Google test unit as `TEST AD`.
5. **Get More Hearts** — the five packages, with the price and currency string
   returned by Google Play Billing. A confirmation dialog repeats the real Play
   price before the Play sheet opens. "Best value" is computed only from Play's
   own price-per-Heart numbers; no invented discount.
6. **Transaction history** — collapsed by default, paginated 20 rows at a time,
   with description, type, local date/time, amount, resulting balance and
   Completed status.
7. Unlock shortcut to Likes and the virtual-value terms.

Loading skeletons, an error/retry state, guest state, notice banners, dark theme
tokens and safe-drawing insets are all handled.

### One-time welcome track

`supabase/migrations/20261209_v0_7_0_hearts_rewards_center.sql`:

- `daily_reward_schedule` — Day 1: 50; Days 2–7: 20 (total 170). The amount is
  never sent by the client.
- `daily_reward_progress` — one row per account, `current_day`, `last_claimed_at`,
  `completed_at`.
- `daily_reward_claims` — `unique (user_id, day)`, so a day can never be claimed
  twice even by concurrent requests.
- `claim_daily_signup_reward()` — requires an onboarded, non-suspended account,
  takes a per-member advisory lock, locks the wallet row, waits for 24 hours
  since the previous claim, writes one `daily_signup_reward` ledger entry with
  `idempotency_key = daily:day:N`, and returns the authoritative balance.
- `get_daily_reward_status()` — schedule + states computed from server time.

Eligibility is `profiles.onboarding_completed and not is_suspended`. There is no
client clock check and no way to reset a track by reinstalling or switching
devices: progress is keyed by the authenticated user id.

### Rewarded video (30 Hearts)

The existing AdMob flow is reused end to end:

- `AdsManager` shows Google's rewarded ad with the server nonce as custom data.
- `create_rewarded_ad_session()` (the new name; `begin_heart_ad_session` remains
  as an alias) reads the amount and daily limit from `heart_features`.
- `admob-ssv` verifies Google's ECDSA signature against the published verifier
  keys and calls `credit_verified_heart_reward`, which is idempotent on the AdMob
  transaction id and the session nonce.
- Sessions and callbacks carry an environment. A `development` callback can only
  credit members listed in `heart_dev_testers`, so a test ad unit cannot top up a
  production wallet. Set the edge-function secret `ADMOB_ENVIRONMENT` to
  `production` for production and `development` for staging.

The client never credits a balance; if the callback is late the screen says so
and the refresh control picks up the verified balance.

`gradle.properties` still uses Google's official test values:

```
makeout.admobAppId=ca-app-pub-3940256099942544~3347511713
makeout.rewardedAdUnitId=ca-app-pub-3940256099942544/5224354917
makeout.admobTestMode=true
```

Set `makeout.admobTestMode=false` only together with a real unit id.

### Heart store and Play Billing

| Product id | Hearts | Target base price |
|---|---:|---:|
| `makeout_hearts_300` | 300 | ₹50 |
| `makeout_hearts_650` | 650 | ₹89 |
| `makeout_hearts_999` | 999 | ₹250 |
| `makeout_hearts_2000` | 2,000 | ₹499 |
| `makeout_hearts_5000` | 5,000 | ₹999 |

`heart_store_products` holds the id, quantity and order. It deliberately does
not hold a display price: the app renders `ProductDetails.oneTimePurchaseOfferDetails.formattedPrice`.

`PlayBillingManager`:

- connects lazily, loads localized one-time product details, launches the real
  Play purchase sheet and waits for the result;
- attaches `SHA-256(member id)` as the obfuscated account id so the backend can
  bind the token to the authenticated account;
- returns Cancelled / Pending / Failed without any credit;
- consumes a token only after the backend has verified and credited it;
- on reconnect, re-queries unconsumed purchases so a purchase completed while the
  app was closed is verified the next time the Hearts screen opens.

`verify-heart-purchase` edge function:

1. Authenticates from the caller's Supabase JWT (never a body field).
2. Uses a Play Developer API service account to call
   `purchases.products.get`.
3. Rejects pending, cancelled, wrong-quantity, wrong-product and mismatched
   account purchases.
4. Calls `credit_heart_purchase`, which is unique on the purchase token and
   credits the exact catalogue quantity, then consumes the product.

`revoke_heart_purchase(token)` handles refunds/revocations without ever driving
the balance below zero.

### Ledger vocabulary

A `BEFORE INSERT` trigger normalises legacy names and the CHECK now allows:

`daily_signup_reward`, `rewarded_ad_credit`, `purchase_credit`,
`incoming_like_unlock`, `profile_boost_spend`, `admin_adjustment`, `refund`,
`adjustment`.

Existing rows are rewritten once, so the history is consistent. The wallet,
`earned_today` and the rewarded daily cap count `rewarded_ad_credit`.

## Owner setup (requires access outside the repository)

### Supabase owner

1. Apply the migration:
   `supabase db push` (or run
   `20261209_v0_7_0_hearts_rewards_center.sql` in the SQL editor).
2. Verify:
   ```sql
   select day, hearts from public.daily_reward_schedule order by day;
   select feature_key, reward_amount, heart_cost, daily_limit from public.heart_features;
   select product_id, hearts, enabled from public.heart_store_products order by sort_order;
   ```
3. Deploy the functions:
   ```bash
   supabase functions deploy admob-ssv --no-verify-jwt
   supabase functions deploy verify-heart-purchase
   ```
   `admob-ssv` must accept Google's unauthenticated callback; `verify-heart-purchase`
   requires the member JWT and must not use `--no-verify-jwt`.
4. Secrets:
   - `admob-ssv`: `ADMOB_REWARDED_AD_UNIT_ID`, optional `ADMOB_REWARD_ITEM`,
     `ADMOB_ENVIRONMENT`.
   - `verify-heart-purchase`: `GOOGLE_PLAY_PACKAGE_NAME`,
     `GOOGLE_PLAY_SERVICE_ACCOUNT_EMAIL`, `GOOGLE_PLAY_PRIVATE_KEY`,
     `GOOGLE_PLAY_ENVIRONMENT`.
5. For development SSV testing, add the tester:
   `insert into public.heart_dev_testers (user_id) values ('<uuid>');`
6. Never put the service-account key or the service role key in the app.

### AdMob owner

1. Create the Android app and a rewarded unit.
2. AdMob → Ad sources → SSV callback URL:
   `https://<project-ref>.functions.supabase.co/admob-ssv`.
3. Put the real unit id in `gradle.properties` and in the `admob-ssv` secret, then
   set `makeout.admobTestMode=false` for the production build.

### Google Play Console owner

1. Monetize with Play → Products → One-time products. Create the five ids above
   as consumable products with the target base prices.
2. Activate them; wait for propagation.
3. Add license testers and test through an internal testing track. A debug
   sideload cannot prove the production Play flow.
4. Link the Play Developer API service account (Play Console → Users and
   permissions) with “View financial data” and order management access, and
   enable the Android Publisher API in Google Cloud.

### RTDN (recommended)

Configure a Real-time Developer Notification Pub/Sub topic to call
`revoke_heart_purchase` for refunds/revocations. This repository does not include
a Pub/Sub receiver; the SQL function is ready for it.

## Verification status

Checked on 2026-12-07.

| Check | Result |
|---|---|
| `:app:compileDebugKotlin` | Passed |
| `:app:testDebugUnitTest` | 204 tests, 0 failures, 0 skipped (8 are new: welcome track, ad cap, Play account binding) |
| `:app:assembleDebug` | Passed — `app/build/outputs/apk/debug/app-debug.apk`, 112,127,247 bytes, versionName `0.7.0`, versionCode `10` |
| Migration on a real Postgres | **Passed** — the whole file applies cleanly and 55 behavioural checks pass; see §SQL verification |
| APK on a physical device | Installed and launched on a 720×1544 handset. The header, subtitle and the error/retry state render; see §Screenshots |
| Hearts screen with live data | **Verified in the follow-up fix** — migrations 20261207–20261209 were applied to the linked project and the populated screen (balance, day cards, rewarded card, five packages) was captured on a device. See `docs/24_hearts_wallet_rpc_firebase_launcher.md` |
| Before/after screenshots | **Partial** — only the new build could be captured. The previous build had already been replaced on the test device, so there is no "before" image |
| Rewarded ad load/serve | **Not verified** — requires a device that is served an ad |
| AdMob SSV end to end | **Not verified** — `admob-ssv` is not deployed and no real unit is configured |
| Google Play purchase + verification | **Not verified** — no products, license tester or service account are configured |
| Daily claim timing on a live account | **Not verified** on the live project; the rule itself is covered by §SQL verification and the unit tests |

Nothing above is reported as working just because it compiles. In particular, no
production payment is claimed to work until a real license-tester purchase has
been verified through the Developer API.

### SQL verification

The migration had never been executed anywhere, so it was run against a real
Postgres engine (PGlite, Postgres in WebAssembly) on a stub of the schema left by
the v0.6.1 migrations (`auth.uid()`, `profiles`, `heart_wallets`,
`heart_transactions` with the original type CHECK, `heart_features` at 30/ad and
3/day, `reward_ad_sessions`, `heart_unlocks`, `rewarded_ad_events` with the v0.6.0
columns, `application_configuration`, `ensure_heart_wallet`). The complete
migration file then applied without error and 55 assertions passed:

* schedule is 50 + 20×6 = 170 and the catalogue is the five products in order
  with no price column in the payload;
* day 1 claims 50, a second claim in the same window is `too_early`, walking the
  track with 25-hour gaps yields 20 per day to a balance of exactly 170, day 7
  sets `completed`, and a later claim returns `completed`;
* history pages of 3 return `has_more` and a usable `next_before`, and rows carry
  canonical types;
* an SSV session promises 30, credit adds 30, a replay is a duplicate that does
  not move the balance, a wrong amount is `reward_mismatch`;
* a `development` callback is refused for a non-tester and leaves the balance
  untouched, then credits once the member is in `heart_dev_testers`;
* purchase credit, token replay (no double credit), foreign-account token,
  unknown product, quantity ≠ 1 and idempotent revoke all behave as designed;
* `authenticated` gets `permission denied` for `credit_heart_purchase` and
  `revoke_heart_purchase`, while the member-facing RPCs stay callable;
* a legacy `ad_reward` row is normalised to `rewarded_ad_credit` by the trigger
  and an unknown type still violates the CHECK.

That run found one real bug, now fixed: `credit_heart_purchase` answered the
"already credited" duplicate before checking ownership, so another account that
replayed a credited token received `ok: true` (and that account's balance) instead
of `purchase_owned_by_another_account`. Ownership is now checked first.

The harness itself is a throwaway local script (Bun + `@electric-sql/pglite`); it
is not part of the repository and no Supabase project was modified.

### Device test

| Item | Value |
|---|---|
| Device | vivo 1902, Android 9, 720×1544, Google Play services present |
| Build | `com.makeout.app.debug` 0.7.0 (versionCode 10), installed 2026-12-07 14:57 |
| Install | `adb push` to `/data/local/tmp` then `pm install -r -t`; streamed `adb install` failed on this handset |

Observed: the app launches, the Hearts & Rewards screen opens as a single
scrollable rewards screen, the title and support text match the spec
("Hearts & Rewards", "Earn Hearts, collect rewards and unlock more ways to
connect."), the back and refresh controls render, and the error state is the
screen's own retry card carrying the backend's message. No crash, no ANR and no
layout overflow at 720×1544.

Not exercised on device: claiming Day 1, the 24-hour countdown, the rewarded
video, a Play purchase, and the populated history — every one needs the v0.7.0
migration (and, for the ad and purchase, the AdMob and Play Console setup).

### Release artifact

No release AAB or APK was produced. `app/build.gradle.kts` falls back to the
debug signing config when `keystore.properties` is absent, so a `bundleRelease`
here would be debug-signed and Play would reject it. With an upload keystore in
`keystore.properties`, `./gradlew bundleRelease` produces the AAB with no code
change; `makeout.admobTestMode` must be `false` and a real rewarded unit id set
for that build.

### Screenshots

New build, live backend without the migration — the honest current state of the
screen on a device:

![Hearts & Rewards error state on device](screenshots/v0_7_0/hearts_after_live_error_state.png)

A screenshot of the populated screen (balance, seven day cards, store prices,
history) does not exist yet; it needs the migration applied to the project.
