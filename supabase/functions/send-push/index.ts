// ===========================================================================
// MakeOut edge function: send-push
// Delivers FCM v1 notifications after the database has already persisted the
// event in public.notification_outbox. Push is never the source of truth: a
// lost push is recoverable by opening the app.
//
// Two call shapes:
//   1. { "outbox_id": "<uuid>" }  <- preferred, claimed atomically
//   2. legacy direct payload      <- kept for manual testing only
//
// Secrets: FCM_SERVICE_ACCOUNT (JSON string), SUPABASE_URL,
//          SUPABASE_SERVICE_ROLE_KEY
// ===========================================================================
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";

interface ServiceAccount {
  client_email: string;
  private_key: string;
  project_id: string;
}

interface PushRequest {
  type: "message" | "match" | "like" | "view" | "security";
  recipient: string;
  conversation_id?: string;
  match_id?: string;
  other_user_id?: string;
  sender_name?: string;
  body?: string;
  notification_id?: string;
}

interface OutboxRow {
  id: string;
  recipient_id: string;
  event_type: PushRequest["type"];
  payload: Record<string, string | undefined>;
  attempts: number;
}

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);

  const admin = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
    { auth: { persistSession: false } },
  );

  let outboxId: string | undefined;
  let payload: PushRequest;

  try {
    const body = (await req.json()) as { outbox_id?: string } & Partial<PushRequest>;

    if (body.outbox_id) {
      outboxId = body.outbox_id;
      const { data: claimed, error } = await admin.rpc("claim_notification_outbox", {
        p_id: body.outbox_id,
      });
      if (error) throw new Error(error.message);
      if (!claimed) return json({ ok: true, skipped: "already_claimed" });

      const row = claimed as OutboxRow;
      payload = {
        ...(row.payload as unknown as PushRequest),
        type: row.event_type,
        recipient: row.recipient_id,
      };
    } else {
      payload = body as PushRequest;
      if (!payload.recipient || !payload.type) return json({ error: "invalid_payload" }, 400);
    }

    const outcome = await deliver(admin, payload);
    if (outboxId) {
      await admin.rpc("finish_notification_outbox", {
        p_id: outboxId,
        p_status: outcome.skipped ? "skipped" : "sent",
        p_error: outcome.skipped ?? null,
      });
    }
    return json({ ok: true, ...outcome });
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error);
    if (outboxId) {
      await admin.rpc("finish_notification_outbox", {
        p_id: outboxId,
        p_status: "pending",
        p_error: message.slice(0, 500),
      });
    }
    return json({ error: message }, 500);
  }
});

async function deliver(
  admin: ReturnType<typeof createClient>,
  payload: PushRequest,
): Promise<{ results?: string[]; skipped?: string }> {
  // Respect the recipient's notification preferences.
  const { data: prefs } = await admin
    .from("notification_preferences")
    .select("new_match, new_message, new_like, profile_view, security, message_preview")
    .eq("user_id", payload.recipient)
    .maybeSingle();

  if (prefs) {
    const allowed =
      (payload.type === "message" && prefs.new_message) ||
      (payload.type === "match" && prefs.new_match) ||
      (payload.type === "like" && prefs.new_like) ||
      (payload.type === "view" && prefs.profile_view) ||
      (payload.type === "security" && prefs.security);
    if (!allowed) return { skipped: "preferences" };
  }

  // Match rows are inserted before the conversation row in the same
  // transaction. Resolve it at delivery time instead of trusting the payload.
  let conversationId = payload.conversation_id ?? "";
  if (!conversationId && payload.match_id) {
    const { data: conversation } = await admin
      .from("conversations")
      .select("id")
      .eq("match_id", payload.match_id)
      .maybeSingle();
    conversationId = conversation?.id ?? "";
  }

  const { data: devices } = await admin
    .from("notification_devices")
    .select("fcm_token")
    .eq("user_id", payload.recipient);

  if (!devices?.length) return { skipped: "no_devices" };

  const accessToken = await getAccessToken();
  const results: string[] = [];

  for (const device of devices) {
    const message = {
      token: device.fcm_token,
      data: {
        type: payload.type,
        conversation_id: conversationId,
        match_id: payload.match_id ?? "",
        other_user_id: payload.other_user_id ?? "",
        sender_name: payload.sender_name ?? "",
        body: payload.body ?? "",
        notification_id: payload.notification_id ?? crypto.randomUUID(),
        preview_enabled: String(prefs?.message_preview ?? false),
      },
      android: {
        priority: "high" as const,
        collapse_key: `${payload.type}:${payload.notification_id ?? conversationId}`,
        notification: {
          channel_id:
            payload.type === "message" ? "messages"
            : payload.type === "match" ? "matches"
            : payload.type === "security" ? "security"
            : "activity",
        },
      },
    };

    const response = await fetch(
      `https://fcm.googleapis.com/v1/projects/${getProjectId()}/messages:send`,
      {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ message }),
      },
    );

    results.push(String(response.status));
    if (response.status === 404 || response.status === 400) {
      // Token is dead: remove it so we stop paying for failed sends.
      await admin.from("notification_devices").delete().eq("fcm_token", device.fcm_token);
    }
  }

  return { results };
}

let cachedToken: { token: string; expiresAt: number } | null = null;

function serviceAccount(): ServiceAccount {
  const raw = Deno.env.get("FCM_SERVICE_ACCOUNT");
  if (!raw) throw new Error("FCM_SERVICE_ACCOUNT is not configured");
  return JSON.parse(raw) as ServiceAccount;
}

function getProjectId(): string {
  return serviceAccount().project_id;
}

async function getAccessToken(): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  if (cachedToken && cachedToken.expiresAt > now + 60) return cachedToken.token;

  const account = serviceAccount();
  const header = { alg: "RS256", typ: "JWT" };
  const claims = {
    iss: account.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  };

  const unsigned = `${base64Url(JSON.stringify(header))}.${base64Url(JSON.stringify(claims))}`;
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToDer(account.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    new TextEncoder().encode(unsigned),
  );

  const assertion = `${unsigned}.${base64UrlBytes(new Uint8Array(signature))}`;
  const response = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });

  const body = await response.json();
  if (!body.access_token) throw new Error("fcm_token_exchange_failed");

  cachedToken = { token: body.access_token, expiresAt: now + Number(body.expires_in ?? 3600) };
  return body.access_token;
}

function pemToDer(pem: string): Uint8Array {
  const base64 = pem
    .replace("-----BEGIN PRIVATE KEY-----", "")
    .replace("-----END PRIVATE KEY-----", "")
    .replace(/\s+/g, "");
  return new Uint8Array(atob(base64).split("").map((c) => c.charCodeAt(0)));
}

function base64Url(value: string): string {
  return base64UrlBytes(new TextEncoder().encode(value));
}

function base64UrlBytes(bytes: Uint8Array): string {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}
