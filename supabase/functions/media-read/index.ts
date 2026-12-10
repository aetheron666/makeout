// ===========================================================================
// MakeOut edge function: media-read
// Batch-resolves stored object keys to short-lived signed URLs after checking
// that the caller is allowed to see each object. The bucket stays private; the
// Android client never holds a permanent URL.
//
// Deploy: supabase functions deploy media-read
// Secrets: SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY (injected by Supabase)
// ===========================================================================
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";

const BUCKET = Deno.env.get("MEDIA_BUCKET") ?? "makeout-media";
const SIGNED_URL_TTL_SECONDS = 60 * 60;
const MAX_KEYS_PER_REQUEST = 60;

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  if (req.method !== "POST") {
    return json({ error: "method_not_allowed" }, 405);
  }

  const authHeader = req.headers.get("Authorization") ?? "";
  const jwt = authHeader.replace("Bearer ", "");
  if (!jwt) return json({ error: "unauthorized" }, 401);

  const admin = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
    { auth: { persistSession: false } },
  );

  const { data: userData, error: userError } = await admin.auth.getUser(jwt);
  if (userError || !userData.user) return json({ error: "unauthorized" }, 401);
  const viewerId = userData.user.id;

  let keys: string[] = [];
  try {
    const body = await req.json();
    keys = Array.isArray(body.keys) ? body.keys : [];
  } catch {
    return json({ error: "invalid_body" }, 400);
  }

  if (keys.length === 0) return json({ urls: {} });
  if (keys.length > MAX_KEYS_PER_REQUEST) return json({ error: "too_many_keys" }, 400);

  // Keys are "<ownerUuid>/photos/<file>". Collect owners and authorise in bulk.
  const owners = new Set<string>();
  for (const key of keys) {
    if (typeof key !== "string" || key.length > 512 || !key.includes("/")) {
      return json({ error: "invalid_key" }, 400);
    }
    const owner = key.split("/")[0];
    if (!/^[0-9a-f-]{36}$/i.test(owner)) return json({ error: "invalid_key" }, 400);
    owners.add(owner);
  }

  const ownerList = Array.from(owners);
  const allowed = new Set<string>([viewerId]);

  if (ownerList.length > 0) {
    // A viewer may see: their own photos, photos of anyone they share an active
    // match with, and photos of profiles currently visible in discovery.
    const { data: visible, error: visibleError } = await admin
      .from("profiles")
      .select("id, is_demo, is_discoverable, onboarding_completed, is_suspended, photo_approved_count, deleted_at, last_lat, last_lng")
      .in("id", ownerList);

    if (visibleError) return json({ error: "lookup_failed" }, 500);

    // Synthetic demo profiles are only readable while the server flag is on.
    const { data: demoFlag } = await admin
      .from("application_configuration")
      .select("value")
      .eq("key", "demo_profiles_enabled")
      .maybeSingle();
    const demoVisible = demoFlag?.value === true;

    const { data: blocks } = await admin
      .from("user_blocks")
      .select("blocker_id, blocked_id")
      .or(`blocker_id.eq.${viewerId},blocked_id.eq.${viewerId}`);

    const blocked = new Set<string>();
    for (const row of blocks ?? []) {
      blocked.add(row.blocker_id === viewerId ? row.blocked_id : row.blocker_id);
    }

    const { data: matches } = await admin
      .from("matches")
      .select("user_a, user_b")
      .is("closed_at", null)
      .or(`user_a.eq.${viewerId},user_b.eq.${viewerId}`);

    const matched = new Set<string>();
    for (const row of matches ?? []) {
      matched.add(row.user_a === viewerId ? row.user_b : row.user_a);
    }

    for (const profile of visible ?? []) {
      if (profile.is_demo && !demoVisible) continue;

      const isDiscoverable = profile.is_discoverable &&
        profile.onboarding_completed &&
        !profile.is_suspended &&
        profile.deleted_at === null &&
        profile.photo_approved_count > 0;

      if (matched.has(profile.id) || (isDiscoverable && !blocked.has(profile.id))) {
        allowed.add(profile.id);
      }
    }
  }

  const urls: Record<string, string> = {};
  for (const key of keys) {
    const owner = key.split("/")[0];
    if (!allowed.has(owner)) continue;

    const { data, error } = await admin.storage.from(BUCKET).createSignedUrl(key, SIGNED_URL_TTL_SECONDS);
    if (!error && data?.signedUrl) urls[key] = data.signedUrl;
  }

  return json({ urls, ttl: SIGNED_URL_TTL_SECONDS });
});

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}
