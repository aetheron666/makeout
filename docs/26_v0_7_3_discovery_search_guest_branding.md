# v0.7.3 — Discovery and search repair, authenticated-only access, branding, startup, Billing and legal insets

This release is a targeted stabilisation pass on the existing app. Package id,
dependency versions, Kotlin/Gradle/AGP versions, architecture and business rules
are unchanged. No user, profile or ledger row was deleted.

---

## 1. P0 — Discover failed with `relation "paged" does not exist`

### Root cause

Not a missing function, not a stale PostgREST cache and not an empty database.
`get_discovery_feed`, `get_nearby_profiles` and `search_discoverable_profiles`
each read their `paged` CTE **after** the statement that declared it had ended:

```sql
with candidates as (...), paged as (... limit v_limit + 1)
select ... into v_rows from paged;

if jsonb_array_length(v_rows) > v_limit then
    select ... from paged ...   -- `paged` is out of scope here
end if;
```

plpgsql does not resolve SQL relations at `CREATE FUNCTION` time, so the function
was created successfully and only failed when a page was actually full — exactly
when there were more eligible profiles than one batch. A project with a short
feed looked healthy, which is why the defect survived earlier verification.

Reproduced against the deployed project before the fix:

```
POST /rest/v1/rpc/get_discovery_feed {"p_mode":"for_you","p_limit":10}
404 {"code":"42P01","message":"relation \"paged\" does not exist"}
```

### Repair — `supabase/migrations/20261210_v0_7_3_discovery_search_repair.sql`

- Each function computes the page position once with `row_number()` **inside**
  the CTE statement, emits the rows with `filter (where position <= v_limit)` and
  takes `next_cursor` from `position = v_limit` in that same statement.
- Argument names, argument types, return shape, JSON keys, eligibility filters,
  ranking and grants are unchanged: no new overloads, no client contract change.
- Search ordering is now `rank desc, id desc` only, so the sort key and the
  `rank:id` cursor are identical. Previously the order also used
  `last_active_at`, which the cursor did not carry — a page boundary could
  duplicate or skip a profile.
- Added partial indexes for the filters every query applies
  (`profiles_discovery_feed_idx`, `profiles_search_rank_idx`).
- `NOTIFY pgrst, 'reload schema'` at the end.

Applied with `supabase db push --remote`; migration history now lists
`20261210`.

### Verified against the deployed project (`tools/verify_discovery_search.mjs`)

Two throwaway accounts were created through the Auth admin API, signed in with
real password sessions, given real `profiles` + `profile_preferences` rows with
an approved photo and a stored position, then removed at the end.

```
19 passed, 0 failed
```

Covered: feed 200 with 10 profiles (previously HTTP 404), second member present,
caller excluded, nearby 200 within the 20 km clamp, partial lowercase search
finds the member, no e-mail leaks into search JSON, block removes from both
surfaces, anon refused 401 on both, one-character query empty, discovery paging
7 pages / 20 unique profiles with no duplicates, search paging unique across
batches, and the five Heart product ids present in the backend catalogue.

### Empty vs error in the app

Already distinct and unchanged: a successful empty page renders "You're all
caught up" with Refresh / Adjust filters, a failed page renders "Couldn't load
profiles" with the server reason and Try again. `relation "paged" does not exist`
can no longer be mistaken for an empty state because the request now succeeds.

---

## 2. P0 — A registered account could not be found by search

The same pagination defect broke search as soon as a query had more than one
page of matches. The cursor/sort mismatch above was the second cause.

Eligibility is unchanged and was confirmed to be the reason a *brand new*
account is not searchable until it is genuinely eligible:

- `onboarding_completed`, `is_discoverable`, not `discovery_paused`,
  not `is_suspended`, `deleted_at is null`;
- at least one approved photo (`photo_approved_count > 0`);
- an 18+ birth date inside the viewer's age range;
- gender compatible with the viewer's discovery preference;
- intent compatible (`both` on either side matches);
- not blocked in either direction.

Two-account acceptance (A searches B, B searches A, partial + case-insensitive,
blocked excluded, one-character empty, pagination unique) passes against the
deployed backend. Search request mapping, debounce (320 ms), minimum length (2),
cancellation and result de-duplication were already correct in
`SearchViewModel` and remain covered by unit tests.

---

## 3. P0 — Guest login and guest preview removed

This was a product-flow removal, not a hidden button.

- `SessionStore`: the `guest_mode` preference, `isGuest`, `setGuest` are gone.
- `AuthRepository` / `AuthRepositoryImpl`: `isGuest` and `enterGuestMode` removed.
- `SessionProvider`: guest accessors removed.
- `RootState.Ready` no longer carries a `guest` flag; `RootViewModel` lost
  `enterGuest`/`exitGuest` and all guest branches. No session → Welcome, full
  stop. Sign-out still re-keys the NavHost, so Back cannot reopen an
  authenticated screen.
- `MakeOutApp`: the NavHost is keyed by destination; chat and match deep links
  are only registered when the graph started authenticated, so a deep link
  cannot bypass the welcome screen.
- Welcome screen: "Continue as Guest" and its notice are gone; the screen offers
  sign-in only.
- Removed guest state and read-only sample branches from Discover, Search
  entry, Likes, Matches, Messages/inbox, Chat, Hearts, Profile and Profile
  detail; deleted `GuestBanner` and the guest-only `SampleData` fixture, and the
  `continue_as_guest` / `guest_notice` strings.
- No RLS policy was changed or removed. Anonymous calls to the discovery and
  search RPCs are still refused (verified 401).

Protected destinations (Discover, Nearby, Search, Likes, Matches, Messages,
Profile, Hearts, Super Likes, profile editing) now all require a session.

---

## 4. P1 — Launcher stroke, another +3–4.5 px

Using the same alpha-mask technique as v0.7.2 (the artwork is raster; there is no
vector path to re-stroke), with `--radius 1`:

| | before | after |
|---|---|---|
| Stroke run (master, 432 px canvas) | 19 px | 23 px (**+4 px**) |
| Stroke at 1x (108 dp reference) | 4.75 dp | 5.75 dp |
| Ink bbox | 232×146 px at (100,143) | 232×146 px at (100,143) — **unchanged** |
| Half-diagonal vs 36 dp mask radius | 34.3 dp | 34.3 dp |

Geometry, gradient, rounded ends, position, adaptive viewport, background and
monochrome variant are unchanged; all five densities were re-exported from the
4x master at 58 dp artwork width. Before/after sheet at identical display size
for circle and squircle masks:
`docs/screenshots/v0_7_3/launcher_stroke_before_after.png` (originals kept in
`docs/screenshots/v0_7_3/before_res/`). Heart inner gaps remain open.

Splash mark and notification icon are untouched.

---

## 5. P1 — Welcome Back / sign-in logo

`MakeOutLogo` now draws the approved tightened monogram
(`logo_makeout_monogram_tight`): transparent, gradient, correct aspect ratio, no
launcher tile, no crop. Dark mode keeps the identical geometry and alpha and
paints the ink white with `ColorFilter.tint(White, BlendMode.SrcIn)`, so the
surrounding stays transparent instead of gaining a plate.

The superseded thin login mark (`logo_makeout.png`) was deleted, so the old
asset cannot be reused by accident. Launcher, splash wordmark and notification
icon are unchanged.

---

## 6. P0/P1 — Startup: the blank white screen

### Root cause

`Theme.MakeOut.Splash` deliberately used `@drawable/ic_splash_blank` — an empty
drawable — so the **system starting window** was a plain white page. Android
keeps that window until the first Compose frame, so the member saw several
seconds of unbranded white before `BrandSplash` appeared.

### Change

- The system splash now uses the same gradient monogram on the same pure-white
  background (`@drawable/ic_splash_mark`), so the starting window and the Compose
  splash read as one continuous branded launch instead of white → logo → app.
  `ic_splash_blank` was deleted; the branded Compose splash is still the single
  custom splash and still routes Welcome / Onboarding / Discover.
- `Application.onCreate` no longer does disk work on the main thread:
  notification-channel creation and the session-maintenance worker are scheduled
  on an IO-dispatched application scope, so neither delays the first frame.
- Discovery prefetch during launch remains bounded at 1.5 s inside the splash
  budget; a slow or failed prefetch can never hold the splash.

Cold-start timing could not be measured: this machine has no attached device or
emulator (`adb devices` empty, no AVDs). The fix is structural (unbranded frame
removed, main-thread disk work removed), not a measured speed-up, and is reported
as such.

---

## 7. P0 — Heart prices

The store already refused to invent prices; the query path was tightened:

- Offers are read from the eligible one-time purchase option Play returns
  (`ProductDetails.oneTimePurchaseOfferDetails`, Billing 7.1.1 — the installed
  version, not upgraded).
- `refreshOffers` now replaces known products' entries (a Play Console price
  change cannot leave a stale price on screen) and drops products Play no longer
  returns.
- Products Play cannot sell for this account are logged with their ids and a
  hint (product state, purchase option, country), instead of failing silently.
- The store's unavailable state now names the real causes (inactive product or
  purchase option, country availability, not installed from a testing track) and
  points at the existing refresh control. Cards without an offer stay disabled
  and show "Play price unavailable".
- Purchases are still verified server-side by `verify-heart-purchase` before any
  Heart is credited; the client callback never credits. Pending, cancelled,
  refunded and already-consumed tokens keep their existing handling.

Owner setup, testing-track requirements, API access and the verification table:
`docs/MAKEOUT_HEART_PRODUCTS_SETUP.md`.

Backend catalogue verified: all five product ids are returned by
`get_heart_store_products`. Actual `formattedPrice` values are **not verified
here** — that needs Play Console access and an opted-in license tester on a
Play-installed build.

---

## 8. P1 — Legal screens under the status bar

`LegalScreen` draws its own background edge-to-edge and never used a Scaffold, so
nothing consumed the status-bar inset and the title/Back row sat under the clock,
signal and battery icons.

Fix: `statusBarsPadding()` on the header row and `navigationBarsPadding()` on the
screen column. The background still paints behind both system bars; content is
inset exactly once (no Scaffold inset plus manual padding). Applies to both
Privacy Policy and Terms & Conditions, light and dark, since they share the same
document component. Text, links, scroll position and branding are untouched.

---

## 9. Checks run

| Check | Result |
|---|---|
| `:app:compileDebugKotlin` | BUILD SUCCESSFUL |
| `:app:testDebugUnitTest` | 216 tests, 31 suites, 0 failures |
| `tools/verify_discovery_search.mjs` (deployed project) | 19 / 19 pass |
| `supabase db push --remote` | `20261210` applied |
| `:app:assembleDebug` | BUILD SUCCESSFUL — `app-debug.apk` 113,114,507 B (113.1 MB) |
| `:app:bundleRelease` | BUILD SUCCESSFUL — `app-release.aab` 43,132,004 B (43.1 MB, debug-signed: no keystore) |
| Launcher measurement (`thicken_launcher_stroke`, `icon_bbox`) | footprint unchanged, 34.3 dp < 36 dp |
| Guest references in `app/src` | none left |

New unit tests: `SearchViewModelTest` now also proves that a failed search is an
error and never the empty state, and that `loadMore` appends the next page while
dropping a repeated id.

## 10. Not verified here (and why)

- No phone or emulator is attached, so the app was not launched: no on-device
  cold-start timing, no screenshots of the sign-in logo or the legal headers, no
  Play purchase flow, no FCM/Nexconn round trip.
- Play prices need Play Console access, published products and an opted-in
  license tester.
- The two-account discovery/search test ran through the deployed API with real
  Auth sessions and real profile rows, not through the app UI.

Owner actions that remain: publish/activate the five products in India, add
testers + license testers to an internal track, configure Play Developer API
access for `verify-heart-purchase`, and (for an uploadable build) add a keystore
and bump `versionCode`.
