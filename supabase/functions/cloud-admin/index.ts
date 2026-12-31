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

async function hardenAuth(token: string, ref: string) {
  // nobody can sign up on a private cloud: its users are created only by the central cloud
  const r = await mgmt(token, `/projects/${ref}/config/auth`, { method: "PATCH", body: JSON.stringify({ disable_signup: true }) });
  if (!r.ok) throw new Error("harden_failed");
  // shorter-lived access tokens, so a login that was cut centrally stops working here soon too (best effort; the default also works)
  await mgmt(token, `/projects/${ref}/config/auth`, { method: "PATCH", body: JSON.stringify({ jwt_exp: 1800 }) }).catch(() => null);
}

async function applyPending(row: { owner_id: string; project_ref: string; token_enc: string; schema_version: number }) {
  const token = await dec(row.token_enc);
  await hardenAuth(token, row.project_ref);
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


// ---- private project access (service key is fetched when needed and never stored or returned)
type CloudRow = { owner_id: string; project_ref: string; url: string; anon_key: string; token_enc: string; mode: string; schema_version: number; copy_started_at?: string | null };
const DATA_TABLES = ["sub_types", "amp_prices", "boards", "fuses", "subscribers", "debts", "payments", "manual_debts", "resources", "wallet_entries", "accountants", "activity_log", "ops_entries", "purge_log"];
async function serviceKey(row: CloudRow): Promise<string> {
  const token = await dec(row.token_enc);
  const r = await mgmt(token, `/projects/${row.project_ref}/api-keys?reveal=true`);
  if (!r.ok) throw new Error("keys");
  const keys = await r.json() as { name?: string; type?: string; api_key?: string }[];
  const k = (keys.find((x) => x.name === "service_role") ?? keys.find((x) => x.type === "secret"))?.api_key;
  if (!k) throw new Error("keys");
  return k;
}
function privFetch(row: CloudRow, sk: string, path: string, init: RequestInit = {}) {
  return fetch(row.url + path, {
    ...init,
    headers: { apikey: sk, Authorization: `Bearer ${sk}`, "Content-Type": "application/json", ...(init.headers ?? {}) },
    signal: AbortSignal.timeout(25000),
  });
}
const techEmail = (uid: string) => `${uid}@gp.invalid`;
async function ensureTechUser(row: CloudRow, sk: string, uid: string, banned: boolean) {
  const g = await privFetch(row, sk, `/auth/v1/admin/users/${uid}`);
  if (g.status === 404) {
    const pw = b64e(crypto.getRandomValues(new Uint8Array(36))); // random, never stored: the person never logs in here with a password
    const c = await privFetch(row, sk, "/auth/v1/admin/users", { method: "POST", body: JSON.stringify({ id: uid, email: techEmail(uid), email_confirm: true, password: pw }) });
    if (!c.ok) throw new Error("tech_user");
  } else if (!g.ok) throw new Error("tech_user");
  const u = await privFetch(row, sk, `/auth/v1/admin/users/${uid}`, { method: "PUT", body: JSON.stringify({ ban_duration: banned ? "876000h" : "none" }) });
  if (!u.ok) throw new Error("tech_user");
}
async function upsertPriv(row: CloudRow, sk: string, table: string, rows: unknown[], onConflict: string) {
  if (!rows.length) return;
  const r = await privFetch(row, sk, `/rest/v1/${table}?on_conflict=${onConflict}`, {
    method: "POST", headers: { Prefer: "resolution=merge-duplicates,return=minimal" }, body: JSON.stringify(rows),
  });
  if (!r.ok) {
    // only the HTTP status and the short error code of the database API are kept (never its message text)
    let code = "";
    try { const j = await r.json(); const c = String(j?.code ?? ""); if (/^[A-Za-z0-9]{3,10}$/.test(c)) code = c; } catch { /* ignore */ }
    throw new Error(`copy_failed:${r.status}:${code}:${table}`);
  }
}
// copies the account mirror (profile, license, accountants and their permissions) into the owner's private cloud
async function syncOwner(row: CloudRow, sk: string) {
  const owner = row.owner_id;
  const { data: prof } = await db.from("profiles").select("*").eq("owner_id", owner).maybeSingle();
  const { data: lic } = await db.from("licenses").select("*").eq("owner_id", owner).maybeSingle();
  const { data: links } = await db.from("accountant_links").select("*").eq("owner_id", owner);
  await ensureTechUser(row, sk, owner, false);
  for (const l of links ?? []) await ensureTechUser(row, sk, l.accountant_id, !l.active);
  if (prof) await upsertPriv(row, sk, "profiles", [prof], "owner_id");
  if (lic) await upsertPriv(row, sk, "licenses", [lic], "owner_id");
  await upsertPriv(row, sk, "accountant_links", links ?? [], "accountant_id");
  // accountants removed centrally: remove the mirror row and block their technical user
  const r = await privFetch(row, sk, `/rest/v1/accountant_links?select=accountant_id&owner_id=eq.${owner}`);
  if (r.ok) {
    const have = (await r.json()) as { accountant_id: string }[];
    const keep = new Set((links ?? []).map((l) => l.accountant_id));
    for (const h of have) if (!keep.has(h.accountant_id)) {
      await privFetch(row, sk, `/rest/v1/accountant_links?accountant_id=eq.${h.accountant_id}`, { method: "DELETE" });
      await ensureTechUser(row, sk, h.accountant_id, true);
    }
  }
}
async function loadCloud(owner: string): Promise<CloudRow | null> {
  const { data } = await db.from("owner_clouds").select("owner_id,project_ref,url,anon_key,token_enc,mode,schema_version,copy_started_at").eq("owner_id", owner).maybeSingle();
  return (data as CloudRow) ?? null;
}

// copies one chunk of the owner's rows; returns the next cursor, or null when everything is copied
async function copyChunk(row: CloudRow, sk: string, cur: { ti: number; after: string | null }, since: string | null, budgetMs: number) {
  const t0 = Date.now();
  let { ti, after } = cur;
  while (ti < DATA_TABLES.length && Date.now() - t0 < budgetMs) {
    const t = DATA_TABLES[ti];
    const key = t === "purge_log" ? "row_id" : "id";
    let q = db.from(t).select("*").eq("owner_id", row.owner_id).order(key, { ascending: true }).limit(500);
    if (after) q = q.gt(key, after);
    if (since && t !== "purge_log") q = q.gte("updated_at", since);
    const { data, error } = await q;
    if (error) throw new Error("read_failed");
    if (!data?.length) { ti++; after = null; continue; }
    await upsertPriv(row, sk, t, data, t === "purge_log" ? "owner_id,tbl,row_id" : "id");
    after = String((data[data.length - 1] as Record<string, unknown>)[key]);
    if (data.length < 500) { ti++; after = null; }
  }
  return ti >= DATA_TABLES.length ? null : { ti, after };
}
async function counts(row: CloudRow, sk: string) {
  const out: Record<string, { central: number; cloud: number }> = {};
  for (const t of DATA_TABLES) {
    const { count } = await db.from(t).select("*", { count: "exact", head: true }).eq("owner_id", row.owner_id);
    const r = await privFetch(row, sk, `/rest/v1/${t}?select=owner_id&owner_id=eq.${row.owner_id}`, { method: "HEAD", headers: { Prefer: "count=exact" } });
    const cr = r.headers.get("content-range") ?? "";
    out[t] = { central: count ?? 0, cloud: Number(cr.split("/")[1] ?? 0) };
  }
  return out;
}

// every central row of the owner must exist in the private cloud and be at least as new there; otherwise nothing is deleted
async function missingInCloud(row: CloudRow, sk: string, budgetMs: number): Promise<string | null> {
  const t0 = Date.now();
  for (const t of DATA_TABLES) {
    const key = t === "purge_log" ? "row_id" : "id";
    const hasTime = t !== "purge_log";
    let after: string | null = null;
    while (true) {
      if (Date.now() - t0 > budgetMs) throw new Error("slow");
      let q = db.from(t).select(hasTime ? `${key},updated_at` : key).eq("owner_id", row.owner_id).order(key, { ascending: true }).limit(200);
      if (after) q = q.gt(key, after);
      const { data, error } = await q;
      if (error) throw new Error("read_failed");
      if (!data?.length) break;
      const rows = data as unknown as Record<string, string>[];
      const ids = rows.map((x) => x[key]);
      const r = await privFetch(row, sk, `/rest/v1/${t}?select=${key}${hasTime ? ",updated_at" : ""}&owner_id=eq.${row.owner_id}&${key}=in.(${ids.join(",")})`);
      if (!r.ok) throw new Error("read_failed");
      const got = new Map(((await r.json()) as Record<string, string>[]).map((x) => [x[key], x.updated_at]));
      for (const x of rows) {
        if (!got.has(x[key])) return t;
        if (hasTime && new Date(got.get(x[key]) as string).getTime() < new Date(x.updated_at).getTime()) return t;
      }
      after = ids[ids.length - 1];
      if (rows.length < 200) break;
    }
  }
  return null;
}
const countsOk = (c: Record<string, { central: number; cloud: number }>) => Object.values(c).every((x) => x.cloud >= x.central);
async function wipeCloud(token: string, ref: string, owner: string) {
  if (!UUID.test(owner)) throw new Error("bad_owner");
  const tables = DATA_TABLES.map((x) => `'${x}'`).join(",");
  await runSql(token, ref, `do $$ declare t text; begin
    foreach t in array array[${tables}] loop execute format('delete from public.%I where owner_id = %L', t, '${owner}'); end loop;
  end $$;
  with a as (select accountant_id as id from public.accountant_links where owner_id = '${owner}')
  delete from auth.users where id = '${owner}' or id in (select id from a);
  delete from public.accountant_links where owner_id = '${owner}';
  delete from public.licenses where owner_id = '${owner}';
  delete from public.profiles where owner_id = '${owner}';`);
}
const sha256hex = async (s: string) => Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s)))).map((b) => b.toString(16).padStart(2, "0")).join("");

Deno.serve(async (req) => {
  if (req.method !== "POST") return json({ error: "method" }, 405);

  // ---- scheduler: refresh the mirror of queued owners (proved by a token whose hash is stored centrally)
  const syncTok = req.headers.get("x-sync-token");
  if (syncTok) {
    const { data: a } = await db.from("cloud_sync_auth").select("token_hash").eq("id", 1).maybeSingle();
    if (!a || (await sha256hex(syncTok)) !== a.token_hash) return json({ error: "unauthorized" }, 401);
    const { data: q } = await db.from("cloud_sync_queue").select("owner_id").order("queued_at", { ascending: true }).limit(10);
    let done = 0;
    for (const it of q ?? []) {
      try {
        const row = await loadCloud(it.owner_id);
        if (row && row.mode === "private") await syncOwner(row, await serviceKey(row));
        await db.from("cloud_sync_queue").delete().eq("owner_id", it.owner_id);
        done++;
      } catch { /* stays queued and is retried on the next minute */ }
    }
    const { data: pq } = await db.from("cloud_purge_queue").select("owner_id,project_ref,token_enc").order("queued_at", { ascending: true }).limit(5);
    let wiped = 0;
    for (const it of pq ?? []) {
      try {
        await wipeCloud(await dec(it.token_enc), it.project_ref, it.owner_id);
        await db.from("cloud_purge_queue").delete().eq("owner_id", it.owner_id);
        wiped++;
      } catch { /* stays queued and is retried on the next minute */ }
    }
    return json({ ok: true, done, wiped });
  }

  const jwt = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
  const { data: u, error: ue } = await db.auth.getUser(jwt);
  if (ue || !u?.user) return json({ error: "unauthorized" }, 401);

  const raw = await req.text();
  if (raw.length > 8000) return json({ error: "too_large" }, 413);
  let p: Record<string, unknown>;
  try { p = JSON.parse(raw); } catch { return json({ error: "bad_json" }, 400); }
  const action = String(p.action ?? "");

  const { data: adm, error: ae } = await db.from("admins").select("user_id").eq("user_id", u.user.id).limit(1);
  if (ae) return json({ error: "temporary_try_again" }, 503);
  const isAdmin = !!adm?.length;

  // ---- any signed-in owner or accountant: where does my data live, and a login for it when it is a private cloud
  if (action === "session") {
    try {
      if (isAdmin) return json({ mode: "central" });
      const uid = u.user.id;
      let owner: string | null = null;
      const { data: pr } = await db.from("profiles").select("owner_id").eq("owner_id", uid).maybeSingle();
      if (pr) owner = uid;
      else {
        const { data: l } = await db.from("accountant_links").select("owner_id,active").eq("accountant_id", uid).maybeSingle();
        if (l?.active) owner = l.owner_id;
      }
      if (!owner) return json({ mode: "central" });
      const row = await loadCloud(owner);
      if (!row || row.mode !== "private") return json({ mode: "central" });
      // at most 20 logins per 10 minutes per person
      const nowMs = Date.now();
      const { data: rl } = await db.from("cloud_session_rate").select("window_start,n").eq("user_id", uid).maybeSingle();
      if (rl && nowMs - new Date(rl.window_start).getTime() < 600000) {
        if (rl.n >= 20) return json({ error: "too_many" }, 429);
        await db.from("cloud_session_rate").update({ n: rl.n + 1 }).eq("user_id", uid);
      } else {
        await db.from("cloud_session_rate").upsert({ user_id: uid, window_start: new Date(nowMs).toISOString(), n: 1 }, { onConflict: "user_id" });
      }
      const sk = await serviceKey(row);
      const { data: queued } = await db.from("cloud_sync_queue").select("owner_id").eq("owner_id", owner).maybeSingle();
      if (queued) { await syncOwner(row, sk); await db.from("cloud_sync_queue").delete().eq("owner_id", owner); }
      else await ensureTechUser(row, sk, uid, false);
      // a real login for the person's technical user inside the private cloud (one-time link, redeemed right here).
      // No refresh token is handed out: the app asks here again when the short-lived login ends, so cutting the central login cuts this one too.
      const gl = await privFetch(row, sk, "/auth/v1/admin/generate_link", { method: "POST", body: JSON.stringify({ type: "magiclink", email: techEmail(uid) }) });
      if (!gl.ok) return json({ error: "failed" }, 502);
      const hashed = (await gl.json()).hashed_token as string | undefined;
      if (!hashed) return json({ error: "failed" }, 502);
      const vr = await fetch(row.url + "/auth/v1/verify", {
        method: "POST", headers: { apikey: row.anon_key, "Content-Type": "application/json" },
        body: JSON.stringify({ type: "magiclink", token_hash: hashed }), signal: AbortSignal.timeout(25000),
      });
      if (!vr.ok) return json({ error: "failed" }, 502);
      const s = await vr.json();
      return json({ mode: "private", url: row.url, anon_key: row.anon_key, session: { access_token: s.access_token, expires_in: s.expires_in } });
    } catch { return json({ error: "failed" }, 500); }
  }

  if (!isAdmin) return json({ error: "forbidden" }, 403);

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
      // only a token scoped in the dashboard (starts with sbp_fc), never a full-access one
      if (!token.startsWith("sbp_fc")) return json({ error: "token_not_scoped" }, 400);
      // and it must not be able to reach the central project (when the token cannot list projects at all, that is fine)
      const lp = await mgmt(token, "/projects");
      if (lp.ok) {
        const all = (await lp.json()) as { id?: string; ref?: string }[];
        const central = (Deno.env.get("SUPABASE_URL") ?? "").replace(/^https:\/\//, "").split(".")[0];
        if (Array.isArray(all) && all.some((x) => (x.ref ?? x.id) === central)) return json({ error: "token_too_broad" }, 400);
      }
      // the token must really control this project
      const chk = await mgmt(token, `/projects/${ref}`);
      if (!chk.ok) return json({ error: "token_rejected" }, 400);
      const kr = await mgmt(token, `/projects/${ref}/api-keys`);
      if (!kr.ok) return json({ error: "token_rejected" }, 400);
      const keys = await kr.json() as { name?: string; type?: string; api_key?: string }[];
      const anon = (keys.find((k) => k.name === "anon") ?? keys.find((k) => k.type === "publishable"))?.api_key;
      if (!anon) return json({ error: "no_public_key" }, 400);
      // the project must not be this central project
      if (url === (Deno.env.get("SUPABASE_URL") ?? "")) return json({ error: "same_project" }, 400);
      // an account that already lives on its private cloud is never re-linked or reset from here
      const existing = await loadCloud(owner);
      if (existing?.mode === "private") return json({ error: "cloud_in_use" }, 409);
      // one project per owner, and one owner per project
      const { data: dup } = await db.from("owner_clouds").select("owner_id").eq("project_ref", ref).neq("owner_id", owner).limit(1);
      if (dup?.length) return json({ error: "project_in_use" }, 409);
      const { error } = await db.from("owner_clouds").upsert({
        owner_id: owner, project_ref: ref, url, anon_key: anon, token_enc: await enc(token),
        mode: "prepared", schema_version: 0, copy_started_at: null, data_moved_at: null, updated_at: new Date().toISOString(),
      }, { onConflict: "owner_id" });
      if (error) return json({ error: "save_failed" }, 500);
      await audit("cloud saved", owner);
      return json({ ok: true });
    }

    if (action === "status") {
      const { data: migs } = await db.from("cloud_migrations").select("version").order("version", { ascending: false }).limit(1);
      const latest = migs?.[0]?.version ?? 0;
      let q = db.from("owner_clouds").select("owner_id,project_ref,mode,schema_version,data_moved_at,copy_started_at,central_purged_at");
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

    if (action === "migrate_data") {
      const owner = await ownerOf();
      if (!owner) return json({ error: "bad_owner" }, 400);
      const row = await loadCloud(owner);
      if (!row) return json({ error: "no_cloud" }, 404);
      if (row.mode === "private") return json({ error: "already_moved" }, 409);
      const { data: migs } = await db.from("cloud_migrations").select("version").order("version", { ascending: false }).limit(1);
      if ((migs?.[0]?.version ?? 0) > row.schema_version) return json({ error: "apply_first" }, 409);
      const sk = await serviceKey(row);
      const cur = (p.cursor as { ti?: number; after?: string | null } | undefined) ?? null;
      if (!cur) {
        await syncOwner(row, sk);
        await db.from("owner_clouds").update({ copy_started_at: new Date().toISOString(), data_moved_at: null }).eq("owner_id", owner);
      }
      const next = await copyChunk(row, sk, { ti: Number(cur?.ti ?? 0), after: (cur?.after as string | null) ?? null }, null, 40000);
      if (next) return json({ ok: true, done: false, cursor: next, step: `${next.ti + 1}/${DATA_TABLES.length}` });
      const c = await counts(row, sk);
      if (!countsOk(c)) return json({ error: "counts_differ", counts: c }, 409);
      await db.from("owner_clouds").update({ data_moved_at: new Date().toISOString() }).eq("owner_id", owner);
      await audit("cloud data copied", owner);
      return json({ ok: true, done: true, counts: c });
    }

    if (action === "activate") {
      // locks the central copy, copies what changed meanwhile, checks every table, and only then keeps the account on the private cloud
      const owner = await ownerOf();
      if (!owner) return json({ error: "bad_owner" }, 400);
      const row = await loadCloud(owner);
      if (!row || row.mode === "private") return json({ error: "bad_state" }, 409);
      if (!row.copy_started_at) return json({ error: "copy_first" }, 409);
      const { data: ok } = await db.from("owner_clouds").select("data_moved_at").eq("owner_id", owner).maybeSingle();
      if (!ok?.data_moved_at) return json({ error: "copy_first" }, 409);
      const { data: lm } = await db.from("cloud_migrations").select("version").order("version", { ascending: false }).limit(1);
      if ((lm?.[0]?.version ?? 0) > row.schema_version) return json({ error: "apply_first" }, 409);
      const sk = await serviceKey(row);
      await db.from("owner_clouds").update({ mode: "private" }).eq("owner_id", owner); // from now on old apps cannot write centrally
      try {
        const since = new Date(new Date(row.copy_started_at).getTime() - 120000).toISOString();
        let cur: { ti: number; after: string | null } | null = { ti: 0, after: null };
        const t0 = Date.now();
        while (cur && Date.now() - t0 < 100000) cur = await copyChunk(row, sk, cur, since, 30000);
        if (cur) throw new Error("slow");
        await syncOwner(row, sk);
        const c = await counts(row, sk);
        if (!countsOk(c)) throw new Error("counts");
      } catch {
        await db.from("owner_clouds").update({ mode: "prepared" }).eq("owner_id", owner); // unlock: nothing was lost
        return json({ error: "activation_failed_unlocked" }, 409);
      }
      await audit("cloud activated", owner);
      return json({ ok: true });
    }


    if (action === "purge_central") {
      // deletes the owner's data rows from the CENTRAL cloud for good, only after the private cloud is proven to hold all of them
      const owner = await ownerOf();
      if (!owner) return json({ error: "bad_owner" }, 400);
      if (p.confirm !== "purge") return json({ error: "confirm_needed" }, 400);
      const row = await loadCloud(owner);
      if (!row || row.mode !== "private") return json({ error: "not_moved" }, 409);
      const sk = await serviceKey(row);
      const bad = await missingInCloud(row, sk, 100000);
      if (bad) return json({ error: "not_identical_" + bad }, 409); // nothing deleted
      const { data, error } = await db.rpc("gp_purge_central", { p_owner: owner });
      if (error) return json({ error: "purge_failed" }, 500);
      await audit("cloud central data purged", owner);
      return json({ ok: true, deleted: data });
    }

    if (action === "rollback") {
      // returns an account to the central cloud only when the central copy is still complete (no new data was written in the private cloud)
      const owner = await ownerOf();
      if (!owner) return json({ error: "bad_owner" }, 400);
      return json({ error: "manual_only" }, 409);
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
    // only a fixed short step code is returned (never tokens, SQL or provider text)
    const code = String((e as Error)?.message ?? "");
    const known = ["keys", "tech_user", "copy_failed", "read_failed", "sql_failed", "harden_failed", "missing_key", "bad_cipher", "slow"];
    const ok = /^copy_failed:\d{3}:[A-Za-z0-9]{0,10}:[a-z_]{1,20}$/.test(code);
    return json({ error: known.includes(code) || ok ? "failed_" + code : "failed" }, 500);
  }
});
