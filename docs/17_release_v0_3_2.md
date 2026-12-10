# 17 · Release v0.3.2 — interest selection & safe-area correctness

An incremental fix release on top of v0.3.1. No screen, route, backend
integration, stored field or interaction was removed. Version: `versionCode=5`,
`versionName="0.3.2"`.

Two release-blocking defects were reproduced from the code paths first, then
fixed at their root:

1. Onboarding “What are you into?” could show no interests, chips did not
   reliably toggle, and the profile could not be completed even with enough
   interests picked.
2. Content sat under the Android status bar / cutout on onboarding and auth.

---

## 1. Interest selector

### Root causes

**(a) Catalogue failure emptied the selector.**
`ProfileRepositoryImpl.loadInterests()` only fell back to the Room cache or the
bundled `assets/interests.json` when there was **no access token**:

```kotlin
val token = runCatching { sessionProvider.accessToken() }.getOrNull()
if (token == null) { /* cache, then bundle */ }
val raw = api.rpc("list_interests", ...)   // any failure propagated
```

A signed-in user with a flaky network, an RPC error or a parse error got
`AppResult.Failure`, so the ViewModel left `categories` empty and put the
message in the *global* `error` field (rendered near the bottom bar), not in the
interest step. The step rendered skeletons/blank space with no retry.

**(b) Offline ids were slugs, the RPC needs UUIDs.**
`assets/interests.json` is keyed `id == slug` (e.g. `coffee`). The server
catalogue uses `uuid` primary keys, and `complete_onboarding` does:

```sql
select coalesce(array_agg(value::uuid), '{}') into v_interest_ids ...
```

Selecting from the bundled copy therefore sent `coffee` to a `uuid` cast: the
request failed with a Postgres `22P02`-class error, and the wizard could never
complete while offline or after a catalogue failure.

**(c) Selection and layout were not stable.**
The UI event carried a transient `Interest` object rather than an id, the
selected-chip summary above the grid changed the grid’s height on every pick,
and the summary repeated labels already present in the grid — so a tap could
land on a chip that had just moved.

### Fix

* **Canonical id handling** — new pure object
  `domain/model/InterestIds.kt`:
  * `canonicalForServer(selected, catalog)` maps UUIDs *and* slugs to live
    UUIDs, de-duplicates (a slug and its UUID cannot create two join rows), and
    reports keys it cannot resolve.
  * `remap(selected, catalog)` rewrites offline slug picks onto live ids when
    the catalogue arrives, so the chips stay highlighted.
  * `isUuid` / `canonicalOrNull` for diagnostics.
* **Resilient catalogue** — `ProfileRepositoryImpl.loadInterests()` now:
  * validates cached rows (non-blank, unique ids),
  * catches network/RPC/parse failures and falls back to a valid cache and then
    the bundled catalogue instead of failing the step,
  * only writes the cache from a successful live response.
* **Persistence safety** — `completeOnboarding()` resolves the selection to
  UUIDs with one forced refresh if needed. If a choice still cannot be mapped,
  it throws a validation error with a retryable message instead of sending a
  slug or silently persisting a partial set. The server RPC remains the
  authority (min 3 / max 12, `is_active`, delete-then-insert is idempotent).
* **ViewModel** — `OnboardingViewModel`:
  * `onInterestToggled(id)` replaces the object-based toggle with an immutable
    `Set<String>` replace.
  * Catalogue load exposes `loadingInterests`, `interestLoadError` and
    `retryInterests()`.
  * Slug selections are remapped after a catalogue refresh.
  * `submit()` canonicalises before any photo upload; failure keeps every
    interest and photo, returns to the interest step and allows retry.
  * `submitting` is claimed synchronously, so a double tap cannot enqueue two
    uploads/RPCs.
* **Step UI** — `OnboardingScreen`:
  * fixed-height selected rail (no reflow while tapping),
  * live “N of 3 interests selected” counter and “Pick N more” hint,
  * loading skeleton, load-failure card with **Try again**,
  * id-based category/grid chips with `testTag`s for UI tests.
* **Chip semantics** — `SelectableChip` uses `selectable(Role.Checkbox)`, a
  48 dp minimum height, a visible check mark and theme-aware colours.

---

## 2. Status bar / safe area

### Root cause

`MainActivity` calls `enableEdgeToEdge()`, so the app draws behind transparent
system bars. Primary screens already consumed `statusBarsPadding()`. Two screens
did not:

* `OnboardingScreen` used `.imePadding().navigationBarsPadding()` plus fixed
  top spacing — it never consumed the status bar or display cutout.
* `AuthScreen` used a fixed `24.dp` top spacer and an inner
  `navigationBarsPadding()` spacer — again no status bar/cutout inset.

Fixed dp spacers cannot adapt to cutouts, gesture vs three-button navigation,
rotation or keyboard height.

### Fix

* New root helper in `Scaffold.kt`:

  ```kotlin
  @Composable fun Modifier.safeDrawingPadding(): Modifier =
      safeDrawingPadding(WindowInsets.safeDrawing)

  fun Modifier.safeDrawingPadding(insets: WindowInsets): Modifier =
      windowInsetsPadding(insets)
  ```

  `WindowInsets.safeDrawing` is the union of status bars, navigation bars,
  display cutout and IME. It is applied **once** at the screen root; the
  background still draws edge-to-edge.
* `OnboardingScreen` root now uses `.safeDrawingPadding()` and the step content
  is weighted, so the footer stays above the keyboard/navigation area.
* `AuthScreen` root uses `.safeDrawingPadding()`; the scroll column lives inside
  it. The old `imePadding` / `navigationBarsPadding` spacers were removed to
  avoid double insets.
* `MainActivity` keeps `enableEdgeToEdge()` and sets status/navigation icon
  appearance from the app palette in a `SideEffect`, so light mode gets dark
  icons and dark mode gets light icons.
* Discovery hero/card dimensions are untouched; only root safe-area padding was
  corrected. The match celebration overlay, the bottom navigation bar and the
  other primary screens already consumed real insets on a single edge and were
  left as-is.
* `ChatScreen` had a genuine double inset and was fixed too. Its root combined
  `statusBarsPadding()` with `imePadding()`, while the composer added
  `WindowInsets.navigationBars` of its own; with the keyboard open that stacked
  the navigation-bar height on top of the IME and left a dead gap under the
  composer. The screen now takes a single `.safeDrawingPadding()` pass at the
  root and the composer's nested inset modifiers are removed.

---

## 3. Test coverage

Command:

```bash
./gradlew :app:testDebugUnitTest
```

Result: **128 tests, 0 failures, 0 skipped** (was 84 before v0.3.2; 44 new).
v0.3.2 adds Robolectric 4.14.1 (API 34) and Compose UI test dependencies so
composition, semantics and `android.net.Uri` behave like a device without an
emulator.

| Suite | v0.3.2 cases |
| --- | --- |
| `InterestIdsTest` | UUID pass-through, slug→UUID, mixed de-duplication, offline catalogue unresolved, unknown keys reported, empty, remap (slug/UUID/unknown/empty), UUID detection. |
| `OnboardingViewModelTest` | Catalogue grouping, load failure + retry, failed refresh keeps the catalogue on screen, toggle/deselect, multi-select, max cap, blank ids, category independence, search independence, slug remap on refresh, minimum enabled/disabled, below-minimum error, slug→UUID submit, persistence failure + retry, unresolved-slug refusal, duplicate submit, `ViewModelStore` retention across host recreation, photo-upload failure. |
| `SelectableChipTest` | Selected/not-selected semantics, tap toggling, 48 dp target, light and dark themes. |
| `InterestsStepTest` | Immediate toggle + counter, three picks reach minimum, collapse/expand keeps selection, search filters without clearing, scroll to off-screen chip, load failure + retry. |
| `SafeDrawingPaddingTest` | All four edges, status+nav union, cutout edge, IME, nested padding does not compound. |

Existing suites (validation, auth, discovery, quota, error mapping, onboarding
cooldown, etc.) still pass unchanged.

### Physical-device matrix (not executed)

No Android device or emulator was available (`adb devices` empty; the installed
`android-35/google_apis/x86_64` system image is incomplete — only an
`.installer` marker exists). The following must still be run before store
submission:

| # | Condition | Screens | Expected |
| --- | --- | --- | --- |
| 1 | Cutout phone, gesture nav, dark | Onboarding all steps, Auth | No content under status bar/cutout/nav; back and progress visible |
| 2 | Same, three-button nav | Onboarding, Auth | Footer clears nav bar; no double gap |
| 3 | Small phone (≤ 5"), light | Onboarding interests, Auth | Chips scroll, Continue reachable, no clipping |
| 4 | Large phone / tablet, dark | Onboarding interests | Category grid fills width; hero dimensions on Discovery unchanged |
| 5 | Keyboard open on auth email and onboarding search | Auth, Interests | Focused field and Continue above IME; no double inset |
| 6 | Rotate while 4 interests selected | Onboarding interests | Every chip stays selected; counter/hint correct |
| 7 | Background/foreground during catalogue load | Interests | State preserved; retry available if load failed |
| 8 | Light/dark toggle | All primary tabs | Status/nav icons readable; discovery layout identical |

---

## 4. Build artifacts

| Artifact | Path | Signing |
| --- | --- | --- |
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` | Android debug key |
| Release APK | `app/build/outputs/apk/release/app-release.apk` | Android debug key (no `keystore.properties`) |
| Release AAB | `app/build/outputs/bundle/release/app-release.aab` | Android debug key (no `keystore.properties`) |

`keystore.properties` is intentionally absent from this workspace, so the
release artifacts are installable and inspectable but **not store-signed**.

---

## 5. Known limitations / follow-ups

* **No device verification.** The physical inset matrix and TalkBack pass are
  specified above but unexecuted. Robolectric covers semantics and synthetic
  inset unions, not OEM cutout behaviour.
* **No published screenshots for v0.3.2.** Robolectric text rasterisation is not
  faithful enough to use as design evidence; the existing `docs/screenshots`
  captures are from v0.2 device runs. Capture the eight matrix rows on hardware
  before publishing release notes externally.
* **Offline onboarding needs a live catalogue for the final step.** Slug picks
  are retained, but `complete_onboarding` requires UUIDs. If the device is
  offline at submit, the user gets an explicit retry prompt rather than a
  corrupt profile; the wizard cannot complete entirely offline by design.
* **Interest rows are only inserted for active catalogue rows.** If an interest
  is deactivated between load and submit, the server drops it. The client still
  enforces min 3 before sending; a future improvement is to return the accepted
  ids from the RPC and re-validate.
* **v0.3.1 production OTP remains blocked** by the Supabase project
  configuration (no custom SMTP, 2 emails/hour project-wide, magic-link
  templates). See `docs/16_release_v0_3_1.md`; nothing in v0.3.2 changes that.
