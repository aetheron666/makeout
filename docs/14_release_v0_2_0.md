# MakeOut v0.2.0 — authentication, branding and discovery refinement

An enhancement pass over the existing app. No screen, feature, backend
integration or stored field was removed. Everything below is wired to the real
Supabase backend that was already deployed.

## 1. Authentication

### 1.1 OTP instead of a localhost magic link

The sign-in call has always been `POST /auth/v1/otp` →
`POST /auth/v1/verify` with `{type: "email"}`, i.e. a **numeric code** flow. The
email, however, was rendered by Supabase's stock *Magic Link* template, which
emits `{{ .ConfirmationURL }}` — the localhost link members were receiving.

Templates are now versioned in the repository:

| File | Supabase template | Placeholder |
| --- | --- | --- |
| `supabase/templates/magic_link.html` | Magic Link | `{{ .Token }}` |
| `supabase/templates/confirmation.html` | Confirm signup | `{{ .Token }}` |

Both are branded (wordmark, Jakarta Sans with system fallbacks, light centered
container, large selectable code, 10-minute expiry, "never share this code"
notice, security footer), contain no external font or image dependency, and no
`ConfirmationURL`.

`supabase/EMAIL_TEMPLATES.md` has the two ways to apply them (Dashboard, or a
single Management API `PATCH`). **They are not applied yet**: this environment
has no Supabase personal access token, so the hosted project still renders the
old template until that command is run. That is the one remaining step for
1.1, and it needs a credential only the project owner can supply.

### 1.2 State machine

`AuthState` is the single source of truth:

`Unauthenticated → EmailEntry → SendingOtp → AwaitingOtp → VerifyingOtp →
Authenticated | AuthenticationError`, plus `NeedsOnboarding` and `GuestPreview`
as terminal states owned by the shell.

All transitions live in `AuthViewModel`; the UI only renders `state.step`.

### 1.3 Back navigation

One `BackHandler` per auth route — no nested handlers:

1. IME visible → hide the keyboard, consume the event.
2. OTP pending → consume, show "Complete verification to continue."
3. Email step → leave the auth screen.

Back never pops to signup, guest preview or home while an OTP is pending. Guest
mode is a separate flag in `SessionStore`; a guest who starts signup stays in the
same auth flow, and the shell is keyed on `destination + guest` so the completed
session rebuilds the host instead of leaving auth on top of the new session.

### 1.4 OTP screen

Six boxes driven by one invisible `BasicTextField` (so paste, backspace and the
numeric keypad behave natively), numeric keyboard, auto-focus, per-box fill
animation, auto-submit at six digits, paste filtering, loading state, inline
invalid/expired/network errors, resend with a 60-second countdown, explicit
"Change email", and a success beat before the shell takes over.

Pending email, step and the resend deadline are in `SavedStateHandle`, so
rotation, backgrounding and process recreation return to the OTP screen with the
address and countdown intact. The plaintext code is never persisted.

## 2. Branding

* One monochrome asset is derived from the supplied original artwork
  (`logo_makeout.png`): the light field was converted to alpha, geometry and
  spacing untouched, and Compose tints it with the theme token — white in dark
  mode, near-black in light mode.
* Adaptive launcher icon: logo foreground (white, inside the 66 dp safe zone),
  brand background, and a real `<monochrome>` layer for themed icons, in all five
  density buckets.
* Splash uses the density-scaled foreground instead of the nodpi bitmap (an
  earlier version cropped the artwork at 512 px).
* In-app placement: auth header, boot screen, profile header, and the launcher.

## 3. Discovery

### 3.1 Segmented control

`SegmentedTabs` wraps its chips and the flexible space was moved **outside** the
capsule (`Spacer(weight(1f))`), so `For you | Nearby` is compact and the filter
button stays independent.

### 3.2 Profile card hierarchy

First view now contains only:

1. **Activity pill** — server `last_active_at`, 5-minute buckets, green dot only
   when the presence window really is recent. Hidden when the server has no
   activity data; never faked.
2. **`Elizabeth, 26` + verified badge** — comma before age, badge as an
   independent component, aligned and truncation-safe.
3. **Approximate city** — no exact location, no distance/height chips here.

The `PREMIUM` label was removed from that position (premium state still shows in
the full profile's Details section).

### 3.3 Sections

`About`, `Interests` (grouped, emoji chips, "N in common") and `Photos` are
independent rounded containers that reveal as the card scrolls. The swipe card
scrolls vertically while swiping stays horizontal (`detectHorizontalDragGestures`
+ inner `verticalScroll`), so the two gestures never compete. The full profile
screen uses the same sections plus `Details`.

Photo gallery: horizontal rail of photos 2..n only (single-photo profiles render
no container), tap opens a full-screen Coil viewer that reuses the disk cache.

**Fantasies** is not shipped: there is no column, RLS policy or moderation path
for it, and inventing client-only content would violate the "no fake data" rule.
It needs a schema + moderation decision first.

## 4. Theme system

`MakeOutPalette` holds semantic tokens (background, surface, card, field, text
primary/secondary/tertiary, outline, icon primary/secondary/muted, nav
active/inactive/container/border, chip background/selected, verified badge bg/fg,
online, recently-active, notification badge, scrim). `MakeOutColors` exposes them
as composable getters, so existing call sites became theme-aware without a
screen-by-screen rewrite; brand accents (pink/cyan/orange) are fixed.

`MakeOutTheme` follows the system setting by default, provides a real
`lightColorScheme`, and status/navigation bar icon appearance follows the app
theme. Hardcoded colours that sat on photography (welcome captions, card summary)
were pinned to light-on-scrim so they stay legible in both themes.

## 5. Icons

* `ic_paper_plane.xml`: original outline vector (two wings, one nose, rounded
  caps/joins, 24 dp, no raster), tinted by the nav tokens and replacing the
  Messages bubble. Matching/likes/profile icons untouched.
* `VerifiedBadge`: 12-point rosette + bold check drawn as Compose vector paths,
  theme-recoloured (bright/ink in dark, ink/light in light), only rendered when
  `profile.isVerified`.

## 6. Navigation counters

Backend (`supabase/migrations/0009_badges.sql`, applied):

* `badge_state(user_id, likes_seen_at, matches_seen_at)` — RLS, own row only.
* `get_badge_counts()` — `SECURITY DEFINER`, `auth.uid()`-scoped; likes created
  after `likes_seen_at` and not already matched, matches after
  `matches_seen_at`, unread messages via `conversation_members.last_read_at`.
  Execute revoked from `public`/`anon`, granted to `authenticated`.
* `mark_badges_seen(section)`.
* `swipes` and `matches` added to the `supabase_realtime` publication.

Client: `BadgeRepositoryImpl` queries, persists the last counts in DataStore
(painted instantly on cold start, never trust-only-in-memory), marks a section
seen when its tab opens, and refreshes on: app resume, opening a conversation,
and realtime insert signals. Realtime is only a reconciliation hint — counts are
always re-queried, so duplicates are harmless.

Badges cap at `99+`, are an overlay inside a fixed icon box, and never resize a
tab.

## 7. Swipe interaction

* Horizontal gesture recognition with a commit threshold (26% width), spring
  return when cancelled, single dispatch per gesture.
* Like: pink heart overlay that fades in, scales up from 0.55 with a medium-bouncy
  spring and settles, then the card flies right.
* Pass: muted coral cross with the same cadence, card flies left — never the
  paper-plane icon.
* `SwipeDeckState.committed` locks the deck and the action row while a card is
  exiting; `DiscoveryViewModel` additionally refuses a second request for the
  same target, so one gesture cannot produce two likes. Failed requests roll the
  index back and surface the real error.
* Haptics on drag start and commit (honours system settings).

## 8. Verification performed

* `:app:testDebugUnitTest` — 24 tests, 0 failures (added activity-label and
  badge-format cases).
* `:app:assembleDebug` and `:app:assembleRelease` — successful.
* Installed on the test device (vivo 1902, Android 13, 720×1544), fresh launch,
  no crash, no `WM-WorkerFactory` warning.
* Screenshots in `docs/screenshots/`: welcome / auth / discover / profile in
  light and dark, plus the scrolled card sections. `docs/screenshots/` has
  **after** captures only — the previous build was replaced, so a true before
  set is not available.
* Migration applied to the hosted project; probing `get_badge_counts` with the
  anon key returns `401 permission denied` (function exists, anon cannot run it).

## 9. Open items

1. Apply the OTP templates (`supabase/EMAIL_TEMPLATES.md`) — blocks 1.1 end-to-end.
2. Google sign-in still needs `makeout.googleWebClientId`; push still needs
   `google-services.json`.
3. Fantasies section needs a schema/moderation decision (see 3.3).
4. There is no `androidTest` source set in the project, so UI/instrumentation
   tests were not added; verification is unit tests + on-device inspection.
5. Real discovery/matching/chat traffic still needs two accounts; guest preview
   and the signed-out flow are what were exercised here.
