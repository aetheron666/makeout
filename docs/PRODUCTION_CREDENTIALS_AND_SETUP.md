# MakeOut — production credentials and owner setup

This is the owner-side checklist for every external dashboard. Nothing in this
document is stored in the app, in git, or in a build artifact except the two
values explicitly marked **public**: the OAuth *Web* client ID and the Nexconn
*App Key*. Everything else is a server secret or a signing key.

Read the section for a provider, do the steps, then tick it off in §7.

---

## 1. Google Cloud — Sign in with Google

### 1.1 Project

1. Open <https://console.cloud.google.com/>.
2. Select the existing MakeOut project, or create one dedicated to MakeOut.
3. Note the project ID. One project can serve both Google Sign-In and Maps.

### 1.2 Google Auth Platform → Branding

Open **Google Auth Platform → Branding**.

| Field | Value |
| --- | --- |
| Application name | `MakeOut` |
| Application logo | the adaptive icon artwork (`app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png` composited on white) |
| User support email | the monitored support inbox |
| Developer contact email | the same inbox, or a developer address you read |
| Authorised domains | only a domain you actually control and have verified |
| Privacy Policy URL | the hosted Privacy Policy (§4) |
| Terms of Service URL | the hosted Terms (§4) |

> A verified email domain does **not** make a website domain verified. Adding
> `athros.dev` to an email provider proves nothing about `https://athros.dev`.
> Add a domain here only after it is verified in Search Console for the same
> account.

### 1.3 Google Auth Platform → Audience

1. Set **User type: External**.
2. While the app is in **Testing**, only the test users you list can sign in —
   Google documents a 100-user cap. That is why a "test-user only" build looks
   broken to everyone else.
3. Complete branding, then **Publish app** to move to **In production**.
4. Request only these scopes: `openid`, `email`, `profile`. Do not add Gmail,
   Drive or Contacts scopes for this product.

### 1.4 Web OAuth client (the one the app uses)

1. **Google Auth Platform → Clients → Create client**.
2. Application type: **Web application**.
3. Name: `MakeOut-Supabase-Web`.
4. Authorised redirect URI: copy the **exact** callback shown in
   **Supabase → Authentication → Providers → Google**. It looks like
   `https://<project-ref>.supabase.co/auth/v1/callback`. Do not invent it and do
   not use localhost for production.
5. Save, then copy:
   - **Client ID** → this is public; it becomes `makeout.googleWebClientId`.
   - **Client secret** → server-side only; it goes into the Supabase provider.

### 1.5 Android OAuth client(s)

Create one client per signing certificate. **Clients → Create client → Android.**

| Field | Where it comes from |
| --- | --- |
| Package name | `com.makeout.app` (release), `com.makeout.app.debug` (debug build) |
| SHA-1 | see below |

Get fingerprints:

```bash
./gradlew signingReport
```

Register all of these:

- the debug keystore SHA-1 (only if you test Google sign-in on debug builds);
- your **upload** key SHA-1;
- the **Play App Signing** SHA-1 from **Play Console → App integrity → App
  signing**. Google re-signs your AAB with its own key, so the upload key
  fingerprint alone will fail for Play-installed builds.

The app does not need the Android client ID at runtime; it only needs the Web
client ID as the ID-token audience.

### 1.6 Supabase provider

**Supabase → Authentication → Providers → Google**

1. Enable the provider.
2. Paste the **Web** client ID and **Web** client secret.
3. If the dashboard offers an "Authorised Client IDs" field, add the Android
   client IDs there too, following the current provider instructions.
4. **Supabase → Authentication → URL Configuration**: set the site URL to the
   real app/web origin and keep only the redirects you actually use.

### 1.7 Where the values go

| Value | Destination |
| --- | --- |
| Web client ID (public) | `local.properties` → `makeout.googleWebClientId` |
| Web client secret | Supabase provider configuration only |
| Android client ID | Google Cloud + Supabase provider; not needed in the app |

The app builds without a client ID and reports "Google sign-in needs an OAuth
web client id" instead of pretending to sign in.

---

## 2. Nexconn — chat

The SDK is already integrated (`ai.nexconn.chat:chat:26.4.2`) and is **off**
until credentials exist: with a blank App Key the app never initialises it and
chat stays on Supabase. Nothing is faked.

### 2.1 Console

1. Open <https://console.nexconn.ai/> and sign in.
2. Create an application named **MakeOut**.
3. Configure the Android package identity: `com.makeout.app`.
4. Enable the Chat SDK service.
5. Copy the **App Key** and **App Secret**.

### 2.2 Where each value goes

| Value | Destination |
| --- | --- |
| App Key (public client identifier) | `local.properties` → `makeout.nexconnAppKey` |
| App Secret | Edge function secret `NEXCONN_APP_SECRET` only |
| API base URL | Edge function secret `NEXCONN_API_BASE` |
| User access token | issued per request by `nexconn-token`; never stored in the app |

Never put the App Secret in Gradle, `BuildConfig`, resources, or the APK.

### 2.3 Token service

`supabase/functions/nexconn-token` already implements the documented flow:

1. verify the Supabase session (JWT),
2. resolve the member UUID,
3. derive a stable Nexconn user id (the UUID without dashes) and record it in
   `nexconn_user_mapping`,
4. sign the server request (`SHA1(appSecret + nonce + timestamp)`, headers
   `App-Key`, `Nonce`, `Timestamp`, `Signature`, `X-Request-ID`),
5. call `POST /v4/auth/access-token/issue` with `{userId, name}`,
6. return only the user token.

While disabled it answers `503` with a reason — it never returns a fake token.

### 2.4 Turn it on (after the secrets exist)

```sql
update public.application_configuration set value = 'true'::jsonb where key = 'nexconn_enabled';
update public.application_configuration set value = '"nexconn"'::jsonb where key = 'chat_provider';
update public.application_configuration set value = '"nexconn"'::jsonb where key = 'chat_push_provider';
```

`chat_push_provider = 'nexconn'` is what stops the custom FCM sender from also
pushing chat messages. One sender per event type, always.

### 2.5 FCM for Nexconn

Nexconn's FCM integration needs the Firebase service account in the Nexconn
console. Do that only after §3 exists; do not paste a service account into the
app.

---

## 3. Firebase Cloud Messaging

1. Create/select the Firebase project and add the Android app
   `com.makeout.app`.
2. Download `google-services.json` into `app/`. It is git-ignored. Without it the
   build still succeeds and push is simply disabled.
3. **Project settings → Service accounts → Generate new private key.** Store the
   JSON as the Edge Function secret `FCM_SERVICE_ACCOUNT` (single line).
4. Set `push_function_url` in `application_configuration` to the deployed
   `send-push` URL so the outbox dispatcher knows where to call.
5. Android 13+ needs the runtime `POST_NOTIFICATIONS` permission; the app asks
   only when notifications are relevant.

---

## 4. Legal pages

The documents live in `legal/`:

```
legal/privacy-policy.html
legal/terms.html
legal/legal.config.json   ← owner values
legal/dist/               ← generated, ready to upload
```

1. Fill `legal/legal.config.json`: legal entity, business address, support
   email, grievance officer and email, jurisdiction, effective date.
2. Run `python tools/build_legal.py`. It regenerates `legal/dist/` **and** the
   in-app copies in `app/src/main/res/raw/`. Any value left empty is rendered as
   a visible "[to be completed by the operator]" marker, so an unfinished
   document is never presented as final.
3. Host `legal/dist/privacy-policy.html` and `legal/dist/terms.html` on an HTTPS
   domain you control, for example:
   - `https://<your-domain>/makeout/privacy-policy`
   - `https://<your-domain>/makeout/terms`
4. Put those URLs in `local.properties`:

```properties
makeout.privacyPolicyUrl=https://<your-domain>/makeout/privacy-policy
makeout.termsUrl=https://<your-domain>/makeout/terms
makeout.supportEmail=support@<your-domain>
```

When a URL is set, the in-app links open it in a Custom Tab. When it is blank,
the bundled copy opens instead — never a dead link, never a claim that a page is
hosted when it is not.

5. Use the same two URLs in the Play Store listing and in Google Auth Platform →
   Branding.

**These are product drafts, not legal advice.** Have a lawyer review them for the
markets you launch in before publishing.

---

## 5. Maps

The app currently ships an **illustrative, keyless map**: two generalised markers
and a rounded distance, drawn locally in Compose from `get_nearby_map`. No tile
provider is contacted, no API key is needed, and no precise position is sent
anywhere — which is the privacy posture the product needs.

If you later want real tiles, Google Maps is the natural fit:

1. Enable **Maps SDK for Android** in the same Google Cloud project.
2. Create an API key and restrict it:
   - **Application restrictions:** Android apps → package `com.makeout.app` plus
     every signing SHA-1 from §1.5.
   - **API restrictions:** only Maps SDK for Android.
3. Put the key in `local.properties` as `makeout.mapsApiKey` when the SDK is
   added (it is not read by the current build).
4. Set a billing budget and quota alert. Tiles are billed per load.

Whatever provider you choose, keep the rule: the peer marker is the server's
generalised point, never a real coordinate.

---

## 6. Secrets checklist

`.gitignore` already excludes `local.properties`, `keystore.properties`,
`app/google-services.json`, `backend/functions/.env` and `.env*`.

| Secret | Store |
| --- | --- |
| Supabase service-role key | Edge function environment (injected by Supabase) |
| Google Web client secret | Supabase Auth provider |
| Nexconn App Secret / API base | Edge function secrets |
| Firebase service account JSON | Edge function secret `FCM_SERVICE_ACCOUNT` |
| AdMob SSV key | Edge function secret |
| Keystore passwords | `keystore.properties` (git-ignored) or CI secret store |

Never place any of these in `BuildConfig`, `res/values`, Gradle files, or the
repository.

---

## 7. Final checklist

```
[ ] Google Cloud project selected or created
[ ] Branding complete (name, logo, support email, privacy + terms URLs)
[ ] Audience = External, app published to Production
[ ] Web OAuth client created, Supabase callback added verbatim
[ ] Web client ID in local.properties, secret in Supabase
[ ] Android OAuth clients for debug, upload and Play App Signing SHA-1
[ ] Supabase Google provider enabled and tested with two ordinary accounts
[ ] Nexconn app created, App Key in local.properties, secret in function env
[ ] nexconn-token returns a real token; nexconn_enabled / chat_provider flipped
[ ] Firebase project + google-services.json + FCM_SERVICE_ACCOUNT
[ ] push_function_url set to the deployed send-push URL
[ ] legal.config.json filled, build_legal.py run, pages hosted over HTTPS
[ ] privacyPolicyUrl / termsUrl / supportEmail in local.properties
[ ] Maps decision recorded (current keyless map, or restricted Maps key)
[ ] keystore.properties present for a release-signed build
[ ] demo_profiles_enabled set back to false before real launch
```
