// ===========================================================================
// MakeOut edge function: nexconn-token
//
// Issues a Nexconn access token for the authenticated MakeOut member. The App
// Secret never leaves this function: the Android client only ever receives the
// short-lived user token.
//
// Required secrets:
//   NEXCONN_APP_KEY
//   NEXCONN_APP_SECRET
//   NEXCONN_API_BASE   e.g. https://api.<your-datacenter>.nexconn.ai
//   SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY, SUPABASE_ANON_KEY
//
// Enable with application_configuration.nexconn_enabled = true after secrets
// are set. Until then this returns 503 and the app keeps using Supabase chat.
// ===========================================================================
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";

interface TokenResponse {
  // Nexconn returns code 0 on success, not HTTP-style 200. Anything else is an
  // error even when the transport status is 200.
  code?: number;
  result?: { userId?: string; accessToken?: string; token?: string };
  userId?: string;
  accessToken?: string;
  token?: string;
}

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);

  const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY")!;

  const admin = createClient(supabaseUrl, serviceKey, {
    auth: { persistSession: false },
  });

  const authHeader = req.headers.get("Authorization") ?? "";
  const jwt = authHeader.replace(/^Bearer\s+/i, "").trim();
  if (!jwt) return json({ error: "unauthorized" }, 401);

  const { data: userData, error: userError } = await admin.auth.getUser(jwt);
  if (userError || !userData.user) return json({ error: "unauthorized" }, 401);

  const { data: config } = await admin
    .from("application_configuration")
    .select("value")
    .eq("key", "nexconn_enabled")
    .maybeSingle();

  if (config?.value !== true) {
    return json({ error: "nexconn_disabled" }, 503);
  }

  const appKey = Deno.env.get("NEXCONN_APP_KEY") ?? "";
  const appSecret = Deno.env.get("NEXCONN_APP_SECRET") ?? "";
  const apiBase = (Deno.env.get("NEXCONN_API_BASE") ?? "").replace(/\/+$/, "");
  if (!appKey || !appSecret || !apiBase) {
    return json({ error: "nexconn_credentials_missing" }, 503);
  }

  const userId = userData.user.id;
  const nexconnUserId = userId.replace(/-/g, "");

  const { data: profile } = await admin
    .from("profiles")
    .select("display_name")
    .eq("id", userId)
    .maybeSingle();

  const name = (profile?.display_name ?? "MakeOut member").slice(0, 64);

  try {
    const timestamp = Date.now().toString();
    const nonce = randomNonce();
    const signature = await sha1Hex(`${appSecret}${nonce}${timestamp}`);

    const response = await fetch(`${apiBase}/v4/auth/access-token/issue`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Accept: "application/json",
        "App-Key": appKey,
        Nonce: nonce,
        Timestamp: timestamp,
        Signature: signature,
        "X-Request-ID": crypto.randomUUID(),
      },
      body: JSON.stringify({ userId: nexconnUserId, name }),
    });

    const text = await response.text();
    let body: TokenResponse = {};
    try {
      body = JSON.parse(text) as TokenResponse;
    } catch {
      // keep the raw status below
    }

    const token =
      body.result?.accessToken ??
      body.result?.token ??
      body.accessToken ??
      body.token ??
      "";
    const issuedUserId = body.result?.userId ?? body.userId ?? nexconnUserId;
    const succeeded = body.code === 0 || (body.code === undefined && response.ok);

    if (!response.ok || !succeeded || !token) {
      return json(
        {
          error: "nexconn_token_failed",
          status: response.status,
          upstream: body.code ?? null,
        },
        502,
      );
    }

    // Record the stable mapping only after Nexconn accepted the user.
    const { error: mappingError } = await admin
      .from("nexconn_user_mapping")
      .upsert(
        {
          user_id: userId,
          nexconn_user_id: issuedUserId,
          updated_at: new Date().toISOString(),
        },
        { onConflict: "user_id" },
      );
    if (mappingError) {
      return json({ error: "mapping_failed" }, 500);
    }

    // Never return the app secret or upstream body.
    return json({ userId: issuedUserId, token });
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error);
    return json({ error: "nexconn_unreachable", detail: message.slice(0, 200) }, 502);
  }
});

function randomNonce(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(8));
  let value = 0n;
  for (const byte of bytes) value = value * 256n + BigInt(byte);
  return (value % 999999999999999999n).toString();
}

async function sha1Hex(input: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-1", new TextEncoder().encode(input));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}
