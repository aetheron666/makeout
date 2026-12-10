# MakeOut v0.3.0 — immersive discovery, profile story & OTP backend correction

An incremental enhancement of the shipped v0.2 application. No screen, route,
backend integration, stored field or interaction was removed. The only controls
deliberately removed are the Like/Pass action buttons on Discover, which the
brief explicitly replaces with swipe-only discovery.

## 1. What was already there (inventory)

Before changing anything, the v0.2 tree was inspected end to end:

- Auth state machine, six-box OTP UI, saved OTP state and back policy.
- Google Credential Manager sign-in, guest preview, onboarding (9 steps),
  interest selection, photo upload/compression, profile editing.
- Discovery feed (`get_discovery_feed`), filters, swipe persistence, likes,
  matches, celebrations, inbox/chat, badges, ads, blocking/reporting.
- Room cache, DataStore session/badges, Coil image pipeline, Supabase Realtime.
- Dark/light semantic palette (`MakeOutPalette`), brand logo and launcher icon.

Everything above is still wired the same way. The new discovery UI reads the
existing `get_discovery_feed` / `get_profile_by_id` payloads.

## 2. Discovery — photo-first hero

`SwipeDeck.kt` now renders one immersive card:

- Height is computed from the real available discovery area:
  `85%` of the content box, clamped to `430–780 dp`, so it never overflows a
  short device or stretches on a tall one.
- Full-bleed Coil photo (`ContentScale.Crop`, crossfade, blur-hash placeholder,
  failed-load fallback), rounded corners, a subtle next-profile card behind it
  (scaled 0.95, translated 14 dp, dimmed, non-interactive).
- Bottom gradient carrying, in reference order: activity pill → `Name, age` +
  vector verified badge → profession (hidden when absent) → city → distance
  (only in Nearby, only when the backend returns one) → three translucent chips.
- Chips are strictly derived from the payload: shared-interest count, profession,
  approximate distance or city, then interests. **No match percentage is shown**
  because no compatibility score exists in the backend — the reference's `94%`
  is not fabricated.

### Photo navigation

`PhotoPager` gained invisible left/right tap zones and a `userScrollEnabled`
switch. On the hero the pager is non-scrollable, so a horizontal drag belongs to
the like/pass gesture; taps advance the photo, and a single-photo profile taps
through to the full profile. Progress segments remain at the top. Tap zones
never block vertical page scrolling.

### Gesture arbitration

- Tap → change photograph.
- Horizontal drag past 26% width → like (right) or pass (left), with the existing
  spring heart/cross, stamps and haptics.
- Vertical drag → the enclosing page scroll.

`SwipeDeckState.committed` and `DiscoveryViewModel.inFlightTarget` still
guarantee one request per gesture and no duplicate likes. Optimistic advance,
rollback on failure and match celebration are unchanged.

## 3. Progressive profile story

`DiscoveryScreen` is now **one** `verticalScroll` page: header, mode selector,
optional guest banner, hint, hero card, then story cards. There are no nested
vertical scrollers, and the scroll column reserves 116 dp at the bottom so the
fixed bottom navigation never covers the gallery.

New composables in `ProfileSections.kt`:

| Section | Data source | Hidden when |
| --- | --- | --- |
| `My Ideal Sunday` | `profiles.ideal_sunday` | null/blank |
| `Basics & Interests` | gender, height, marital status, zodiac, intent, interests | no chips |
| `Relationship Goals` | `profiles.relationship_goals[]` | empty |
| `Photos & Moments` | approved photos + captions | no photos |

`About`, `Interests` and `PhotoGallerySection` remain in the codebase and are
still used by the full profile flow. The full profile screen
(`ProfileDetailScreen`) now uses the same story cards, keeps its Pass/Like
buttons and report/block sheet, and is the accessible alternative to gesture-only
discovery.

No Fantasies section was invented: the schema still has no column, visibility
rule or moderation path for it.

## 4. Swipe-only discovery

Removed:

- `DiscoveryActions` (the pass / view / like row under the card), including its
  ghost and filled variants.

Kept:

- The Likes tab and its icon, plus Matches / Messages / Profile.
- `submit_swipe`, quota accounting, reciprocal-like matching.
- The full profile screen's explicit buttons, as an accessibility fallback.

## 5. Pure-white light theme

`MakeOutLightPalette` now uses:

| Token | Value |
| --- | --- |
| background / surface / card | `#FFFFFF` |
| cardElevated / field | `#F5F5F5` |
| chip background | `#F8F8F8` |
| outline | `#E5E5E5` |
| text primary / secondary / tertiary | `#161616` / `#777777` / `#A5A5A5` |

`MakeOutBackground` no longer paints the pink/cyan radial glows in light mode,
so the scaffold is literally `#FFFFFF`. Brand pink stays on selection, links and
section headings. The hero gradient stays dark for white-text contrast. The dark
palette is unchanged.

## 6. Backend — optional story fields

`supabase/migrations/0010_profile_story.sql` (applied to
`evznvxajasgbqrsqcibf`):

- Adds nullable `profession`, `ideal_sunday`, and
  `relationship_goals text[] not null default '{}'`, with length checks.
- Recreates `public_profile_json` with the same contract plus four additive keys
  (`gender`, `profession`, `ideal_sunday`, `relationship_goals`). Both
  `get_discovery_feed` and `get_profile_by_id` return mapped profiles from this
  one function, so no other RPC changed.

Client: `ProfileCardDto`, `DiscoveryProfile`, Room cache columns (database v2,
destructive cache migration — it is only a cache) and the sample guest deck were
updated. Guest sample profiles carry invented, clearly-sample story content.

## 7. OTP backend — root cause and what actually changed

The client was already calling the correct pair:

- `POST /auth/v1/otp` `{ email, create_user: true }`
- `POST /auth/v1/verify` `{ type: "email", email, token }`

The defect was entirely hosted configuration. `supabase config diff` against the
live project showed:

| Setting | Before | After |
| --- | --- | --- |
| `auth.email.otp_length` | **8** (app renders 6 boxes) | **6** |
| `auth.email.otp_expiry` | 3600 s (app says 10 minutes) | **600 s** |
| `auth.site_url` | `http://localhost:3000` | `https://makeout.app` |
| allowed redirects | none | `https://makeout.app` |

Those four values were pushed with the linked, authenticated Supabase CLI, and a
follow-up `config diff` reports **0 updates** for them.

### Still blocking a fully branded OTP email

Pushing the Magic Link / Confirm signup templates fails with:

```
unexpected status 400: Email template modification is not available for free tier
projects using the default email provider. Please upgrade your plan or configure a
custom SMTP provider.
```

So the branded `{{ .Token }}` templates in `supabase/templates/` are correct and
versioned, but **cannot be installed on this project until custom SMTP (or a paid
plan) is configured**. Until then Supabase's stock Magic Link template — which
does not show a numeric code — is what the default provider sends. This is a
hosted entitlement, not an application bug, and it cannot be worked around from
the client.

`supabase/config.toml` now records the auth values that *can* be pushed; it
intentionally omits template blocks so `config push` does not fail as a whole.
`supabase/EMAIL_TEMPLATES.md` has the exact dashboard/SMTP steps.

## 8. Verification

Passed locally:

- `./gradlew :app:testDebugUnitTest :app:assembleDebug` — build successful,
  25 unit tests, 0 failures (added `distanceAway` cases).
- `./gradlew :app:assembleRelease :app:bundleRelease`.
- Hosted `supabase db push` applied `0010`; `migration list --remote` shows local
  and remote agree through `0010`.
- `supabase config diff`: 0 pending auth updates.
- Live auth probe with the project anon key:
  `POST /auth/v1/verify` with a bad token returns `403 otp_expired` (the app maps
  this to "That code has expired / didn't match"), proving the verify contract.
  `POST /auth/v1/otp` rejects a reserved `example.com` address with
  `email_address_invalid`, so a real deliverable mailbox is required for the
  request leg.

Not verified in this pass:

- No Android device was attached to adb, so the v0.3 APK was not installed and
  **no new screenshots were captured**; the light/dark hero, scroll and
  navigation spacing have not been visually reviewed. `docs/screenshots/` still
  contains the v0.2 captures.
- End-to-end OTP (email delivered → code visible → session established) cannot
  pass while the template entitlement above is unresolved, and no test inbox is
  available from this environment.
- Two-account discovery / like / match / chat traffic was not re-run.

## 9. Remaining owner actions

1. Configure custom SMTP in Supabase (Authentication → SMTP), then apply the two
   templates from `supabase/EMAIL_TEMPLATES.md`; re-run
   `supabase config push` afterwards to confirm 0 template diffs.
2. Send one real sign-in to a mailbox you control and confirm the visible code,
   then verify new-user onboarding and an existing-user sign-in.
3. Attach a device and install
   `app/build/outputs/apk/debug/app-debug.apk` for the visual pass.
4. Google sign-in still needs `makeout.googleWebClientId`; push still needs
   `google-services.json`.
5. Fantasies still needs a schema + moderation decision before it can ship.
