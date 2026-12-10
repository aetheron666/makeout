# MakeOut v0.8.0 — paid Super Likes, GitHub updates, consent and location

This release hardens the money path, adds a real release/update channel,
records consent, and enforces approximate-location audiences on the server.
It is an extension of the existing app: the package id, signing identity,
Supabase project and UI structure are unchanged.

## 1. Super Like and Hearts

### What was wrong

`send_super_like` allowed **one** Super Like per rolling seven days and then
refused every later request (`entitlement_used`). There was no paid path, so the
catalogue's `super_like` price was unused. The client also blocked the gesture
when its local status said the free entitlement was gone.

### What is true now

| Action | Cost |
| --- | ---: |
| First Super Like in a rolling 7-day window | free |
| Every later Super Like | 30 Hearts |
| Unlock one unique incoming Like | 30 Hearts |

Migration `20261213_v0_8_0_super_like_paid_location_consent.sql`:

* sets `heart_features.super_like` to enabled at 30 and `unlock_like` to 30;
* widens the ledger type check with `super_like_free` and `super_like_paid`;
* adds `hearts_spent` and `heart_transaction_id` to `super_like_events`;
* replaces `send_super_like` so one transaction decides free-vs-paid, locks the
  wallet `FOR UPDATE`, writes the ledger, the swipe, the match/conversation and
  the event, and rolls all of it back on any failure;
* returns `entitlement_type`, `hearts_spent` and `balance` to the client;
* refuses a repeat Super Like to the same person without a second charge;
* returns `insufficient_hearts` with the price and balance, and writes nothing;
* serialises every request from one sender with
  `pg_advisory_xact_lock(... ':superlike')`.

The client (`SuperLikeCopy`, `DiscoveryViewModel`, `SuperLikeStatus`,
`SuperLikeOutcome`) no longer blocks a paid Super Like locally. It reports the
Hearts spent, or tells the member to open the Heart wallet when short.

`unlock_incoming_like` / `unlock_liker_with_hearts` already locked the wallet and
was idempotent per `(user, liker)`; the same migration re-asserts that wrapper
with the new 30-Heart catalogue value.

### Live result

`tools/verify_v0_8_0.mjs` — **40/40 checks passed** against the deployed project,
including:

* first free, second and third paid at exactly 30;
* repeat Super Like: `duplicate=true`, 0 Hearts;
* 0-balance refusal: no event and no debit;
* two concurrent paid requests on a 30-Heart wallet: one success, one refusal,
  exactly 30 spent;
* unlock charges 30 once; reopening is free and only one unlock row exists;
* ledger contains `super_like_paid:-30`.

`tools/verify_v0_8_0_free_race.mjs` — **3/3 checks passed**: two simultaneous
first Super Likes consume the free entitlement exactly once, and a fresh
sign-in still sees the weekly use (it is stored in the database, not the client).

## 2. GitHub update manager

### What was built

* `core/update/UpdateManager.kt` reads `GET /repos/{owner}/{repo}/releases/latest`
  and a `makeout-update.json` asset, then downloads the APK asset named in that
  manifest. The APK URL must be a release URL of the configured repository, so a
  manifest cannot redirect to another host.
* The manifest is `ReleaseManifest`: version name/code, minimum supported code,
  force flag, notes, APK asset name, SHA-256 and signing-certificate SHA-256.
* The APK is written to app-private cache, size-checked, SHA-256 checked and
  signature-checked with `PackageManager`. A failed check deletes the file.
* Installation uses `FileProvider` plus `ACTION_VIEW`, so Android's own
  confirmation screen is always shown. The app never installs silently.
* `UpdateScreen` is a blocking dialog in the MakeOut theme with no close, skip,
  later or back escape. Download progress appears inside the same card.
* The check runs at launch before the main graph. A cached minimum version is
  used when GitHub is unreachable; a first run with no cache continues and shows
  a dismissible notice instead of locking the member out.
* `REQUEST_INSTALL_PACKAGES` and the `FileProvider` paths are declared. No token
  is embedded.
* `.github/workflows/android-release.yml` builds and tests, reuses the existing
  keystore from secrets, records the certificate, creates the manifest and APK
  checksum, and publishes the GitHub Release.

### Configuration still required

`local.properties` (or CI) must set:

```
makeout.updateEnabled=true
makeout.updateRepoOwner=<GitHub owner>
makeout.updateRepoName=<repository>
```

No repository is detected in this workspace (`git remote` is absent), so the
updater is disabled by default. This is intentional: the owner and repository
must not be invented.

### Known limit

The app supports direct-APK distribution. If the Play listing becomes the only
channel, use Play In-App Updates instead of this path; the two must not be mixed.

Login and local data survive an upgrade because the package id, Keystore-backed
session store and Room/DataStore are unchanged. The app never uninstalls the old
version.

## 3. Privacy, Terms and consent

The Privacy Policy and Terms already shipped as drafts from one HTML source
(`legal/`). They now describe:

* the exact Super Like and unlock prices;
* Hearts as non-transferable in-app credit;
* approximate-location sharing, the three audiences and the off-by-default state;
* GitHub as the update metadata/APK recipient.

New backend records are append-only:

* `legal_consents` (`document_key`, version, purpose, action, interface,
  language, timestamp);
* `record_legal_consent()` and `get_legal_consents()`, both authenticated and
  owner-scoped; RLS permits reads of own rows and no client writes.

New screen `feature/privacy/PrivacySettingsScreen.kt` (Profile → Location
sharing & consent) offers:

* the location switch and the three audiences;
* the selected-people list, limited to real matches;
* Terms and Privacy acceptance for the current version;
* consent withdrawal;
* the member's consent history.

### Legal status

The documents are **drafts prepared by engineering**, not lawyer-reviewed and
not owner-approved. These placeholders remain and are rendered as a visible
marker:

* operator legal name;
* registered business address;
* support email;
* grievance officer and grievance email;
* governing jurisdiction.

No compliance claim should be made until counsel reviews the documents for each
launch market.

## 4. Nearby and location sharing

* `location_sharing` stores `enabled` (default false), `audience`
  (`everyone` / `matches` / `selected`), `consent_at` and `updated_at`.
* `location_sharing_allowlist` stores the selected viewers.
* `can_view_location(viewer, owner)` re-checks sharing, eligibility, blocking and
  the audience on every call.
* `get_nearby_map` refuses with `not_shared` unless `can_view_location` passes.
  The client cannot bypass this by calling the RPC directly.
* Turning sharing off clears the allowlist.
* The existing map payload still returns only a coarsened grid cell plus a
  per-viewer/per-day offset; raw coordinates are never returned.

The map renderer remains the existing lightweight `ApproximateMapCard`. MapLibre
and an external tile provider were **not** added: this avoids a new SDK, a tile
licence and an API key. The data contract is provider-agnostic, so a tile map can
replace the card later.

Live checks (same harness) confirm: default off, everyone mode visible, matches
mode refused to a non-match, selected mode refused until allowlisted, RLS hides
the setting from another member, and disabling sharing removes the marker and the
allowlist.

One deliberate gap: Nearby distance in the discovery list is still shown even
when marker sharing is off. Distance is rounded and derived from coarsened
points; it is not a map marker. If product policy requires distance to follow the
same audience, that is a separate follow-up.

## 5. Nexconn readiness

| Component | Status | Evidence |
| --- | --- | --- |
| Android SDK dependency | Ready | `ai.nexconn.chat:chat:26.4.2`; push `26.4.2` |
| Maven configuration | Ready | `settings.gradle.kts` repository, group-scoped |
| App initialization | Ready | `NexconnChatManager.initialize()` once per process |
| App Key | Configured | non-empty in `local.properties` (value not printed) |
| App Secret | Backend-only | `NEXCONN_APP_SECRET` function secret per setup doc |
| Data-centre configuration | Verified | `makeout.nexconnAreaCode=SA` → `AreaCode.SA` |
| User token endpoint | Ready (deployed) | `nexconn-token` ACTIVE, version 3 |
| Supabase identity mapping | Ready (unused) | `nexconn_user_mapping` exists, 0 rows |
| Direct channels | Code ready | server `pre_messaging` checks mutual match |
| Message events | Code ready | `MessageHandler`, dedupe set |
| Message history | Code ready | `getMessagesAroundTime` |
| Read receipts | Code ready | `syncConversationReadStatus` |
| FCM integration | Configured | `app/google-services.json` present; push plugin |
| Account cleanup | Code ready | `disconnect()` on sign-out |
| Moderation/reporting | Existing | blocks/reports; webhook fails closed |
| Production verification | **Not passed** | chat provider is `supabase`, Nexconn disabled |

Live configuration today: `chat_provider = "supabase"`,
`chat_push_provider = "supabase"`, and `nexconn_enabled` is not enabled. No
member has ever been mapped to Nexconn. Two-account message delivery over
Nexconn therefore cannot be claimed. Supabase chat continues to work unchanged.

Owner actions to finish Nexconn: confirm the App Key belongs to the Saudi
centre, keep the App Secret only in Supabase secrets, register the webhook,
complete the FCM certificate upload, then switch `chat_provider` to `nexconn`
and `nexconn_enabled` to `true` after a two-account test.

## 6. Build and manual actions

See the final report in the delivery message for exact commands and results.
Remaining owner actions:

1. set `makeout.updateRepoOwner` / `updateRepoName` and the GitHub secrets;
2. run one real GitHub release and install it over an older APK;
3. fill the legal operator placeholders and obtain legal review;
4. enable Nexconn only after a real two-account chat test;
5. run the new migration on any other environment (already applied to
   `evznvxajasgbqrsqcibf`).
