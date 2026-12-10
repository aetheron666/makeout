# 27 · v0.7.4 — Discoverability, incoming requests, double-tap Super Like, one splash

Targeted production release. No dependency, package or schema-breaking change.

## 1. Root causes

### 1.1 Alex, age 22, was undiscoverable

Alex is the account `moderatorff007@gmail.com` (`74e63a4c-…`), display name
`alex`, birth date `2003-12-11` (22 on the test date). The account was **not**
missing and its profile was **not** unlinked. Three separate facts excluded it:

1. **The account had deleted itself.** `audit_events` shows
   `account_deleted` at `2026-12-01T07:09:47Z`, actor = the account itself.
   `delete_my_account()` tombstones the profile: `deleted_at`, `is_suspended =
   true`, `is_discoverable = false`, `discovery_paused = true`,
   `onboarding_completed = false`, `photo_approved_count = 0`. The function
   expects the delete-account Edge Function to remove the `auth.users` row
   afterwards. That function is not deployed, so the auth row survived.
2. **The member signed in again and re-onboarded.** `complete_onboarding` ran on
   `2026-12-08T12:29Z` (preferences and interests were rewritten, name and birth
   date restored, `onboarding_completed = true`) — but it never cleared the
   tombstone. The app therefore looked healthy while every discovery, search and
   like query still excluded the row. This is the actual defect: a
   re-onboarding could not revive a self-deleted account.
3. **No approved photograph.** Both live photos are `pending`; the other two
   were removed. Discovery requires `photo_approved_count > 0`, and approvals
   are a human moderator action (`moderate_photo`). The two pending images are
   screenshots of the app itself, not profile photographs, so they were **not**
   approved.

### 1.2 Incoming requests never reached the recipient

`get_profile_likes` (rewritten in 20261208) selected the whole photo row as a
composite and then dereferenced it as `c.photo.id` / `public.photo_json(c.photo)`.
On the deployed server every call failed:

```
POST /rest/v1/rpc/get_profile_likes
404 {"code":"42P01","message":"missing FROM-clause entry for table \"photo\""}
```

The like was stored, the push was queued, and the recipient's Likes list could
not be read at all. The Matches screen also only showed mutual matches, so a
search-initiated request had no visible destination.

### 1.3 Two logo screens at launch

Two independent layers drew a logo: the Android starting window
(`Theme.MakeOut.Splash` → `windowSplashScreenAnimatedIcon = ic_splash_mark`, a
logo-only image) and the Compose `BrandSplash` (monogram + wordmark). The first
is the redundant one.

### 1.4 Super Like used the vertical axis

`SwipeDeck` used `detectDragGestures`, consumed every drag on the card and
committed `SwipeDirection.UP` past 16 % of the card height. That both stole the
profile's vertical scroll and made an upward drag a Super Like.

## 2. Code changes

| Area | File | Change |
| --- | --- | --- |
| Splash | `res/values/themes.xml`, `res/drawable/ic_splash_clear.xml` | The starting window keeps the white brand background and draws a transparent icon, so only `BrandSplash` shows a logo. `ic_splash_mark.png` deleted. |
| Gesture | `feature/discovery/SwipeDeck.kt` | `detectDragGestures` → `detectHorizontalDragGestures`; `SwipeDirection.UP`, the vertical offset and the Super Like stamp removed; the card no longer consumes vertical drags. |
| Gesture | `core/designsystem/component/Media.kt` | `PhotoPager` gained an optional `onDoubleTap`; the tap zones now use one `detectTapGestures` detector, so a double tap cancels the pending single tap and photo navigation cannot fire from it. |
| Gesture | `feature/discovery/DiscoveryScreen.kt` | Double tap calls `superLike()`; a `SuperLikeBurst` overlay outlives the consumed card; hint text updated. |
| Gesture | `feature/discovery/DiscoveryViewModel.kt` | `superLikeLocked` makes one recognised gesture one request across cards. |
| Requests | `feature/matches/MatchesViewModel.kt` | Loads incoming requests from `get_profile_likes`, answers with `submit_swipe`, guards duplicate taps, reloads on badge changes and on resume. |
| Requests | `feature/matches/MatchesScreen.kt` | New Requests section above the matches grid: sender identity, Super Like marker, in-place Like/Pass, hidden-like count that opens Likes. |
| Requests | `navigation/MakeOutApp.kt` | `onOpenLikes` for the hidden-like row. |
| Search | `feature/search/SearchViewModel.kt` | Query normalisation (trim + collapse spaces), monotonic request token so a slow answer cannot replace a newer one, sent confirmation. |
| Search | `feature/search/SearchScreen.kt` | Transient "Request sent to …" banner. |

## 3. Database changes

| Migration | Contents |
| --- | --- |
| `20261211_v0_7_4_discoverability_and_requests.sql` | `profiles_revive_self_deleted` trigger: finishing onboarding on a tombstoned row with no moderator reason clears `deleted_at`, `is_suspended`, `discovery_paused` and publishes it, with an `account_revived` audit row. One-time backfill for rows already in that state. New `my_discovery_status()` RPC that names the exact exclusion reason (available to the client; no screen calls it yet). |
| `20261212_v0_7_4_incoming_likes_repair.sql` | `get_profile_likes` rewritten with a `LATERAL` join and plain photo columns. Same contract, reveal rules, ordering and JSON shape. |

No RLS policy was changed or weakened. Both functions remain `security definer`
with a pinned `search_path` and the same grants.

## 4. Verification (live, deployed project)

`tools/verify_v0_7_4.mjs` — **24 passed, 0 failed**, two real authenticated
accounts plus a revival account, all throwaway accounts removed afterwards:

* a newly onboarded account is published and appears in the other account's feed;
* search finds it for `alex`, `Alex`, `ALEX`, `aLeX`, ` alex `, `ale`, `lex`;
  an unrelated query returns nobody;
* a like is accepted, the recipient's `get_profile_likes` returns it, and a
  `like` row is queued in `notification_outbox`;
* a repeated like does not duplicate the request; a self-like is refused;
* the recipient's like creates exactly one match row;
* delete → tombstone → re-onboard → the account is published and discoverable
  again by another member;
* the real Alex row is no longer tombstoned and still has
  `photo_approved_count = 0`.

Unit tests: `:app:testDebugUnitTest` — **228 tests, 33 suites, 0 failures**,
including new tests for the double tap, the right swipe, the upward drag on the
card, the vertical scroll, search normalisation, stale responses and the Matches
request flow.

Build: `:app:assembleDebug` BUILD SUCCESSFUL, `app-debug.apk` 112,148,841 B;
`:app:bundleRelease` BUILD SUCCESSFUL, `app-release.aab` 43,122,707 B
(debug-signed: the project has no upload keystore).

## 5. Remaining owner action

Alex needs **one real profile photograph**. The two pending uploads are
screenshots of the app, so they were not approved. After a real photo is
uploaded, approve it with `moderate_photo(photo_id, 'approved')` (or the admin
console); the account is otherwise fully restored and eligible, and will appear
in discovery and search immediately.

No device or emulator is attached to this machine, so the splash transition,
the double tap and the Matches section were not observed on a screen. They are
covered by the Robolectric Compose tests above and by the live backend checks.
