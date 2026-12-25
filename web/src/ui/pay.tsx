import { useEffect, useState } from 'react'
import QRCode from 'qrcode'
import { Book } from '../lib/book'
import { Me } from '../lib/api'
import { db, put, softDelete, touch } from '../lib/db'
import { OldPay } from '../lib/oldpay'
import { ActLog, lp } from '../lib/prefs'
import { multiReceiptText, printText, receiptNoOf, receiptPlain, receiptText, renderReceipt, paperDots, STATEMENT_URL } from '../lib/receipt'
import { DebtE, DebtRow, PaymentE, SubscriberE, WAIVE_MARK, isWaive } from '../lib/types'
import { money, monthLabel, uuid, waLink, ymd, currentMonth } from '../lib/util'
import { Btn, Check, Dialog, Field, Sheet, guard, toast } from './kit'
import { SheetRow, WaBtn, openLink, shareText } from './common'

export type PayKind = 'PARTIAL' | 'CUT' | 'FREE'
const KINDS: [PayKind, string][] = [['PARTIAL', 'تسديد جزئي'], ['CUT', 'تسديد مقطوع'], ['FREE', 'تسديد مجاني']]
const baseRow = (now: number) => ({ updatedAt: now, deletedAt: null, dirty: true, pushed: false, attempts: 0 })
const mm = (m: string) => m.length >= 7 ? +m.slice(5, 7) + '/' + m.slice(0, 4) : m

export function PaymentSheet({ s, left, typeName = '', month = '', ampPrice = 0, onClose, onSave }: {
  s: SubscriberE; left: number; typeName?: string; month?: string; ampPrice?: number; onClose: () => void
  onSave: (amount: number, note: string, kind: PayKind, print: boolean) => void
}) {
  const [custom, setCustom] = useState(false)
  const [kind, setKind] = useState<PayKind>('PARTIAL')
  const [amount, setAmount] = useState(left > 0 ? String(left) : '')
  const [note, setNote] = useState('')
  const [print, setPrint] = useState(lp.autoPrint())
  const [err, setErr] = useState('')
  const a = +amount || 0
  const after = kind === 'PARTIAL' ? Math.max(left - a, 0) : 0
  const canCustom = !Me.accountant || Me.can('paycustom')
  return (
    <Sheet onClose={onClose}>
      <div className="row"><h3 className="w1">{custom ? 'تسديد مخصص' : 'تسديد الاشتراك'}</h3><button style={{ fontSize: '1.25rem' }} onClick={onClose}>✕</button></div>
      <SheetRow k="اسم المشترك" v={s.name} />
      {typeName && <SheetRow k="الاشتراك" v={typeName} />}
      {month.length >= 7 && <SheetRow k="شهر التسعيرة" v={mm(month)} />}
      {ampPrice > 0 && <SheetRow k="سعر الأمبير" v={money(ampPrice)} />}
      <SheetRow k="عدد الأمبيرات" v={`${s.amps} أمبير`} />
      <SheetRow k="المبلغ المستحق" v={money(left)} />
      {!custom ? <>
        <Check label="طباعة الوصل تلقائياً بعد التسديد" checked={print} onChange={setPrint} surface />
        {canCustom && <Btn kind="out round" full onClick={() => setCustom(true)}>تسديد مخصص</Btn>}
        <Btn kind="round" full onClick={() => (left > 0 ? onSave(left, '', 'PARTIAL', print) : setErr('لا يوجد مبلغ مطلوب'))}>{'تسديد ' + money(left)}</Btn>
      </> : <>
        {canCustom && <div className="row gap6" style={{ flexWrap: 'wrap' }}>
          {KINDS.map(([k, l]) => <button key={k} className={`chip ${kind === k ? 'on' : ''}`} onClick={() => { setKind(k); setErr(''); if (k === 'FREE') setAmount(''); else if (!amount && left > 0) setAmount(String(left)) }}>{l}</button>)}
        </div>}
        <div className="sub small">{kind === 'PARTIAL' ? 'يُسجَّل المبلغ المدفوع، والباقي يبقى ديناً على المشترك.' : kind === 'CUT' ? 'يُسجَّل المبلغ المدفوع، ويُعفى المشترك من الباقي فلا يُحسب ديناً.' : 'يُسدَّد المطلوب كاملاً بلا استلام أي مبلغ.'}</div>
        {kind !== 'FREE' && <Field label="المبلغ المدفوع" value={amount} onChange={v => { setAmount(v.slice(0, 10)); setErr('') }} num />}
        <b style={{ fontSize: '.875rem' }}>{kind === 'PARTIAL' ? `المتبقي بعد التسديد: ${money(after)}` : kind === 'CUT' ? `المعفى من الباقي: ${money(Math.max(left - a, 0))}` : `المعفى: ${money(left)}`}</b>
        <Field label="ملاحظة (اختياري)" value={note} onChange={setNote} />
        {kind !== 'FREE' && <Check label="طباعة الوصل تلقائياً" checked={print} onChange={setPrint} surface />}
        <div className="row gap10">
          <Btn kind="out round" onClick={() => { setCustom(false); setErr('') }} style={{ flex: 1 }}>رجوع</Btn>
          <Btn kind="round" style={{ flex: 1 }} onClick={() => {
            if (kind === 'FREE' && left <= 0) setErr('لا يوجد مبلغ مطلوب')
            else if (kind !== 'FREE' && a <= 0) setErr('اكتب مبلغاً صحيحاً')
            else if (kind === 'CUT' && a > left) setErr('المبلغ أكبر من المطلوب')
            else onSave(a, note.trim(), kind, print)
          }}>تسجيل</Btn>
        </div>
      </>}
      {err && <div className="err small">{err}</div>}
    </Sheet>
  )
}

/** Saves a payment of the chosen kind. Write-offs are stored as marked payments that never count as money. */
export async function recordPayment(b: Book, s: SubscriberE, month: string, left: number, amount: number, note: string, kind: PayKind, print: boolean): Promise<PaymentE | null> {
  const now = Date.now()
  const cash = kind === 'FREE' ? 0 : amount
  const waive = kind === 'PARTIAL' ? 0 : kind === 'CUT' ? Math.max(left - amount, 0) : left
  let made: PaymentE | null = null
  if (cash > 0) { made = { id: uuid(), subscriberId: s.id, amount: cash, month, note, createdAt: now, createdBy: Me.id, ...baseRow(now) }; await put('payments', made) }
  if (waive > 0) {
    const tag = WAIVE_MARK + ' ' + (kind === 'FREE' ? 'تسديد مجاني' : 'تسديد مقطوع') + (note ? ' - ' + note : '')
    const w: PaymentE = { id: uuid(), subscriberId: s.id, amount: waive, month, note: tag, createdAt: now + 1, createdBy: Me.id, ...baseRow(now + 1) }
    await put('payments', w); if (!made) made = w
  }
  ActLog.add(kind === 'PARTIAL' ? `دفعة ${money(cash)} من ${s.name}` : kind === 'CUT' ? `تسديد مقطوع ${money(cash)} من ${s.name} (أُعفي ${money(waive)})` : `تسديد مجاني ${money(waive)} لـ ${s.name}`)
  const rest = Math.max(b.debtTotal(s) - cash - waive, 0)
  if (print && cash > 0 && lp.printer() !== '') {
    const t = receiptText('مولدة بلس', s.name, money(cash), monthLabel(month), { serial: s.serial, amps: s.amps, ampPrice: b.priceAt(s.typeId, month), debt: rest, sub: s, book: b, at: made?.createdAt ?? now, payType: kind === 'CUT' ? 'تسديد مقطوع' : '' })
    toast(await printText(t, s.token ? STATEMENT_URL + s.token : null))
  }
  if (cash > 0 && s.phone.trim() && lp.waOn() && lp.waAfterPay() && Me.can('wa')) {
    const msg = lp.payTemplate().replace('{الاسم}', s.name).replace('{المبلغ}', money(cash)).replace('{الشهر}', monthLabel(month)).replace('{المتبقي}', money(rest))
    openLink(waLink(s.phone, msg))
  }
  return made
}

export function ReceiptSheet({ p, s, typeName, ampPrice, due, who, canCancel, text, onCancel, onClose, locked, onAdjust }: {
  p: PaymentE; s: SubscriberE; typeName: string; ampPrice: number; due: number; who: string; canCancel: boolean; text: string
  onCancel: () => void; onClose: () => void; locked: boolean; onAdjust?: (() => void) | null
}) {
  const w = isWaive(p)
  const d = new Date(p.createdAt)
  const date = `${d.getFullYear()}/${String(d.getMonth() + 1).padStart(2, '0')}/${String(d.getDate()).padStart(2, '0')} - ${d.toLocaleTimeString('ar-IQ', { hour: '2-digit', minute: '2-digit' })}`
  const kindText = !w && p.amount >= due && due > 0 ? 'تسديد كامل' : w ? (p.note.replace(WAIVE_MARK, '').trim().split(' - ')[0] || 'إعفاء') : 'تسديد جزئي'
  const [preview, setPreview] = useState(false)
  const qr = s.token ? STATEMENT_URL + s.token : null
  const share = () => (s.phone.trim() ? openLink(waLink(s.phone, receiptPlain(text))) : shareText(receiptPlain(text)))
  return (
    <Sheet onClose={onClose}>
      <div className="row"><h3 className="w1">وصل السداد</h3><button style={{ fontSize: '1.25rem', padding: 8 }} onClick={() => shareText(receiptPlain(text))}>↗</button><button style={{ fontSize: '1.25rem', padding: 8 }} onClick={onClose}>✕</button></div>
      <SheetRow k="اسم المشترك" v={s.name} />
      {typeName && <SheetRow k="الاشتراك" v={typeName} />}
      {p.month.length >= 7 && <SheetRow k="شهر التسعيرة" v={mm(p.month)} />}
      {ampPrice > 0 && <SheetRow k="سعر الأمبير" v={money(ampPrice)} />}
      <SheetRow k="عدد الأمبيرات" v={`${s.amps} أمبير`} />
      {due > 0 && <SheetRow k="المبلغ المستحق" v={money(due)} />}
      <SheetRow k={w ? 'المبلغ المعفى' : 'المبلغ المسدد'} v={money(p.amount)} />
      {!w && <SheetRow k="طريقة الدفع" v="نقداً" />}
      <SheetRow k="نوع التسديد" v={kindText} />
      <SheetRow k="تاريخ التسديد" v={date} />
      <SheetRow k="رقم الوصل" v={String(p.createdAt % 1000000).padStart(6, '0')} />
      {who && <SheetRow k="سدد بواسطة" v={who} />}
      {p.note && !w && <SheetRow k="ملاحظة" v={p.note} />}
      {locked && <>
        <div className="sec">{OldPay.LOCK_TEXT}</div>
        {onAdjust ? <Btn kind="out round" full onClick={onAdjust}>دفعة تعديل</Btn> : <div className="sec">لتصحيحها راجع صاحب المولدة.</div>}
      </>}
      {canCancel && !locked && <Btn kind="out round danger" full onClick={onCancel}>إلغاء الوصل</Btn>}
      <WaBtn onClick={share}>إرسال الوصل على الوتساب</WaBtn>
      <Btn kind="out round" full onClick={async () => { toast(await printText(text, qr)) }}>طباعة الوصل</Btn>
      <Btn kind="tonal" full onClick={() => setPreview(true)}>معاينة الوصل</Btn>
      {preview && <ReceiptPreview text={text} qr={qr} onClose={() => setPreview(false)} />}
    </Sheet>
  )
}

export function ReceiptPreview({ text, qr, onClose }: { text: string; qr: string | null; onClose: () => void }) {
  const [url, setUrl] = useState('')
  useEffect(() => { renderReceipt(text, qr, paperDots()).then(c => setUrl(c.toDataURL('image/png'))) }, [text, qr])
  return (
    <Sheet title="معاينة الوصل" onClose={onClose}>
      <div className="receipt-prev">{url ? <img src={url} style={{ width: '100%' }} alt="" /> : <div className="center pad"><span className="spin" /></div>}</div>
      <Btn full kind="round" onClick={onClose}>إغلاق</Btn>
    </Sheet>
  )
}

export function QrSheet({ link, token, onClose }: { link: string; token: string; onClose: () => void }) {
  const [img, setImg] = useState('')
  useEffect(() => { QRCode.toDataURL(link, { width: 520, margin: 1 }).then(setImg) }, [link])
  return (
    <Sheet title="QR Code" onClose={onClose}>
      <div className="col center gap12">
        <div style={{ background: '#fff', padding: 10, borderRadius: 16 }}>{img && <img src={img} width={250} height={250} alt="" />}</div>
        <b>{token}</b><div>امسح الكود لعرض كشف حساب المشترك ودفعاته</div>
      </div>
      <Btn kind="out round" full onClick={() => navigator.clipboard?.writeText(link).then(() => toast('تم النسخ'))}>نسخ الكود</Btn>
      <Btn kind="out round" full onClick={() => shareText('رابط كشف حسابك ودفعاتك: ' + link)}>مشاركة الرابط</Btn>
      <Btn kind="round" full onClick={onClose}>اغلاق</Btn>
    </Sheet>
  )
}

const debtLabel = (d: DebtRow) => {
  const day = d.month.length >= 10 ? +d.month.slice(8, 10) + '/' + +d.month.slice(5, 7) + '/' + d.month.slice(0, 4) : d.month
  return d.manualId ? 'دين ' + day + (d.note ? ` (${d.note})` : '') : monthLabel(d.month.slice(0, 7))
}

/** Pays several debts together. Oldest first; choosing a debt selects it with every older one. */
export function MultiPaySheet({ s, b, debts, onClose }: { s: SubscriberE; b: Book; debts: DebtRow[]; onClose: () => void }) {
  const [upTo, setUpTo] = useState(debts.length - 1)
  const chosen = debts.slice(0, upTo + 1), total = chosen.reduce((n, d) => n + d.left, 0)
  const [amount, setAmount] = useState(String(total))
  useEffect(() => setAmount(String(total)), [upTo]) // eslint-disable-line
  const [note, setNote] = useState(''); const [err, setErr] = useState('')
  const [kind, setKind] = useState<PayKind>('PARTIAL')
  const [saved, setSaved] = useState<{ made: PaymentE[]; after: number; waived: number } | null>(null)
  const canCustom = !Me.accountant || Me.can('paycustom')
  const pick = (i: number) => setUpTo(i === upTo && i > 0 ? i - 1 : i)
  if (saved) {
    const { made, after, waived } = saved
    const t = multiReceiptText(b, s, made, after)
    return (
      <Sheet onClose={onClose}>
        <h3>تم التسديد ✓</h3>
        {made.length > 0 && <>
          <b>{`وصل رقم ${receiptNoOf(made[0].createdAt)} • ${money(made.reduce((n, p) => n + p.amount, 0))}`}</b>
          {[...made].sort((a, c) => (a.month < c.month ? -1 : 1)).map(p => <div key={p.id}>• {monthLabel(p.month.slice(0, 7))}: {money(p.amount)}</div>)}
        </>}
        {waived > 0 && <div className="sub">المعفى: {money(waived)}</div>}
        <div className="sub">المتبقي على المشترك: {money(after)}</div>
        {made.length > 0 && <>
          <Btn full kind="round" onClick={async () => toast(await printText(t, s.token ? STATEMENT_URL + s.token : null))}>طباعة الوصل</Btn>
          <WaBtn onClick={() => (s.phone.trim() ? openLink(waLink(s.phone, receiptPlain(t))) : shareText(receiptPlain(t)))}>إرسال الوصل على الوتساب</WaBtn>
        </>}
        <Btn full kind="out round" onClick={onClose}>إغلاق</Btn>
      </Sheet>
    )
  }
  const save = async () => {
    const a = kind === 'FREE' ? 0 : +amount
    if (kind !== 'FREE' && !(a > 0)) { setErr('اكتب مبلغاً صحيحاً'); return }
    if (a > total) { setErr('المبلغ أكبر من مجموع الديون المحددة'); return }
    const now = Date.now(); let rest = a
    const made: PaymentE[] = [], waives: PaymentE[] = []
    const clearAll = kind !== 'PARTIAL'
    const tag = WAIVE_MARK + ' ' + (kind === 'FREE' ? 'تسديد مجاني' : 'تسديد مقطوع') + (note.trim() ? ' - ' + note.trim() : '')
    for (const d of chosen) {
      const p = Math.min(rest, d.left); rest -= p
      if (p > 0) made.push({ id: uuid(), subscriberId: s.id, amount: p, month: d.month.slice(0, 7), note: note.trim(), createdAt: now, createdBy: Me.id, ...baseRow(now) })
      const w = clearAll ? d.left - p : 0
      if (w > 0) waives.push({ id: uuid(), subscriberId: s.id, amount: w, month: d.month.slice(0, 7), note: tag, createdAt: now + 1, createdBy: Me.id, ...baseRow(now + 1) })
      if (!clearAll && rest <= 0) break
    }
    const waived = waives.reduce((n, p) => n + p.amount, 0)
    const after = Math.max(b.debtTotal(s) - a - waived, 0)
    for (const p of [...made, ...waives]) await put('payments', p)
    ActLog.add(`${KINDS.find(k => k[0] === kind)![1]} متعدد ${money(a)} من ${s.name} (${chosen.length} دين${made.length ? '، وصل ' + receiptNoOf(now) : ''}${waived > 0 ? '، أُعفي ' + money(waived) : ''})`)
    setSaved({ made, after, waived })
    if (made.length && lp.autoPrint() && lp.printer() !== '') toast(await printText(multiReceiptText(b, s, made, after), s.token ? STATEMENT_URL + s.token : null))
  }
  return (
    <Sheet onClose={onClose}>
      <h3>تسديد متعدد لـ {s.name}</h3>
      <div className="sub small">اختر الدين الذي تريد التسديد حتى وصوله، فيُسدَّد الأقدم أولاً ثم الأحدث.</div>
      {debts.map((d, i) => (
        <div key={i} className="row gap8" style={{ cursor: 'pointer' }} onClick={() => pick(i)}>
          <span className={`box ${i <= upTo ? 'on' : ''}`} /><span className="w1">{debtLabel(d)}</span><b>{money(d.left)}</b>
        </div>
      ))}
      <hr className="divider" style={{ margin: 0 }} />
      <b>مجموع المحدد: {money(total)}</b>
      {canCustom && <>
        <div className="row gap8" style={{ flexWrap: 'wrap' }}>{KINDS.map(([k, l]) => <button key={k} className={`chip ${kind === k ? 'on' : ''}`} onClick={() => { setKind(k); setErr(''); setAmount(String(total)) }}>{l}</button>)}</div>
        <div className="sub small">{kind === 'PARTIAL' ? 'يُسجَّل المبلغ المدفوع، والباقي يبقى ديناً على المشترك.' : kind === 'CUT' ? 'يُسجَّل المبلغ المدفوع، ويُعفى المشترك من باقي الديون المحددة.' : 'تُسدَّد الديون المحددة كاملة بلا استلام أي مبلغ.'}</div>
      </>}
      {kind !== 'FREE' && <Field label={kind === 'CUT' ? 'المبلغ المدفوع' : 'المبلغ المسدد (يمكن تقليله لتسديد جزء)'} value={amount} onChange={v => setAmount(v.slice(0, 10))} num />}
      <Field label="ملاحظة (اختياري)" value={note} onChange={setNote} />
      {err && <div className="err small">{err}</div>}
      <Btn kind="round" full onClick={save}>تسديد</Btn>
    </Sheet>
  )
}

/** Correction entry for a locked payment: enter the amount that was really paid, and the difference is booked today. */
export function AdjustPayDialog({ p, s, onClose }: { p: PaymentE; s: SubscriberE; onClose: () => void }) {
  const [right, setRight] = useState(String(p.amount)); const [reason, setReason] = useState(''); const [err, setErr] = useState('')
  const save = () => {
    if (right === '') { setErr('اكتب المبلغ الصحيح'); return }
    if (!reason.trim()) { setErr('اكتب سبب التعديل'); return }
    const r = +right, d = p.amount - r
    if (d === 0) { setErr('المبلغ نفسه، لا يوجد ما يُعدَّل'); return }
    const now = Date.now(), why = `تعديل دفعة قديمة (${money(p.amount)} ← ${money(r)}): ${reason.trim()}`
    guard('دفعة تعديل', async () => {
      if (d > 0) { const x: DebtE = { id: uuid(), subscriberId: s.id, amount: d, date: ymd(now), note: why, ...baseRow(now) }; await put('manual_debts', x) }
      else await put('payments', { id: uuid(), subscriberId: s.id, amount: -d, month: currentMonth(), note: why, createdAt: now, createdBy: Me.id, ...baseRow(now) } as PaymentE)
      ActLog.add(`دفعة تعديل لـ ${s.name}: ${money(p.amount)} ← ${money(r)}`)
      onClose()
    })
  }
  return (
    <Dialog title="دفعة تعديل" onClose={onClose} actions={<><Btn kind="text" onClick={save}>حفظ</Btn><Btn kind="text" onClick={onClose}>إلغاء</Btn></>}>
      <div>{`الدفعة المسجلة: ${money(p.amount)}. اكتب المبلغ الصحيح الذي دفعه ${s.name} (اكتب 0 إذا كانت الدفعة خطأ كلها). يُسجَّل الفرق اليوم ولا يتغير السجل القديم.`}</div>
      <Field label="المبلغ الصحيح" value={right} onChange={v => setRight(v.slice(0, 10))} num />
      <Field label="سبب التعديل" value={reason} onChange={setReason} />
      {err && <div className="err">{err}</div>}
    </Dialog>
  )
}

export { softDelete, touch, db }
