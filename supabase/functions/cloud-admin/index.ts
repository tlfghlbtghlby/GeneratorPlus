// cloud-admin: admin-only management of per-owner private clouds.
// Actions: save | status | apply | forget. Never returns the stored access token.
import { createClient } from "npm:@supabase/supabase-js@2";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const URL_RE = /^https:\/\/([a-z0-9]{20})\.supabase\.co$/;
const json = (b: unknown, s = 200) =>
  new Response(JSON.stringify(b), { status: s, headers: { "Content-Type": "application/json", "Cache-Control": "no-store" } });

const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, { auth: { persistSession: false } });

// ---- secret encryption (AES-256-GCM); key is a function secret, never in the database
const KEY_B64 = Deno.env.get("CLOUD_SECRETS_KEY") ?? "";
const b64e = (u: Uint8Array) => btoa(String.fromCharCode(...u));
const b64d = (s: string) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
let _k: CryptoKey | null = null;
async function key(): Promise<CryptoKey> {
  // the secret is any private text of at least 32 characters; the AES key is its SHA-256
  if (KEY_B64.length < 32) throw new Error("missing_key");
  if (!_k) {
    const raw = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(KEY_B64)));
    _k = await crypto.subtle.importKey("raw", raw, "AES-GCM", false, ["encrypt", "decrypt"]);
  }
  return _k;
}
async function enc(v: string): Promise<string> {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv }, await key(), new TextEncoder().encode(v)));
  return "enc:v1:" + b64e(iv) + ":" + b64e(ct);
}
async function dec(v: string): Promise<string> {
  const m = /^enc:v1:([^:]+):([^:]+)$/.exec(v);
  if (!m) throw new Error("bad_cipher");
  const pt = await crypto.subtle.decrypt({ name: "AES-GCM", iv: b64d(m[1]) }, await key(), b64d(m[2]));
  return new TextDecoder().decode(pt);
}

// ---- Supabase Management API (fixed host only)
const MGMT = "https://api.supabase.com/v1";
async function mgmt(token: string, path: string, init: RequestInit = {}) {
  return await fetch(MGMT + path, {
    ...init,
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json", ...(init.headers ?? {}) },
    signal: AbortSignal.timeout(25000),
  });
}
async function runSql(token: string, ref: string, query: string) {
  const r = await mgmt(token, `/projects/${ref}/database/query`, { method: "POST", body: JSON.stringify({ query }) });
  const t = await r.text();
  if (!r.ok) throw new Error("sql_failed");
  try { return JSON.parse(t); } catch { return []; }
}

const SCHEMA_TABLE = `create table if not exists public._gp_schema (version int primary key, name text, applied_at timestamptz default now());
alter table public._gp_schema enable row level security;
revoke all on public._gp_schema from anon, authenticated;`;

async function currentVersion(token: string, ref: string): Promise<number> {
  await runSql(token, ref, SCHEMA_TABLE);
  const rows = await runSql(token, ref, "select coalesce(max(version),0)::int as v from public._gp_schema");
  return Number(rows?.[0]?.v ?? 0);
}

async function applyPending(row: { owner_id: string; project_ref: string; token_enc: string; schema_version: number }) {
  const token = await dec(row.token_enc);
  const { data: migs } = await db.from("cloud_migrations").select("version,name,sql").order("version", { ascending: true });
  let cur = await currentVersion(token, row.project_ref);
  let applied = 0;
  for (const m of migs ?? []) {
    if (m.version <= cur) continue;
    // each migration runs together with its version row, so a failure leaves the version unchanged
    const q = `${m.sql}\n;\ninsert into public._gp_schema(version,name) values (${Number(m.version)}, ${"'" + String(m.name).replace(/'/g, "''") + "'"}) on conflict do nothing;`;
    await runSql(token, row.project_ref, q);
    cur = m.version; applied++;
  }
  await db.from("owner_clouds").update({ schema_version: cur, updated_at: new Date().toISOString() }).eq("owner_id", row.owner_id);
  return { applied, version: cur, pending: 0 };
}

Deno.serve(async (req) => {
  if (req.method !== "POST") return json({ error: "method" }, 405);

  // ---- caller must be a real admin (checked server-side)
  const jwt = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
  const { data: u, error: ue } = await db.auth.getUser(jwt);
  if (ue || !u?.user) return json({ error: "unauthorized" }, 401);
  const { data: adm, error: ae } = await db.from("admins").select("user_id").eq("user_id", u.user.id).limit(1);
  if (ae) return json({ error: "temporary_try_again" }, 503);
  if (!adm?.length) return json({ error: "forbidden" }, 403);

  const raw = await req.text();
  if (raw.length > 8000) return json({ error: "too_large" }, 413);
  let p: Record<string, unknown>;
  try { p = JSON.parse(raw); } catch { return json({ error: "bad_json" }, 400); }
  const action = String(p.action ?? "");

  const ownerOf = async (): Promise<string | null> => {
    const id = String(p.owner_id ?? "");
    if (!UUID.test(id)) return null;
    // only a real ordinary owner account; never an admin
    const { data: a } = await db.from("admins").select("user_id").eq("user_id", id).limit(1);
    if (a?.length) return null;
    const { data: pr } = await db.from("profiles").select("owner_id").eq("owner_id", id).limit(1);
    return pr?.length ? id : null;
  };
  const audit = (what: string, target: string | null) =>
    db.from("admin_audit").insert({ action: what, target, old_value: null, new_value: null });

  try {
    if (action === "save") {
      const owner = await ownerOf();
      if (!owner) return json({ error: "bad_owner" }, 400);
      const url = String(p.url ?? "").trim().replace(/\/+$/, "");
      const token = String(p.access_token ?? "").trim();
      const m = URL_RE.exec(url);
      if (!m || token.length < 20 || token.length > 300) return json({ error: "bad_input" }, 400);
      const ref = m[1];
      // the token must really control this project
      const chk = await mgmt(token, `/projects/${ref}`);
      if (!chk.ok) return json({ error: "token_rejected" }, 400);
      const kr = await mgmt(token, `/projects/${ref}/api-keys`);
      if (!kr.ok) return json({ error: "token_rejected" }, 400);
      const keys = await kr.json() as { name?: string; type?: string; api_key?: string }[];
      const anon = keys.find((k) => k.name === "anon")?.api_key ?? keys.find((k) => k.type === "legacy" && k.name === "anon")?.api_key;
      if (!anon) return json({ error: "no_public_key" }, 400);
      // the project must not be this central project
      if (url === (Deno.env.get("SUPABASE_URL") ?? "")) return json({ error: "same_project" }, 400);
      // one project per owner, and one owner per project
      const { data: dup } = await db.from("owner_clouds").select("owner_id").eq("project_ref", ref).neq("owner_id", owner).limit(1);
      if (dup?.length) return json({ error: "project_in_use" }, 409);
      const { error } = await db.from("owner_clouds").upsert({
        owner_id: owner, project_ref: ref, url, anon_key: anon, token_enc: await enc(token),
        mode: "prepared", schema_version: 0, updated_at: new Date().toISOString(),
      }, { onConflict: "owner_id" });
      if (error) return json({ error: "save_failed" }, 500);
      await audit("cloud saved", owner);
      return json({ ok: true });
    }

    if (action === "status") {
      const { data: migs } = await db.from("cloud_migrations").select("version").order("version", { ascending: false }).limit(1);
      const latest = migs?.[0]?.version ?? 0;
      let q = db.from("owner_clouds").select("owner_id,project_ref,mode,schema_version,data_moved_at");
      if (p.owner_id) { const o = await ownerOf(); if (!o) return json({ error: "bad_owner" }, 400); q = q.eq("owner_id", o); }
      const { data, error } = await q.limit(500);
      if (error) return json({ error: "temporary_try_again" }, 503);
      return json({ ok: true, latest, clouds: (data ?? []).map((r) => ({ ...r, pending: Math.max(0, latest - r.schema_version) })) });
    }

    if (action === "apply") {
      const owner = await ownerOf();
      if (!owner) return json({ error: "bad_owner" }, 400);
      const { data: row } = await db.from("owner_clouds").select("owner_id,project_ref,token_enc,schema_version").eq("owner_id", owner).maybeSingle();
      if (!row) return json({ error: "no_cloud" }, 404);
      const r = await applyPending(row);
      await audit("cloud apply", owner);
      return json({ ok: true, ...r });
    }

    if (action === "forget") {
      const owner = await ownerOf();
      if (!owner) return json({ error: "bad_owner" }, 400);
      const { data: row } = await db.from("owner_clouds").select("mode").eq("owner_id", owner).maybeSingle();
      if (row?.mode === "private") return json({ error: "cloud_in_use" }, 409); // never drop a cloud that holds the live data
      await db.from("owner_clouds").delete().eq("owner_id", owner);
      await audit("cloud forgotten", owner);
      return json({ ok: true });
    }

    return json({ error: "unknown_action" }, 400);
  } catch (e) {
    // generic message only: errors from this code path must never carry tokens or SQL
    return json({ error: "failed" }, 500);
  }
});
