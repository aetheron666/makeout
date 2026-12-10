# MakeOut v0.5.0 — brand refresh, production auth, legal pages, strict Nearby and search

An incremental release on top of v0.4.0. Nothing was rebuilt: the existing
architecture, theme tokens, discovery deck, likes, matches, chat and moderation
are untouched. What changed is listed below, together with what was verified and
what could not be.

---

## 1. Launcher icon

The supplied monogram artwork is the only source. `tools/generate_brand_assets.py`
recovers its ink as an alpha mask (un-blending the white page), then composites it
— it is never redrawn, recoloured or traced.

| Layer | File |
| --- | --- |
| Adaptive background | `res/drawable/ic_launcher_background.xml` — plain white, no mask baked in |
| Adaptive foreground | `res/mipmap-*/ic_launcher_foreground.png` (5 densities) |
| Monochrome (themed icons) | `res/mipmap-*/ic_launcher_monochrome.png` |
| Notification small icon | `res/drawable-*/ic_stat_makeout.png` |

The mark is held to **50 %** of the 108 dp layer. That is not a stylistic choice:
the mark is wide and short, so what has to fit is its bounding circle, and 50 %
keeps the whole stroke inside the 66 dp safe circle that every launcher mask
guarantees. Nothing rounded is baked into the foreground; Android applies the
mask.

`ic_stat_makeout` is a white silhouette on transparency, used by
`MakeOutMessagingService` for every push type. The full-colour launcher icon is no
longer used as a status-bar icon.

## 2. One splash, not two

Previously there were two: a black `Theme.MakeOut.Splash` window and a separate
`BootScreen()` composable with a different layout and background.

Now:

* `Theme.MakeOut.Splash` uses a **white** window, the monogram and a 0 ms icon
  animation. `values-night` deliberately does not override it — the brand splash
  is white in both themes.
* `BrandSplash()` draws the same monogram at the same size and centre, then fades
  the supplied wordmark in beneath it. The system splash and the first Compose
  frame are therefore the same image in the same place: one continuous branded
  experience.
* `BootScreen` is deleted. There is no artificial hold: `MakeOutApp` leaves the
  splash as soon as the stored session resolves.
* `Theme.MakeOut`'s window background is white (dark in `values-night`), so a
  first launch no longer flashes black.

## 3. Google Sign-In

The flow itself was already correct — Credential Manager, Google ID token, a
fresh nonce generated per attempt and forwarded to both Google and Supabase,
`signInWithIdToken`. What changed:

* the button is now the standard identity button: official four-colour G
  (`res/drawable/ic_google_g.xml`), white surface, hairline border, black
  **Continue with Google**, identical in both themes;
* it has its own loading state (`UiState.googleLoading`) instead of borrowing the
  OTP spinner;
* cancellation, no-account, not-configured and failure each surface their own
  message.

The Web client secret is never in the app: only `GOOGLE_WEB_CLIENT_ID` (a public
identifier) is in `BuildConfig`.

Owner steps, including External audience, Production publishing, all three SHA-1
fingerprints and the exact Supabase callback URI: see
[`PRODUCTION_CREDENTIALS_AND_SETUP.md`](PRODUCTION_CREDENTIALS_AND_SETUP.md) §1.

## 4. White is the default theme

`AppThemeMode.DEFAULT = LIGHT`. A first launch has nothing stored, so it opens
white. An explicit saved choice still wins, including `DARK` or `SYSTEM` from an
earlier release — returning members are not forced into white.

The launch window, every semantic surface and the splash all follow, because they
read the same palette tokens.

## 5. Legal documents

Two complete drafts, authored once as HTML:

* `legal/privacy-policy.html`
* `legal/terms.html`
* `legal/legal.config.json` — the owner's values

`tools/build_legal.py` substitutes the owner's values and writes both the
deployable pages (`legal/dist/`) and the copies bundled in the app
(`res/raw/legal_*.html`). An empty value becomes a visible
"[to be completed by the operator]" marker, so an unfinished document is never
presented as final.

The policy is written against what the code actually does: the real `profiles`,
`profile_photos`, `swipes`, `messages`, `notification_devices` and
`rewarded_ad_events` columns; coarsened ~1 km location; no end-to-end encryption
(stated plainly); AdMob and its identifiers; Supabase, Google, FCM, Nexconn and
object storage — and no provider that is not integrated.

Where they appear:

* auth screen: "By continuing, you agree to our Terms & Conditions and
  acknowledge our Privacy Policy", with both titles as underlined brand links;
* Profile → Settings → **Legal**: Privacy Policy, Terms & Conditions, Manage
  privacy choices, Advertising preferences, Data request / support, Delete
  account.

Links open the hosted page in a Custom Tab when `makeout.privacyPolicyUrl` /
`makeout.termsUrl` are set, and otherwise open the bundled copy in-app. There is
no state in which a legal link is dead.

## 6. Permissions are contextual

* **Location** is requested only when the member taps **Nearby**, after a
  rationale dialog that states the 20 km rule and that exact positions are never
  shown. Declining keeps the app fully usable on For you, and the notice offers a
  settings shortcut. There is no background location and no request at launch.
* **Camera**, **microphone** and **contacts** are deliberately *not* declared and
  never requested. MakeOut has no in-app camera capture, no voice messages and no
  contact upload; declaring a permission for a feature that does not exist is
  exactly what this release is meant to avoid. Gallery selection uses the Android
  photo picker.

## 7. Strict 20 km Nearby

`supabase/migrations/20261206_v0_5_0_nearby_search_legal.sql`:

* enables PostGIS and pg_trgm;
* adds `profiles.location geography(Point,4326)`, maintained by a trigger from the
  already-coarsened `last_lat`/`last_lng`, with a GiST index;
* adds `get_nearby_profiles(radius_meters, limit, cursor)`, which **clamps the
  radius to 20 000 m inside the function**. A tampered client cannot widen the
  circle. It keeps every existing eligibility rule (age, gender, intent, blocks,
  visibility, moderation, suspension, demo gate) and uses
  `ST_DWithin(...)` — a spatial index query, not a Kotlin filter;
* returns `radius_meters` and `needs_location`, so the UI can be honest.

Client behaviour:

* Nearby is always a live query; it never uses the cached For you deck, never
  falls back to For you, and never widens the radius to find results;
* the existing filters are *not* re-applied client-side for Nearby, because they
  could only hide eligible people;
* the empty state is its own screen: **"No one nearby right now"** with Refresh,
  Location settings and Return to For you. "Couldn't load profiles" remains
  reachable only from a real failure;
* distance still comes from `public_profile_json`, rounded server-side.

## 8. Approximate map

`get_nearby_map(p_target)` returns the viewer's own point plus a peer point that
is:

1. snapped to a ~2.2 km grid, then
2. offset by a deterministic per-viewer, per-pair, **per-day** vector of up to
   ~1.1 km derived from `md5(viewer || peer || date)`.

Repeating the request from one account returns the same point, so repetition
cannot triangulate; different accounts see different points, so averaging across
accounts cannot recover a real position. The displayed distance comes from the
stored coarsened points and is rounded — never from the fuzzed marker.

`ApproximateMapCard` draws two markers and a dashed line locally. It is
deliberately not a tile-backed SDK: no API key, no per-view cost, and no request
that could leak a position. `mapPlacement()` is pure and unit-tested, so a future
Maps SDK can replace the composable without touching the data contract.

## 9. Search

Discover → top-right search icon (the filter button is untouched).

* `search_discoverable_profiles(query, limit, cursor)` matches display name, city,
  profession and interest names only — never email, phone, date of birth or ids.
  It applies the same eligibility rules as discovery, plus a per-member rate limit
  (`take_rate_slot`, 30/min by default) and a 2-character minimum.
* The client debounces 320 ms, cancels stale requests, paginates on scroll, and
  has distinct loading, empty and error states.
* **Send Request** reuses `submit_swipe`, so self-requests, duplicate likes,
  blocks and reciprocal-match creation are the same server transaction as a
  swipe. Rows show Send Request / Request Sent / Liked You / Matched from
  `request_state`.

## 10. Advertising consent

Google's User Messaging Platform is now wired (`AdConsentManager`):

* consent information is refreshed on every launch from `MainActivity`;
* the form is shown when required, and the privacy-options form is reachable from
  Profile → Advertising preferences when the provider requires a persistent entry
  point;
* `AdsManager` will not initialise the SDK — so no ad request is made — until
  `canRequestAds()` is true. It fails closed.

Ads are still verified server-side (AdMob SSV) before any reward is granted.

## 11. Verification

| Check | Result |
| --- | --- |
| `:app:testDebugUnitTest` | **168 tests, 0 failures** |
| `:app:assembleDebug` / `assembleRelease` / `bundleRelease` | **BUILD SUCCESSFUL**, exit 0 |
| Migration applied to the linked project | **applied**; all three functions exist and reject anonymous calls (§11.2) |
| Google sign-in on a device | **not run** — no OAuth client id, no device |
| Nexconn connect | **not run** — no App Key/Secret; `nexconn_enabled` is still false |
| FCM delivery | **not run** — no service account, no `google-services.json` |
| Push/legal/link screenshots | **not captured** — no device attached (`adb devices` empty) |

### 11.1 Build and tests

```bash
export JAVA_HOME="/c/Users/<you>/.jdks/jbr-21.0.11"
./gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:bundleRelease --console=plain
```

`BUILD SUCCESSFUL`, exit 0. **168 tests, 0 failures, 0 skipped.**

| Artifact | Size |
| --- | --- |
| `app/build/outputs/apk/debug/app-debug.apk` | 112,163,558 B |
| `app/build/outputs/apk/release/app-release.apk` | 88,331,972 B |
| `app/build/outputs/bundle/release/app-release.aab` | 42,301,429 B |

The release artifacts are **debug-signed**: there is no `keystore.properties`, so
Gradle falls back to the debug key. That is fine for internal testing and must
not be uploaded to Play (see the owner guide §4 for the signing steps).

The size is dominated by the Nexconn/Rong chat SDK's native libraries, not by
this release's additions.

New tests in this release:

* `MapPlacementTest` — markers stay inside the card for tiny and huge offsets,
  north is up, identical points do not divide by zero.
* `SearchViewModelTest` — one character never reaches the server, fast typing
  collapses into one request, Send Request reuses the like path, a reciprocal
  like reports Matched, clearing resets the screen.
* `LegalTextTest` — block order and kind, inline markup stripped, entities
  decoded, a stylesheet never becomes body text.

### 11.2 Database

The migration is additive and was applied to the linked project
(`supabase db push --linked --include-all`). Verified afterwards by calling each
new function through PostgREST with the anon key: all three return
`42501 permission denied for function …`, which is the intended grant — they
exist, they are executable by the `authenticated` role only, and anonymous callers
cannot reach them. An authenticated run with a real session was not performed, so
the actual result sets (20 km cut-off, fuzzed map point) remain unverified against
live data. Re-check with:

```sql
select public.get_nearby_profiles(20000, 5, null);
select public.search_discoverable_profiles('an', 5, null);
select public.get_nearby_map('<some-user-uuid>');
```

Expected: the nearby call never returns a profile beyond 20 km; the search call
returns at most 5; the map call returns `available = false` for a member with no
stored position, rather than invented coordinates.

## 12. Honest status

* The icon, monochrome layer, notification icon and splash artwork are generated
  from the supplied images. They were inspected as rendered PNGs, **not** on a
  physical launcher.
* Google sign-in, Nexconn chat and FCM remain unverified end-to-end because the
  credentials in §1–§3 do not exist yet. The app reports those states instead of
  faking them.
* Legal pages are product drafts. They must be reviewed by a lawyer, and the
  operator identity fields in `legal/legal.config.json` must be filled in, before
  public release.
* `demo_profiles_enabled` must be set back to `false` before a real launch.
