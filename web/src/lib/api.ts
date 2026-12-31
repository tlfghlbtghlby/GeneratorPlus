import { ACC_PERMS, License, Note, Profile, RemoteSettings } from './types'
import { Frozen } from './frozen'

export const SUPABASE_URL = 'https://xooigohbmeuparymfuaq.supabase.co'
// Public client key (the same one the Android app ships with); it only works under each user's own permissions.
export const SUPABASE_KEY = 'sb_publishable_bcUAo41R137CiZ8dTUF5_Q_obcKNVvC'

export class ApiException extends Error {}
export const isOffline = (e: unknown) => e instanceof ApiException && e.message.startsWith('تعذر الاتصال')

type Listener = () => void
/** Process-wide identity of the signed-in login. */
export const Me = {
  id: '', owner: '', accountant: false,
  perms: new Set<string>(), boardIds: new Set<string>(), names: {} as Record<string, string>,
  can(k: string) { return !(Frozen.on && Frozen.WRITE_KEYS.has(k)) && (!this.accountant || this.perms.has(k)) },
  _l: new Set<Listener>(),
  on(f: Listener) { this._l.add(f); return () => { this._l.delete(f) } },
  emit() { this._l.forEach(f => f()) },
}

const store = {
  get: (k: string) => localStorage.getItem('auth_' + k),
  set: (k: string, v: string) => localStorage.setItem('auth_' + k, v),
  del: (k: string) => localStorage.removeItem('auth_' + k),
  // the device id and the latest time seen survive a sign-out (turning the clock back must not be undone by signing out)
  clear: () => Object.keys(localStorage).filter(k => k.startsWith('auth_') && k !== 'auth_device_id' && k !== 'auth_c_seen').forEach(k => localStorage.removeItem(k)),
}
const parseTime = (s: string) => { const t = Date.parse(s.slice(0, 19) + 'Z'); return isNaN(t) ? 0 : t }
const rest = (p: string) => `${SUPABASE_URL}/rest/v1/${p}`

function errText(t: string) {
  let m = t
  try { const o = JSON.parse(t); m = o.error_description || o.msg || o.message || o.error || '' } catch { /* keep */ }
  const has = (x: string) => m.toLowerCase().includes(x.toLowerCase())
  if (has('Invalid login')) return 'البريد أو كلمة المرور غير صحيحة'
  if (has('already registered') || has('already been registered')) return 'هذا البريد مسجل مسبقاً'
  if (has('Password should') || has('weak')) return 'كلمة المرور ضعيفة، استخدم 8 أحرف أو أكثر'
  if (has('not confirmed')) return 'تفقّد بريدك الإلكتروني (وصندوق الرسائل غير المرغوبة) واضغط على رابط التأكيد الذي وصلك، ثم سجّل الدخول'
  if (has('banned')) return 'هذا الحساب موقوف'
  if (has('rate limit') || has('too many')) return 'محاولات كثيرة، حاول بعد قليل'
  if (has('valid email') || has('invalid format')) return 'البريد الإلكتروني غير صحيح'
  return 'حدث خطأ غير متوقع، حاول مرة أخرى'
}

export interface TgStatus { available: boolean; username: string; linked: boolean }

export class Api {
  token: string | null = null
  userId: string | null = null
  dataOwner: string | null = null
  email = ''
  /** Server time minus device time, in ms (learned from replies when the browser exposes the Date header). */
  clockOffset = 0

  private sync() { Me.id = this.userId ?? ''; Me.accountant = this.dataOwner != null; Me.owner = this.dataOwner ?? this.userId ?? ''; Me.emit() }
  setUser(id: string | null) { this.userId = id; this.sync() }
  setOwner(o: string | null) { this.dataOwner = o; this.sync() }

  private async raw(method: string, url: string, body?: string | null, auth = true, prefer?: string): Promise<[number, string]> {
    const h: Record<string, string> = { apikey: SUPABASE_KEY, Authorization: 'Bearer ' + (auth ? this.token ?? SUPABASE_KEY : SUPABASE_KEY) }
    if (body != null || (method !== 'GET' && method !== 'DELETE')) h['Content-Type'] = 'application/json'
    if (prefer) h['Prefer'] = prefer
    try {
      const r = await fetch(url, { method, headers: h, body: body ?? (method === 'GET' || method === 'DELETE' ? undefined : '') })
      const d = r.headers.get('Date')
      if (d) { const t = Date.parse(d); if (!isNaN(t)) this.clockOffset = t - Date.now() }
      return [r.status, await r.text()]
    } catch { throw new ApiException('تعذر الاتصال بالإنترنت') }
  }
  private async call(method: string, url: string, body?: string | null, auth = true, prefer?: string): Promise<string> {
    let [code, text] = await this.raw(method, url, body, auth, prefer)
    if (code === 401 && auth && store.get('refresh') && (await this.refreshState()) === 1) [code, text] = await this.raw(method, url, body, auth, prefer)
    if (code < 200 || code > 299) throw new ApiException(errText(text))
    return text
  }
  /** 1 = refreshed, 0 = server refused the saved login, -1 = could not reach the server (login is kept). */
  private async refreshState(): Promise<number> {
    const rt = store.get('refresh'); if (!rt) return 0
    try {
      const [code, t] = await this.raw('POST', `${SUPABASE_URL}/auth/v1/token?grant_type=refresh_token`, JSON.stringify({ refresh_token: rt }), false)
      if (code >= 200 && code < 300) { this.save(JSON.parse(t)); return 1 }
      if (code >= 400 && code < 500 && code !== 408 && code !== 429) return 0
      return -1
    } catch { return -1 }
  }
  private save(o: any) {
    this.token = o.access_token; this.setUser(o.user.id); this.email = o.user.email ?? this.email
    store.set('refresh', o.refresh_token); store.set('uid', this.userId!); store.set('uemail', this.email)
  }
  async restore(): Promise<boolean> {
    if (!store.get('refresh')) return false
    const s = await this.refreshState()
    if (s === 1) return true
    if (s === 0) return false
    const id = store.get('uid'); if (!id) return false
    this.setUser(id); this.email = store.get('uemail') ?? ''; return true
  }
  /** The time used to judge the subscription: server time when known, and never earlier than the latest time this browser has seen. */
  now(): number { return Math.max(Date.now() + this.clockOffset, Number(store.get('c_seen')) || 0) }
  /** Remembers the latest time seen, so a clock that was turned back is still judged by the later time. */
  noteTime() { const n = this.now(); if (n > (Number(store.get('c_seen')) || 0)) store.set('c_seen', String(n)) }
  cacheLicense(l: License) { const n = this.now(); store.set('c_lic', JSON.stringify(l)); store.set('c_seen', String(n)); store.set('c_lic_at', String(n)) }
  cachedLicense(): License | null { try { return JSON.parse(store.get('c_lic') ?? 'null') } catch { return null } }
  /** A saved licence is honoured offline for 30 days after it was last confirmed online; after that the app is browse-only until it connects. */
  cachedLicenseChecked(): License | null {
    const l = this.cachedLicense(); if (!l) return null
    const at = Number(store.get('c_lic_at')) || 0
    return at > 0 && this.now() - at > 30 * 86_400_000 ? { ...l, active: false } : l
  }
  cacheProfile(p: Profile | null) { store.set('c_prof', JSON.stringify(p)) }
  cachedProfile(): Profile | null { try { return JSON.parse(store.get('c_prof') ?? 'null') } catch { return null } }

  async login(who: string, password: string) {
    if (!who.includes('@')) {
      const [code, t] = await this.raw('POST', `${SUPABASE_URL}/functions/v1/login-by-phone`, JSON.stringify({ phone: who.trim(), password }), false)
      if (code < 200 || code > 299) throw new ApiException('الرقم أو كلمة المرور غير صحيحة')
      this.save(JSON.parse(t)); return
    }
    const r = await this.call('POST', `${SUPABASE_URL}/auth/v1/token?grant_type=password`, JSON.stringify({ email: who.trim(), password }), false)
    this.save(JSON.parse(r))
  }
  async signUp(email: string, password: string, p: Profile): Promise<boolean> {
    const data = { owner_name: p.ownerName, phone: p.phone, generator_name: p.generatorName, governorate: p.governorate, area: p.area }
    const r = await this.call('POST', `${SUPABASE_URL}/auth/v1/signup`, JSON.stringify({ email: email.trim(), password, data }), false)
    const o = JSON.parse(r)
    if (o.access_token) { this.save(o); return true }
    return false
  }
  async changePassword(current: string, np: string) {
    if (!this.email) throw new ApiException('أعد تسجيل الدخول ثم حاول مرة أخرى')
    try { await this.login(this.email, current) } catch { throw new ApiException('كلمة المرور الحالية غير صحيحة') }
    await this.call('PUT', `${SUPABASE_URL}/auth/v1/user`, JSON.stringify({ password: np }))
  }
  async signOutOthers() { await this.call('POST', `${SUPABASE_URL}/auth/v1/logout?scope=others`, '{}') }

  // ----- sync helpers -----
  async pull(table: string, since: string | null, offset: number, limit: number): Promise<any[]> {
    const f = since == null ? '' : '&updated_at=gte.' + encodeURIComponent(since)
    return JSON.parse(await this.call('GET', rest(`${table}?select=*${f}&order=updated_at.asc,id.asc&limit=${limit}&offset=${offset}`)))
  }
  /** One page of the ids that exist for this owner (deleted ones included), used to skip uploading what the cloud already has. */
  async listIds(table: string, offset: number, limit = 1000): Promise<string[]> {
    return (JSON.parse(await this.call('GET', rest(`${table}?select=id&order=id.asc&limit=${limit}&offset=${offset}`)) || '[]') as any[]).map(x => x.id as string)
  }
  async insertRow(table: string, row: object) { await this.call('POST', rest(table), JSON.stringify(row), true, 'resolution=ignore-duplicates,return=minimal') }
  /** Sends many rows in one request. A row that already exists in the cloud (same id, e.g. a backup imported again) is updated instead of being skipped, so it counts as done at once. Returns the ids the cloud took. */
  async insertRows(table: string, rows: object[], merge = true): Promise<Set<string>> {
    const r = await this.call('POST', rest(table), JSON.stringify(rows), true, (merge ? 'resolution=merge-duplicates' : 'resolution=ignore-duplicates') + ',return=representation')
    return new Set((JSON.parse(r.trim() || '[]') as any[]).map(x => x.id as string))
  }
  /** Marks every live row of the signed-in owner in one table as deleted, in a single request. */
  async softDeleteAll(table: string, deletedIso: string) {
    await this.call('PATCH', rest(`${table}?owner_id=eq.${this.userId}&deleted_at=is.null`), JSON.stringify({ deleted_at: deletedIso, edited_at: deletedIso }), true, 'return=minimal')
  }
  /** Marks the given rows as deleted in a few requests (80 ids each) instead of one request per row. */
  async softDeleteIds(table: string, ids: string[], deletedIso: string) {
    for (let i = 0; i < ids.length; i += 80)
      await this.call('PATCH', rest(`${table}?owner_id=eq.${this.userId}&id=in.(${ids.slice(i, i + 80).join(',')})`), JSON.stringify({ deleted_at: deletedIso, edited_at: deletedIso }), true, 'return=minimal')
  }
  /** Erases rows for good on the server (only the owner may). Throws if the server refuses. */
  async deleteRows(table: string, col: string, ids: string[]) {
    for (let i = 0; i < ids.length; i += 80) {
      const part = ids.slice(i, i + 80).join(',')
      await this.call('DELETE', rest(`${table}?owner_id=eq.${this.userId}&${col}=in.(${part})`), null, true, 'return=minimal')
    }
  }
  async patchRow(table: string, id: string, fields: object) { await this.call('PATCH', rest(`${table}?id=eq.${id}`), JSON.stringify(fields), true, 'return=minimal') }
  async patchRowIfNewer(table: string, id: string, fields: object, editedIso: string): Promise<boolean> {
    const r = await this.call('PATCH', rest(`${table}?id=eq.${id}&or=(edited_at.is.null,edited_at.lte.${editedIso})`), JSON.stringify(fields), true, 'return=representation')
    return JSON.parse(r.trim() || '[]').length > 0
  }
  parseServerTime = parseTime
  async purgedSince(since: string | null, offset: number): Promise<any[]> {
    const f = since == null ? '' : '&purged_at=gte.' + encodeURIComponent(since)
    return JSON.parse(await this.call('GET', rest(`purge_log?select=tbl,row_id,purged_at${f}&order=purged_at.asc,row_id.asc&limit=1000&offset=${offset}`)))
  }

  // ----- accountants -----
  async myAccountantInfo(): Promise<any | null> {
    const t = (await this.call('POST', rest('rpc/my_accountant_info'), '{}')).trim()
    const o = !t || t === 'null' ? null : JSON.parse(t)
    if (o?.perms) this.applyPerms(o.perms)
    return o
  }
  applyPerms(p: any) {
    Me.perms = p.manager ? new Set([...ACC_PERMS.map(x => x[0]), 'manager']) : new Set(ACC_PERMS.map(x => x[0]).filter(k => p[k] === true))
    Me.boardIds = new Set(Array.isArray(p.boards) ? p.boards : [])
    store.set('acc_perms', JSON.stringify(p)); Me.emit()
  }
  loadSavedPerms() { try { const s = store.get('acc_perms'); if (s) this.applyPerms(JSON.parse(s)) } catch { /* ignore */ } }
  async deleteAccountant(id: string) { await this.call('POST', rest('rpc/delete_accountant'), JSON.stringify({ p_acc: id })) }
  async setAccountantPerms(id: string, perms: object) { await this.call('PATCH', rest(`accountant_links?accountant_id=eq.${id}`), JSON.stringify({ perms }), true, 'return=minimal') }
  async accountantLogin(code: string) { return this.accLoginBody({ code }, 'رمز المحاسب غير صحيح أو منتهي أو مستعمل') }
  async accountantLoginPhone(phone: string, password: string) { return this.accLoginBody({ phone, password }, 'رقم الهاتف أو كلمة المرور غير صحيحة') }
  private async accLoginBody(body: object, wrong: string): Promise<string> {
    const [st, t] = await this.raw('POST', `${SUPABASE_URL}/functions/v1/accountant-login`, JSON.stringify(body), false)
    if (st === 429) throw new ApiException('محاولات خاطئة كثيرة، حاول بعد 15 دقيقة')
    if (st === 400) throw new ApiException(wrong)
    if (st < 200 || st > 299) throw new ApiException('تعذر الدخول الآن، حاول مرة أخرى')
    const o = JSON.parse(t); this.save(o.session); return o.owner_id
  }
  private async accAdmin(body: object) { return JSON.parse(await this.call('POST', `${SUPABASE_URL}/functions/v1/accountant-admin`, JSON.stringify(body))) }
  async createAccountant(name: string, phone = '', password = '', manager = false, perms: string[] = [], boards: string[] = []): Promise<[string, string]> {
    const pj: Record<string, boolean> = {}; perms.forEach(k => { pj[k] = true })
    const o = await this.accAdmin({ action: 'create', name, phone, password, manager, perms: pj, boards })
    return [o.id, o.code]
  }
  async setAccountantPassword(id: string, password: string) { await this.accAdmin({ action: 'set_password', acc: id, password }) }
  async setAccountantPhone(id: string, phone: string) { await this.accAdmin({ action: 'set_phone', acc: id, phone }) }
  async accountantCode(id: string): Promise<string> { return (await this.accAdmin({ action: 'ensure_code', acc: id })).code }
  async rotateAccountantCode(id: string, logoutAll: boolean): Promise<string> { return (await this.accAdmin({ action: 'rotate', acc: id, logout_all: logoutAll })).code }
  async logoutAccountant(id: string) { await this.accAdmin({ action: 'logout', acc: id }) }
  async mySessions(): Promise<any> { return JSON.parse(await this.call('POST', rest('rpc/my_sessions'), '{}')) }
  deviceId(): string {
    let d = store.get('device_id'); if (!d) { d = crypto.randomUUID(); store.set('device_id', d) }
    return d
  }
  async pingDevice(launch: boolean): Promise<boolean> {
    const ua = navigator.userAgent
    const name = /iPhone/.test(ua) ? 'آيفون (ويب)' : /iPad/.test(ua) ? 'آيباد (ويب)' : /Android/.test(ua) ? 'أندرويد (ويب)' : 'متصفح (ويب)'
    return (await this.call('POST', rest('rpc/ping_device'), JSON.stringify({ p_device: this.deviceId(), p_name: name, p_version: 'web 1.0', p_launch: launch }))).trim() === 'true'
  }
  async revokeDevice(user: string, device: string) { await this.call('POST', rest('rpc/revoke_device'), JSON.stringify({ p_user: user, p_device: device })) }
  async accountantLinks(): Promise<any[]> { return JSON.parse(await this.call('GET', rest('accountant_links?select=*&order=created_at.desc'))) }
  async setAccountantActive(id: string, active: boolean) { await this.call('PATCH', rest(`accountant_links?accountant_id=eq.${id}`), JSON.stringify({ active }), true, 'return=minimal') }
  async collectedByAccountant(): Promise<Record<string, number>> {
    const m: Record<string, number> = {}; let off = 0
    for (;;) {
      const a = JSON.parse(await this.call('GET', rest(`payments?select=created_by,amount&note=not.like.%E2%8A%98*&deleted_at=is.null&order=created_at.asc&limit=1000&offset=${off}`)))
      a.forEach((o: any) => { const k = o.created_by ?? ''; m[k] = (m[k] ?? 0) + Math.trunc(Number(o.amount) || 0) })
      if (a.length < 1000) break
      off += 1000
    }
    return m
  }
  async deleteMyAccount() { await this.call('POST', rest('rpc/delete_my_account'), '{}') }

  async notes(): Promise<Note[]> {
    const a = JSON.parse(await this.call('GET', rest('notifications?select=id,title,body,link,created_at&order=created_at.desc&limit=40')))
    const r = JSON.parse(await this.call('GET', rest('notification_reads?select=notification_id&limit=500')))
    const seen = new Set<string>(r.map((x: any) => x.notification_id))
    return a.map((o: any) => ({ id: o.id, title: o.title, body: o.body, link: o.link ?? '', at: parseTime(o.created_at), read: seen.has(o.id) }))
  }
  async markRead(id: string) {
    try { await this.call('POST', rest('notification_reads?on_conflict=owner_id,notification_id'), JSON.stringify({ notification_id: id })) } catch { /* ignore */ }
  }
  logout() {
    const t = this.token
    this.token = null; this.setUser(null); this.email = ''; this.dataOwner = null; store.clear()
    // The next person on this browser starts with no permissions, no board list and no names from the previous login.
    Me.perms = new Set(); Me.boardIds = new Set(); Me.names = {}; Me.emit()
    // End this session on the server too, so a copied login can no longer be used (best effort, never blocks or fails the sign-out).
    if (t) fetch(`${SUPABASE_URL}/auth/v1/logout?scope=local`, { method: 'POST', headers: { apikey: SUPABASE_KEY, Authorization: 'Bearer ' + t, 'Content-Type': 'application/json' }, body: '{}' }).catch(() => {})
  }

  async tgStatus(): Promise<TgStatus> {
    const r = JSON.parse(await this.call('POST', `${SUPABASE_URL}/functions/v1/tg-link`, JSON.stringify({ action: 'status' })))
    return { available: !!r.available, username: r.username ?? '', linked: !!r.linked }
  }
  async tgLinkUrl(): Promise<string> { return JSON.parse(await this.call('POST', `${SUPABASE_URL}/functions/v1/tg-link`, JSON.stringify({ action: 'code' }))).link }
  async tgUnlink() { await this.call('POST', `${SUPABASE_URL}/functions/v1/tg-link`, JSON.stringify({ action: 'unlink' })) }
  async myRetention(): Promise<{ months: number; pending: number }> {
    const r = JSON.parse(await this.call('POST', rest('rpc/my_retention'), '{}'))
    return { months: r.months ?? 6, pending: r.pending ?? 0 }
  }
  async requestRetention(months: number) { await this.call('POST', rest('rpc/request_retention'), JSON.stringify({ p_months: months })) }

  async myProfile(): Promise<Profile | null> {
    const a = JSON.parse(await this.call('GET', rest('profiles?select=owner_name,phone,generator_name,governorate,area')))
    if (!a.length) return null
    const o = a[0]
    return { ownerName: o.owner_name ?? '', phone: o.phone ?? '', generatorName: o.generator_name ?? '', governorate: o.governorate ?? '', area: o.area ?? '' }
  }
  async setGeneratorName(name: string) {
    if (!this.userId) return
    await this.call('PATCH', rest(`profiles?owner_id=eq.${this.userId}`), JSON.stringify({ generator_name: name }), true, 'return=minimal')
  }
  async myLicense(): Promise<License | null> {
    const a = JSON.parse(await this.call('GET', rest('licenses?select=plan,starts_at,expires_at,active')))
    if (!a.length) return null
    const o = a[0]
    return { plan: o.plan, startsAt: parseTime(o.starts_at), expiresAt: parseTime(o.expires_at), active: !!o.active }
  }
  async settings(): Promise<RemoteSettings> {
    const a = JSON.parse(await this.call('GET', rest('app_config?select=key,value'), null, false))
    const m: Record<string, any> = {}; a.forEach((o: any) => { m[o.key] = o.value })
    const s = (k: string) => (typeof m[k] === 'string' ? m[k].trim() : '')
    return { whatsappNumber: s('contact_whatsapp'), whatsappLink: s('link_whatsapp'), telegramLink: s('link_telegram'), supportLink: s('link_support'),
      websiteLink: s('link_website'), notice: s('notice'), maintenance: m['maintenance'] === true }
  }
}
export const api = new Api()
