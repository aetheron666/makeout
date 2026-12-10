# 18 · Release v0.3.3 — theme propagation, onboarding RPC, photo-upload integrity

Status: **code complete, migration deployed to production, 139 JVM/Robolectric tests green.**
Not published: no signed release keystore, no device screenshots (see §7).

---

## 1. Scope

Three production defects, no redesign:

| Issue | Symptom | Blocking? |
| --- | --- | --- |
| A | Light theme showed white scaffold with black cards, fields, switches and image placeholders | Cosmetic, app-wide |
| B | `Could not find the function public.complete_onboarding(...) in the schema cache` | **Yes — onboarding could not persist** |
| C | `Photo upload failed: duplicate key value violates unique constraint "profile_photos_one_primary"` | **Yes — onboarding could not complete on retry** |

Everything from v0.3.0–v0.3.2 is preserved: auth, OTP, discovery/swipe physics,
story cards, matching, messaging, caching, ads, moderation, onboarding steps,
interest selection and the v0.3.2 safe-area handling.

---

## 2. Root causes

### A. Theme: tokens were theme-aware, components were not

`MakeOutTheme` already published a complete `MakeOutPalette` (`LocalMakeOutPalette`)
with separate light and dark schemes, and `MakeOutColors.*` read from it. The
scaffold therefore changed correctly. The defect was that a set of components
bypassed the palette with literal colours:

* `SettingsSection` in `ProfileScreen` used `Color(0xFF111116)` for the whole
  settings container — the large black panels in the light-theme screenshot.
* `OnboardingScreen` used `Color(0xFF121216)` for every text-field container,
  `Color(0xFF141418)` for unselected relationship options, interest-error and
  bio-prompt rows, `Color(0xFF111116)` for the add-photo tile, and a fixed
  `#1B1B22 → #101014` gradient with **white** text for the height card.
  (White text on a light surface is unreadable; that was a second latent bug.)
* `ProfileScreen` set `uncheckedTrackColor = Color(0xFF24242B)` on every switch.
* `Media.placeholderBrush` (and the empty pager, `InitialAvatar`) fell back to
  `#1A1A20/#101014` and `#2A2A33/#17171B`, which is the black photo placeholder
  seen in light mode.
* `ShimmerBox` used `#15151A/#23232B`; `ChatScreen`/`InboxScreen` used
  `#121216` (composer, search) and `#1C1C22/#17171B` (received bubbles, typing).
* `SponsoredCard`'s native ad views hardcoded `Color.WHITE` headline and
  `#A6A6AD` body.
* Text field colours were re-declared inline four times in onboarding plus auth
  and the report sheet, so a theme change could never reach them centrally.

The other hardcoded values were audited and **intentionally kept**: scrims and
caption pills over photographs (`#000000` gradients), the lightbox, the welcome
hero gradient, swipe stamps, and the brand gradients (pink/cyan/orange). Those
are image overlays or brand assets, not surfaces — replacing them would break
contrast over photos. Uploaded photographs themselves are never tinted; only
application-owned placeholders changed.

### B. RPC: two incompatible contracts

The database shipped `public.complete_onboarding(p_payload jsonb)` (migration
`0004`). PostgREST resolves RPCs by **argument name**, and the client posts a
flat JSON object, so it searched for a 14-argument function and returned
`PGRST202`. The observed error listed exactly the client's keys — including
`birthDate`, because `OnboardingPayloadDto.birthDate` had no
`@SerialName("birth_date")`.

Confirmed against the linked project (`evznvxajasgbqrsqcibf`):
`0001`–`0010` applied, the payload-object overload was the only signature.

### C. Photos: retries inserted a second primary row

`MediaRepositoryImpl.uploadPhoto` inserted `profile_photos` directly with
`is_primary = true` for the first photo. On any retry (upload failure, RPC
failure, double tap) it inserted again, and the partial unique index
`profile_photos_one_primary (user_id) where is_primary and deleted_at is null`
rejected it. Storage keys were also derived from a fresh
`UUID.randomUUID()` inside `ImageCompressor` on every attempt, and
`x-upsert: false` meant a re-upload of the same object failed with 409.

---

## 3. Database changes

Migration: [`supabase/migrations/20261201_v0_3_3_onboarding_photo_integrity.sql`](../supabase/migrations/20261201_v0_3_3_onboarding_photo_integrity.sql)

Additive only — no table, constraint, index, policy or user row is removed.

1. `profile_photos.upload_id uuid` + partial unique index
   `profile_photos_user_upload (user_id, upload_id) where deleted_at is null`.
2. `public.complete_onboarding(bio, birth_date, discover_genders,
   discover_intent, display_name, gender, height_cm, intent, interest_ids,
   marital_status, max_age, max_distance_km, min_age, zodiac)` — the canonical
   contract, named exactly as the Kotlin payload.
   * `auth.uid()` only; no caller-supplied id is ever trusted.
   * Validates name, 18+ date, bio ≤ 200, height 120–230, zodiac enum, age range
     and distance.
   * Requires 3–12 interests **and** that every id is a real active catalogue
     row (`invalid_interest` instead of silently dropping picks).
   * Requires at least one photo and normalises to exactly one cover photo.
   * Replaces `user_interests` (idempotent), upserts preferences, seeds
     notification/location rows, and returns `get_my_profile()` — all in one
     transaction.
   * `SECURITY DEFINER`, `set search_path = public`, `revoke all from public`,
     `grant execute to authenticated`.
3. Dropped the obsolete `complete_onboarding(jsonb)` overload (no dependants).
4. `public.register_profile_photo(p_upload_id, p_object_key, p_variants,
   p_width, p_height, p_bytes, p_checksum, p_blur_hash, p_caption, p_position,
   p_is_primary)`:
   * `SELECT … FOR UPDATE` on the profile row serialises photo mutations.
   * Validates ownership of the storage path (`<uid>/%`) and caption length.
   * Returns the existing row unchanged when `upload_id` already exists, so a
     retry cannot insert or re-primary anything.
   * When a new primary arrives it demotes the previous one **in the same
     transaction**, so the partial unique index is satisfied throughout.
5. `photo_json` now also returns `upload_id` (additive key) for reconciliation.
6. `notify pgrst, 'reload schema'`.

RLS is untouched — the new functions are the only writers and both derive the
actor from `auth.uid()`.

---

## 4. Client changes

### Theme

* `MakeOutPalette` gained `switchOffTrack`, `switchOffThumb`, `shimmerBase`,
  `shimmerHighlight`, `placeholderStart/End`, `avatarStart/End` with light and
  dark values; exposed through `MakeOutColors`.
* New `makeOutTextFieldColors(error)` is the single text-field palette; used by
  onboarding (name, interests search, bio, photo captions), auth, and the report
  sheet. Container, text, placeholder, cursor, focused/unfocused/disabled/error
  borders and icon tints all come from the palette.
* `SettingsSection`, switches, relationship options, interest error/prompt rows,
  add-photo tile, height card, chat composer/bubbles, inbox search, story
  avatars, skeletons, photo placeholders and the native ad copy now read the
  palette.
* Runtime switching: `AppThemeMode` (`system`/`light`/`dark`) is persisted in
  `PreferencesStore` (DataStore) and collected in `MainActivity`, so a change
  repaints every visible composable immediately, survives restarts, and
  `system` still follows Android. A compact Appearance section in Profile
  switches it.
* Status/navigation icon contrast already followed the palette (v0.3.2) and now
  also flips when the pinned theme differs from the system theme.

### RPC

* `OnboardingPayloadDto.birthDate` now serialises as `birth_date`; `city`
  removed (not part of the canonical contract).
* `ProfileRepositoryImpl.completeOnboarding` keeps the snake_case contract and
  maps failures: `PGRST202`/404 → “Profile service is temporarily unavailable”,
  RPC validation codes (`invalid_interest`, `age_restricted`, …) → readable
  sentences, network/timeout preserved, everything else →
  “We couldn't save your profile. Please try again.”

### Photos

* `PickedPhoto.uploadId` is generated once at selection and is the storage key
  and RPC idempotency key. Caption edits and retries preserve it.
* Object keys: `profiles` bucket `<uid>/photos/<uploadId>_<variant>.webp`;
  storage writes now upsert, so a retry overwrites instead of 409-ing.
* Registration goes through `register_profile_photo`; the direct table insert is
  gone.
* `UiState.uploadedPhotoIds` remembers committed uploads, so “Finish profile”
  after a profile-write failure retries **only** the profile step.
* Duplicate-tap protection from v0.3.2 is unchanged (synchronous claim).
* Errors are mapped in `MediaRepositoryImpl.photoFailure` — no constraint names,
  SQL codes or raw payloads reach the UI.

---

## 5. Deployment evidence (production)

```bash
$ supabase migration list --remote
   Local      | Remote | Time (UTC)
   …
   `20261201` | ` `    | `20261201`      # pending before push

$ supabase db push --remote --yes
Applying migration 20261201_v0_3_3_onboarding_photo_integrity.sql...
Finished supabase db push.
```

PostgREST resolution probe (anon key, deliberately no session):

```
POST /rest/v1/rpc/complete_onboarding        → 401 {"code":"42501","message":"unauthorized"}
POST /rest/v1/rpc/register_profile_photo     → 401 {"code":"42501","message":"unauthorized"}
```

Both reach the function body. Before the migration the same call returned
`PGRST202 Could not find the function … in the schema cache`. The 401 is the
functions' own authentication guard, which proves both discovery and execution
permissions.

Re-run `supabase migration list --remote` to confirm `20261201` is now present
in the remote history.

---

## 6. Tests

139 JVM tests, 0 failures, 0 errors, 0 skipped (11 new):

| Suite | New coverage |
| --- | --- |
| `ThemePropagationTest` | Every surface token is light in light mode / dark in dark mode and differs between themes; text tokens invert; brand pink/orange unchanged; **text-field container follows the theme** (rendered under both `MakeOutTheme` variants); theme-mode storage round-trip and safe default. |
| `OnboardingPayloadDtoTest` | Wire keys equal the deployed argument set, `birth_date` not `birthDate`, interest ids as a JSON array of UUID strings, nullable fields as explicit nulls. |
| `OnboardingViewModelTest` | Retry reuses the same upload id; a retried Finish does not re-upload committed photos (the exact `profile_photos_one_primary` path); each picked photo has a distinct stable id that caption edits preserve. |

Existing suites (128) still pass unchanged, including the v0.3.2 interest
selection, safe-inset and duplicate-submit tests.

---

## 7. Limitations — what is *not* proven

* **No device or emulator was available.** No before/after screenshots were
  produced. Theme propagation is asserted at token level and by rendering the
  shared text-field palette under both themes, not by a pixel diff of every
  screen. Robolectric text rasterisation was already judged unfaithful for
  design evidence in v0.3.2.
* **No authenticated end-to-end onboarding run.** The live probes above prove
  the functions exist and are reachable; they do not prove a real user's
  profile, interests and photo rows commit. That needs a real account on a
  device (see the checklist in §8).
* Photo-upload idempotency is enforced server-side and covered client-side, but
  the real storage round-trip (upload → metadata → retry → single primary) has
  not been executed against the live bucket from a device.
* Release APK/AAB are **debug-signed**: the workspace still has no
  `keystore.properties`.
* Production OTP delivery still depends on the owner's Supabase SMTP
  configuration (unchanged from v0.3.1).
* **Onboarding draft persistence across process death is not implemented.**
  Rotation and in-process retries keep the form, the picked photos and their
  upload ids (the ViewModel survives configuration changes), but a process kill
  loses the picker URIs. Those URIs are one-shot grants from the system photo
  picker, so persisting them would not be restorable either; the user re-picks.
  The server side is idempotent, so re-picking cannot create a second primary.
* **Orphaned objects are reduced, not swept.** Because every retry upserts the
  same `<uid>/photos/<uploadId>_*.webp` keys, a failed attempt does not
  accumulate duplicates. The `janitor` edge function drains the explicit
  `storage_cleanup_queue` (deleted photos) only; there is no scheduled scan that
  diffs bucket objects against `profile_photos` with a retention window. An
  abandoned selection that never commits can therefore leave one object set.

---

## 8. Manual acceptance checklist (device)

Theme
1. Settings → Appearance → Light: every card, switch, input, placeholder and
   chat bubble is light; uploaded photos look unchanged.
2. Back to Dark: all surfaces return; no white-on-white text.
3. Kill and reopen the app → the pinned theme persists.

Onboarding / RPC
4. New account → complete all steps → 3+ interests → one photo + caption →
   Finish profile → lands in discovery with `onboarding_completed = true`.
5. Repeat with an existing profile (edit and resubmit) → no duplicate
   `user_interests`, no duplicate profile row.
6. Airplane mode during Finish → recoverable error, selections and photos kept;
   reconnect and retry → succeeds once.

Photos
7. Upload one photo → exactly one `is_primary` row.
8. Retry the same upload (force-stop mid-upload, reopen, Finish) → still one
   row, same `upload_id`, no `profile_photos_one_primary` error.
9. Add a second photo and set it as cover → exactly one primary, previous
   demoted.
