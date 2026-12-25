import { useEffect, useRef, useState } from 'react'
import { Me, api } from '../lib/api'
import { ACC_PERMS } from '../lib/types'
import { PHONE_RULE, money, phoneLen } from '../lib/util'
import { ActionCard, Btn, Card, Dialog, Field, PageTop, toast } from './kit'
import { copyText, shareText } from './common'
import { useApp } from './ctx'

const fmtCode = (c: string) => c.match(/.{1,4}/g)?.join('-') ?? c
const CheckRow = ({ label, checked, disabled, onChange }: { label: string; checked: boolean; disabled?: boolean; onChange: (v: boolean) => void }) => (
  <div className="card row" style={{ borderRadius: 18, padding: '10px 14px', cursor: disabled ? 'default' : 'pointer', opacity: disabled ? .6 : 1 }} onClick={() => !disabled && onChange(!checked)}>
    <b className="w1">{label}</b><span className={`box ${checked ? 'on' : ''}`} /></div>)

function PhoneField({ value, onChange }: { value: string; onChange: (v: string) => void }) {
  const bad = value !== '' && value.length !== phoneLen(value)
  return <Field label="رقم هاتف المحاسب" value={value} onChange={v => { const d = v.replace(/\D/g, ''); onChange(d.slice(0, phoneLen(d))) }} inputMode="numeric" dir="ltr" bad={bad} hint={<span>{bad ? PHONE_RULE + '  ' : ''}{value.length}/{phoneLen(value)}</span>} />
}
function PasswordFields({ pw, pw2, setPw, setPw2 }: { pw: string; pw2: string; setPw: (v: string) => void; setPw2: (v: string) => void }) {
  const [show, setShow] = useState(false)
  return <>
    <Field label="كلمة السر" type={show ? 'text' : 'password'} value={pw} onChange={setPw} right={<Btn kind="text" size="sm" onClick={() => setShow(!show)}>{show ? 'إخفاء' : 'إظهار'}</Btn>} />
    <Field label="تأكيد كلمة السر" type={show ? 'text' : 'password'} value={pw2} onChange={setPw2} error={pw2 && pw !== pw2 ? 'كلمتا السر غير متطابقتين' : undefined} /></>
}
const checkPhonePass = (phone: string, pw: string, pw2: string): string | null =>
  phone && phone.length !== phoneLen(phone) ? PHONE_RULE : pw && !phone ? 'اكتب رقم الهاتف، فهو مع كلمة السر طريقة دخول المحاسب' : pw && pw.length < 8 ? 'كلمة السر 8 أحرف أو أكثر' : pw !== pw2 ? 'كلمتا السر غير متطابقتين' : null

export function AccountantsPage({ onBack }: { onBack: () => void }) {
  const { book } = useApp()
  const [view, setView] = useState('list'), [curId, setCurId] = useState('')
  const [links, setLinks] = useState<any[]>([]), [totals, setTotals] = useState<Record<string, number>>({}), [msg, setMsg] = useState('')
  const load = async () => { try { setLinks(await api.accountantLinks()); setTotals(await api.collectedByAccountant()); setMsg('') } catch { setMsg('تعذر التحميل، تحقق من الاتصال') } }
  useEffect(() => { load() }, [])
  const cur = links.find(o => o.accountant_id === curId)
  if (view === 'add') return <AddPage onBack={() => setView('list')} onCreated={id => { setCurId(id); setView('detail'); load() }} />
  if (view === 'detail' && cur) return <DetailPage o={cur} collected={totals[curId] ?? 0} onBack={() => { setView('list'); load() }} reload={load} />
  return (
    <div className="page"><PageTop title="المحاسبون" onBack={onBack} />
      {msg && <div className="err small">{msg}</div>}
      {links.length === 0 && !msg && <div className="sub" style={{ padding: 16 }}>لا يوجد محاسبون بعد. أضف محاسباً ليدخل بالرمز أو برقم هاتفه وكلمة مرور.</div>}
      <div className="scroll">{links.map(o => {
        const id = o.accountant_id, inHand = book.walletRows(Me.owner).filter(r => r.acc === id).reduce((n, r) => n + r.signed, 0)
        return <ActionCard key={id} icon="💼" title={(o.name ?? '') + (o.active === false ? ' (موقوف)' : '')} sub={`المحصَّل: ${money(totals[id] ?? 0)} • في محفظته: ${money(inHand)}`} onClick={() => { setCurId(id); setView('detail') }} />
      })}</div>
      <div className="foot"><Btn kind="round" full onClick={() => setView('add')}>إضافة محاسب</Btn></div></div>)
}

function AddPage({ onBack, onCreated }: { onBack: () => void; onCreated: (id: string) => void }) {
  const { book } = useApp()
  const [name, setName] = useState(''), [phone, setPhone] = useState(''), [pw, setPw] = useState(''), [pw2, setPw2] = useState('')
  const [manager, setManager] = useState(false), [perms, setPerms] = useState<string[]>(['pay']), [boards, setBoards] = useState<string[]>([]), [err, setErr] = useState(''), [busy, setBusy] = useState(false)
  const tog = (l: string[], k: string, v: boolean) => (v ? [...l, k] : l.filter(x => x !== k))
  return (
    <div className="page"><PageTop title="إضافة محاسب" onBack={onBack} />
      <div className="scroll col gap10">
        <Field label="اسم المحاسب" value={name} onChange={v => setName(v.slice(0, 120))} />
        <PhoneField value={phone} onChange={setPhone} />
        <PasswordFields pw={pw} pw2={pw2} setPw={setPw} setPw2={setPw2} />
        <div className="sub small">رقم الهاتف وكلمة السر إجباريان: يدخل بهما المحاسب من شاشة الحسابات المحفوظة، ويبقى رمزه متاحاً للدخول من الواجهة الأولى.</div>
        <h3 style={{ margin: '6px 0 0' }}>صلاحيات المحاسب</h3>
        <CheckRow label="تفعيل كمدير (كل الصلاحيات)" checked={manager} onChange={setManager} />
        {!manager && <>
          {book.boards.length > 0 && <><b className="small">البوردات التي يراها (بلا تحديد = كلها)</b>{book.boards.map(b => <CheckRow key={b.id} label={b.name} checked={boards.includes(b.id)} onChange={v => setBoards(tog(boards, b.id, v))} />)}</>}
          {ACC_PERMS.map(([k, l]) => <CheckRow key={k} label={l} checked={perms.includes(k)} onChange={v => setPerms(tog(perms, k, v))} />)}</>}
        {err && <b className="err">{err}</b>}
      </div>
      <div className="foot"><Btn kind="round" full busy={busy} onClick={async () => {
        const e = !name.trim() ? 'اكتب اسم المحاسب' : !phone ? 'اكتب رقم هاتف المحاسب، فهو إجباري' : !pw ? 'اكتب كلمة سر المحاسب، فهي إجبارية' : checkPhonePass(phone, pw, pw2)
        if (e) return setErr(e)
        setBusy(true); setErr('')
        try { const [id] = await api.createAccountant(name.trim(), phone, pw, manager, manager ? [] : perms, manager ? [] : boards); onCreated(id) } catch { setErr('تعذر إضافة المحاسب، تحقق من الاتصال والبيانات') }
        setBusy(false)
      }}>إضافة محاسب</Btn></div></div>)
}

function DetailPage({ o, collected, onBack, reload }: { o: any; collected: number; onBack: () => void; reload: () => void }) {
  const { book } = useApp()
  const id = o.accountant_id
  const [on, setOn] = useState(o.active !== false), [pm, setPm] = useState<any>(o.perms ?? {}), [phone, setPhone] = useState<string>(o.phone ?? ''), [hasPw, setHasPw] = useState(!!o.has_password)
  const [pw, setPw] = useState(''), [pw2, setPw2] = useState(''), [code, setCode] = useState<string | null>(null), [msg, setMsg] = useState(''), [ask, setAsk] = useState('')
  const manager = !!pm.manager
  const inHand = book.walletRows(Me.owner).filter(r => r.acc === id).reduce((n, r) => n + r.signed, 0)
  useEffect(() => { api.accountantCode(id).then(setCode).catch(() => {}) }, [id])
  const savePerms = async (np: any) => { setPm(np); try { await api.setAccountantPerms(id, np); setMsg('') } catch { setMsg('تعذر حفظ الصلاحية') } }
  const sel: string[] = Array.isArray(pm.boards) ? pm.boards : []
  return (
    <div className="page"><PageTop title={o.name ?? ''} onBack={onBack} />
      <div className="scroll col gap10">
        <div className="sub small">المحصَّل: {money(collected)} • في محفظته: {money(inHand)}</div>
        {msg && <div className="pri small">{msg}</div>}
        <CheckRow label="المحاسب فعّال" checked={on} onChange={async v => { setOn(v); try { await api.setAccountantActive(id, v); setMsg('') } catch { setOn(!v); setMsg('تعذر التحديث') } }} />
        <h3 style={{ margin: '4px 0 0' }}>الدخول</h3>
        <PhoneField value={phone} onChange={setPhone} />
        <Btn kind="out" full onClick={async () => { if (phone && phone.length !== phoneLen(phone)) return setMsg(PHONE_RULE); try { await api.setAccountantPhone(id, phone); setMsg('تم حفظ الرقم'); reload() } catch { setMsg('تعذر حفظ الرقم') } }}>حفظ الرقم</Btn>
        <div className="sub small">{hasPw ? 'كلمة السر مفعّلة: يدخل بالرقم وكلمة السر أو بالرمز. اكتب كلمة جديدة لتغييرها (يخرج من أجهزته).' : 'بلا كلمة سر: يدخل بالرمز فقط. اكتب كلمة سر ليتمكن من الدخول برقم هاتفه.'}</div>
        <PasswordFields pw={pw} pw2={pw2} setPw={setPw} setPw2={setPw2} />
        <Btn kind="out" full onClick={async () => {
          const e = !pw ? 'اكتب كلمة السر' : checkPhonePass(phone, pw, pw2); if (e) return setMsg(e)
          try { await api.setAccountantPhone(id, phone); await api.setAccountantPassword(id, pw); setHasPw(true); setPw(''); setPw2(''); setMsg('تم تعيين كلمة السر'); reload() } catch { setMsg('تعذر تعيين كلمة السر') }
        }}>تعيين كلمة السر</Btn>
        <h3 style={{ margin: '4px 0 0' }}>الصلاحيات</h3>
        <CheckRow label="تفعيل كمدير (كل الصلاحيات)" checked={manager} onChange={v => { const np = { ...pm, manager: v }; if (v) ACC_PERMS.forEach(([k]) => { np[k] = true }); savePerms(np) }} />
        {ACC_PERMS.map(([k, l]) => <CheckRow key={k} label={l} checked={manager || !!pm[k]} disabled={manager} onChange={v => savePerms({ ...pm, [k]: v })} />)}
        {!manager && book.boards.length > 0 && <><b className="small">البوردات التي يراها (بلا تحديد = كلها)</b>
          {book.boards.map(b => <CheckRow key={b.id} label={b.name} checked={sel.includes(b.id)} onChange={v => savePerms({ ...pm, boards: v ? [...sel, b.id] : sel.filter(x => x !== b.id) })} />)}</>}
        <h3 style={{ margin: '4px 0 0' }}>رمز الدخول</h3>
        <b style={{ fontSize: '1.125rem', color: 'var(--secondary)' }} dir="ltr">{code == null ? 'جارٍ التحميل...' : fmtCode(code)}</b>
        {code && <div className="row gap8"><Btn style={{ flex: 1 }} onClick={() => copyText(code)}>نسخ الرمز</Btn>
          <Btn kind="out" style={{ flex: 1 }} onClick={() => shareText(`رمز دخولك كمحاسب في تطبيق مولدة بلس: ${fmtCode(code)}\nافتح التطبيق، اختر «أنا محاسب»، ثم «الرمز»، واكتب الرمز فقط. لا تشاركه مع أحد.`)}>مشاركة</Btn></div>}
        <div className="row gap8"><Btn kind="out" style={{ flex: 1 }} onClick={async () => { try { await api.logoutAccountant(id); setMsg('سُجّل خروجه من كل أجهزته، والرمز كما هو') } catch { setMsg('تعذر تسجيل الخروج') } }}>تسجيل خروج</Btn>
          <Btn kind="out" style={{ flex: 1 }} onClick={() => setAsk('rot')}>تغيير الرمز</Btn></div>
        <Btn kind="out danger" full onClick={() => setAsk('del')}>حذف المحاسب</Btn>
        <div className="sub small">تسجيل الدفعات وكل الصلاحيات تُفرض من الخادم نفسه، لا من واجهة المحاسب فقط. المدير وحده يستطيع الحذف، ولا يستطيع إدارة المحاسبين أو حذف الحساب.</div>
      </div>
      {ask === 'del' && <Dialog title="حذف المحاسب" onClose={() => setAsk('')} actions={<><Btn kind="text danger" onClick={async () => { setAsk(''); try { await api.deleteAccountant(id); onBack() } catch { setMsg('تعذر الحذف') } }}>حذف</Btn><Btn kind="text" onClick={() => setAsk('')}>إلغاء</Btn></>}>سيُحذف المحاسب ويفقد دخوله فوراً. تبقى دفعاته المسجلة كما هي. هل أنت متأكد؟</Dialog>}
      {ask === 'rot' && <Dialog title="تغيير رمز المحاسب" onClose={() => setAsk('')} actions={<>
        <Btn kind="text" onClick={async () => { setAsk(''); try { setCode(await api.rotateAccountantCode(id, true)); setMsg('تم تغيير الرمز وتسجيل خروج الجميع') } catch { setMsg('تعذر تغيير الرمز') } }}>تسجيل خروجهم</Btn>
        <Btn kind="text" onClick={async () => { setAsk(''); try { setCode(await api.rotateAccountantCode(id, false)); setMsg('تم تغيير الرمز وبقي الداخلون كما هم') } catch { setMsg('تعذر تغيير الرمز') } }}>إبقاؤهم</Btn>
        <Btn kind="text" onClick={() => setAsk('')}>إلغاء</Btn></>}>سيتوقف الرمز القديم ويُنشأ رمز جديد. هل تريد تسجيل خروج كل من دخل بالرمز القديم، أم إبقاءهم داخل التطبيق؟</Dialog>}
    </div>)
}

const localTime = (iso: string) => { const d = new Date(iso.replace(' ', 'T').slice(0, 19) + 'Z'); if (isNaN(+d)) return iso.slice(0, 16); const p = (n: number) => String(n).padStart(2, '0'); return `${d.getFullYear()}/${p(d.getMonth() + 1)}/${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}` }

function Group({ title, devs, empty, onHold }: { title: string; devs: any[]; empty: string; onHold: (d: any) => void }) {
  const [open, setOpen] = useState(false), timer = useRef<any>(null)
  const on = devs.filter(d => d.online).length
  return (
    <Card style={{ borderRadius: 18 }} onClick={() => setOpen(!open)}>
      <div className="row"><div className="w1"><b>{title}</b><div className="sub small">{devs.length} جهاز • {on} متصل الآن • {devs.length - on} غير متصل</div></div><span>{open ? '▴' : '▾'}</span></div>
      {open && <div onClick={e => e.stopPropagation()}>
        {devs.length === 0 && <div className="small">{empty}</div>}
        {devs.map((d, i) => (
          <div key={i} className="row gap8" style={{ padding: '6px 0' }} onContextMenu={e => { e.preventDefault(); onHold(d) }}
            onTouchStart={() => { timer.current = setTimeout(() => onHold(d), 600) }} onTouchEnd={() => clearTimeout(timer.current)} onTouchMove={() => clearTimeout(timer.current)}>
            <span style={{ width: 10, height: 10, borderRadius: 5, background: d.online ? '#2E9E5B' : '#9AA0A6' }} />
            <div className="w1"><b style={{ fontSize: '.875rem' }}>{(d.name || 'جهاز') + (d.device === api.deviceId() ? ' (هذا الجهاز)' : '')}</b>
              <div className="sub small">فُتح التطبيق {d.opens} مرة • آخر ظهور {localTime(d.last ?? '')}{d.version ? ` • إصدار ${d.version}` : ''}</div></div>
            <b className="small" style={{ color: d.online ? '#2E9E5B' : undefined }}>{d.online ? 'متصل' : 'غير متصل'}</b></div>))}</div>}
    </Card>)
}

export function SessionsPage({ onBack }: { onBack: () => void }) {
  const [data, setData] = useState<any>(null), [err, setErr] = useState(''), [confirm, setConfirm] = useState<any>(null), [busy, setBusy] = useState(false)
  useEffect(() => {
    let stop = false
    const go = async () => { try { const d = await api.mySessions(); if (!stop) { setData(d); setErr('') } } catch { if (!stop) setErr('تعذر تحميل الجلسات، تحقق من الاتصال') } }
    go(); const t = setInterval(go, 30_000); return () => { stop = true; clearInterval(t) }
  }, [])
  const mine = confirm && confirm.device === api.deviceId()
  return (
    <div className="page"><PageTop title="الجلسات" onBack={onBack} />
      <div className="scroll col gap12">
        {err && <div className="err">{err}</div>}
        {!data && !err && <div className="center row"><span className="spin" /></div>}
        {data && <>
          <div className="sub small">اضغط على الجلسة لفتحها أو طيّها، واضغط مطولاً على جهاز لإلغاء جلسته.</div>
          <Group title="جلساتي (صاحب المولدة)" devs={data.me ?? []} empty="لا توجد أجهزة مسجلة بعد" onHold={setConfirm} />
          <b>جلسات المحاسبين</b>
          {(data.accountants ?? []).length === 0 && <div className="sub small">لا يوجد محاسبون</div>}
          {(data.accountants ?? []).map((a: any, i: number) => <Group key={i} title={(a.name ?? '') + (a.active === false ? ' (موقوف)' : '')} devs={a.devices ?? []} empty="لم يدخل من أي جهاز بعد" onHold={setConfirm} />)}</>}
      </div>
      {confirm && <Dialog title="إلغاء الجلسة" onClose={() => setConfirm(null)} actions={<>
        {!mine && <Btn kind="text danger" busy={busy} onClick={async () => { setBusy(true); try { await api.revokeDevice(confirm.user, confirm.device); setData(await api.mySessions()) } catch { setErr('تعذر إلغاء الجلسة') } setBusy(false); setConfirm(null) }}>إلغاء الجلسة</Btn>}
        <Btn kind="text" onClick={() => setConfirm(null)}>رجوع</Btn></>}>
        {mine ? 'هذا هو جهازك الحالي. للخروج منه استخدم «تسجيل الخروج» من الإعدادات.' : `سيخرج الجهاز «${confirm.name || 'جهاز'}» من الحساب عند اتصاله بالإنترنت، ولا يتأثر أي جهاز آخر.`}</Dialog>}
    </div>)
}
export { toast }
