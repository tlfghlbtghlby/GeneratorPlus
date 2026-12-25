import { useEffect, useState } from 'react'
import { Me, api } from '../lib/api'
import { put, softDelete } from '../lib/db'
import { ActLog } from '../lib/prefs'
import { WalletE, WRow } from '../lib/types'
import { money, monthLabel, uuid, ymd } from '../lib/util'
import { Btn, Dialog, Field, guard } from './kit'
import { StatCard } from './common'
import { useApp } from './ctx'

const TYPE_LABELS: [string, string][] = [['deposit', 'إيداع'], ['withdraw', 'سحب'], ['payment', 'تسديد'], ['expense', 'مصروفات'], ['settle', 'تحاسب']]
const day = (t: number) => ymd(t).replace(/-/g, '/')
const dayTime = (t: number) => { const d = new Date(t); return `${day(t)} - ${d.toLocaleTimeString('ar-IQ', { hour: '2-digit', minute: '2-digit' })}` }

/** The wallet: cash in hand, built from payments, expenses, manual moves and settlements with accountants. */
export function WalletSection() {
  const { book: b } = useApp()
  const owner = Me.owner
  const [names, setNames] = useState<Record<string, string>>({})
  const [accF, setAccF] = useState<string | null>(null), [typeF, setTypeF] = useState<string | null>(null), [dayF, setDayF] = useState<string | null>(null)
  const [picker, setPicker] = useState(''), [dialog, setDialog] = useState<string | null>(null), [detail, setDetail] = useState<WRow | null>(null)
  const [sStep, setSStep] = useState(0), [sFull, setSFull] = useState(true), [sAcc, setSAcc] = useState<string | null>(null), [sAmount, setSAmount] = useState(''), [sErr, setSErr] = useState('')
  useEffect(() => {
    api.accountantLinks().then(a => setNames(Object.fromEntries(a.map((o: any) => [o.accountant_id, o.name ?? ''])))).catch(() => {})
    const t = setTimeout(() => {
      if (!Me.accountant && !b.wallet.some(w => w.type === 'start')) {
        const now = Date.now()
        put('wallet_entries', { id: uuid(), kind: 'deposit', amount: 0, note: 'بداية ربط المحفظة بالتسديدات والمصروفات', createdAt: now, type: 'start', withAcc: '', updatedAt: now, deletedAt: null, dirty: true, pushed: false, attempts: 0 } as WalletE)
      }
    }, 1500)
    return () => clearTimeout(t)
  }, []) // eslint-disable-line
  const nm = (id: string) => (!id || id === owner ? 'المدير' : names[id] || 'محاسب')
  const all = b.walletRows(owner)
  const filtered = all.filter(r => (accF == null || r.acc === accF) && (typeF == null || r.type === typeF || (typeF === 'settle' && r.type === 'settle_in')) && (dayF == null || day(r.time) === dayF))
  const anyF = accF != null || typeF != null || dayF != null
  const balances: Record<string, number> = {}; all.forEach(r => { balances[r.acc] = (balances[r.acc] ?? 0) + r.signed })
  const ids = [...new Set(['', ...Object.keys(names), ...all.map(r => r.acc)])]
  const addMove = async (kind: string, amount: number, note: string) => {
    const now = Date.now()
    await put('wallet_entries', { id: uuid(), kind, amount, note, createdAt: now, type: '', withAcc: '', updatedAt: now, deletedAt: null, dirty: true, pushed: false, attempts: 0 } as WalletE)
    ActLog.add((kind === 'deposit' ? 'إيداع ' : 'سحب ') + money(amount))
  }
  return (
    <div className="col gap8" style={{ flex: 1, minHeight: 0 }}>
      <StatCard label={anyF ? 'المجموع الكلي' : 'الرصيد الحالي'} value={money(anyF ? filtered.reduce((n, r) => n + r.signed, 0) : b.walletBalance)} accent />
      <div className="tabs">
        <button className={`chip ${accF != null ? 'on' : ''}`} onClick={() => (accF != null ? setAccF(null) : setPicker('acc'))}>👤 {accF != null ? nm(accF) : 'المحاسب'}</button>
        <button className={`chip ${typeF != null ? 'on' : ''}`} onClick={() => (typeF != null ? setTypeF(null) : setPicker('type'))}>🔎 {TYPE_LABELS.find(t => t[0] === typeF)?.[1] ?? 'نوع العملية'}</button>
        <button className={`chip ${dayF != null ? 'on' : ''}`} onClick={() => { if (dayF != null) setDayF(null); else setPicker('day') }}>📅 {dayF ?? 'التاريخ'}</button>
        <button className="chip" onClick={() => setPicker('log')}>🧾 سجل التحاسب</button>
      </div>
      <div className="scroll col gap8" style={{ minHeight: 0 }}>
        {filtered.length === 0 && <div className="sub" style={{ padding: 16 }}>لا توجد بيانات لعرضها</div>}
        {filtered.map(r => (
          <div key={r.type + r.id} className="card click row" style={{ borderRadius: 16, padding: 12 }} onClick={() => setDetail(r)}>
            <div className="w1"><b>{r.title}</b><div className="sub small">{day(r.time)}{r.desc.trim() ? ' • ' + r.desc : ''} • {nm(r.acc)}</div></div>
            <b style={{ color: r.signed >= 0 ? 'var(--primary)' : 'var(--error)' }}>{(r.signed >= 0 ? '+' : '−') + money(Math.abs(r.signed))}</b>
          </div>))}
      </div>
      {Me.can('balance') && <div className="row gap8"><Btn kind="out" full onClick={() => setDialog('withdraw')} style={{ flex: 1, borderRadius: 14 }}>سحب رصيد</Btn><Btn kind="out" full onClick={() => setDialog('deposit')} style={{ flex: 1, borderRadius: 14 }}>إضافة رصيد</Btn></div>}
      {!Me.accountant && <Btn full style={{ borderRadius: 14 }} onClick={() => { setSStep(1); setSFull(true); setSAcc(null); setSAmount(''); setSErr('') }}>تحاسب</Btn>}

      {picker === 'acc' && <Dialog title="المحاسب" onClose={() => setPicker('')} actions={<Btn kind="text" onClick={() => setPicker('')}>إغلاق</Btn>}>
        {ids.map(id => <Btn key={id} kind="text" style={{ justifyContent: 'flex-start' }} onClick={() => { setAccF(id); setPicker('') }}>{nm(id)}  •  {money(balances[id] ?? 0)}</Btn>)}</Dialog>}
      {picker === 'type' && <Dialog title="نوع العملية" onClose={() => setPicker('')} actions={<Btn kind="text" onClick={() => setPicker('')}>إغلاق</Btn>}>
        {TYPE_LABELS.map(([k, l]) => <Btn key={k} kind="text" style={{ justifyContent: 'flex-start' }} onClick={() => { setTypeF(k); setPicker('') }}>{l}</Btn>)}</Dialog>}
      {picker === 'day' && <DayPicker onPick={d => { setDayF(d); setPicker('') }} onClose={() => setPicker('')} />}
      {picker === 'log' && <Dialog title="سجل التحاسب" onClose={() => setPicker('')} actions={<Btn kind="text" onClick={() => setPicker('')}>إغلاق</Btn>}>
        {all.filter(r => r.type === 'settle').length === 0 ? <div>لا يوجد سجل بعد</div> : all.filter(r => r.type === 'settle').map(r => (
          <div key={r.id} className="card click" style={{ background: 'var(--sv)', padding: 10 }} onClick={() => { setDetail(r); setPicker('') }}>
            <b>{money(-r.signed)}  •  {r.title}</b><div className="sub small">{dayTime(r.time)} • مع {nm(r.acc)}</div></div>))}</Dialog>}
      {detail && <Dialog title="تفاصيل العملية" onClose={() => setDetail(null)} actions={<>
        <Btn kind="text" onClick={() => setDetail(null)}>إغلاق</Btn>
        {detail.deletable && !Me.accountant && <Btn kind="text danger" onClick={() => { const r = detail; setDetail(null); guard('حذف حركة محفظة', async () => { await softDelete('wallet_entries', r.id); ActLog.add('حذف حركة محفظة ' + money(Math.abs(r.signed))) }) }}>حذف</Btn>}</>}>
        <b>المبلغ: {money(Math.abs(detail.signed))}</b><div>نوع العملية: {detail.title}</div>
        {detail.desc.trim() && <div>{detail.type === 'payment' ? 'المشترك: ' : 'الوصف: '}{detail.desc}</div>}
        {detail.type === 'payment' && detail.extra.trim() && <div>عن شهر: {monthLabel(detail.extra)}</div>}
        <div>التاريخ: {dayTime(detail.time)}</div>
        <div>{detail.type === 'settle' ? 'تحاسب مع: ' + nm(detail.acc) : detail.type === 'settle_in' ? 'استلمها المدير من: ' + nm(detail.extra) : 'المحاسب: ' + nm(detail.acc)}</div></Dialog>}
      {dialog && <AmountDialog title={dialog === 'deposit' ? 'إضافة رصيد' : 'سحب رصيد'} kinds={null} maxAmount={dialog === 'withdraw' ? Math.max(b.walletBalance, 0) : null} onClose={() => setDialog(null)} onSave={(_, a, n) => { addMove(dialog, a, n); setDialog(null) }} />}

      {sStep === 1 && <Dialog title="تحاسب" onClose={() => setSStep(0)} actions={<><Btn kind="text" onClick={() => setSStep(2)}>التالي</Btn><Btn kind="text" onClick={() => setSStep(0)}>إلغاء</Btn></>}>
        <div className="row gap8" style={{ cursor: 'pointer' }} onClick={() => setSFull(true)}><span className={`radio ${sFull ? 'on' : ''}`} /><div><b>تحاسب كامل</b><div className="small">كل مبلغ المحفظة عند المحاسب</div></div></div>
        <div className="row gap8" style={{ cursor: 'pointer' }} onClick={() => setSFull(false)}><span className={`radio ${!sFull ? 'on' : ''}`} /><div><b>تحاسب جزئي</b><div className="small">جزء من مبلغ المحفظة</div></div></div></Dialog>}
      {sStep === 2 && <Dialog title="تحاسب مع" onClose={() => setSStep(0)} actions={<><Btn kind="text" onClick={() => {
        if (sAcc == null) { setSErr('اختر من تتحاسب معه'); return }
        setSErr(''); setSAmount(sFull ? String(balances[sAcc] ?? 0) : ''); setSStep(sFull ? 4 : 3) }}>التالي</Btn><Btn kind="text" onClick={() => setSStep(1)}>رجوع</Btn></>}>
        {ids.map(id => { const bal = balances[id] ?? 0; return (
          <div key={id} className="row gap8" style={{ cursor: bal > 0 ? 'pointer' : 'default', opacity: bal > 0 ? 1 : .5 }} onClick={() => bal > 0 && setSAcc(id)}>
            <span className={`radio ${sAcc === id ? 'on' : ''}`} /><div><b>{nm(id)}</b><div className="small">{money(bal)}</div></div></div>) })}
        {sErr && <div className="err small">{sErr}</div>}</Dialog>}
      {sStep === 3 && <Dialog title="تحاسب جزئي" onClose={() => setSStep(0)} actions={<><Btn kind="text" onClick={() => { const v = +sAmount || 0; if (v <= 0 || v > (balances[sAcc ?? ''] ?? 0)) setSErr('المبلغ غير صحيح'); else { setSErr(''); setSStep(4) } }}>تحاسب</Btn><Btn kind="text" onClick={() => setSStep(2)}>رجوع</Btn></>}>
        <div className="small">المتاح عند {nm(sAcc ?? '')}: {money(balances[sAcc ?? ''] ?? 0)}</div>
        <Field label="المبلغ" value={sAmount} onChange={setSAmount} num />{sErr && <div className="err small">{sErr}</div>}</Dialog>}
      {sStep === 4 && <Dialog title="تأكيد" onClose={() => setSStep(0)} actions={<><Btn kind="text" onClick={() => {
        const acc = sAcc ?? '', full = sFull, amt = +sAmount || 0; setSStep(0)
        guard('تحاسب', async () => {
          const now = Date.now()
          await put('wallet_entries', { id: uuid(), kind: 'withdraw', amount: amt, note: 'تحاسب مع ' + nm(acc), createdAt: now, type: full ? 'settle_full' : 'settle_part', withAcc: acc, updatedAt: now, deletedAt: null, dirty: true, pushed: false, attempts: 0 } as WalletE)
          ActLog.add(`تحاسب مع ${nm(acc)} ${money(amt)}`)
        })
      }}>تحاسب</Btn><Btn kind="text" onClick={() => setSStep(0)}>إلغاء</Btn></>}>
        <div style={{ whiteSpace: 'pre-line' }}>{`هل أنت متأكد من عملية التحاسب؟\nمع: ${nm(sAcc ?? '')}\nالمبلغ: ${money(+sAmount || 0)}`}</div></Dialog>}
    </div>
  )
}

function DayPicker({ onPick, onClose }: { onPick: (d: string) => void; onClose: () => void }) {
  const [v, setV] = useState(ymd(Date.now()))
  return (
    <Dialog title="التاريخ" onClose={onClose} actions={<><Btn kind="text" onClick={() => onPick(v.replace(/-/g, '/'))}>تم</Btn><Btn kind="text" onClick={onClose}>إلغاء</Btn></>}>
      <input type="date" value={v} onChange={e => setV(e.target.value)} style={{ border: '1px solid var(--outline)', borderRadius: 16, padding: 14, background: 'transparent' }} />
    </Dialog>
  )
}

/** Amount form used for expenses (with a kind picker) and wallet moves (without). */
export function AmountDialog({ title, kinds, onClose, maxAmount = null, onSave }: { title: string; kinds: [string, string][] | null; onClose: () => void; maxAmount?: number | null; onSave: (kind: string, amount: number, note: string) => void }) {
  const [kind, setKind] = useState(kinds?.[0]?.[0] ?? ''), [amount, setAmount] = useState(''), [note, setNote] = useState(''), [err, setErr] = useState('')
  return (
    <Dialog title={title} onClose={onClose} actions={<><Btn kind="text" onClick={() => {
      const a = +amount
      if (!(a > 0)) setErr('اكتب مبلغاً صحيحاً'); else if (maxAmount != null && a > maxAmount) setErr('الرصيد غير كافٍ'); else onSave(kind, a, note.trim())
    }}>حفظ</Btn><Btn kind="text" onClick={onClose}>إلغاء</Btn></>}>
      {kinds && <div className="tabs">{kinds.map(([k, l]) => <button key={k} className={`chip ${k === kind ? 'on' : ''}`} onClick={() => setKind(k)}>{l}</button>)}</div>}
      <Field label="المبلغ" value={amount} onChange={v => setAmount(v.slice(0, 10))} num />
      <Field label="ملاحظة (اختياري)" value={note} onChange={setNote} />
      {err && <div className="err small">{err}</div>}
    </Dialog>
  )
}
