# v0.7.2 — Sign-out fix, Profile app bar, launcher stroke

Targeted fix release. No redesign, no new routes, no database migration.

---

## 1. Sign out

### Root cause (verified in the code path, not guessed)

The button was wired, the coroutine ran, and Supabase sign-out executed. The
failure was **navigation restoration**, not the callback and not the session:

`RootViewModel` collected `session`/`isGuest` and only replaced the shell when

```kotlin
(_state.value as? RootState.Ready)?.guest != false
```

For a signed-in member the shell is `Ready(guest = false)`, so that expression is
`false` and the branch was skipped. Meanwhile `SessionProvider.signOut()` had
already cleared the stored session, so the app was left **unauthenticated with
the authenticated NavHost still on screen** — Profile stayed visible, every
request behind it failed with `401`, and only a process restart showed Welcome.
That is exactly "the Sign Out button does not work".

Secondary defects on the same path:

* `SupabaseApi.signOut()` wrapped the request in `runCatching`, so a failed
  server-side revocation was invisible and the app always reported success.
* No confirmation, no in-flight state, no error path.
* `NexconnChatManager.disconnect()` and the discovery prefetch were already
  dropped by the root collector, but **Room caches, badge counts, the in-memory
  cached profile and the FCM device-token association were not**.
* Nothing removed the previous account's device token, so push intended for the
  old account could arrive while another account was signed in.

### What sign-out does now

`AuthRepository.signOut(localOnly = false)`:

1. **Revokes the server session** — `POST /auth/v1/logout` with the member's
   access token, retried once after 350 ms. `401`/`403` count as "already
   revoked" (verified: a repeated logout returns `403`).
2. On a network/5xx failure it **keeps the session and returns the error**. The
   dialog stays open with the reason, the button is re-enabled, and a secondary
   **"This device only"** action performs a local-only sign-out for a member who
   is offline. Nothing ever claims a remote sign-out that did not happen.
3. **Unbinds the FCM token** while the token is still usable:
   `DELETE /rest/v1/notification_devices?fcm_token=eq.…&user_id=eq.<self>`.
   Row level security (`devices_own`) limits this to the member's own row, and
   the FCM token itself is untouched — `PushRegistrar.sync()` re-registers it for
   the next sign-in. No other member's registration is reachable.
4. **Drops chat transport**, then clears every account-scoped cache:
   discovery, discovery state, matches, conversations, messages, cached profile,
   badge counts, onboarding draft, seen-likes watermark. Public data (interest
   catalogue) and device preferences (theme, language, distance units, ad
   consent) are kept; the Room file is not deleted.
5. **Clears the stored session in a `finally`**, so a cleanup failure can never
   leave the member apparently signed in.

`ProfileViewModel` + `SignOutController` provide the interaction: confirmation
dialog ("Sign out of MakeOut?" / "You will need to sign in again to access your
account and conversations." / Cancel / Sign Out), single-flight execution with a
spinner and "Signing out…", and idle / signing out / failure states.

`RootViewModel.signedOut()` is now the single reaction to a lost session
(sign-out, revoked refresh token, cold start). It replaces the destination with
`Ready(WELCOME, guest = false)`, which re-keys the NavHost, so the authenticated
back stack is gone and Back cannot reopen Profile or Messages. Guest preview is
never entered automatically — `SessionStore.clear()` sets `guest_mode = false`.

`ProfileRepositoryImpl` now drops its in-memory `profileState` when the session
disappears, so a previous member's profile cannot be served to the next account
before its first refresh.

Account deletion is untouched.

### Backend verification (deployed project, real API)

`tools/verify_sign_out.mjs` — two throwaway accounts, deleted afterwards:

```
PASS  register_device_token binds the token to the member  (HTTP 200)
PASS  the token row belongs to the member
PASS  the member deletes their own device row through PostgREST  (HTTP 204)
PASS  the device row is gone
PASS  the second member registers a token  (HTTP 200)
PASS  another member's device row cannot be deleted  (HTTP 204)
PASS  a spoofed user_id filter still cannot delete it  (HTTP 204)
PASS  logout is accepted  (HTTP 204)
PASS  the refresh token is revoked after logout  (HTTP 400)
PASS  a repeated logout is harmless  (HTTP 403)

10 passed, 0 failed (throwaway accounts removed)
```

No migration was needed: the existing `notification_devices` RLS policy already
allows a member to delete their own row, which is the correct place for that
rule.

---

## 2. Profile app bar

The 22 dp mark inside the Profile header row was removed. The title now starts on
the same 20 dp content margin as the subtitle, settings button, cards and the
rest of the app; typography, spacing, insets and the preferences button are
unchanged. Light/dark come from the existing palette (`TextPrimary` /
`TextSecondary`), so no new app-bar background was introduced.

Only this bar changed. The logo drawable, splash art, notification icon,
authentication screens and every other branded surface are untouched.

---

## 3. Launcher icon stroke

The mark is raster artwork (`tools/generate_brand_assets.py`); there is no vector
path to re-stroke, and redrawing it was explicitly out of scope. The stroke is
thickened on the ink's own mask (`tools/thicken_launcher_stroke.mjs`):

1. decode the 4x master, find the ink bounding box;
2. grow the alpha mask by 2 px on every side (a max filter, which rounds the
   endings like a round line cap);
3. paint the new pixels with the **nearest original ink colour**, so the
   black→magenta gradient continues rather than flattening;
4. resample back to the exact original bounding box, and paste at the original
   origin — the footprint cannot move or grow;
5. re-export all five densities from the master.

| Measure | Before | After |
|---|---|---|
| Artwork bounding box, 4x master | 232 × 146 px at (100,142) | 232 × 146 px at (100,142) |
| Artwork size on the 108 dp canvas | 58 × 36.5 dp | 58 × 36.5 dp |
| Stroke width, 4x master | 11 px | ≈ 15 px (**+4 px at source scale**) |
| Stroke width in dp | 2.75 dp | 3.75 dp |
| Per density | — | mdpi +1 px, hdpi +1.5 px, xhdpi +2 px, xxhdpi +3 px, xxxhdpi +4 px |
| Half-diagonal vs 36 dp mask radius | 34.3 dp | 34.3 dp (unchanged, no clipping) |
| Internal gaps | open | still open |

The +4 px is inside the requested 3–4.5 px window at the source artwork's own
scale, and scales proportionally with density. The monochrome layer received the
same treatment so the themed icon keeps the new weight.

Comparison sheet: `docs/screenshots/v0_7_2/launcher_stroke_before_after.png`
(circle and squircle masks, identical tile size). Original density files are kept
for reference in `docs/screenshots/v0_7_2/before_res/`.

---

## 4. Tests

`./gradlew.bat :app:testDebugUnitTest` — **214 tests, 31 suites, 0 failures**.
New coverage:

* `SignOutControllerTest` — confirmation before any session change, cancel,
  success, failure (dialog stays, error shown, action re-enabled), duplicate-tap
  guard, and that the local-only path is forwarded as `localOnly = true`.
* `ProfileAppBarTest` — the bar renders "Profile" and "Your space, your rules",
  no "MakeOut" logo node, the preferences button stays, and Sign out opens the
  confirmation dialog whose Cancel dismisses it.
* Existing fakes updated for the new `signOut(localOnly)` contract, and
  `FakeProfileRepository` can now start with a signed-in profile so the Profile
  sections (and therefore the Account row) render in a Compose test.

---

## 5. Still open / not verified

* **On-device sign-out was not exercised**: no phone or emulator was attached to
  this machine (`adb devices` empty, no AVDs), so the 17-step device script
  (sign in → Profile → Sign out → Cancel → Sign out → Back → different account)
  and the Profile before/after screenshots could not be captured. The sign-out
  mechanics were verified against the deployed API and in unit tests; the UI
  states are verified by the Compose test. Please run the device pass before
  shipping.
* Push delivery remains unverified (no notification sent).
* The release AAB is debug-signed; there is still no keystore in the project.
* `versionCode` is unchanged (10); bump it before uploading.

### Owner steps to close the device pass

1. With a phone connected: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
2. Profile → Sign out → Cancel (still signed in) → Sign out again → Sign Out.
3. Confirm Welcome appears, Back does not reopen Profile, and a second account
   sees none of the first account's likes, matches, conversations or messages.
4. Capture the Profile header and the confirmation dialog for the release note.
