import { SavedScreen } from './ui/saved'
import { rememberOwner, setAccountants, rememberAccountant, savedAll } from './lib/saved'
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Me, api, isOffline } from './lib/api'
import { Book } from './lib/book'
import { openDb, purgeOld, put, useData } from './lib/db'
import { OldPay } from './lib/oldpay'
import { lp } from './lib/prefs'
import { SyncEngine } from './lib/sync'
import { applyAppearance } from './lib/theme'
import { License, Profile, RemoteSettings, SubTypeE, licValid } from './lib/types'
import { currentMonth, uuid } from './lib/util'
import { AppCtx, Ctx } from './ui/ctx'
import { ConfirmHost, ToastHost } from './ui/kit'
import { AuthScreen, LockedScreen, NoticeScreen } from './ui/auth'
import { SubscribersTab } from './ui/subscribers'
import { StatsTab, opsAlerts } from './ui/stats'
import { FinanceTab } from './ui/finance'
import { SettingsTab } from './ui/settings'
import { Frozen } from './lib/frozen'
import { whatsappUrl } from './ui/settings'

type Screen = { k: 'loading' } | { k: 'saved' } | { k: 'auth'; msg: string } | { k: 'maint' } | { k: 'locked'; settings: RemoteSettings } | { k: 'home'; profile: Profile | null; license: License; settings: RemoteSettings; acc: string | null }
const EMPTY: RemoteSettings = { whatsappNumber: '', whatsappLink: '', telegramLink: '', supportLink: '', websiteLink: '', notice: '', maintenance: false }

if (!localStorage.getItem('gp_installed')) localStorage.setItem('gp_installed', String(Date.now()))
applyAppearance()
try { navigator.storage?.persist?.() } catch { /* ignore */ }

export default function App() {
  const [scr, setScr] = useState<Screen>({ k: 'loading' })
  const [, theme] = useState(0)
  const restoreTheme = () => { applyAppearance(); theme(x => x + 1) }
  useEffect(() => { const m = window.matchMedia?.('(prefers-color-scheme: dark)'); m?.addEventListener?.('change', applyAppearance); return () => m?.removeEventListener?.('change', applyAppearance) }, [])

  const enter = useCallback(async () => {
    setScr({ k: 'loading' })
    let settings = EMPTY
    try { settings = await api.settings() } catch { /* offline */ }
    if (settings.maintenance) { setScr({ k: 'maint' }); return }
    let license: License | null = null
    try { license = await api.myLicense(); if (license) api.cacheLicense(license) }
    catch { license = api.cachedLicenseChecked() }
    if (!license) {
      let online = true
      try { await api.myLicense() } catch (e) { online = !isOffline(e) }
      if (online) { api.logout(); setScr({ k: 'auth', msg: 'هذا الحساب غير مخصص لهذا التطبيق' }); return }
      setScr({ k: 'auth', msg: '' }); return
    }
    Frozen.on = !licValid(license, api.now())   // انتهى الاشتراك: يبقى الحساب للتصفح فقط
    let profile: Profile | null = null
    try { profile = await api.myProfile(); api.cacheProfile(profile) } catch { profile = api.cachedProfile() }
    api.loadSavedPerms()
    setScr({ k: 'home', profile, license, settings, acc: api.dataOwner })
  }, [])

  useEffect(() => {
    (async () => {
      if (await api.restore()) {
        const o = localStorage.getItem('gp_acc_' + api.userId); if (o) api.setOwner(o)
        enter()
      } else setScr(savedAll().length ? { k: 'saved' } : { k: 'auth', msg: '' })
    })()
  }, [enter])

  const logout = useCallback(() => { api.logout(); setScr(savedAll().length ? { k: 'saved' } : { k: 'auth', msg: '' }) }, [])

  let body
  if (scr.k === 'loading') body = <div className="loading"><img src="/icon-512.png" width={88} height={88} style={{ borderRadius: 20 }} alt="" /></div>
  else if (scr.k === 'saved') body = <SavedScreen onDone={() => enter()} onOther={() => setScr({ k: 'auth', msg: '' })} />
  else if (scr.k === 'auth') body = <AuthScreen initialMessage={scr.msg} onDone={() => enter()} onBack={savedAll().length ? () => setScr({ k: 'saved' }) : undefined} />
  else if (scr.k === 'maint') body = <NoticeScreen title="التطبيق في صيانة مؤقتة" body="نعمل على تحسين الخدمة، يرجى المحاولة بعد قليل." onRetry={enter} />
  else if (scr.k === 'locked') body = <LockedScreen settings={scr.settings} onRetry={enter} onLogout={logout} />
  else body = <Home key={scr.acc ?? 'owner'} profile={scr.profile} license={scr.license} settings={scr.settings} onRefresh={enter} onLogout={logout} onRoleChange={o => { if (o) localStorage.setItem('gp_acc_' + api.userId, o); else localStorage.removeItem('gp_acc_' + api.userId); api.setOwner(o); setScr({ ...scr, acc: o }) }} onTheme={restoreTheme} />
  return <div className="app"><div className="body">{body}</div><ToastHost /><ConfirmHost /></div>
}

function Home({ profile, license: license0, settings, onRefresh, onLogout, onRoleChange, onTheme }: { profile: Profile | null; license: License; settings: RemoteSettings; onRefresh: () => void; onLogout: () => void; onRoleChange: (o: string | null) => void; onTheme: () => void }) {
  const limited = api.dataOwner != null
  const [license, setLicense] = useState(license0)
  useEffect(() => { if (api.userId) lp.bindUser(api.userId) }, [])
  const d = useMemo(() => openDb(api.userId!, limited), [limited])
  const data = useData(d)
  const sync = useMemo(() => new SyncEngine(limited), [limited])
  const [month, setMonth] = useState(currentMonth())
  const [tab, setTab] = useState(0)
  const [, rerender] = useState(0)
  const [ready, setReady] = useState(false)
  useEffect(() => Me.on(() => rerender(x => x + 1)), [])
  const dirtyRef = useRef(0); dirtyRef.current = data?.dirty ?? 0

  // Find out first whether this login works for an owner as an accountant, then sync.
  useEffect(() => {
    let stop = false, timer: any
    ;(async () => {
      try {
        const info = await api.myAccountantInfo()
        try {
          if (info) { if (info.name) Me.names = { ...Me.names, [Me.id]: info.name } }
          else { const a = await api.accountantLinks(); Me.names = { ...Me.names, ...Object.fromEntries(a.map((o: any) => [o.accountant_id, o.name ?? ''])) } }
        } catch { /* ignore */ }
        const o = info && info.active !== false ? info.owner_id : null
        if (o !== api.dataOwner) { onRoleChange(o); return }
      } catch { /* offline: keep the last role */ }
      if (stop) return
      if (!limited) { try { const r = await api.myRetention(); OldPay.setMonths(r.months) } catch { /* ignore */ } }
      await sync.run(); setReady(true)
      if (!limited && sync.state.lastOk > 0 && (await d.sub_types.toArray()).filter(t => t.deletedAt == null).length === 0) {
        const now = Date.now()
        for (const n of ['عادي', 'ذهبي', 'تجاري']) await put('sub_types', { id: uuid(), name: n, ampPrice: 0, updatedAt: now, deletedAt: null, dirty: true, pushed: false, attempts: 0 } as SubTypeE)
      }
      const loop = () => { timer = setTimeout(() => { if (lp.autoSync()) sync.run(); loop() }, sync.state.error || sync.state.lastOk === 0 ? 15_000 : 300_000) }; loop()
    })()
    const online = () => { if (lp.autoSync()) sync.run() }
    window.addEventListener('online', online)
    purgeOld().catch(() => {})
    return () => { stop = true; clearTimeout(timer); window.removeEventListener('online', online) }
  }, []) // eslint-disable-line
  useEffect(() => { if ((data?.dirty ?? 0) > 0 && lp.autoSync()) { const t = setTimeout(() => sync.run(), 800); return () => clearTimeout(t) } }, [data?.dirty]) // eslint-disable-line
  useEffect(() => {
    let first = true, stop = false
    let tick = 0
    const ping = async () => {
      try { if (await api.pingDevice(first)) { onLogout(); return } } catch { /* ignore */ } first = false
      const tk = ++tick
      // An accountant's permissions are re-read as well: a narrowed grant, a stop or a removal by the owner takes effect on a running app.
      if (limited && tk % 5 === 0) {
        try { const i = await api.myAccountantInfo(); if (!i || i.active === false) { onLogout(); return } } catch { /* offline */ }
      }
      // The subscription is re-read every few minutes: an expiry, a stop by the service owner or a renewal takes effect without restarting the app.
      if (tk % 5 === 0) {
        try { const l = await api.myLicense(); if (l) { api.cacheLicense(l); Frozen.on = !licValid(l, api.now()); setLicense(l); rerender(x => x + 1) } }
        catch { const c = api.cachedLicenseChecked(); if (c && !licValid(c, api.now())) { Frozen.on = true; rerender(x => x + 1) } }
      } else api.noteTime()
    }
    ping(); const t = setInterval(() => { if (!stop) ping() }, 60_000)
    return () => { stop = true; clearInterval(t) }
  }, []) // eslint-disable-line

  const [prefsVer, setPrefsVer] = useState(0)
  useEffect(() => { const f = () => setPrefsVer(v => v + 1); window.addEventListener('gp-prefs', f); return () => window.removeEventListener('gp-prefs', f) }, [])
  const visibleSubs = useMemo(() => (data && Me.accountant && Me.boardIds.size ? data.subs.filter(s => Me.boardIds.has(s.boardId)) : data?.subs ?? []), [data, Me.boardIds.size]) // eslint-disable-line
  // A board-restricted accountant sees the payments and debts of the allowed subscribers only (the server enforces the same rule).
  const scope = useMemo(() => (Me.accountant && Me.boardIds.size ? new Set(visibleSubs.map(x => x.id)) : null), [visibleSubs, Me.boardIds.size]) // eslint-disable-line
  const scopedPays = useMemo(() => (data ? (scope ? data.pays.filter(x => scope.has(x.subscriberId)) : data.pays) : []), [data, scope])
  const scopedManual = useMemo(() => (data ? (scope ? data.manual.filter(x => scope.has(x.subscriberId)) : data.manual) : []), [data, scope])
  const book = useMemo(() => data ? new Book(data.types, visibleSubs, scopedPays, month, data.res, data.wallet, data.prices, scopedManual, data.boards, data.fuses, data.removedAmps, lp.creditNet()) : null, [data, visibleSubs, month, prefsVer, scopedPays, scopedManual])
  useEffect(() => {
    const uid = api.userId; if (!uid || !ready) return
    ;(async () => {
      try {
        if (!api.dataOwner) {
          rememberOwner(uid, profile, api.email)
          const arr = await api.accountantLinks()
          setAccountants(uid, arr.filter((o: any) => o.active !== false).map((o: any) => ({ id: o.accountant_id, name: o.name ?? '', phone: o.phone ?? '' })))
        } else {
          const info = await api.myAccountantInfo()
          rememberAccountant(api.dataOwner, profile, uid, info?.name ?? '')
        }
      } catch { /* offline */ }
    })()
  }, [ready, profile])
  const tabs: [string, string, number][] = [['👥', 'قائمة المشتركين', 0]]
  if (!limited || Me.can('stats')) tabs.push(['📊', 'الإحصائيات', 1])
  if (!limited || Me.can('resources')) tabs.push(['🛠', 'الموارد', 2])
  tabs.push(['⚙️', 'الإعدادات', 3])
  const cur = tabs.some(t => t[2] === tab) ? tab : 0
  const prevTab = useRef(cur)
  const dir = cur >= prevTab.current ? 1 : -1
  useEffect(() => { prevTab.current = cur }, [cur])
  if (!data || !book) return <div className="loading"><img src="/icon-512.png" width={88} height={88} style={{ borderRadius: 20 }} alt="" /></div>
  const alerts = limited ? [] : opsAlerts(data.ops)
  const ctx: AppCtx = { data, book, month, setMonth, limited, sync, profile, license, settings, onRefresh, onLogout, rerender: () => rerender(x => x + 1) }
  return (
    <Ctx.Provider value={ctx}>
      <div className="col" style={{ flex: 1, minHeight: 0 }}>
        <LicenseBanner license={license} settings={settings} />
        <div className="col" style={{ flex: 1, minHeight: 0, position: 'relative' }}>
          <div key={cur} className="col tabin" style={{ flex: 1, minHeight: 0, ['--d' as any]: dir }}>
          {cur === 0 && <SubscribersTab readOnly={Frozen.on || (limited && !Me.can('pay'))} canAdd={!Frozen.on && (!limited || Me.can('boardsmgr'))} />}
          {cur === 1 && <StatsTab alerts={alerts} />}
          {cur === 2 && <FinanceTab />}
          {cur === 3 && <SettingsTab onToggleTheme={onTheme} />}
          </div>
        </div>
        <nav className="nav">{tabs.map(([i, l, k]) => <button key={k} className={cur === k ? 'on' : ''} onClick={() => setTab(k)}><span className="i">{i}</span>{l}</button>)}</nav>
      </div>
    </Ctx.Provider>
  )
}

/** شريط التنبيه: قبل 10 أيام من الانتهاء، ثم بعد الانتهاء (تصفح فقط) مع زر واتساب للتجديد. */
function LicenseBanner({ license, settings }: { license: License; settings: RemoteSettings }) {
  const now = api.now()
  const left = license.expiresAt <= now ? 0 : Math.ceil((license.expiresAt - now) / 86400000)
  if (!Frozen.on && left > 10) return null
  const wa = whatsappUrl(settings)
  return <div className="row gap8" style={{ alignItems: 'center', padding: '6px 12px', background: Frozen.on ? 'var(--errc, #fdecea)' : 'var(--warnc, #fff4d6)', color: Frozen.on ? '#8a1c10' : '#6b4e00', fontSize: 13, fontWeight: 700, flex: 'none' }}>
    <span style={{ flex: 1 }}>{Frozen.on ? 'انتهى اشتراكك. التطبيق للتصفح فقط، تواصل معنا للتجديد.' : `يتبقى ${left} يوم على انتهاء الاشتراك. تواصل معنا للتسديد.`}</span>
    {wa && <a className="btn" href={wa} target="_blank" rel="noreferrer" style={{ padding: '2px 12px', fontSize: 12 }}>واتساب</a>}
  </div>
}
