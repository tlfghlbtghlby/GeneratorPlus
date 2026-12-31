import { useEffect, useState } from 'react'
import { Me, api } from '../lib/api'
import { put, softDelete, wipeAll, wipeLocalAccount } from '../lib/db'
import { removeGen } from '../lib/saved'
import { ActLog, DEFAULT_PAY_TEMPLATE, DEFAULT_TEMPLATE, lp } from '../lib/prefs'
import { FONT_FAMILIES, applyAppearance } from '../lib/theme'
import { receiptText, renderReceipt, STATEMENT_URL, printText } from '../lib/receipt'
import { daysLeft, PaymentE, RemoteSettings, WAIVE_MARK } from '../lib/types'
import { currentMonth, sameName, uuid, ymd } from '../lib/util'
import { ActionCard, Btn, Card, Check, Dialog, Field, PageTop, SGroup, SRow, Sheet, Switch, guard, toast } from './kit'
import { openLink } from './common'
import { AccountantsPage, RestorePage, SessionsPage } from './admin'
import { BoardsPage } from './boards'
import { PlansPage } from './plans'
import { RecycleDialog } from './finance'
import { WalletSection } from './wallet'
import { useApp } from './ctx'
import { Frozen } from '../lib/frozen'

export function whatsappUrl(s: RemoteSettings) {
  const d = s.whatsappNumber.replace(/\D/g, '')
  return d.length >= 6 ? 'https://wa.me/' + d : s.whatsappLink
}
export function ContactButtons({ s }: { s: RemoteSettings }) {
  const wa = whatsappUrl(s)
  return (
    <div className="col gap10">
      {wa && <Btn full onClick={() => openLink(wa)} style={{ borderRadius: 14 }}>تواصل عبر واتساب</Btn>}
      {s.telegramLink && <Btn kind="out" full onClick={() => openLink(s.telegramLink)} style={{ borderRadius: 14 }}>قناتنا على تليجرام</Btn>}
      {s.supportLink && <Btn kind="out" full onClick={() => openLink(s.supportLink)} style={{ borderRadius: 14 }}>الدعم الفني</Btn>}
      {s.websiteLink && <Btn kind="text" full onClick={() => openLink(s.websiteLink)}>موقعنا</Btn>}
    </div>)
}

export function ChangePasswordDialog({ onClose }: { onClose: () => void }) {
  const [cur, setCur] = useState(''), [nw, setNw] = useState(''), [again, setAgain] = useState('')
  const [busy, setBusy] = useState(false), [err, setErr] = useState(''), [changed, setChanged] = useState(false), [done, setDone] = useState('')
  if (done) return <Dialog title="تم" onClose={onClose} actions={<Btn kind="text" onClick={onClose}>حسناً</Btn>}>{done}</Dialog>
  if (changed) return (
    <Dialog title="تم تغيير كلمة المرور" actions={<>
      <Btn kind="text" busy={busy} onClick={async () => { setBusy(true); try { await api.signOutOthers(); setDone('تم تسجيل الخروج من باقي الأجهزة.') } catch { setDone('تعذر تسجيل الخروج من باقي الأجهزة، حاول لاحقاً.') } setBusy(false) }}>نعم، سجّل خروج الباقي</Btn>
      <Btn kind="text" onClick={onClose}>لا، أبقِ الباقي</Btn></>}>هل تريد تسجيل الخروج من باقي الجلسات والهواتف المسجّل بها هذا الحساب؟</Dialog>)
  return (
    <Dialog title="تغيير كلمة المرور" onClose={() => !busy && onClose()} actions={<>
      <Btn kind="text" busy={busy} onClick={async () => {
        if (!cur) return setErr('اكتب كلمة المرور الحالية')
        if (nw.length < 8) return setErr('كلمة المرور الجديدة يجب أن تكون 8 أحرف أو أكثر')
        if (nw !== again) return setErr('تأكيد كلمة المرور غير مطابق')
        if (nw === cur) return setErr('اختر كلمة مرور مختلفة عن الحالية')
        setBusy(true); setErr('')
        try { await api.changePassword(cur, nw); setChanged(true) } catch (e: any) { setErr(e.message) }
        setBusy(false)
      }}>تغيير</Btn><Btn kind="text" onClick={onClose}>إلغاء</Btn></>}>
      <Field label="كلمة المرور الحالية" type="password" value={cur} onChange={setCur} />
      <Field label="كلمة المرور الجديدة" type="password" value={nw} onChange={setNw} />
      <Field label="تأكيد كلمة المرور الجديدة" type="password" value={again} onChange={setAgain} />
      {err && <div className="err small">{err}</div>}
    </Dialog>)
}

export function SyncBar({ st }: { st: { phase?: 'down' | 'up'; pct?: number; detail?: string } }) {
  const up = st.phase === 'up'
  return (
    <div className="col gap6">
      <div className="row"><b className="w1" style={{ fontSize: '.9rem' }}>{up ? '⬆️ رفع' : '⬇️ استلام'}</b><b>{st.pct ?? 0}%</b></div>
      <div style={{ height: 10, borderRadius: 5, background: 'color-mix(in srgb, var(--primary) 20%, transparent)', overflow: 'hidden' }}>
        <div style={{ height: '100%', width: (st.pct ?? 0) + '%', background: up ? '#2E9E5B' : 'var(--primary)', transition: 'width .2s' }} /></div>
      <div className="sub small">{st.detail ?? ''}</div>
    </div>)
}

function SyncCard() {
  const { sync } = useApp()
  const [, tick] = useState(0)
  useEffect(() => sync.subscribe(() => tick(x => x + 1)), [sync])
  const st = sync.state
  const m = Math.floor((Date.now() - st.lastOk) / 60000)
  const last = st.lastOk === 0 ? 'لم تتم بعد' : m < 1 ? 'الآن' : m < 60 ? `منذ ${m} دقيقة` : `منذ ${Math.floor(m / 60)} ساعة`
  return (
    <Card style={{ borderRadius: 18 }}><div className="col gap6">
      <b>المزامنة</b>
      <div className="sub small">آخر مزامنة: {last}</div>
      {st.error && <div className="err small">{st.error}</div>}
      <div className="sub small">بياناتك تُحفظ على الهاتف أولاً وتُرسل تلقائياً عند توفر الإنترنت.</div>
      {st.running && <SyncBar st={st} />}
      {st.running
        ? <Btn full kind="text danger" onClick={() => sync.stop()} style={{ borderRadius: 14 }}>⏹ إيقاف المزامنة</Btn>
        : <Btn full onClick={() => sync.run(true)} style={{ borderRadius: 14 }}>مزامنة الآن</Btn>}
    </div></Card>)
}

function GeneratorNameSheet({ onClose }: { onClose: () => void }) {
  const [v, setV] = useState(lp.gen())
  return (
    <Sheet title="اسم المولدة" onClose={onClose}>
      <Field label="" value={v} onChange={setV} placeholder="اسم المولدة" />
      <Btn kind="round" full onClick={async () => { const n = v.trim(); lp.setGen(n); if (!Me.accountant && n) { try { await api.setGeneratorName(n) } catch { /* later */ } } onClose() }}>حفظ التغييرات</Btn>
    </Sheet>)
}

function ChoiceSheet({ title, options, selected, onPick, onClose }: { title: string; options: [string, string][]; selected: string; onPick: (k: string) => void; onClose: () => void }) {
  return <Sheet title={title} onClose={onClose}>{options.map(([k, l]) => <Btn key={k} kind={k === selected ? 'round' : 'out round'} full onClick={() => onPick(k)}>{l}</Btn>)}</Sheet>
}

function PrinterPage({ onBack, onDesign }: { onBack: () => void; onDesign: () => void }) {
  const [paper, setPaper] = useState(lp.paper()), [sheet, setSheet] = useState(''), [autoP, setAutoP] = useState(lp.autoPrint()), [status, setStatus] = useState('')
  const [preview, setPreview] = useState<string | null>(null)
  const w = paper === '80' ? 576 : paper === '48' ? 320 : 384
  return (
    <div className="page"><PageTop title="إعدادات الطابعة" onBack={onBack} />
      <div className="scroll col gap12">
        <ActionCard icon="🖨" title="طباعة عن طريق" sub="بلوتوث" button="تغيير" onClick={() => setSheet('via')} />
        <ActionCard icon="📄" title="حجم الورق" sub={`${paper} mm`} button="تغيير" onClick={() => setSheet('paper')} />
        <Card v style={{ borderRadius: 20 }}><div className="col gap6"><b>الطابعة المقترنة</b>
          <div className="sub small">الطباعة المباشرة بالبلوتوث تتطلب متصفحاً يدعمها (كروم على أندرويد أو الكمبيوتر). في سفاري يمكنك مشاركة الوصل أو إرساله على الوتساب من نافذة الوصل.</div></div></Card>
        <ActionCard icon="🧾" title="تصميم الوصل" sub="اختر ما يظهر في الوصل" button="تغيير" onClick={onDesign} />
        <Check label="طباعة الوصل تلقائياً بعد التسديد" checked={autoP} onChange={v => { setAutoP(v); lp.setAutoPrint(v) }} surface />
        <div className="sub small">إذا أطفأتها يُسجَّل التسديد فقط، ويمكنك بعدها الطباعة أو إرسال الوصل على الوتساب من نافذة الوصل.</div>
        <Btn kind="out round" full onClick={async () => setStatus(await printText(receiptText('مولدة+', 'اسم تجريبي', '10,000', 'تجربة', { serial: 1, amps: 5, ampPrice: 1000, debt: 0 })))}>طباعة تجريبية</Btn>
        <Btn kind="out round" full onClick={async () => {
          const t = receiptText('مولدة+', 'اسم تجريبي', '24,000 د.ع', '12/2026', { serial: 1, amps: 3, ampPrice: 8000, debt: 0, boardName: 'بورد تجريبي', typeName: 'اشتراك افتراضي' })
          setPreview((await renderReceipt(t, STATEMENT_URL + "00000000-0000-0000-0000-000000000000", w)).toDataURL())
        }}>معاينة الوصل</Btn>
        {status && <div className="small">{status}</div>}
      </div>
      {sheet === 'via' && <ChoiceSheet title="طباعة عن طريق" options={[['bt', 'بلوتوث'], ['usb', 'USB (قريباً)'], ['wifi', 'Wifi (قريباً)']]} selected="bt" onPick={() => setSheet('')} onClose={() => setSheet('')} />}
      {sheet === 'paper' && <ChoiceSheet title="حجم الورق" options={[['80', '80mm'], ['58', '58mm'], ['48', '48mm']]} selected={paper} onPick={k => { setPaper(k); lp.setPaper(k); setSheet('') }} onClose={() => setSheet('')} />}
      {preview && <Dialog onClose={() => setPreview(null)} actions={<Btn kind="text" onClick={() => setPreview(null)}>إغلاق</Btn>}><div style={{ background: '#fff', borderRadius: 12, padding: 8, maxHeight: 520, overflow: 'auto' }}><img src={preview} style={{ width: '100%' }} /></div></Dialog>}
    </div>)
}

const RF_KEYS: [string, string][] = [['board', 'كتابة اسم البورد'], ['fuse', 'كتابة اسم الفيز'], ['gen', 'كتابة اسم المولدة'], ['amount', 'المبلغ الكلي'], ['debt', 'الديون المستحقة'], ['serial', 'رقم الجوزة'], ['house', 'رقم الدار'],
  ['type', 'نوع الاشتراك'], ['amps', 'عدد الأمبيرات'], ['price', 'سعر الأمبير'], ['paytype', 'نوع التسديد'], ['method', 'طريقة الدفع'], ['month', 'شهر التسديد'], ['acct', 'اسم المحاسب'],
  ['date', 'تاريخ التسديد'], ['time', 'وقت التسديد'], ['device', 'معرف الجهاز'], ['no', 'رقم الوصل'], ['note', 'ملاحظة ورقم الهاتف']]
function ReceiptDesignPage({ onBack }: { onBack: () => void }) {
  const [st, setSt] = useState<Record<string, boolean>>(() => Object.fromEntries(RF_KEYS.map(([k]) => [k, lp.rf(k)])))
  const [note, setNote] = useState(lp.receiptFooter()), [acc, setAcc] = useState(lp.accName())
  return (
    <div className="page"><PageTop title="تصميم الوصل" onBack={onBack} />
      <div className="scroll col gap10">
        <Card v style={{ borderRadius: 20 }}><div className="row"><b className="w1">لغة الوصل</b><span>العربية</span></div></Card>
        {RF_KEYS.map(([k, l]) => <Check key={k} label={l} checked={st[k]} onChange={v => setSt({ ...st, [k]: v })} surface />)}
        <Field label="اسم المحاسب" value={acc} onChange={setAcc} />
        <Field label="الملاحظة" value={note} onChange={setNote} multiline rows={2} />
      </div>
      <div className="foot"><Btn kind="round" full onClick={() => { RF_KEYS.forEach(([k]) => lp.setRf(k, st[k])); lp.setReceiptFooter(note); lp.setAccName(acc.trim()); onBack() }}>حفظ التغييرات</Btn></div>
    </div>)
}

function OtherSettingsPage({ onBack }: { onBack: () => void }) {
  const [credNet, setCredNet] = useState(lp.creditNet()), [auto, setAuto] = useState(lp.autoSync()), [wa, setWa] = useState(lp.waOn()), [guardOn, setGuardOn] = useState(lp.guardOn()), [autoPr, setAutoPr] = useState(lp.autoPrint())
  const [tpl, setTpl] = useState(lp.template()), [waPay, setWaPay] = useState(lp.waAfterPay()), [payTpl, setPayTpl] = useState(lp.payTemplate())
  return (
    <div className="page"><PageTop title="اعدادات اخرى" onBack={onBack} />
      <div className="scroll col gap10">
        <Check label="مزامنة تلقائية" checked={auto} onChange={setAuto} surface />
        <Check label="تفعيل إرسال رسالة على الوتساب" checked={wa} onChange={setWa} surface />
        <Check label="طلب التأكيد عند الحذف الحرج" checked={guardOn} onChange={setGuardOn} surface />
        <Check label="طباعة الوصل تلقائياً بعد التسديد" checked={autoPr} onChange={setAutoPr} surface />
        <Check label="حساب الرصيد من الدين" checked={credNet} onChange={setCredNet} surface />
        <div className="sub small">عند التفعيل يُخصم رصيد المشترك من دينه تلقائياً. دفتر الرصيد يبقى محفوظاً كما هو، وعند الإطفاء يعود الحساب إلى وضعه السابق دون أي تغيير في البيانات.</div>
        <b style={{ marginTop: 6 }}>رسالة الوتساب</b>
        <div className="sub small">استخدم {'{الاسم}'} و{'{المبلغ}'} و{'{الشهر}'} وسيتم استبدالها تلقائياً.</div>
        <Field label="" value={tpl} onChange={setTpl} multiline rows={3} />
        <Check label="فتح رسالة وتساب جاهزة بعد كل تسديد" checked={waPay} onChange={setWaPay} surface />
        <b style={{ marginTop: 6 }}>رسالة ما بعد التسديد</b>
        <div className="sub small">استخدم {'{الاسم}'} و{'{المبلغ}'} و{'{الشهر}'} و{'{المتبقي}'}. تُفتح الرسالة جاهزة ولك أن تضغط إرسال.</div>
        <Field label="" value={payTpl} onChange={setPayTpl} multiline rows={3} />
      </div>
      <div className="foot"><Btn kind="round" full onClick={() => {
        lp.setCreditNet(credNet); window.dispatchEvent(new Event('gp-prefs')); lp.setAutoSync(auto); lp.setWaOn(wa); lp.setGuard(guardOn); lp.setAutoPrint(autoPr)
        lp.setTemplate(tpl.trim() ? tpl : DEFAULT_TEMPLATE); lp.setWaAfterPay(waPay); lp.setPayTemplate(payTpl.trim() ? payTpl : DEFAULT_PAY_TEMPLATE); onBack()
      }}>حفظ التغييرات</Btn></div>
    </div>)
}

const DAYS = ['الأحد', 'الاثنين', 'الثلاثاء', 'الأربعاء', 'الخميس', 'الجمعة', 'السبت']
function LogPage({ onBack }: { onBack: () => void }) {
  const rows = ActLog.all()
  const groups: [string, [number, string][]][] = []
  rows.forEach(r => { const d = new Date(r[0]), k = DAYS[d.getDay()] + ' - ' + ymd(r[0]).replace(/-/g, '/'); const g = groups.find(x => x[0] === k); if (g) g[1].push(r); else groups.push([k, [r]]) })
  return (
    <div className="page"><PageTop title="سجل الحركات" onBack={onBack} />
      <div className="scroll col gap10">
        {rows.length === 0 && <div className="sub" style={{ padding: 20 }}>لا توجد عمليات مسجلة بعد</div>}
        {groups.map(([day, list]) => <div key={day} className="col gap10"><b style={{ marginTop: 8 }}>{day}</b>
          {list.map(([t, x]) => <Card key={t + x} v style={{ borderRadius: 18 }}><div className="row gap12"><span style={{ fontSize: '1.5rem' }}>📱</span>
            <div className="w1"><b style={{ fontSize: '.9375rem' }}>{x}</b><div className="sub small">{new Date(t).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' })}</div></div></div></Card>)}</div>)}
      </div></div>)
}

function FontPage({ onBack }: { onBack: () => void }) {
  const [scale, setScale] = useState(lp.fontScale()), [bold, setBold] = useState(lp.fontBold()), [fam, setFam] = useState(lp.font())
  const apply = () => applyAppearance()
  return (
    <div className="page"><PageTop title="الخط" onBack={onBack} />
      <div className="scroll col gap12">
        <Card style={{ borderRadius: 18 }}><div className="col gap6"><b>معاينة</b><div style={{ fontSize: '1.125rem' }}>مولدة+ - إدارة المشتركين والتسديد بسهولة</div><div>المبلغ: 1,250,000 د.ع  ·  الأمبير: 12</div></div></Card>
        <b>حجم الخط: {Math.round(scale * 100)}%</b>
        <input type="range" min={0.8} max={1.5} step={0.05} value={scale} onChange={e => { const v = +e.target.value; setScale(v); lp.setFontScale(v); apply() }} style={{ width: '100%' }} />
        <div className="row"><b className="w1">خط عريض</b><Switch on={bold} onChange={v => { setBold(v); lp.setFontBold(v); apply() }} /></div>
        <b>نوع الخط</b>
        {FONT_FAMILIES.map(([k, l]) => <div key={k} className="card click row gap8" style={{ borderRadius: 14, padding: 14, background: fam === k ? 'var(--sv)' : undefined }} onClick={() => { setFam(k); lp.setFont(k); apply() }}><span className={`radio ${fam === k ? 'on' : ''}`} /><span>{l}</span></div>)}
        <Btn kind="out" full onClick={() => { lp.setFontScale(1); lp.setFontBold(false); lp.setFont('default'); setScale(1); setBold(false); setFam('default'); apply() }}>إعادة الخط للوضع الافتراضي</Btn>
      </div></div>)
}

function LicensePage({ onBack }: { onBack: () => void }) {
  const { license, profile: p, settings, onRefresh } = useApp()
  const d = (t: number) => ymd(t).replace(/-/g, '/')
  const place = [p?.governorate && p.governorate !== '—' ? p.governorate : '', p?.area ?? ''].filter(Boolean).join(' - ')
  const rows: [string, string][] = [['اسم المولدة', lp.gen() || p?.generatorName || ''], ['المكان', place], ['صاحب المولدة', p?.ownerName ?? ''], ['تاريخ الانتهاء', d(license.expiresAt)], ['تاريخ التفعيل', d(license.startsAt)]]
  return (
    <div className="page"><PageTop title="تفاصيل اشتراك النظام" onBack={onBack} />
      <div className="scroll col gap12">
        <Card v style={{ borderRadius: 20 }}><div className="col gap4"><b style={{ fontSize: '1.125rem' }}>{license.plan === 'trial' ? 'فترة التجربة المجانية' : 'اشتراكك فعّال'}</b><b className="pri">المتبقي {daysLeft(license, api.now())} يوماً</b></div></Card>
        <Card v style={{ borderRadius: 20 }}>{rows.map(([k, v]) => <div key={k} className="row" style={{ padding: '6px 0' }}><span className="sub" style={{ width: '40%' }}>{k}</span><b style={{ width: '60%' }}>{v || '—'}</b></div>)}</Card>
        <b>للتجديد تواصل معنا:</b><ContactButtons s={settings} />
        <Btn kind="out round" full onClick={onRefresh}>تحديث</Btn>
      </div></div>)
}

export function SettingsTab({ onToggleTheme }: { onToggleTheme: () => void }) {
  const { book, limited, profile: p, license, settings, onRefresh, onLogout, sync } = useApp()
  const [dlg, setDlg] = useState(''), [wallet, setWallet] = useState(false), [plans, setPlans] = useState(''), [page, setPage] = useState(''), [genSheet, setGenSheet] = useState(false)
  useEffect(() => { if (!lp.gen() && p?.generatorName) lp.setGen(p.generatorName) }, [p?.generatorName])
  useEffect(() => {
    const local = lp.gen().trim()
    if (!limited && !Me.accountant && local && p && local !== p.generatorName) api.setGeneratorName(local).catch(() => {})
  }, [p?.generatorName]) // eslint-disable-line

  if (page === 'printer') return <PrinterPage onBack={() => setPage('')} onDesign={() => setPage('design')} />
  if (page === 'design') return <ReceiptDesignPage onBack={() => setPage('printer')} />
  if (page === 'other') return <OtherSettingsPage onBack={() => setPage('')} />
  if (page === 'font') return <FontPage onBack={() => setPage('')} />
  if (page === 'log') return <LogPage onBack={() => setPage('')} />
  if (page === 'restore') return <RestorePage onBack={() => setPage('')} />
  if (page === 'license') return <LicensePage onBack={() => setPage('')} />
  if (page === 'sessions') return <SessionsPage onBack={() => setPage('')} />
  if (plans === 'accountants') return <AccountantsPage onBack={() => setPlans('')} />
  if (plans === 'boards') return <BoardsPage onBack={() => setPlans('')} />
  if (plans) return <PlansPage mode={plans as 'types' | 'prices'} onBack={() => setPlans('')} />
  if (wallet) return (
    <div className="col" style={{ flex: 1, minHeight: 0 }}>
      <div style={{ paddingTop: 'var(--sat)' }}><Btn kind="text" onClick={() => setWallet(false)} style={{ marginRight: 8 }}>→ رجوع إلى الإعدادات</Btn></div>
      <div className="page" style={{ paddingTop: 0 }}><h2 style={{ margin: '0 0 10px' }}>المحفظة</h2><WalletSection /></div>
    </div>)

  const plan = limited ? 'محاسب' : license.plan === 'trial' ? 'تجربة' : 'فعّال'
  const place = [p?.governorate && p.governorate !== '—' ? p.governorate : '', p?.area ?? ''].filter(Boolean).join(' - ')
  const mode = lp.theme()
  const adm: [string, string, string][] = []
  if (Me.can('prices')) adm.push(['🧩', 'الاشتراكات', 'types'])
  if (Me.can('boardsmgr')) adm.push(['🔌', 'ادارة البوردات', 'boards'])
  if (Me.can('prices')) adm.push(['＄', 'تسعيرة الأمبير', 'prices'])
  return (
    <div className="scroll" style={{ padding: 'calc(14px + var(--sat)) 16px 24px' }}>
      <h1 style={{ margin: '0 0 14px', fontSize: '1.5rem' }}>الإعدادات</h1>
      {settings.notice && <Card v style={{ marginBottom: 12 }}>{settings.notice}</Card>}
      <Card style={{ borderRadius: 20 }}><div className="row gap12">
        <div className="center row" style={{ width: 56, height: 56, borderRadius: 18, background: 'var(--sv)', fontSize: '1.6rem' }}>👤</div>
        <div className="w1"><b style={{ fontSize: '1.1875rem' }}>{p?.ownerName || 'حسابي'}</b>
          <div className="sub small">{[!limited && p?.generatorName, place].filter(Boolean).join(' · ')}</div></div>
        <b className="pri" style={{ background: 'var(--sv)', borderRadius: 16, padding: '12px 18px' }}>{plan}</b></div></Card>
      {!limited ? <>
        <SGroup title="عام">
          <SRow icon="🧩" title="الاشتراكات" onClick={() => setPlans('types')} />
          <SRow icon="🔌" title="ادارة البوردات" onClick={() => setPlans('boards')} />
          <SRow icon="＄" title="تسعيرة الأمبير" onClick={() => setPlans('prices')} />
          {!Frozen.on && <SRow icon="💼" title="المحاسبون" onClick={() => setPlans('accountants')} />}
          <SRow icon="👛" title="المحفظة" onClick={() => setWallet(true)} />
          <SRow icon="🗑" title="سلة المحذوفات" last onClick={() => setDlg('bin')} />
        </SGroup>
        <SGroup title="تخصيص">
          <SRow icon="🏭" title="اسم المولدة" onClick={() => setGenSheet(true)} />
          <SRow icon="🖨" title="إعدادات الطابعة" onClick={() => setPage('printer')} />
          <SRow icon="🔤" title="الخط" onClick={() => setPage('font')} />
          <SRow icon="⚙️" title="اعدادات اخرى" last onClick={() => setPage('other')} />
        </SGroup></> : <>
        {adm.length > 0 && <SGroup title="إدارة">{adm.map(([i, l, k], j) => <SRow key={k} icon={i} title={l} last={j === adm.length - 1} onClick={() => setPlans(k)} />)}</SGroup>}
        <SGroup title="تخصيص"><SRow icon="🖨" title="إعدادات الطابعة" onClick={() => setPage('printer')} /><SRow icon="🔤" title="الخط" last onClick={() => setPage('font')} /></SGroup>
        <Card style={{ marginTop: 12, borderRadius: 18 }}><b>حساب محاسب</b><div className="small">تعمل على بيانات صاحب المولدة: عرض المشتركين وإضافة الدفعات.</div></Card></>}
      <SGroup title="البيانات">
        <div style={{ padding: 12 }}><SyncCard /></div>
        {!limited && <>
          <div className="divider" />
          {!Frozen.on && <SRow icon="💾" title="النسخ الاحتياطي والاستعادة" onClick={() => setPage('restore')} />}
          <SRow icon="📜" title="سجل الحركات" onClick={() => setPage('log')} />
          <SRow icon="📱" title="الجلسات" onClick={() => setPage('sessions')} />
          {!Frozen.on && <SRow icon="🧹" title="تصفير رصيد جميع المشتركين" danger onClick={() => setDlg('zero')} />}
          {!Frozen.on && <SRow icon="🗑" title="حذف جميع بيانات التطبيق وتصفيره" danger last onClick={() => setDlg('wipe')} />}</>}
      </SGroup>
      <SGroup title="أخرى">
        <SRow icon="🌙" title="المظهر" value={mode === 'system' ? 'ثيم الجهاز' : mode === 'light' ? 'فاتح' : 'داكن'} onClick={() => setDlg('theme')} />
        <SRow icon="🔑" title="تفاصيل اشتراك النظام" value={`${daysLeft(license, api.now())} يوماً`} onClick={() => setPage('license')} />
        <SRow icon="📞" title="الدعم الفني" onClick={() => setDlg('support')} />
        <SRow icon="🔐" title="تغيير كلمة المرور" onClick={() => setDlg('pass')} />
        <SRow icon="ℹ️" title="حول التطبيق" last onClick={() => setDlg('about')} />
      </SGroup>
      <div className="col gap8" style={{ marginTop: 20 }}>
        <Btn kind="out" full onClick={onRefresh} style={{ borderRadius: 16, minHeight: 50 }}>تحديث</Btn>
        <Btn kind="text" full onClick={onLogout}>تسجيل الخروج</Btn>
        {!limited && !Frozen.on && <Btn kind="text danger" full onClick={() => setDlg('delete')}>حذف الحساب نهائياً</Btn>}
      </div>
      {genSheet && <GeneratorNameSheet onClose={() => setGenSheet(false)} />}
      {dlg === 'bin' && <RecycleDialog onClose={() => setDlg('')} />}
      {dlg === 'pass' && <ChangePasswordDialog onClose={() => setDlg('')} />}
      {dlg === 'theme' && <Dialog title="المظهر" onClose={() => setDlg('')} actions={<Btn kind="text" onClick={() => setDlg('')}>إغلاق</Btn>}>
        {([['system', 'ثيم الجهاز'], ['light', 'فاتح'], ['dark', 'داكن (أسود وذهبي)']] as [string, string][]).map(([m, l]) =>
          <Btn key={m} kind={m === mode ? '' : 'out'} full onClick={() => { lp.setTheme(m); onToggleTheme(); setDlg('') }}>{l}</Btn>)}</Dialog>}
      {dlg === 'support' && <Dialog title="للتواصل والدعم" onClose={() => setDlg('')} actions={<Btn kind="text" onClick={() => setDlg('')}>إغلاق</Btn>}><ContactButtons s={settings} /></Dialog>}
      {dlg === 'about' && <Dialog title="مولدة+" onClose={() => setDlg('')} actions={<Btn kind="text" onClick={() => setDlg('')}>حسناً</Btn>}>إدارة مشتركي المولدة والتسديد بسهولة. بياناتك تُحفظ على جهازك أولاً وتُزامَن تلقائياً.</Dialog>}
      {(dlg === 'zero' || dlg === 'wipe') && <DangerDialog wipe={dlg === 'wipe'} onClose={() => setDlg('')} onDone={() => sync.run(true)} />}
      {dlg === 'delete' && <DeleteAccountDialog onClose={() => setDlg('')} onLogout={onLogout} />}
    </div>)
}

function DangerDialog({ wipe, onClose, onDone }: { wipe: boolean; onClose: () => void; onDone: () => void }) {
  const { book, profile, sync } = useApp()
  const need = (lp.gen() || profile?.generatorName || '').trim()
  const [typed, setTyped] = useState(''), [busy, setBusy] = useState(false)
  const ok = need !== '' && sameName(typed, need) && !busy
  const owing = book.subs.filter(s => book.debtTotal(s) > 0).length
  return (
    <Dialog title={wipe ? 'حذف جميع بيانات التطبيق' : 'تصفير رصيد جميع المشتركين'} onClose={() => !busy && onClose()} actions={<>
      <Btn kind="text danger" disabled={!ok} onClick={async () => {
        setBusy(true); const now = Date.now()
        if (wipe) { sync.stop(); await new Promise(r => setTimeout(r, 600)); await wipeAll(now); await sync.wipeOnServer(now); ActLog.add('حذف جميع بيانات التطبيق') }
        else {
          let n = 0
          for (const s of book.subs) { const d = book.debtTotal(s); if (d > 0) { await put('payments', { id: uuid(), subscriberId: s.id, amount: d, month: currentMonth(), note: WAIVE_MARK + ' تصفير الرصيد', createdAt: now + 1, updatedAt: now + 1, deletedAt: null, dirty: true, pushed: false, attempts: 0, createdBy: Me.id } as PaymentE); n++ } }
          ActLog.add(`تصفير رصيد ${n} مشترك`)
        }
        onDone(); setBusy(false); onClose()
      }}>{wipe ? 'حذف الكل' : 'تصفير'}</Btn><Btn kind="text" disabled={busy} onClick={onClose}>إلغاء</Btn></>}>
      <div>{wipe ? 'سيتم حذف كل المشتركين والدفعات والديون والمصروفات والمحفظة والبوردات والاشتراكات والتسعيرات، ويبدأ التطبيق فارغاً. تبقى المحذوفات في سلة المحذوفات.'
        : `سيتم إعفاء الديون المستحقة على جميع المشتركين (${owing} مشترك عليه دين) فيصبح رصيد كل مشترك صفراً. لا يُحسب الإعفاء مبلغاً مستلماً، ويمكن حذف كل إعفاء من صفحة المشترك.`}</div>
      {!need ? <div className="err">اكتب اسم المولدة أولاً من الإعدادات (اسم المولدة) ثم أعد المحاولة.</div> : <><b>للتأكيد اكتب اسم المولدة كما هو: {need}</b><Field label="" value={typed} onChange={setTyped} placeholder={need} />{typed.trim() !== "" && !ok && <div className="err small">الاسم غير مطابق بعد</div>}</>}
    </Dialog>)
}

function DeleteAccountDialog({ onClose, onLogout }: { onClose: () => void; onLogout: () => void }) {
  const { profile, sync } = useApp()
  const need = (lp.gen() || profile?.generatorName || '').trim() || 'حذف'
  const [typed, setTyped] = useState(''), [err, setErr] = useState('')
  return (
    <Dialog title="حذف الحساب نهائياً" onClose={onClose} actions={<>
      <Btn kind="text danger" disabled={typed.trim() !== need} onClick={async () => { try { const uid = api.userId ?? ''; await api.deleteMyAccount(); try { sync.stop() } catch { /* ignore */ } await wipeLocalAccount(uid); removeGen(uid); lp.forgetUser(); onClose(); onLogout() } catch { setErr('تعذّر حذف الحساب، حاول مرة أخرى') } }}>حذف</Btn>
      <Btn kind="text" onClick={onClose}>إلغاء</Btn></>}>
      <div>سيتم حذف حسابك وجميع بياناتك (المشتركين والديون والدفعات والمصروفات) ولا يمكن التراجع عن ذلك.</div>
      <b>{need === 'حذف' ? 'للتأكيد اكتب كلمة: حذف' : 'للتأكيد اكتب اسم المولدة كما هو: ' + need}</b>
      <Field label="" value={typed} onChange={v => { setTyped(v); setErr('') }} placeholder={need} />
      {err && <div className="err">{err}</div>}
    </Dialog>)
}
export { softDelete, guard, toast }
