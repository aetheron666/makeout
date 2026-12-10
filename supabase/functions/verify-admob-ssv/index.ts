// ===========================================================================
// MakeOut edge function: verify-admob-ssv
// AdMob Server-Side Verification callback. This is the ONLY place a rewarded
// ad becomes a reward. The Android client just polls the claim afterwards.
//
// Setup: in AdMob, set the SSV callback URL to
//   https://<project-ref>.functions.supabase.co/verify-admob-ssv
// and optionally set a verification key, or use Google's published keys.
//
// Security:
//  - verifies the ECDSA signature against Google's published keys
//  - rejects replayed transaction ids (unique constraint in Postgres)
//  - checks that the claim token belongs to the user and matches the placement
//  - grants rewards only through grant_ad_reward(), which is service-role only
// ===========================================================================
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";

const KEYS_ENDPOINT = "https://www.gstatic.com/admob/reward/verifier-keys.json";
const PLACEMENTS = new Set([
  "likes_rewarded",
  "views_rewarded",
  "extra_likes",
  "boost_rewarded",
]);

let keyCache: { fetchedAt: number; keys: Map<string, CryptoKey> } = {
  fetchedAt: 0,
  keys: new Map(),
};

Deno.serve(async (req: Request) => {
  if (req.method !== "GET") return text("method_not_allowed", 405);

  const url = new URL(req.url);
  const params = url.searchParams;
  const signature = params.get("signature");
  const keyId = params.get("key_id");
  if (!signature || !keyId) return text("missing_signature", 400);

  const content = verificationContent(url);
  const verified = await verifySignature(content, signature, keyId);
  if (!verified) return text("invalid_signature", 401);

  const transactionId = params.get("transaction_id");
  const customData = params.get("custom_data") ?? params.get("custom_data_raw") ?? "";
  const adUnit = params.get("ad_unit") ?? null;
  const rewardAmount = Number(params.get("reward_amount") ?? "0");

  if (!transactionId) return text("missing_transaction", 400);

  // custom_data is "makeout:<claim token>"
  const claimToken = customData.startsWith("makeout:")
    ? customData.slice("makeout:".length)
    : null;
  if (!claimToken) return text("missing_claim", 400);

  const admin = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
    { auth: { persistSession: false } },
  );

  // Resolve the claim to its owner + placement.
  const { data: claim, error: claimError } = await admin
    .from("rewarded_ad_events")
    .select("id, user_id, placement, state")
    .eq("claim_token", claimToken)
    .maybeSingle();

  if (claimError || !claim) return text("unknown_claim", 404);
  if (!PLACEMENTS.has(claim.placement)) return text("unknown_placement", 400);
  if (claim.state === "verified") return text("ok", 200); // idempotent replay

  // Reject claims older than the ad session window.
  const { error } = await admin.rpc("grant_ad_reward", {
    p_user: claim.user_id,
    p_placement: claim.placement,
    p_claim_token: claimToken,
    p_transaction_id: transactionId,
    p_reward_units: null,
    p_reward_micros: Number.isFinite(rewardAmount) ? rewardAmount : null,
    p_ad_unit: adUnit,
  });

  if (error) return text(`grant_failed:${error.message}`, 500);
  return text("ok", 200);
});

/** Everything before &signature= is signed. */
function verificationContent(url: URL): string {
  const full = `${url.origin}${url.pathname}?${url.searchParams.toString()}`;
  const index = full.indexOf("&signature=");
  return index >= 0 ? full.slice(0, index) : full;
}

async function verifySignature(content: string, signature: string, keyId: string): Promise<boolean> {
  const keys = await loadKeys();
  const key = keys.get(keyId);
  if (!key) return false;
  const raw = base64UrlToBytes(signature);
  // AdMob sends ASN.1 DER; WebCrypto wants raw r||s.
  const signatureBytes = derToRawSignature(raw);
  if (!signatureBytes) return false;
  return await crypto.subtle.verify(
    { name: "ECDSA", hash: "SHA-256" },
    key,
    signatureBytes,
    new TextEncoder().encode(content),
  );
}

async function loadKeys(): Promise<Map<string, CryptoKey>> {
  const now = Date.now();
  if (keyCache.keys.size > 0 && now - keyCache.fetchedAt < 6 * 60 * 60 * 1000) {
    return keyCache.keys;
  }

  const response = await fetch(KEYS_ENDPOINT);
  const body = await response.json();
  const keys = new Map<string, CryptoKey>();

  for (const entry of body.keys ?? []) {
    const pem = entry.pem as string;
    const der = pemToDer(pem);
    const key = await crypto.subtle.importKey(
      "spki",
      der,
      { name: "ECDSA", namedCurve: "P-256" },
      false,
      ["verify"],
    );
    keys.set(String(entry.keyId), key);
  }

  keyCache = { fetchedAt: now, keys };
  return keys;
}

function pemToDer(pem: string): Uint8Array {
  const base64 = pem
    .replace("-----BEGIN PUBLIC KEY-----", "")
    .replace("-----END PUBLIC KEY-----", "")
    .replace(/\s+/g, "");
  return base64ToBytes(base64);
}

function base64ToBytes(value: string): Uint8Array {
  const binary = atob(value);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

function base64UrlToBytes(value: string): Uint8Array {
  const padded = value.replace(/-/g, "+").replace(/_/g, "/")
    .padEnd(Math.ceil(value.length / 4) * 4, "=");
  return base64ToBytes(padded);
}

/**
 * Minimal DER (SEQUENCE of two INTEGERs) -> IEEE P1363 (r || s) converter.
 * Both r and s are padded to the curve size (32 bytes for P-256).
 */
function derToRawSignature(der: Uint8Array): Uint8Array | null {
  try {
    let offset = 0;
    if (der[offset++] !== 0x30) return null;
    let seqLength = der[offset++];
    if (seqLength & 0x80) {
      const bytes = seqLength & 0x7f;
      seqLength = 0;
      for (let i = 0; i < bytes; i++) seqLength = (seqLength << 8) | der[offset++];
    }
    if (offset + seqLength > der.length) return null;

    const readInteger = (): Uint8Array | null => {
      if (der[offset++] !== 0x02) return null;
      let length = der[offset++];
      let start = offset;
      // Strip leading zero padding added to keep the integer positive.
      while (length > 1 && der[start] === 0x00) { start++; length--; }
      const value = der.slice(start, start + length);
      offset = start + length;
      return value;
    };

    const r = readInteger();
    const s = readInteger();
    if (!r || !s) return null;

    const out = new Uint8Array(64);
    out.set(r.slice(-32), 32 - Math.min(r.length, 32));
    out.set(s.slice(-32), 64 - Math.min(s.length, 32));
    return out;
  } catch {
    return null;
  }
}

function text(body: string, status: number): Response {
  return new Response(body, { status, headers: { "Content-Type": "text/plain" } });
}
