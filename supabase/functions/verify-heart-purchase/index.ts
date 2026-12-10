// =============================================================================
// MakeOut :: verify-heart-purchase
//
// The ONLY path that credits Hearts for a Google Play purchase.
//
//   1. Authenticates the caller from their Supabase JWT (never a body parameter).
//   2. Validates the purchase token with the Google Play Developer API
//      (`purchases.products.get`) using a service account.
//   3. Checks product id, quantity, purchase state and the obfuscated account id
//      that the app attached to the billing flow.
//   4. Credits through `credit_heart_purchase`, which is idempotent on the
//      purchase token, then consumes the consumable so it can be bought again.
//
// A client "purchase succeeded" callback is never trusted on its own and no
// amount is read from the request body.
//
// Secrets (Supabase -> Edge Functions -> Secrets):
//   GOOGLE_PLAY_PACKAGE_NAME          e.g. com.makeout.app
//   GOOGLE_PLAY_SERVICE_ACCOUNT_EMAIL client_email of the Play Developer API SA
//   GOOGLE_PLAY_PRIVATE_KEY           private_key PEM from the same SA JSON
//   GOOGLE_PLAY_ENVIRONMENT           production | development (default production)
//
// SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY are injected by the platform.
// =============================================================================

const TOKEN_URL = "https://oauth2.googleapis.com/token";
const API_ROOT = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications";
const SCOPE = "https://www.googleapis.com/auth/androidpublisher";

let cachedToken: { value: string; expiresAt: number } | null = null;

function json(payload: unknown, status = 200): Response {
  return new Response(JSON.stringify(payload), {
    status,
    headers: { "content-type": "application/json", "cache-control": "no-store" },
  });
}

function base64Url(bytes: Uint8Array): string {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function pemToDer(pem: string): Uint8Array {
  const body = pem
    .replace(/\\n/g, "\n")
    .replace(/-----BEGIN PRIVATE KEY-----/, "")
    .replace(/-----END PRIVATE KEY-----/, "")
    .replace(/\s+/g, "");
  const binary = atob(body);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

async function accessToken(): Promise<string> {
  const email = Deno.env.get("GOOGLE_PLAY_SERVICE_ACCOUNT_EMAIL")?.trim();
  const key = Deno.env.get("GOOGLE_PLAY_PRIVATE_KEY");
  if (!email || !key) throw new Error("play_service_account_not_configured");

  if (cachedToken && cachedToken.expiresAt > Date.now() + 60_000) return cachedToken.value;

  const now = Math.floor(Date.now() / 1000);
  const header = { alg: "RS256", typ: "JWT" };
  const claims = {
    iss: email,
    scope: SCOPE,
    aud: TOKEN_URL,
    iat: now,
    exp: now + 3600,
  };
  const unsigned = `${base64Url(new TextEncoder().encode(JSON.stringify(header)))}.${
    base64Url(new TextEncoder().encode(JSON.stringify(claims)))
  }`;

  const cryptoKey = await crypto.subtle.importKey(
    "pkcs8",
    pemToDer(key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    cryptoKey,
    new TextEncoder().encode(unsigned),
  );
  const assertion = `${unsigned}.${base64Url(new Uint8Array(signature))}`;

  const response = await fetch(TOKEN_URL, {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  if (!response.ok) {
    console.error("play_oauth_failed", response.status, await response.text());
    throw new Error("play_oauth_failed");
  }
  const body = await response.json() as { access_token?: string; expires_in?: number };
  if (!body.access_token) throw new Error("play_oauth_missing_token");
  cachedToken = {
    value: body.access_token,
    expiresAt: Date.now() + (body.expires_in ?? 3600) * 1000,
  };
  return body.access_token;
}

async function sha256Hex(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(digest))
    .map((byte) => byte.toString(16).padStart(2, "0"))
    .join("");
}

async function playGet(
  packageName: string,
  productId: string,
  token: string,
): Promise<{ status: number; body: Record<string, unknown> }> {
  const bearer = await accessToken();
  const url = `${API_ROOT}/${encodeURIComponent(packageName)}/purchases/products/${
    encodeURIComponent(productId)
  }/tokens/${encodeURIComponent(token)}`;
  const response = await fetch(url, {
    headers: { authorization: `Bearer ${bearer}` },
  });
  const text = await response.text();
  let body: Record<string, unknown> = {};
  try {
    body = text ? JSON.parse(text) : {};
  } catch {
    body = { raw: text };
  }
  return { status: response.status, body };
}

async function playConsume(
  packageName: string,
  productId: string,
  token: string,
): Promise<boolean> {
  const bearer = await accessToken();
  const url = `${API_ROOT}/${encodeURIComponent(packageName)}/purchases/products/${
    encodeURIComponent(productId)
  }/tokens/${encodeURIComponent(token)}:consume`;
  const response = await fetch(url, {
    method: "POST",
    headers: { authorization: `Bearer ${bearer}`, "content-type": "application/json" },
    body: "{}",
  });
  if (!response.ok) {
    console.error("play_consume_failed", response.status, await response.text());
  }
  return response.ok;
}

function supabase(): { url: string; key: string } {
  const url = Deno.env.get("SUPABASE_URL");
  const key = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!url || !key) throw new Error("supabase_not_configured");
  return { url, key };
}

async function authenticatedUser(request: Request): Promise<string | null> {
  const header = request.headers.get("Authorization") ?? "";
  const token = header.replace(/^Bearer\s+/i, "").trim();
  if (!token) return null;
  const { url, key } = supabase();
  const response = await fetch(`${url}/auth/v1/user`, {
    headers: { apikey: key, authorization: `Bearer ${token}` },
  });
  if (!response.ok) return null;
  const body = await response.json() as { id?: string };
  return body.id ?? null;
}

async function rpc(name: string, payload: Record<string, unknown>): Promise<unknown> {
  const { url, key } = supabase();
  const response = await fetch(`${url}/rest/v1/rpc/${name}`, {
    method: "POST",
    headers: {
      "content-type": "application/json",
      apikey: key,
      authorization: `Bearer ${key}`,
    },
    body: JSON.stringify(payload),
  });
  if (!response.ok) {
    console.error("rpc_failed", name, response.status, await response.text());
    throw new Error(`rpc_${name}_failed`);
  }
  return await response.json();
}

Deno.serve(async (request: Request) => {
  if (request.method !== "POST") {
    return json({ ok: false, error: "method_not_allowed" }, 405);
  }

  const userId = await authenticatedUser(request);
  if (!userId) return json({ ok: false, error: "unauthorized" }, 401);

  let body: { product_id?: string; purchase_token?: string };
  try {
    body = await request.json();
  } catch {
    return json({ ok: false, error: "invalid_json" }, 400);
  }

  const productId = (body.product_id ?? "").trim();
  const purchaseToken = (body.purchase_token ?? "").trim();
  if (!productId || !purchaseToken) {
    return json({ ok: false, error: "missing_purchase" }, 400);
  }

  const packageName = Deno.env.get("GOOGLE_PLAY_PACKAGE_NAME")?.trim();
  if (!packageName) {
    return json({ ok: false, error: "play_not_configured" }, 503);
  }

  let verification: { status: number; body: Record<string, unknown> };
  try {
    verification = await playGet(packageName, productId, purchaseToken);
  } catch (error) {
    console.error("play_verify_error", String(error));
    return json({ ok: false, error: "play_unavailable" }, 503);
  }

  if (verification.status === 400 || verification.status === 404) {
    return json({ ok: false, error: "purchase_not_found" }, 404);
  }
  if (verification.status !== 200) {
    return json({ ok: false, error: "play_unavailable" }, 503);
  }

  const purchase = verification.body;
  const state = Number(purchase.purchaseState ?? -1);
  if (state === 2) {
    // Pending (e.g. cash payment). Never credit before it completes.
    return json({ ok: false, error: "purchase_pending", pending: true }, 202);
  }
  if (state !== 0) {
    return json({ ok: false, error: "purchase_not_completed" }, 409);
  }

  const quantity = Number(purchase.quantity ?? 1);
  if (quantity !== 1) {
    return json({ ok: false, error: "unexpected_quantity" }, 409);
  }

  const obfuscated = (purchase.obfuscatedExternalAccountId as string | undefined) ?? "";
  const expected = await sha256Hex(userId);
  if (obfuscated && obfuscated !== expected) {
    return json({ ok: false, error: "account_mismatch" }, 409);
  }
  if (!obfuscated) {
    // The app always attaches the hash; without it the purchase cannot be tied
    // to this account, so it is not credited.
    return json({ ok: false, error: "account_not_bound" }, 409);
  }

  const environment = (Deno.env.get("GOOGLE_PLAY_ENVIRONMENT") ?? "production").trim();

  let credit: Record<string, unknown>;
  try {
    credit = await rpc("credit_heart_purchase", {
      p_user: userId,
      p_product_id: productId,
      p_purchase_token: purchaseToken,
      p_order_id: (purchase.orderId as string | undefined) ?? null,
      p_quantity: quantity,
      p_environment: environment === "development" ? "development" : "production",
      p_payload: {
        order_id: purchase.orderId ?? null,
        purchase_time: purchase.purchaseTime ?? null,
        purchase_type: purchase.purchaseType ?? null,
        region_code: purchase.regionCode ?? null,
        acknowledgement_state: purchase.acknowledgementState ?? null,
        source: "google_play_developer_api",
      },
    }) as Record<string, unknown>;
  } catch (error) {
    console.error("credit_failed", String(error));
    return json({ ok: false, error: "credit_failed" }, 503);
  }

  if (credit.ok !== true) {
    return json({ ok: false, error: credit.code ?? "credit_rejected" }, 409);
  }

  // Grant is committed before consumption, per Play's consumable guidance.
  const consumed = await playConsume(packageName, productId, purchaseToken);

  return json({
    ok: true,
    duplicate: credit.duplicate === true,
    hearts: credit.hearts,
    balance: credit.balance,
    consumed,
  });
});
