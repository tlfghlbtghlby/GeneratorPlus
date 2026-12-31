// statement: public subscriber statement for owners whose data lives on a private cloud.
// The page sends the subscriber's secret token (t) and the owner id (o). The private cloud's address and key
// are read from the database here and never come from the request, so this cannot be used to reach any other host.
import { createClient } from "npm:@supabase/supabase-js@2";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const CORS = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "content-type, apikey, authorization", "Access-Control-Allow-Methods": "POST, OPTIONS" };
const out = (b: unknown, s = 200) =>
  new Response(JSON.stringify(b), { status: s, headers: { ...CORS, "Content-Type": "application/json", "Cache-Control": "no-store" } });
const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, { auth: { persistSession: false } });

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
  if (req.method !== "POST") return out({ error: "method" }, 405);
  let p: { t?: string; o?: string } = {};
  try { p = await req.json(); } catch { return out(null); }
  const t = String(p.t ?? ""), o = String(p.o ?? "");
  if (!UUID.test(t)) return out(null);
  try {
    // owner on a private cloud: ask that cloud (only the token-gated public function, with its public key)
    if (UUID.test(o)) {
      const { data: c } = await db.from("owner_clouds").select("url,anon_key,mode").eq("owner_id", o).maybeSingle();
      if (c && c.mode === "private" && /^https:\/\/[a-z0-9]{20}\.supabase\.co$/.test(c.url)) {
        const r = await fetch(c.url + "/rest/v1/rpc/subscriber_statement", {
          method: "POST", headers: { apikey: c.anon_key, Authorization: `Bearer ${c.anon_key}`, "Content-Type": "application/json" },
          body: JSON.stringify({ p_token: t }), signal: AbortSignal.timeout(15000),
        });
        if (!r.ok) return out(null);
        return out(await r.json());
      }
    }
    // everyone else stays on the central cloud, exactly as before
    const { data, error } = await db.rpc("subscriber_statement", { p_token: t });
    return out(error ? null : data);
  } catch {
    return out(null);
  }
});
