# MakeOut 0.6.1 — splash, batched discovery and the Hearts economy

Incremental on top of 0.6.0. No existing screen, route, table or RPC was removed.

## 1. One branded splash

| Before | After |
| --- | --- |
| AndroidX splash drew the monogram, then the Compose splash drew the mark plus wordmark — two logo moments (first without a name) | The system splash window is white and **draws no icon** (`@drawable/ic_splash_blank`); the single Compose screen owns the whole brand |
| Mark centred on its own, wordmark placed `104dp` lower | One `Column` containing mark + wordmark, centred **as a group** inside `safeDrawingPadding()`; compact `14dp` gap |
| Wordmark faded in as two blocks | Each of the seven letters fades and rises with a 34 ms stagger; `Make` is `#111114`, `Out` is `MakeOutColors.Pink` |
| No post-entrance state | Soft `SrcATop` gradient sweep across the brand pixels once the entrance settles |

The entrance is guarded by `rememberSaveable` + `Animatable`, so it runs once per presentation and survives a configuration change without replaying. The shimmer is a draw-time gradient (no blur, no layer, no layout pass) and stops with the composition when `RootState.Ready` is published.

Android's required launch integration is untouched: `installSplashScreen()` still runs, the white window and `postSplashScreenTheme` are unchanged.

## 2. Discovery warm-up and 10-profile batches

New pieces:

- `domain/discovery/DiscoveryBatchQueue.kt` — pure queue: ten-profile batches, next-batch trigger at **8 consumed cards**, id-based dedupe, cursor and exhaustion state.
- `data/discovery/DiscoveryPrefetchManager.kt` — repository-level coordinator: per-mode queues, one in-flight request per mode (mutex + flag), Room warm start, thumbnail warm-up, failure fallback to the cached queue.
- `core/media/ThumbnailWarmer.kt` — Coil `thumb`-only prefetch (`360×480`), never full-resolution photos.

`get_discovery_feed` was already cursor-paged (`score:id`); the client now sends `p_limit = 10` and the stored cursor instead of an offset. `get_nearby_profiles` keeps its server-enforced 20 km clamp and is never cached: `cached(NEARBY)` always returns an empty page, so a For You card can never appear as Nearby.

Room additions (`makeout.db` v3, cache-only so destructive migration is safe):

- `cached_profiles.mode` — one queue per feed mode.
- `discovery_state(mode, cursor, exhausted, updated_at)` — resumable cursor.

Cache invalidation: swipe/super-like delete the served row; filters reset the mode's queue; sign-out calls `clearAll()` (in-memory queues + Room).

Startup order in `RootViewModel.resolve()`: session → profile → **warm-up bounded to 1.5 s** → `Ready`. A 650 ms floor covers the entrance animation only on the first resolution; returning from background is not delayed.

## 3. Hearts moved to Home

- `DiscoveryScreen` toolbar: `For you / Nearby` selector, flexible space, **Heart pill** (live balance from `get_heart_wallet`), Search, Filters. Widths switch to a compact pill under 380 dp; Search and Filters are never dropped.
- The chip opens the existing `HeartsScreen`. The tab icon/route is unchanged.
- `ProfileScreen` no longer lists "Heart wallet"; the wallet, ledger and history are unchanged.

## 4. Reward and unlock values

`heart_features` is the single source of truth, updated by `20261208_v0_6_1_splash_prefetch_hearts.sql`:

| feature | value |
| --- | --- |
| `rewarded_ad.reward_amount` | **30** Hearts per verified video |
| `rewarded_ad.daily_limit` | 3 ads/day (90 Hearts) |
| `unlock_like.heart_cost` | **10** Hearts per unique incoming liker |

No screen hardcodes these: the wallet, the Discover chip, the Likes dialog and the "earn" copy all read the server catalogue (with copy-only fallbacks for a not-yet-loaded wallet).

## 5. Unlock confirmation and locked-like privacy

- Tapping a locked like opens a confirmation dialog: blurred preview, **"Unlock this profile for 10 ❤️?"**, live balance, Confirm/Cancel.
- Short balance keeps the dialog open with **"Not enough Hearts. Watch a rewarded video to earn 30 Hearts."** and an Earn action that runs the verified-ad flow inline.
- The client calls `unlock_incoming_like(p_liker, p_idempotency_key)`; it opens a per-(viewer, liker) advisory lock and delegates to the existing transaction, which validates the real like, refuses blocked/already-unlocked targets, locks the wallet, deducts once, writes the unique unlock and the ledger row.
- `get_profile_likes` now redacts unrevealed entries **server-side**: `display_name` and `age` are null, and the photo payload contains only the `thumb` variant. The 80%-style blur is a presentation of real, reduced data — not a veil over a full profile.
- Locked cards render `contentDescription = "Locked profile"`, never the member's name.

## 6. Tests added

- `DiscoveryBatchQueueTest` — ten-card batch, no fetch at seven, fetch at eight, one batch per window, overlap dedupe, exhaustion, filtered-slot advance, reset.
- `DiscoveryPrefetchManagerTest` — single request at the threshold, no refetch on the ninth/tenth card, For You/Nearby isolation, failed prefetch keeps cached cards, warm-up is idempotent.
- Existing discovery/search fakes updated for the new repository surface.

## 7. Verification

Run locally:

```bash
./gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

Status for this change set:

- `:app:testDebugUnitTest :app:assembleDebug` → **BUILD SUCCESSFUL**, 196 tests, 0 failures. Debug APK at `app/build/outputs/apk/debug/app-debug.apk`.
- **Visually verified** on an attached Motorola device (720×1544): the system window is plain white with no icon, then exactly one branded splash; mark + wordmark form a compact centred group; `Make` is charcoal and `Out` is the theme pink; a mid-animation frame shows only `Mak`, and a later frame shows the full wordmark under the shimmer; the Discover toolbar shows the Heart pill beside Search and Filters. Frames are in `docs/screenshots/v0_6_1/`.
- **Not verified**: the Heart pill showed `—`, not a number, because the live project does not yet have the v0.6.0/v0.6.1 migrations, so `get_heart_wallet` is unavailable. No fake balance is shown.
- **Not verified**: the 10-Heart unlock dialog, the 80% blur and the repeat-unlock-free rule were not exercised on device (that needs a signed-in account with real incoming likes and the migration applied).
- **Not verified**: AdMob SSV end-to-end (needs a production rewarded unit and the `admob-ssv` function deployed with the SSV callback URL).
- **Not verified**: admin account-deletion processing, as no `admin_roles` row exists in this environment.
- The migration and both edge functions are **not deployed**; the Supabase CLI is available but the production push was not authorised.
- No release AAB: without `keystore.properties` the release build would be debug-signed, so only the debug APK is delivered.

### Screenshots (device, 720×1544)

| File | What it shows |
| --- | --- |
| `docs/screenshots/v0_6_1/splash_entry.png` | Mark alone, entrance in progress |
| `docs/screenshots/v0_6_1/splash_letters.png` | Letter-by-letter stagger (`Mak` visible) |
| `docs/screenshots/v0_6_1/splash_settled.png` | Final centred group: charcoal `Make`, pink `Out` |
| `docs/screenshots/v0_6_1/discover_toolbar.png` | Discover toolbar with the Heart pill, Search and Filters |

There is no "before" screenshot: the previous APK was overwritten by this build and the workspace has no version control history to rebuild it from.

## 8. Deployment steps (project owner)

1. `supabase db push` — applies `20261207…` then `20261208…`. Check for RLS/constraint errors; no production data is dropped.
2. Deploy `admob-ssv` and configure the AdMob SSV callback URL (`https://<project>.supabase.co/functions/v1/admob-ssv`).
3. Confirm `heart_features` shows `rewarded_ad = 30` and `unlock_like = 10` (`select feature_key, heart_cost, reward_amount, daily_limit from heart_features;`).
4. Put the anon key in `legal/account-deletion.html` and publish it.
5. With a device: verify one splash, letter-by-letter entrance, shimmer stop, first Discover card without a wait, the eighth-swipe prefetch, a 10-Heart unlock (and its repeat being free), and an SSV credit of exactly 30.
