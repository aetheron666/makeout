# MakeOut email OTP templates

MakeOut signs in with a **numeric 6-digit code**, never a magic link. The
Supabase project must therefore render `{{ .Token }}` — not
`{{ .ConfirmationURL }}` — in the templates used by the sign-in flow.

The app calls:

- `POST /auth/v1/otp` with `{ "email": ..., "create_user": true }`
- `POST /auth/v1/verify` with `{ "type": "email", "email": ..., "token": ... }`

That pair uses the **Magic Link** template for existing users and the
**Confirm signup** template when the address is new, so both must show the code.

## Current hosted status

The live project runs on **Supabase's built-in email provider** (verified
2026-11-30):

```
smtp_host                        = ""
smtp_admin_email                 = ""
rate_limit_email_sent            = 2      # emails per hour, project-wide
smtp_max_frequency               = 60
mailer_otp_length                = 6
mailer_otp_exp                   = 600
mailer_templates_custom_contents = false
```

Auth logs show `429 email rate limit exceeded` with
`error_code=over_email_send_rate_limit`, so only two OTP messages per hour are
possible across all users. The Management API also refuses template edits in
this state:

```
400 entitlement_required: Email template modification is not available for free
    tier projects using the default email provider. Please upgrade your plan or
    configure a custom SMTP provider.
```

`supabase config push` therefore applies the auth numbers only (6-digit OTP,
600 s expiry, `https://makeout.app` site URL). To finish the email itself:

1. Authentication → Emails → **SMTP Settings** → configure a custom provider
   (for example Resend or another SMTP service). No custom SMTP is configured
   today. Verify the sending domain with that provider.
2. Raise `rate_limit_email_sent` only after SMTP works; do not raise it to work
   around the built-in provider's two-per-hour cap.
3. Then apply the two templates with either method below.
4. Re-run `supabase config push` and `supabase config diff`; template entries
   should report no differences.
5. Send to a real inbox and complete the 6-digit flow on a device.

Until step 1 is done, the default Magic Link email (no numeric code) is what
Supabase sends, and the project-wide quota remains two per hour. The client must
report those limits honestly and must not retry automatically. Root cause and
client behaviour: `docs/16_release_v0_3_1.md`.

## Apply (Supabase Dashboard)

1. Authentication → Emails → **Magic Link** → paste `supabase/templates/magic_link.html`
2. Authentication → Emails → **Confirm signup** → paste `supabase/templates/confirmation.html`
3. Set **Subject** to `Your MakeOut Verification Code` on both.
4. Authentication → Providers → Email → **Email OTP Expiration** = `600` seconds
   and **Email OTP Length** = `6`. Both are already applied on the hosted
   project via `config push`; the app renders six boxes and labels the code as
   6-digit, so an 8-digit backend silently breaks verification.
5. Authentication → URL Configuration: the *Site URL* is irrelevant for OTP-only
   sign-in, but leaving it as `http://localhost:3000` is what produced the
   broken link in the old template. Set it to `https://makeout.app` anyway so a
   stray auth link can never point at localhost.

## Apply (Management API)

```bash
curl -X PATCH "https://api.supabase.com/v1/projects/evznvxajasgbqrsqcibf/config/auth" \
  -H "Authorization: Bearer $SUPABASE_ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  --data-binary @supabase/email-templates.json
```

where `email-templates.json` is generated from the two HTML files:

```bash
python3 - <<'PY' > supabase/email-templates.json
import json
print(json.dumps({
  "mailer_subjects_magic_link": "Your MakeOut Verification Code",
  "mailer_templates_magic_link_content": open("supabase/templates/magic_link.html").read(),
  "mailer_subjects_confirmation": "Your MakeOut Verification Code",
  "mailer_templates_confirmation_content": open("supabase/templates/confirmation.html").read(),
  "mailer_otp_exp": 600,
  "site_url": "https://makeout.app",
}))
PY
```

Verify afterwards that neither template contains `ConfirmationURL`:

```bash
grep -c ConfirmationURL supabase/templates/*.html   # expect 0 for both
```
