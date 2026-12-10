# 10 · Deployment

Everything below is reproducible from a clean Supabase project and a clean
checkout. Nothing here requires a custom server.

## 1. Supabase project

```bash
supabase login
supabase link --project-ref <project-ref>
supabase db push --remote # applies supabase/migrations in order
supabase db query --remote -f supabase/seed.sql
```

Verify: `profiles`, `matches`, `messages`, `rewarded_ad_events` exist; RLS is
enabled on every public table (`select relname from pg_class where relrowsecurity`).

## 2. Auth

**Google** — Google Cloud Console → Credentials → OAuth client (Web application):

* Authorised redirect URI:
  `https://<project-ref>.supabase.co/auth/v1/callback`
* Copy the client id into `local.properties` as `makeout.googleWebClientId`.

Supabase → Authentication → Providers → Google: enable, paste client id/secret.

**Email OTP** — Supabase → Authentication → SMTP.

The live project currently has **no custom SMTP** (`smtp_host=""`). It is on the
built-in provider, which is limited to **2 emails per hour project-wide**
(`rate_limit_email_sent=2`). The branded templates are also not applied yet
(`mailer_templates_custom_contents=false`), so the default mail still contains a
magic link.

To enable production OTP:

```
host: smtp.resend.com   port: 465   user: resend   pass: <resend-api-key>
sender: no-reply@yourdomain.com     # domain must be verified with the provider
```

Then:

1. Apply the Magic Link **and** Confirm signup templates so both contain
   `{{ .Token }}`; see `supabase/EMAIL_TEMPLATES.md`.
2. Raise `rate_limit_email_sent` only after SMTP works. Never raise it to work
   around the built-in provider's cap.
3. Keep `smtp_max_frequency=60`, `otp_length=6`, `otp_expiry=600`.
4. Send a message to a real inbox and complete verification on a device.

**Redirect URLs** — add `makeout://auth-callback` and your debug keystore
SHA-1/SHA-256 fingerprints for Android Google sign-in.

## 3. Storage

`0008_storage.sql` creates the private `makeout-media` bucket and its policies.
Confirm in Storage that the bucket is **not** public.

## 4. Edge Functions

```bash
supabase functions deploy media-read
supabase functions deploy verify-admob-ssv --no-verify-jwt
supabase functions deploy send-push --no-verify-jwt
supabase functions deploy delete-account
supabase functions deploy janitor --no-verify-jwt

supabase secrets set \
  MEDIA_BUCKET=makeout-media \
  FCM_SERVICE_ACCOUNT="$(cat service-account.json)"
```

Notes:

* `verify-admob-ssv` must be reachable without a Supabase JWT, because Google
  calls it. Its own ECDSA check is the authentication.
* `send-push` and `janitor` are called with the service-role key; they verify it
  themselves.
* `SUPABASE_URL` and `SUPABASE_SERVICE_ROLE_KEY` are injected automatically.

## 5. AdMob

1. Create the app + two units (native, rewarded).
2. AdMob → Ad sources → **SSV callback**:
   `https://<project-ref>.functions.supabase.co/verify-admob-ssv`
3. Put the app id and unit ids in `local.properties`:
   ```
   makeout.admobAppId=ca-app-pub-...
   makeout.nativeAdUnitId=ca-app-pub-.../...
   makeout.rewardedAdUnitId=ca-app-pub-.../...
   ```
   Until then the app uses Google's official test units (safe, no revenue).
4. Set `native_ad_frequency` in `application_configuration` (default 6).

## 6. Push

1. Firebase console → add the Android app with package `com.makeout.app`.
2. Download `google-services.json` into `app/`. The Gradle plugin is applied
   **only if that file exists**, so the build never breaks without it.
3. Create a service account with the Firebase Messaging API enabled, download
   the JSON, set it as `FCM_SERVICE_ACCOUNT`.
4. Set the push hook URL + key so the trigger can reach the function:
   ```sql
   insert into application_configuration (key, value) values
     ('push_function_url', '"https://<ref>.functions.supabase.co/send-push"'),
     ('push_service_key', '"<service-role-key>"')
   on conflict (key) do update set value = excluded.value;
   ```
   (Service-role key in a config row is readable only by admins through RLS, but
   prefer putting the key in Vault and reading it in the trigger.)

## 7. Android build

```bash
# local.properties
sdk.dir=C:\\Users\\<you>\\AppData\\Local\\Android\\Sdk
makeout.supabaseUrl=https://<ref>.supabase.co
makeout.supabaseAnonKey=<anon-key>
makeout.googleWebClientId=<web-client-id>
```

```bash
./gradlew :app:testDebugUnitTest      # unit tests
./gradlew :app:assembleDebug          # debug APK
./gradlew :app:assembleRelease        # release APK (debug-signed unless configured)
./gradlew :app:bundleRelease          # release AAB for Play Console
```

Requirements: JDK 17+, Android SDK 35, Gradle 8.11.1 (wrapper included).

### Release signing

Create `keystore.properties` at the project root (git-ignored):

```
storeFile=../makeout-release.jks
storePassword=...
keyAlias=makeout
keyPassword=...
```

`app/build.gradle.kts` reads it when present and signs the release build. When
absent, Gradle falls back to the debug keystore, so the release APK/AAB is
debug-signed and suitable only for internal inspection. Upload a genuinely
release-signed AAB to Play Console (`./gradlew :app:bundleRelease`).

## 8. Smoke test checklist

* Guest browsing shows labelled sample profiles and no writes.
* Google sign-in → onboarding → discovery.
* After custom SMTP and `{{ .Token }}` templates are configured, the OTP email
  arrives from the project sender and verifies. Before that, the app must show
  the delivery-limit message rather than a false success or a resend loop.
* Upload a photo → it appears after moderation; unsigned URL fails.
* Like → match → celebration → chat; message survives airplane mode and retries
  without duplicating.
* Block from chat: message input disabled, conversation disappears for both.
* Rewarded ad: claim created, SSV callback returns 200, quota increases only
  after `verified`.
* Delete account: profile anonymised, auth user removed, media gone.

## 9. Operational config

| Key | Meaning | Default |
| --- | --- | --- |
| `like_daily_limit` | likes/day | 50 |
| `intro_daily_limit` | intros/day | 3 |
| `native_ad_frequency` | profiles between ads | 6 |
| `max_photos` | photos per profile | 4 |
| `discovery_page_size` | rows per page | 20 |

All live in `application_configuration`, read through `app_config_int/text`, so
they can change without shipping an app update.
