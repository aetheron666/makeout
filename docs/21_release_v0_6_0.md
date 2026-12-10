# v0.6.0 — Profile personalization, Super Like, Heart wallet, Edit Profile and deletion requests

Version: `0.6.0` (`versionCode 8`). Additive release; no existing table, RPC,
destination or design token was replaced except the two UI entry points named
below (the fixed "My Ideal Sunday" card and the immediate Delete Account action).

## 1. Splash and launcher

- `brand_splash` no longer draws a card, tile or cropped bitmap. The mark is the
  original standalone monogram with a transparent background, centred at the
  system-splash position; the wordmark is native text under it.
- `Make` uses `0xFF111114` (dark charcoal), `Out` uses `MakeOutColors.Pink`.
  Nothing is baked into an image, so the pink is exactly the theme token.
- `res/values/themes.xml` points the system splash icon at the same monogram, so
  launch → brand screen is one continuous brand moment, with no artificial delay.
- The launcher icon (`ic_launcher_*`) is untouched and remains separate.
- `tools/art/extract_monogram.py` regenerates
  `app/src/main/res/drawable-nodpi/logo_makeout_monogram.png` from the supplied
  artwork (white-background removal with un-premultiplied alpha, ink-band
  isolation so the tile edge cannot reappear).

## 2. Profile prompts

- Backend catalogue `profile_prompt_catalog` (28 prompts, five categories,
  active flag, display order) and `profile_prompt_answers` (one row per selected
  prompt, ordered, visibility flag, unique per user/prompt).
- `list_profile_prompts`, `get_my_prompts`, `set_profile_prompts` (authenticated,
  validates 3–300 characters, blocks contact details and a small blocked-word
  list, caps at `max_profile_prompts` = 3).
- Legacy data: every existing `ideal_sunday` answer is copied into
  `profile_prompt_answers` with prompt key `ideal_sunday`, preserving visibility,
  order and answer text, then the old column is left in place (read-only) so
  nothing is lost.
- `onboarding_completed` needs one valid prompt; extra prompts are optional.
- UI: `PromptEditor` (browse categories, add/change/remove/reorder/hide, live
  counter, preview), used by onboarding and by Edit Profile.
- Public profile: each answer renders as its own rounded card with its own
  question as the heading, in the member's order; `public_profile_json` now
  appends the `prompts` array, with the legacy `ideal_sunday` field unchanged.

## 3. Super Like

- Swipe up from the hero photograph: vertical drags that start on the photo and
  pass the distance/velocity threshold trigger Super Like. Drags that start in
  the detail section scroll normally. Horizontal drags stay Like/Pass, taps stay
  photo paging, cancelled gestures send nothing. A screen-reader custom action is
  exposed.
- `super_like_events` (sender, recipient, entitlement type, idempotency key,
  unique idempotency per sender) plus `send_super_like` which authenticates,
  checks eligibility and blocks both ways, consumes the rolling seven-day
  entitlement under `pg_advisory_xact_lock`, records an idempotent event, writes
  the ordinary like row (so normal match rules apply), and notifies the
  recipient.
- `super_like_status` returns availability, `next_available_at` and the window.
  Device clock, reinstalling, clearing data, another device or re-login cannot
  reset it — the timestamp lives on the server.
- Recipient: `get_profile_likes` marks `is_super` and the time; Likes shows a
  "SUPER LIKE" pill. No match is created beyond the existing mutual rules.

## 4. Hearts

- Tables: `heart_wallets`, `heart_transactions` (append-only, balance after each
  entry, unique idempotency), `reward_ad_sessions` (nonce issued server-side),
  `heart_features` (enabled, cost, reward amount, daily limit, cooldown),
  and the existing `rewarded_ad_events` is reused for verified SSV callbacks.
- Members cannot write balances: there is no insert/update policy on wallets or
  transactions; only `security definer` RPCs change them.
- `begin_heart_ad_session` issues a one-time nonce tied to the signed-in member,
  ad unit and configured reward. `credit_verified_heart_reward` is service-role
  only and is called by the `admob-ssv` edge function after ECDSA P-256
  verification against Google's published keys, with ad-unit, reward-item,
  timestamp and `transaction_id` checks. Each `transaction_id` credits at most
  once.
- The client shows "Reward pending verification" and polls
  `get_ad_reward_status` until the server confirms; it never credits locally.
- `spend_hearts` deducts atomically and refuses to go negative.
  `unlock_liker_with_hearts` only works for a genuine incoming like, never charges
  twice for the same profile, and returns `insufficient_hearts` with the cost.
- `heart_features` starts with `rewarded_ad` and `unlock_like`, both enabled with
  development values; production values are the owner's decision. Mutual matches
  and chat are never gated by Hearts.
- Wallet UI: balance from the server, earn with disclosed amount, pending state,
  transaction history, unlock catalogue and the virtual/no-cash-value disclosure.

## 5. Edit Profile

- New route `profile/edit` reached from Profile → Edit profile. It edits an
  existing profile in place and never re-runs onboarding or clears
  `onboarding_completed`.
- Sections: personal (name, profession, bio, height, marital status, star sign),
  photos (add, remove, cover, reorder, captions, upload progress), prompts,
  interests (search, add/remove, limits), discovery preferences, and a preview
  that uses the real `SwipeProfileCard` inside a full-screen dialog.
- Photo uploads carry one stable upload id per pick, so a retry overwrites the
  same objects and metadata instead of creating a duplicate.
- Email is read-only and labelled "Email address cannot be changed here."
- Dirty tracking is section-aware: only changed sections are sent, Back warns
  about unsaved changes, and a failure leaves the local state intact.

## 6. Account deletion requests

- Profile → Settings → Request account deletion (no one-tap delete). The member
  sees the consequences, may add an optional reason, submits, and receives a
  reference and status. Statuses: pending, under review, processing, completed,
  more information required. Only admins can change status.
- `account_deletion_requests`, `account_deletion_events` (audit), admin list and
  update RPCs guarded by `is_admin`, and `process_account_deletion`, which
  anonymises the profile, removes photos, prompts, interests, views, likes,
  swipes, device tokens, location and blocks the account, then records the
  completion timestamp and audit event.
- Edge function `admin-deletion` forwards the caller's JWT to those RPCs; it does
  not hold a service-role key and cannot bypass `is_admin`.
- Permanent auth-user removal and session revocation remain a documented
  service-role Admin API step (`docs/PRODUCTION_CREDENTIALS_AND_SETUP.md`).
- External page: `legal/account-deletion.html` posts to
  `request_account_deletion_web`, which is anon-executable, records a request for
  the team and returns the same generic answer for every address (no account
  enumeration). It reads and deletes nothing.

## Owner configuration still required

1. Apply the migration (`supabase db push`) — not applied in this workspace.
2. Deploy `admob-ssv` and `admin-deletion`, and set the AdMob SSV callback URL to
   the `admob-ssv` function URL.
3. Put the real rewarded ad unit id in the ad configuration and in
   `heart_features`/`reward_ad_sessions` expectations.
4. Replace `REPLACE_WITH_SUPABASE_ANON_KEY` in `legal/account-deletion.html`,
   publish the page over HTTPS and enter its URL in Play Console.
5. Set production Heart costs/rewards and daily limits in `heart_features`.
6. Create the first `admin_roles` row for the staff account that will process
   deletion requests.
7. Add `app/google-services.json` for FCM and register the Nexconn webhook.

## What has and has not been verified

- Build and unit tests are reported in the release message. No Android device was
  attached, so there are no device screenshots, no two-account Super Like
  exchange, no notification delivery check and no tap-through of the splash.
- No real AdMob rewarded ad was served, so no genuine SSV callback was verified.
  The signature check follows Google's documented ECDSA format but has not been
  exercised with a Google-signed callback.
- No `admin_roles` row exists, so the admin deletion RPCs have not been exercised
  against a live account, and no real data deletion has been performed.
- The migration has not been applied to the project database.
