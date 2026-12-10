// ===========================================================================
// MakeOut :: admin-deletion
//
// Minimal, protected admin queue API for account-deletion requests. It forwards
// the caller's own JWT to the SECURITY DEFINER RPCs, so `is_admin(auth.uid())`
// inside Postgres is the only authorization decision — this function holds no
// privileges of its own and never sees a service key.
//
//   GET  /admin-deletion?status=pending       -> queue
//   POST /admin-deletion  {action:"status",  requestId, status, note}
//   POST /admin-deletion  {action:"process", requestId, note}
//
// `process` anonymises the profile and removes personal data in SQL. Deleting
// the auth.users row and revoking refresh tokens still requires the service
// role (Admin API) and is intentionally done outside this endpoint.
// ===========================================================================

function json(payload: unknown, status = 200): Response {
  return new Response(JSON.stringify(payload), {
    status,
    headers: { "content-type": "application/json", "cache-control": "no-store" },
  });
}

Deno.serve(async (request: Request) => {
  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
  const authorization = request.headers.get("authorization") ?? "";
  if (!supabaseUrl || !anonKey || !authorization.toLowerCase().startsWith("bearer ")) {
    return json({ ok: false, error: "unauthorized" }, 401);
  }

  const rpc = async (name: string, body: unknown) => {
    const response = await fetch(`${supabaseUrl}/rest/v1/rpc/${name}`, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        apikey: anonKey,
        Authorization: authorization,
      },
      body: JSON.stringify(body),
    });
    const text = await response.text();
    return { ok: response.ok, status: response.status, text };
  };

  if (request.method === "GET") {
    const status = new URL(request.url).searchParams.get("status");
    const result = await rpc("admin_list_deletion_requests", { p_status: status });
    if (!result.ok) {
      return json({ ok: false, error: result.status === 403 ? "forbidden" : "failed" }, result.status);
    }
    return new Response(result.text, {
      status: 200,
      headers: { "content-type": "application/json", "cache-control": "no-store" },
    });
  }

  if (request.method !== "POST") return json({ ok: false, error: "method_not_allowed" }, 405);

  const body = await request.json().catch(() => null) as
    | { action?: string; requestId?: string; status?: string; note?: string }
    | null;
  if (!body?.action || !body?.requestId) {
    return json({ ok: false, error: "invalid_payload" }, 400);
  }

  const result = body.action === "process"
    ? await rpc("admin_process_account_deletion", {
        p_request_id: body.requestId,
        p_note: body.note ?? null,
      })
    : await rpc("admin_update_deletion_request", {
        p_request_id: body.requestId,
        p_status: body.status ?? "under_review",
        p_note: body.note ?? null,
      });

  if (!result.ok) {
    return json({ ok: false, error: result.status === 403 ? "forbidden" : "failed" }, result.status);
  }
  return new Response(result.text, {
    status: 200,
    headers: { "content-type": "application/json", "cache-control": "no-store" },
  });
});
