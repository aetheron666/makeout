// ===========================================================================
// MakeOut :: admob-ssv
//
// AdMob server-side verification endpoint for rewarded Hearts.
//
// AdMob calls this URL with a query string and an ECDSA signature. The function
//  1. rebuilds the exact signed string (everything before &signature=),
//  2. verifies it against Google's published verifier key for `key_id`,
//  3. checks the callback is for our ad unit and a reasonable time window,
//  4. credits the Hearts through a service-role-only SQL function that is
//     idempotent on the AdMob transaction id and the server-issued nonce.
//
// A client "ad completed" callback is never trusted and never reaches here.
//
// Required secrets (Supabase -> Edge Functions -> Secrets):
//   ADMOB_REWARDED_AD_UNIT_ID  the real rewarded unit id
//   ADMOB_REWARD_ITEM          optional, e.g. "Hearts"
//   ADMOB_ENVIRONMENT          production | development. A development callback
//                              only credits members enrolled in heart_dev_testers.
// SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY are provided by the platform.
// ===========================================================================

const VERIFIER_KEYS_URL = "https://www.gstatic.com/admob/reward/verifier-keys.json";
const KEY_CACHE_MS = 12 * 60 * 60 * 1000;
const MAX_CALLBACK_AGE_MS = 60 * 60 * 1000;
const MAX_FUTURE_SKEW_MS = 5 * 60 * 1000;

type VerifierKey = { keyId: number; pem?: string; base64?: string };

let keyCache: { fetchedAt: number; keys: VerifierKey[] } | null = null;

async function loadKeys(): Promise<VerifierKey[]> {
  if (keyCache && Date.now() - keyCache.fetchedAt < KEY_CACHE_MS) {
    return keyCache.keys;
  }
  const response = await fetch(VERIFIER_KEYS_URL, { headers: { "cache-control": "no-cache" } });
  if (!response.ok) throw new Error(`verifier_keys_${response.status}`);
  const body = await response.json() as { keys?: VerifierKey[] };
  const keys = body.keys ?? [];
  if (keys.length === 0) throw new Error("verifier_keys_empty");
  keyCache = { fetchedAt: Date.now(), keys };
  return keys;
}

function base64ToBytes(value: string): Uint8Array {
  const normalized = value.replace(/\s+/g, "").replace(/-/g, "+").replace(/_/g, "/");
  const padded = normalized.padEnd(Math.ceil(normalized.length / 4) * 4, "=");
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

function pemToDer(pem: string): Uint8Array {
  const body = pem
    .replace(/-----BEGIN PUBLIC KEY-----/, "")
    .replace(/-----END PUBLIC KEY-----/, "")
    .replace(/\s+/g, "");
  return base64ToBytes(body);
}

function decodeBase64UrlSignature(value: string): Uint8Array {
  return base64ToBytes(value);
}

async function verifySignature(
  signedContent: string,
  signature: string,
  keyId: number,
): Promise<boolean> {
  const keys = await loadKeys();
  const key = keys.find((candidate) => Number(candidate.keyId) === keyId);
  if (!key) return false;

  const der = key.pem ? pemToDer(key.pem) : key.base64 ? base64ToBytes(key.base64) : null;
  if (!der) return false;

  const cryptoKey = await crypto.subtle.importKey(
    "spki",
    der,
    { name: "ECDSA", namedCurve: "P-256" },
    false,
    ["verify"],
  );

  return await crypto.subtle.verify(
    { name: "ECDSA", hash: "SHA-256" },
    cryptoKey,
    decodeBase64UrlSignature(signature),
    new TextEncoder().encode(signedContent),
  );
}

function json(payload: unknown, status = 200): Response {
  return new Response(JSON.stringify(payload), {
    status,
    headers: { "content-type": "application/json", "cache-control": "no-store" },
  });
}

Deno.serve(async (request: Request) => {
  if (request.method !== "GET") {
    return json({ ok: false, error: "method_not_allowed" }, 405);
  }

  const rawQuery = new URL(request.url).search.replace(/^\?/, "");
  const signatureAt = rawQuery.indexOf("&signature=");
  if (signatureAt < 0) {
    return json({ ok: false, error: "missing_signature" }, 400);
  }
  const signedContent = rawQuery.slice(0, signatureAt);
  const params = new URLSearchParams(rawQuery);

  const signature = params.get("signature") ?? "";
  const keyId = Number(params.get("key_id") ?? "0");
  const nonce = params.get("custom_data") ?? "";
  const transactionId = params.get("transaction_id") ?? "";
  const rewardAmount = Number(params.get("reward_amount") ?? "0");
  const rewardItem = params.get("reward_item") ?? "";
  const adUnit = params.get("ad_unit") ?? "";
  const timestampRaw = params.get("timestamp") ?? "";

  if (!signature || !keyId || !nonce || !transactionId) {
    return json({ ok: false, error: "incomplete_callback" }, 400);
  }

  let valid = false;
  try {
    valid = await verifySignature(signedContent, signature, keyId);
  } catch (error) {
    console.error("ssv_verify_error", String(error));
    return json({ ok: false, error: "verifier_unavailable" }, 503);
  }
  if (!valid) {
    // A bad signature is never retried by AdMob and is never credited.
    return json({ ok: false, error: "invalid_signature" }, 403);
  }

  const expectedUnit = Deno.env.get("ADMOB_REWARDED_AD_UNIT_ID")?.trim();
  if (expectedUnit && adUnit && adUnit !== expectedUnit) {
    return json({ ok: false, error: "unexpected_ad_unit" }, 400);
  }

  const expectedItem = Deno.env.get("ADMOB_REWARD_ITEM")?.trim();
  if (expectedItem && rewardItem && rewardItem !== expectedItem) {
    return json({ ok: false, error: "unexpected_reward_item" }, 400);
  }

  const timestampMs = Number(timestampRaw) * 1000;
  if (!Number.isFinite(timestampMs) || timestampMs <= 0) {
    return json({ ok: false, error: "missing_timestamp" }, 400);
  }
  const age = Date.now() - timestampMs;
  if (age > MAX_CALLBACK_AGE_MS || age < -MAX_FUTURE_SKEW_MS) {
    return json({ ok: false, error: "stale_callback" }, 400);
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!supabaseUrl || !serviceKey) {
    return json({ ok: false, error: "server_not_configured" }, 503);
  }

  const response = await fetch(`${supabaseUrl}/rest/v1/rpc/credit_verified_heart_reward`, {
    method: "POST",
    headers: {
      "content-type": "application/json",
      apikey: serviceKey,
      Authorization: `Bearer ${serviceKey}`,
    },
    body: JSON.stringify({
      p_nonce: nonce,
      p_transaction_id: transactionId,
      p_reward_amount: rewardAmount,
      p_ad_unit_id: adUnit || null,
      p_payload: {
        ad_network: params.get("ad_network"),
        reward_item: rewardItem,
        timestamp: timestampRaw,
        key_id: keyId,
      },
      p_environment: (Deno.env.get("ADMOB_ENVIRONMENT") ?? "production").trim(),
    }),
  });

  if (!response.ok) {
    console.error("ssv_credit_failed", response.status, await response.text());
    // 500 asks AdMob to retry; the credit function is idempotent, so a retry
    // can never double-credit.
    return json({ ok: false, error: "credit_failed" }, 500);
  }

  const result = await response.json();
  return json(result);
});
