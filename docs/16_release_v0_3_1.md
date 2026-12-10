# MakeOut v0.3.1 — email OTP reliability

v0.3.1 is a focused authentication reliability release. It does **not** rebuild
the auth UI, remove Google sign-in, guest preview, onboarding, sessions, the
theme, or back navigation. Version: `versionCode = 4`,
`versionName = "0.3.1"`.

## 1. Verified root cause

The first failure was reproduced and traced to the hosted Supabase project, not
to a bad OTP code in the client.

Live project `evznvxajasgbqrsqcibf`, read through
`GET https://api.supabase.com/v1/projects/<ref>/config/auth`:

```
smtp_host                     = ""
smtp_admin_email              = ""
rate_limit_email_sent         = 2        # per hour, project-wide
smtp_max_frequency            = 60
rate_limit_otp                = 30
rate_limit_verify             = 30
mailer_otp_length             = 6
mailer_otp_exp                = 600
mailer_templates_custom_contents = false
```

Auth logs (`source='auth_logs'`) showed repeated:

```
429: email rate limit exceeded
error_code = over_email_send_rate_limit
```

at 2026-11-30T11:11:36, 11:07:39, 11:07:12, 11:07:03 and 11:06:53, across
different addresses and IPs. Only two sends per hour were possible because the
project has **no custom SMTP** and is still on Supabase's built-in email
provider. The same `error_code` is also used for the per-address frequency
window; those log entries read `For security purposes, you can only request
this after N seconds.`.

The delivered mail still came from `noreply@mail.app.supabase.io` with
`mail_type=magic_link`, and `mailer_templates_custom_contents` was false. The
templates still render `{{ .ConfirmationURL }}`, not `{{ .Token }}`.

**Conclusion:** the dominant production failure was the project-wide delivery
quota. The client also had real defects that made the failure look like random
duplicate rate limiting; both layers are addressed separately, and the client
never hides the real server limit.

## 2. Client defects fixed

| Defect | Fix |
| --- | --- |
| One global `cooldownSeconds` blocked every address | Per-email scope plus global network/delivery/verify scopes; the binding (longest) restriction is shown |
| Cooldown existed only in `SavedStateHandle` | Absolute expiry timestamps persisted in DataStore; recomputed on resume/process recreation |
| No coordinator-level single-flight | `OtpRequestCoordinator` uses `Mutex.tryLock()`; overlapping taps return `InFlight` |
| State moved inside the coroutine, so a same-frame second tap could send | `SendingOtp` is set synchronously before launching; same for Google |
| Every 429 became “Too many attempts” | Structured `AppError` codes + `AuthErrorMapper` produce distinct copy for same-email, IP, quota, SMTP, invalid email, invalid/expired OTP, network and timeout |
| Ktor/OkHttp could transparently replay an OTP POST | Dedicated `@AuthHttpClient` with `retryOnConnectionFailure(false)` for `/auth/v1` |
| A timed-out request looked like a definite failure | Timeout is `Uncertain`: keep the OTP screen, show “couldn't confirm delivery”, start the email window, never auto-retry |
| Email was stored as a plaintext DataStore key | HMAC-SHA256 keyed email fingerprint; only expiry timestamps are persisted |

## 3. State machine

`AuthState` now has explicit states:

```
EmailEntry, SendingOtp, AwaitingOtp, VerifyingOtp,
RateLimited, NetworkError, Authenticated, AuthenticationError
```

`Unauthenticated`, `NeedsOnboarding` and `GuestPreview` remain for the app shell.
Sending is only possible through `AuthViewModel.requestCode()`, which is called
from an explicit button tap. No `LaunchedEffect`, recomposition, or lifecycle
callback sends an OTP. The only lifecycle hook added is
`ON_RESUME → refreshCooldownNow()`.

## 4. Cooldown policy

| Scope | Default window | Blocks | Source |
| --- | --- | --- | --- |
| `EMAIL` | 60 s | One normalised address | `smtp_max_frequency=60` / success |
| `NETWORK` | 300 s | All addresses on this device/IP | `over_request_rate_limit` |
| `DELIVERY` | 3 600 s | All addresses | `over_email_send_rate_limit` quota / SMTP outage |
| `VERIFY` | 60 s | Code verification only | `over_verify_rate_limit` |

Rules:

* Scope windows are independent; a per-email window never blocks another address.
* Network and delivery windows are global.
* `checkRequest()` returns the longest remaining restriction, so a one-hour
  delivery quota cannot be hidden by a shorter 60-second email timer.
* Expiry is stored as an absolute epoch timestamp. The UI recomputes seconds
  from the wall clock; nothing is decremented in memory.
* `SavedStateHandle` restores the OTP step and pending email for rotation and
  process recreation; an in-flight request younger than 120 s is treated as
  uncertain and the 60-second server window is re-applied.

## 5. Error mapping

`AppError.fromServer()` preserves `error_code`, HTTP status, `Retry-After`,
`x-request-id`, and distinguishes the two Supabase meanings of
`over_email_send_rate_limit` by message and retry seconds. `AuthErrorMapper`
then maps each code to one user-facing message and, where relevant, one cooldown
scope. Raw Supabase/GoTrue text is never shown in the UI.

Diagnostics (`MakeOutAuth`) log only an attempt id, keyed email fingerprint,
HTTP status, structured code, duration, connectivity, cooldown scope and retry
eligibility. OTPs, passwords, tokens, raw email addresses and response bodies
are never logged.

## 6. Tests

`./gradlew :app:testDebugUnitTest` — **84 tests, 0 failures**.

| Suite | Tests | Covers |
| --- | --- | --- |
| `AppErrorServerTest` | 12 | quota vs per-email 429, `Retry-After`, IP/verify buckets, invalid/expired OTP, SMTP 5xx, 401/RLS, non-JSON bodies |
| `AuthErrorMapperTest` | 7 | distinct messages/scopes, timeout uncertainty, offline vs delivered, no cooldown for validation |
| `OtpCooldownManagerTest` | 8 | per-email isolation, absolute expiry, global delivery/network, independent verify, fallback windows, restored in-flight |
| `OtpRequestCoordinatorTest` | 8 | one send, second-tap block, other-email isolation, global quota/IP, timeout not retried, single-flight |
| `AuthViewModelTest` | 19 | synchronous loading, duplicate taps, per-email/quota/network states, timeout uncertainty, restore, persisted cooldown, resume expiry, wrong/rate-limited/timed-out verification, Google success/cancel/not-configured |
| `EmailKeyHasherTest` | 5 | stable HMAC, salt separation, no plaintext, normalisation, validation |
| Existing suites | 25 | formatters, validation, discovery rules, quota |

These are JVM tests with fakes. They prove client state, cooldown, classification
and single-flight behaviour. They do **not** prove Supabase delivery.

## 7. Build artifacts

Built with Gradle 8.11.1 / JDK 17 / compileSdk 35:

| Artifact | Path | Size |
| --- | --- | --- |
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` | 27,615,540 bytes |
| Release APK | `app/build/outputs/apk/release/app-release.apk` | 5,920,545 bytes |
| Release AAB | `app/build/outputs/bundle/release/app-release.aab` | 11,015,265 bytes |

Both APKs are **debug-signed** (`CN=Android Debug`) because
`keystore.properties` is absent. The AAB is likewise only suitable for internal
inspection until a real upload key is provided. R8, resource shrinking and
`lintVitalRelease` completed.

## 8. Production blockers (owner action required)

Client-side acceptance is complete; end-to-end production acceptance is not.

1. **Configure custom SMTP** in Supabase → Authentication → SMTP (for example
   Resend with a verified sending domain). The built-in provider is why the
   project is limited to two emails per hour.
2. **Raise `rate_limit_email_sent` deliberately** after SMTP is working. Do not
   raise it as a workaround for the built-in provider. Confirm
   `smtp_max_frequency` remains 60 s.
3. **Apply code templates** to both *Magic Link* and *Confirm signup* using
   `{{ .Token }}`, subject “Your MakeOut Verification Code”, and re-check that
   neither template contains `ConfirmationURL`. See
   `supabase/EMAIL_TEMPLATES.md`.
4. **Re-run** `supabase config diff` / `config push`, then send a real message to
   a real inbox.
5. **Device test** (no device was attached during this pass):
   * A first send → code arrives → verify → authenticated;
   * B double-tap sends once;
   * C same-email resend is blocked for 60 s;
   * D a different email is not blocked by C;
   * E IP/network limit shows the network message;
   * F delivery quota shows the delivery message and survives email changes;
   * G background/kill/reopen restores the OTP step without sending;
   * H wrong and expired codes give different messages;
   * I countdown recalculates after resume and reaches zero.
6. **Provide `keystore.properties`** and rebuild for a Play-uploadable,
   release-signed AAB.

Until items 1–3 are done, a numeric OTP cannot reliably arrive even though the
client is correct; the UI will truthfully report the delivery limit instead of
pretending the request succeeded.
