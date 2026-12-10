# 03 · Authentication

Two entry points, one identity model. Every user is an `auth.users` row; the
`on_auth_user_created` trigger creates the matching `profiles` row in the same
transaction, so the app never sees a signed-in user without a profile.

## Google (primary)

```
Welcome ── "Continue with Google"
   │
   ├─ Credential Manager: GetGoogleIdOption(serverClientId = GOOGLE_WEB_CLIENT_ID)
   │      └─ user picks an account → ID token (JWT)
   │
   ├─ SupabaseApi.signInWithIdToken(provider = "google", idToken, nonce)
   │      └─ POST /auth/v1/token?grant_type=id_token
   │
   ├─ SessionStore.save(accessToken, refreshToken, expiresAt, userId)
   │      └─ encrypted DataStore, key in Android Keystore
   │
   └─ RootViewModel: profile.onboarding_completed ? Main : Onboarding
```

Google sign-in needs `makeout.googleWebClientId` and at least one account on the
device. If either is missing the ViewModel returns to the email step with a
specific message; there is no browser/OAuth fallback in this build.

## Email OTP

```
Email entry ── explicit tap ──► OtpRequestCoordinator.request(email)
                                      │  (Mutex.tryLock = single flight)
                                      ├─ local cooldown? → blocked, no network
                                      ├─ POST /auth/v1/otp {email, create_user}
                                      └─ success → AwaitingOtp + 60 s email window

OTP entry ── 6th digit / Verify ──► POST /auth/v1/verify {type:email, email, token}
                                      └─ same SessionProvider path as Google
```

### Rules

* **Only an explicit button tap sends a code.** No composable effect,
  recomposition, lifecycle callback or automatic retry calls `requestCode()`.
  `ON_RESUME` only recomputes cooldown timers.
* `SendingOtp` is set synchronously before the request starts. A second tap in
  the same frame sees `loading` and does nothing; the coordinator's `Mutex`
  additionally collapses overlapping callers.
* There is no automatic retry. A timeout is reported as *uncertain*: the OTP
  screen stays open, the 60-second window is applied, and the user decides
  whether to retry. `Retry-After` and structured `error_code` values are kept.
* Cooldowns have independent scopes: `EMAIL` (one address, 60 s), `NETWORK`
  (device/IP, 300 s), `DELIVERY` (project quota/SMTP, 3 600 s) and `VERIFY`
  (code attempts, 60 s). The longest remaining restriction is the one shown.
* Expiry is persisted as an absolute timestamp and recalculated from the wall
  clock on resume and after process recreation. Email records are keyed by
  HMAC-SHA256, not plaintext. `SavedStateHandle` restores the pending OTP step
  for rotation.
* All `/auth/v1` calls use a no-retry OkHttp engine, so a dropped connection
  cannot replay an OTP POST that the server already processed.
* User copy comes from `AuthErrorMapper`; raw Supabase messages are never shown.

### Hosted delivery status

The live project currently has **no custom SMTP**, so Supabase's built-in
provider allows only **2 emails per hour project-wide**. The templates still
contain `{{ .ConfirmationURL }}`, not `{{ .Token }}`. Until the owner configures
SMTP, raises `rate_limit_email_sent` deliberately and applies the code
templates, a numeric OTP cannot reliably arrive. The client reports that limit
honestly instead of retrying. Root cause and owner actions:
[`docs/16_release_v0_3_1.md`](16_release_v0_3_1.md); template steps:
[`supabase/EMAIL_TEMPLATES.md`](../supabase/EMAIL_TEMPLATES.md).

The address is never displayed publicly: `profiles` has no email column, and
`get_profile_by_id` never returns one.

## Session lifecycle

`SessionProvider` is the single owner of tokens.

* In-memory cache + encrypted persistence.
* Single-flight refresh: concurrent 401s share one refresh request.
* Refresh happens 60 s before expiry; failures clear the session and route to
  Welcome.
* `SessionMaintenanceWorker` refreshes opportunistically in the background.
* Realtime sockets reconnect with the refreshed token; tickets are never reused.

## Guest mode

"Browse as guest" sets a DataStore flag only — no auth session, no writes. The
discovery deck is built from `feature/welcome/SampleData`, where every card is
labelled as a sample profile. Likes, matches, messaging, uploads and settings all
route to the auth screen and explain why.

## 18+ enforcement

* `Validation.birthDate` rejects under-18 and future dates; the onboarding
  `DatePicker` uses `SelectableDates` so impossible dates cannot be picked.
* `profiles.birth_date` has a check constraint and cannot be changed after
  onboarding without support.
* `canEnterDiscovery` requires an adult age — a defence against a malformed
  server payload, not a replacement for the server check.

## Sign-out and deletion

Sign-out clears tokens, Room cache, image cache and DataStore flags, then
unsubscribes realtime. Account deletion calls the `delete-account` function,
which anonymises through `delete_my_account()`, removes media, then deletes the
auth user so the identity cannot sign back in.
