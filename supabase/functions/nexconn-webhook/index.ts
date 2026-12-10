// ===========================================================================
// MakeOut edge function: nexconn-webhook
//
// Receives Nexconn webhooks. Two are used:
//
//   direct_channel:pre_messaging  — synchronous (5 s). Enforces MakeOut's own
//       rules before Nexconn delivers anything: both members must be mapped,
//       a mutual match must exist and be open, neither may be blocked, and
//       neither account may be suspended. Anything else is blocked with
//       pass = 0, so a guessed Nexconn id cannot open a conversation.
//
//   message:send — mirrors an accepted direct message into the MakeOut
//       database so the conversation list keeps its real preview, timestamp
//       and unread count. Push is NOT sent from here: Nexconn owns chat push
//       while chat_push_provider = 'nexconn' (notify_new_message() returns
//       early), which is what avoids duplicate notifications.
//
// Deploy with: supabase functions deploy nexconn-webhook --no-verify-jwt
// The endpoint is authenticated by the Nexconn signature, not by a Supabase
// JWT, so JWT verification must be off for this function only.
//
// Required secrets: NEXCONN_APP_KEY, NEXCONN_APP_SECRET,
//                   SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY
// ===========================================================================
import { createClient, type SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";

const MAX_CLOCK_SKEW_MS = 5 * 60 * 1000;
const MAX_BODY = 2000;

interface Envelope {
  type?: string;
  id?: string;
  time?: number;
  data?: Array<Record<string, unknown>>;
}

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);

  const appKey = Deno.env.get("NEXCONN_APP_KEY") ?? "";
  const appSecret = Deno.env.get("NEXCONN_APP_SECRET") ?? "";
  if (!appKey || !appSecret) return json({ error: "nexconn_credentials_missing" }, 503);

  const headerKey = req.headers.get("AppKey") ?? req.headers.get("App-Key") ?? "";
  const nonce = req.headers.get("Nonce") ?? "";
  const timestamp = req.headers.get("Timestamp") ?? "";
  const signature = (req.headers.get("Signature") ?? "").toLowerCase();

  if (headerKey !== appKey || !nonce || !timestamp || !signature) {
    return json({ pass: 0, error: "unauthorized" }, 401);
  }
  const skew = Math.abs(Date.now() - Number(timestamp));
  if (!Number.isFinite(skew) || skew > MAX_CLOCK_SKEW_MS) {
    return json({ pass: 0, error: "stale_signature" }, 401);
  }
  const expected = await sha1Hex(`${appSecret}${nonce}${timestamp}`);
  if (!timingSafeEqual(signature, expected)) {
    return json({ pass: 0, error: "bad_signature" }, 401);
  }

  const envelope = (await req.json().catch(() => null)) as Envelope | null;
  const event = envelope?.data?.[0];
  if (!envelope?.type || !event) return json({ ok: true, ignored: "empty" });

  const admin = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
    { auth: { persistSession: false } },
  );

  try {
    switch (envelope.type) {
      case "direct_channel:pre_messaging":
        return json(await authorizeDirectMessage(admin, event));
      case "message:send":
        return json(await mirrorMessage(admin, event));
      default:
        // Every other subscribed event is acknowledged and ignored.
        return json({ ok: true });
    }
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error);
    // A pre-messaging failure must fail closed: never deliver a message we
    // could not authorise.
    if (envelope.type === "direct_channel:pre_messaging") {
      return json({ pass: 0, extra: "authorization_unavailable" }, 200);
    }
    return json({ ok: false, error: message.slice(0, 200) }, 500);
  }
});

/** Both Nexconn ids must resolve to real MakeOut members with an open match. */
async function resolvePair(admin: SupabaseClient, event: Record<string, unknown>) {
  const sender = String(event.userId ?? "");
  const recipient = String(event.channelId ?? "");
  if (!sender || !recipient || sender === recipient) return null;

  const { data: mappings } = await admin
    .from("nexconn_user_mapping")
    .select("nexconn_user_id,user_id")
    .in("nexconn_user_id", [sender, recipient]);

  const byNexconn = new Map<string, string>();
  for (const row of mappings ?? []) {
    byNexconn.set(String(row.nexconn_user_id), String(row.user_id));
  }
  const senderId = byNexconn.get(sender);
  const recipientId = byNexconn.get(recipient);
  if (!senderId || !recipientId) return null;

  const [a, b] = senderId < recipientId ? [senderId, recipientId] : [recipientId, senderId];

  const { data: match } = await admin
    .from("matches")
    .select("id,closed_at")
    .eq("user_a", a)
    .eq("user_b", b)
    .maybeSingle();
  if (!match || match.closed_at) return null;

  const { data: conversation } = await admin
    .from("conversations")
    .select("id,is_locked")
    .eq("match_id", match.id)
    .maybeSingle();
  if (!conversation || conversation.is_locked) return null;

  // One query, filtered in code: no dependency on PostgREST "or" syntax for a
  // check that has to be right every single message.
  const { data: blocks } = await admin
    .from("user_blocks")
    .select("blocker_id,blocked_id")
    .in("blocker_id", [a, b]);
  const blocked = (blocks ?? []).some(
    (row) =>
      (row.blocker_id === a && row.blocked_id === b) ||
      (row.blocker_id === b && row.blocked_id === a),
  );
  if (blocked) return null;

  const { data: profiles } = await admin
    .from("profiles")
    .select("id,is_suspended")
    .in("id", [a, b]);
  if ((profiles ?? []).some((row) => row.is_suspended === true)) return null;

  return {
    senderId,
    recipientId,
    conversationId: String(conversation.id),
  };
}

async function authorizeDirectMessage(
  admin: SupabaseClient,
  event: Record<string, unknown>,
): Promise<Record<string, unknown>> {
  if (Number(event.channelType) !== 1) return { pass: 1 };
  const pair = await resolvePair(admin, event);
  if (!pair) return { pass: 0, extra: "not_matched" };
  return { pass: 1 };
}

async function mirrorMessage(
  admin: SupabaseClient,
  event: Record<string, unknown>,
): Promise<Record<string, unknown>> {
  if (Number(event.channelType) !== 1) return { ok: true, ignored: "not_direct" };
  if (Number(event.profanityType ?? 0) === 1) return { ok: true, ignored: "blocked" };

  const text = parseText(event.content);
  const messageId = String(event.messageId ?? "");
  if (!text || !messageId) return { ok: true, ignored: "not_text" };

  const pair = await resolvePair(admin, event);
  if (!pair) return { ok: false, error: "unauthorized_conversation" };

  const clientMessageId = uuidFromSha1(messageId);
  const sentAt = Number(event.time);

  const row: Record<string, unknown> = {
    conversation_id: pair.conversationId,
    sender_id: pair.senderId,
    body: text.slice(0, MAX_BODY),
    client_message_id: clientMessageId,
  };
  // Only trust the upstream timestamp when it is a sane millisecond value.
  if (Number.isFinite(sentAt) && sentAt > 0) row.created_at = new Date(sentAt).toISOString();

  const { data: inserted, error: insertError } = await admin
    .from("messages")
    .upsert(row, { onConflict: "sender_id,client_message_id", ignoreDuplicates: true })
    .select("id,conversation_id")
    .maybeSingle();

  if (insertError) return { ok: false, error: insertError.message.slice(0, 200) };
  if (!inserted) {
    // Already mirrored: the webhook was retried. Nothing to do.
    return { ok: true, duplicate: true };
  }

  await admin
    .from("conversations")
    .update({
      last_message_at: new Date(Number.isFinite(sentAt) ? sentAt : Date.now()).toISOString(),
      last_message_preview: text.slice(0, 120),
    })
    .eq("id", pair.conversationId);

  await admin.from("message_receipts").upsert(
    [
      { message_id: inserted.id, user_id: pair.recipientId, state: "sent" },
      { message_id: inserted.id, user_id: pair.senderId, state: "read" },
    ],
    { onConflict: "message_id,user_id", ignoreDuplicates: true },
  );

  return { ok: true };
}

/** RC:TxtMsg content is a JSON string: {"content":"Hello","extra":""}. */
function parseText(content: unknown): string | null {
  let payload: unknown = content;
  if (typeof content === "string") {
    try {
      payload = JSON.parse(content);
    } catch {
      return content.trim() || null;
    }
  }
  if (payload && typeof payload === "object") {
    const value = (payload as Record<string, unknown>).content;
    if (typeof value === "string") return value.trim() || null;
  }
  return typeof payload === "string" ? payload.trim() || null : null;
}

/** Deterministic UUID so a retried webhook can never duplicate a message. */
function uuidFromSha1(input: string): string {
  const hex = sha1HexSync(input)
    .slice(0, 32)
    .split("");
  hex[12] = "5";
  hex[16] = ((parseInt(hex[16], 16) & 0x3) | 0x8).toString(16);
  const s = hex.join("");
  return `${s.slice(0, 8)}-${s.slice(8, 12)}-${s.slice(12, 16)}-${s.slice(16, 20)}-${s.slice(20)}`;
}

// SHA-1 is the documented Nexconn contract; WebCrypto does not expose it as
// synchronous, so this small implementation is used for the UUID derivation.
function sha1HexSync(input: string): string {
  const bytes = new TextEncoder().encode(input);
  const words: number[] = [];
  for (let i = 0; i < bytes.length; i += 1) {
    words[i >> 2] = (words[i >> 2] ?? 0) | (bytes[i] << (24 - (i % 4) * 8));
  }
  words[bytes.length >> 2] =
    (words[bytes.length >> 2] ?? 0) | (0x80 << (24 - (bytes.length % 4) * 8));
  const withLength = Math.ceil((bytes.length + 9) / 64) * 16;
  while (words.length < withLength) words.push(0);
  words[withLength - 1] = bytes.length * 8;

  let h0 = 0x67452301;
  let h1 = 0xefcdab89;
  let h2 = 0x98badcfe;
  let h3 = 0x10325476;
  let h4 = 0xc3d2e1f0;

  const rol = (n: number, s: number) => ((n << s) | (n >>> (32 - s))) >>> 0;

  for (let block = 0; block < words.length; block += 16) {
    const w = words.slice(block, block + 16);
    for (let i = 16; i < 80; i += 1) {
      w[i] = rol(w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16], 1);
    }
    let a = h0;
    let b = h1;
    let c = h2;
    let d = h3;
    let e = h4;
    for (let i = 0; i < 80; i += 1) {
      let f: number;
      let k: number;
      if (i < 20) {
        f = (b & c) | (~b & d);
        k = 0x5a827999;
      } else if (i < 40) {
        f = b ^ c ^ d;
        k = 0x6ed9eba1;
      } else if (i < 60) {
        f = (b & c) | (b & d) | (c & d);
        k = 0x8f1bbcdc;
      } else {
        f = b ^ c ^ d;
        k = 0xca62c1d6;
      }
      const temp = (rol(a, 5) + f + e + k + w[i]) >>> 0;
      e = d;
      d = c;
      c = rol(b, 30);
      b = a;
      a = temp;
    }
    h0 = (h0 + a) >>> 0;
    h1 = (h1 + b) >>> 0;
    h2 = (h2 + c) >>> 0;
    h3 = (h3 + d) >>> 0;
    h4 = (h4 + e) >>> 0;
  }

  return [h0, h1, h2, h3, h4]
    .map((word) => word.toString(16).padStart(8, "0"))
    .join("");
}

async function sha1Hex(input: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-1", new TextEncoder().encode(input));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function timingSafeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i += 1) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}
