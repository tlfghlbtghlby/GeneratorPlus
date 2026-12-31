import { useEffect, useMemo, useState } from 'react'
import { Me, api } from '../lib/api'
import { put, nextSerial, softDelete, touch } from '../lib/db'
import { OldPay } from '../lib/oldpay'
import { ActLog, lp, reminderText } from '../lib/prefs'
import { STATEMENT_URL, multiReceiptText, receiptText } from '../lib/receipt'
import { CREDIT_MARK, CREDIT_OUT, DebtE, DebtRow, Note, PaymentE, SubscriberE, WAIVE_MARK, autoFrom, creditSigned, isOff, isWaive, plainNote, withOff } from '../lib/types'
import { PHONE_RULE, money, monthLabel, phoneLen, uuid, waLink, ymd } from '../lib/util'
import { ActionCard, Btn, Card, Check, DateSelects, Dialog, Empty, Field, PageTop, Sheet, guard, toast, useChunk } from './kit'
import { InfoRow, PAY_STATES, PayStateKey, copyText, openLink, payState, shareText } from './common'
import { AdjustPayDialog, MultiPaySheet, PaymentSheet, QrSheet, ReceiptSheet, recordPayment } from './pay'
import { useApp } from './ctx'

const showDate = (m: string) => m.length >= 10 ? +m.slice(8, 10) + '/' + +m.slice(5, 7) + '/' + m.slice(0, 4) : +m.slice(5, 7) + '/' + m.slice(0, 4)
const base = (now: number) => ({ updatedAt: now, deletedAt: null, dirty: true, pushed: false, attempts: 0 })

type SortKey = 'SERIAL' | 'NAME' | 'AMPS' | 'DEBT' | 'BOARD'
const SORTS: [SortKey, string][] = [['SERIAL', 'رقم الجوزة'], ['NAME', 'الاسم'], ['AMPS', 'الأمبير'], ['DEBT', 'مقدار الدين'], ['BOARD', 'البورد']]
interface View { sort: SortKey; desc: boolean; boards: string[]; states: PayStateKey[] }
const V0: View = { sort: 'SERIAL', desc: false, boards: [], states: [] }
const viewActive = (v: View) => v.boards.length > 0 || v.states.length > 0 || v.sort !== 'SERIAL' || v.desc

export function SubscribersTab({ readOnly, canAdd }: { readOnly: boolean; canAdd: boolean }) {
  const { book: b } = useApp()
  const [q, setQ] = useState('')
  const [openId, setOpenId] = useState<string | null>(null)
  const [adding, setAdding] = useState(false)
  const [view, setView] = useState<View>(V0)
  const [vs, setVs] = useState(false)
  const [notes, setNotes] = useState<Note[]>([])
  const [notesOpen, setNotesOpen] = useState(false)
  useEffect(() => { api.notes().then(n => setNotes(n.filter(x => x.at >= +(localStorage.getItem('gp_installed') ?? 0)))).catch(() => {}) }, [])
  const unread = notes.filter(n => !n.read).length
  const stateOf = useMemo(() => Object.fromEntries(b.subs.map(s => [s.id, payState(b, s)])), [b])
  const debtOf = useMemo(() => Object.fromEntries(b.subs.map(s => [s.id, b.debtTotal(s)])), [b])
  const boardName = useMemo(() => Object.fromEntries(b.boards.map(x => [x.id, x.name])), [b])
  const list = useMemo(() => {
    const ql = q.trim().toLowerCase()
    let l = b.subs.filter(s => !ql || s.name.toLowerCase().includes(ql) || s.phone.includes(q) || String(s.serial) === ql)
      .filter(s => !view.boards.length || view.boards.includes(s.boardId))
      .filter(s => !view.states.length || view.states.includes(stateOf[s.id]))
    const cmp = (x: SubscriberE, y: SubscriberE): number => {
      switch (view.sort) {
        case 'SERIAL': return x.serial - y.serial
        case 'NAME': return x.name.localeCompare(y.name, 'ar')
        case 'AMPS': return x.amps - y.amps
        case 'DEBT': return (debtOf[x.id] ?? 0) - (debtOf[y.id] ?? 0)
        case 'BOARD': return (boardName[x.boardId] ?? '').localeCompare(boardName[y.boardId] ?? '', 'ar') || x.serial - y.serial
      }
    }
    l = [...l].sort(cmp); if (view.desc) l.reverse()
    // while searching, the closest match comes first (exact name/number, then a name that contains it, then a phone number); the chosen order is kept inside each group
    if (ql) {
      const rank = (s: SubscriberE) => (s.name.toLowerCase() === ql || String(s.serial) === ql || s.name.toLowerCase().split(' ').includes(ql) ? 0 : s.name.toLowerCase().includes(ql) ? 1 : 2)
      l = l.map((s, i) => ({ s, i })).sort((a, b) => rank(a.s) - rank(b.s) || a.i - b.i).map(x => x.s)
    }
    return l
  }, [b, q, view, stateOf, debtOf, boardName])
  const ch = useChunk(list, 40, q + JSON.stringify(view))

  if (openId && b.subs.some(s => s.id === openId)) return <SubscriberPage id={openId} readOnly={readOnly} onBack={() => setOpenId(null)} />
  if (adding) return <SubscriberForm cur={null} onClose={() => setAdding(false)} />
  const allBoards = view.boards.length === 0

  return (
    <div className="col w1" style={{ minHeight: 0, flex: 1, padding: 'calc(12px + var(--sat)) 16px 12px', gap: 8 }}>
      <div className="row">
        <img src="/company_logo.png" width={52} height={52} style={{ borderRadius: 12 }} alt="شركة الفكر الحديث" />
        <div className="sp" />
        <button style={{ position: 'relative', fontSize: '1.5rem', padding: 8 }} onClick={() => setNotesOpen(true)}>🔔{unread > 0 && <span className="badge" style={{ position: 'absolute', top: 0, left: 0 }}>{unread}</span>}</button>
      </div>
      {b.boards.length > 0 && (
        <div className="tabs" style={{ background: 'var(--sv)', borderRadius: 18, padding: '6px 10px', alignItems: 'center' }}>
          <span style={{ fontSize: '1.25rem', padding: '0 6px' }}>🗂</span>
          {[['', 'الكل'] as [string, string], ...b.boards.map(x => [x.id, x.name] as [string, string])].map(([id, name]) => {
            const on = id === '' ? allBoards : view.boards.length === 1 && view.boards[0] === id
            return (
              <button key={id} onClick={() => setView({ ...view, boards: id ? [id] : [] })} style={{ padding: '8px 14px', flex: 'none', textAlign: 'center' }}>
                <div style={{ fontWeight: on ? 700 : 400, color: on ? 'var(--primary)' : undefined }}>{name}</div>
                <div style={{ margin: '4px auto 0', height: 3, width: on ? 36 : 0, background: 'var(--primary)', borderRadius: 2 }} />
              </button>)
          })}
        </div>
      )}
      <div className="row gap8">
        <label className="field w1 sq" style={{ display: 'block' }}>
          <input style={{ borderRadius: 20, paddingRight: 44 }} value={q} onChange={e => setQ(e.target.value)} placeholder="ابحث عن مشترك..." />
          <span style={{ position: 'absolute', right: 14, top: 15 }}>🔍</span>
        </label>
        <button className={`btn ${viewActive(view) ? 'tonal' : 'out'}`} style={{ minWidth: 48, padding: 0, borderRadius: 14, fontSize: '1.25rem' }} onClick={() => setVs(true)}>⇅</button>
      </div>
      <div className="row" style={{ justifyContent: 'space-evenly' }}>
        {(['OWES', 'PARTIAL', 'PAID', 'FREE', 'OFF'] as PayStateKey[]).map(k => (
          <div key={k} className="row gap4"><span style={{ width: 10, height: 10, borderRadius: 5, background: PAY_STATES[k].color }} /><span className="sub" style={{ fontSize: '.6875rem' }}>{PAY_STATES[k].label}</span></div>
        ))}
      </div>
      <div className="col w1" style={{ border: '1px solid color-mix(in srgb, var(--outline) 50%, transparent)', minHeight: 0, flex: 1 }}>
        <div className="row" style={{ background: 'var(--sv)', padding: '12px 0', fontWeight: 700, textAlign: 'center' }}>
          <div style={{ flex: .13 }}>ر.ج</div><div style={{ flex: .47 }}>اسم المشترك</div><div style={{ flex: .18 }}>أمبير</div><div style={{ flex: .22 }}>رابط</div>
        </div>
        <div className="scroll">
          {list.length === 0 && <Empty>لا يوجد مشتركون بعد</Empty>}
          {ch.items.map(s => (
            <div key={s.id} className="row srow" style={{ borderTop: '.5px solid color-mix(in srgb, var(--outline) 50%, transparent)', textAlign: 'center', cursor: 'pointer', alignItems: 'stretch' }} onClick={() => setOpenId(s.id)}>
              <div className="center" style={{ flex: .13, background: PAY_STATES[stateOf[s.id] ?? 'PAID'].color, color: '#fff', fontWeight: 700, fontSize: '.9375rem', padding: '14px 0', display: 'flex' }}>{s.serial}</div>
              <div className="ell" style={{ flex: .47, padding: '14px 4px', ...(isOff(s) ? { color: 'var(--on-surface-variant, #5F6368)' } : {}) }}>{s.name}{isOff(s) && <div style={{ fontSize: '.6875rem', fontWeight: 700 }}>غير مفعل</div>}</div>
              <div style={{ flex: .18, padding: '14px 0' }}>{s.amps}</div>
              {s.token
                ? <div style={{ flex: .22, padding: '14px 0', color: 'var(--primary)', fontSize: '.8125rem', textDecoration: 'underline' }} onClick={e => { e.stopPropagation(); shareText('رابط كشف حسابك ودفعاتك: ' + STATEMENT_URL + s.token) }}>مشاركة</div>
                : <div style={{ flex: .22, padding: '14px 0' }}>—</div>}
            </div>
          ))}
          {ch.more}
        </div>
      </div>
      {canAdd && <Btn kind="round" full onClick={() => setAdding(true)}>إضافة مشترك</Btn>}
      {vs && <SubViewSheet v={view} setV={setView} onClose={() => setVs(false)} />}
      {notesOpen && <NotesDialog notes={notes} onUpdate={setNotes} onClose={() => setNotesOpen(false)} />}
    </div>
  )
}

function SubViewSheet({ v, setV, onClose }: { v: View; setV: (v: View) => void; onClose: () => void }) {
  const { book: b } = useApp()
  const tog = <T,>(a: T[], x: T) => (a.includes(x) ? a.filter(y => y !== x) : [...a, x])
  return (
    <Sheet onClose={onClose}>
      <h3>فرز وتصفية المشتركين</h3>
      <b>الفرز</b>
      <div className="row gap8" style={{ flexWrap: 'wrap' }}>{SORTS.map(([k, l]) => <button key={k} className={`chip ${v.sort === k ? 'on' : ''}`} onClick={() => setV({ ...v, sort: k })}>{l}</button>)}</div>
      <div className="row"><span className="w1">من الأكبر إلى الأصغر</span><button className={`sw ${v.desc ? 'on' : ''}`} onClick={() => setV({ ...v, desc: !v.desc })} /></div>
      <b>حالة الدفع</b>
      <div className="row gap8" style={{ flexWrap: 'wrap' }}>
        {(Object.keys(PAY_STATES) as PayStateKey[]).map(k => <button key={k} className={`chip ${v.states.includes(k) ? 'on' : ''}`} onClick={() => setV({ ...v, states: tog(v.states, k) })}><span style={{ width: 10, height: 10, borderRadius: 5, background: PAY_STATES[k].color, marginLeft: 6 }} />{PAY_STATES[k].label}</button>)}
      </div>
      {b.boards.length > 0 && <>
        <b>البوردات (بلا تحديد = الكل)</b>
        <div className="row gap8" style={{ flexWrap: 'wrap' }}>{b.boards.map(x => <button key={x.id} className={`chip ${v.boards.includes(x.id) ? 'on' : ''}`} onClick={() => setV({ ...v, boards: tog(v.boards, x.id) })}>{x.name}</button>)}</div>
      </>}
      <div className="row gap10"><Btn kind="out" full onClick={() => setV(V0)} style={{ flex: 1 }}>إعادة الضبط</Btn><Btn full onClick={onClose} style={{ flex: 1 }}>تم</Btn></div>
    </Sheet>
  )
}

function NotesDialog({ notes, onUpdate, onClose }: { notes: Note[]; onUpdate: (n: Note[]) => void; onClose: () => void }) {
  return (
    <Dialog title="الإشعارات" onClose={onClose} actions={<Btn kind="text" onClick={async () => {
      const ids = notes.filter(n => !n.read).map(n => n.id)
      onClose(); for (const id of ids) await api.markRead(id).catch(() => {}); onUpdate(notes.map(n => ({ ...n, read: true })))
    }}>إغلاق</Btn>}>
      {notes.length === 0 ? <div>لا توجد إشعارات حالياً.</div> : notes.map(n => (
        <div key={n.id} className="card" style={{ background: n.read ? 'var(--surface)' : 'var(--sv)', border: '1px solid color-mix(in srgb, var(--outline) 30%, transparent)', padding: 12 }}>
          <b>{n.title}</b><div style={{ margin: '4px 0' }}>{n.body}</div>
          <div className="sub small">{new Date(n.at).toLocaleString('en-GB')}</div>
          {n.link && <Btn kind="text" onClick={() => openLink(n.link)}>فتح الرابط</Btn>}
        </div>
      ))}
    </Dialog>
  )
}

/** Subscriber info: details, debts (every pricing is its own charge), and payment history. */
export function SubscriberPage({ id, readOnly, onBack }: { id: string; readOnly: boolean; onBack: () => void }) {
  const { book: b, data: dd } = useApp()
  const s = b.subs.find(x => x.id === id)
  const [editing, setEditing] = useState(false), [qr, setQr] = useState(false)
  const [payFor, setPayFor] = useState<DebtRow | null>(null), [debtOpt, setDebtOpt] = useState<DebtRow | null>(null)
  const [addDebt, setAddDebt] = useState(false), [multi, setMulti] = useState(false)
  const [detail, setDetail] = useState<PaymentE | null>(null), [adjust, setAdjust] = useState<PaymentE | null>(null)
  const [showGone, setShowGone] = useState(false), [credit, setCredit] = useState<'out' | 'use' | null>(null)
  useEffect(() => { if (!s) onBack() }, [s]) // eslint-disable-line
  if (!s) return null
  if (editing) return <SubscriberForm cur={s} onClose={() => setEditing(false)} onDeleted={onBack} />
  const all = b.charges(s), debts = all.filter(c => c.left > 0)
  const myPays = [...b.pays, ...b.waives].filter(p => p.subscriberId === s.id).sort((x, y) => y.createdAt - x.createdAt)
  const cancelled = dd.binPays.filter(p => p.subscriberId === s.id)
  const type = b.types.find(t => t.id === s.typeId)
  const d0 = new Date(s.createdAt), date = `${String(d0.getDate()).padStart(2, '0')}/${String(d0.getMonth() + 1).padStart(2, '0')}/${d0.getFullYear()}`
  const link = s.token ? STATEMENT_URL + s.token : ''
  const gone = b.removedFor(s), goneMonths = b.removedMonths(s)
  const bd = b.boards.find(x => x.id === s.boardId), fz = b.fuses.find(x => x.id === s.fuseId)

  return (
    <div className="page">
      <PageTop title="معلومات المشترك" onBack={onBack} actions={<>
        {(!readOnly || Me.can('editsub')) && <button style={{ fontSize: '1.3rem', padding: 10 }} onClick={() => setEditing(true)}>✏️</button>}
        {link && <button style={{ fontSize: '1.5rem', padding: 10 }} onClick={() => setQr(true)}>▦</button>}
      </>} />
      <div className="scroll">
        <Card v style={{ borderRadius: 22 }}>
          <InfoRow icon="👤" k="اسم المشترك" v={s.name} />
          {bd && <InfoRow icon="🔌" k="البورد" v={bd.name} />}
          {fz && <InfoRow icon="🔋" k="الفيز" v={fz.name} />}
          <InfoRow icon="#" k="رقم الجوزة" v={s.serial} />
          {s.houseNumber.trim() && <InfoRow icon="🏠" k="رقم الدار" v={s.houseNumber} />}
          <InfoRow icon="⚡" k="عدد الامبيرات" v={s.giftAmps > 0 ? `${s.amps} + ${s.giftAmps} هدية` : s.amps} />
          {s.isFree && <InfoRow icon="🆓" k="نوع الاشتراك" v="مجاني" />}
          {s.fixedAmount > 0 && <InfoRow icon="💵" k="مبلغ شهري ثابت" v={money(s.fixedAmount)} />}
          <InfoRow icon="🧩" k="الاشتراك" v={type?.name ?? '—'} />
          {s.phone.trim() && Me.can('phones') && <InfoRow icon="📞" k="الهاتف" v={<span className="ltr">{s.phone}</span>} />}
          <InfoRow icon="📋" k="حالة الاشتراك" v={isOff(s) ? 'غير مفعل' : 'مفعل'} color={isOff(s) ? '#5F6368' : '#4CAF50'} />
          <InfoRow icon="📅" k="تاريخ الاشتراك" v={date} />
          {plainNote(s.note).trim() && <InfoRow icon="📝" k="ملاحظة" v={plainNote(s.note)} />}
          {s.phone.trim() && lp.waOn() && Me.can('wa') && Me.can('phones') && <div style={{ marginTop: 10 }}>
            <Btn full kind="round" style={{ background: '#25D366', color: '#fff', fontSize: '1rem' }} onClick={() => openLink(waLink(s.phone, reminderText(s.name, money(b.debtTotal(s)), monthLabel(b.month))))}>ارسال رسالة على الوتساب</Btn></div>}
        </Card>
        <Card v style={{ borderRadius: 22 }}>
          <div className="row gap12">
            <div style={{ width: 48, height: 48, borderRadius: 16, background: 'color-mix(in srgb, var(--primary) 18%, transparent)', fontSize: '1.4rem' }} className="center row">👛</div>
            <b className="w1" style={{ fontSize: '1.0625rem' }}>الرصيد</b>
            <b style={{ background: 'color-mix(in srgb, var(--primary) 20%, transparent)', borderRadius: 16, padding: '12px 16px' }}>{money(b.balanceOf(s))}</b>
          </div>
          {!readOnly && Me.can('pay') && b.balanceOf(s) > 0 && <div className="row gap6" style={{ marginTop: 10 }}>
            <Btn kind="out" size="sm" onClick={() => setCredit('out')}>سحب من الرصيد</Btn>
            {!b.creditNet && autoFrom(s.note) && b.creditLedger(s) > 0 && b.debtTotal(s) > 0 && <Btn kind="out" size="sm" onClick={() => setCredit('use')}>تسديد من الرصيد</Btn>}
          </div>}
          {b.ledgerOf(s).length > 0 && <div className="col gap6" style={{ marginTop: 10 }}>
            <span className="sub small">سجل الرصيد</span>
            {b.ledgerOf(s).slice(0, 12).map(p => <div key={p.id} className="row gap6 small">
              <span className="w1">{ymd(p.createdAt)} · {p.note.replace(CREDIT_OUT, '').replace(CREDIT_MARK, '').trim() || 'رصيد'}</span>
              <b style={{ color: creditSigned(p) < 0 ? '#C0392B' : '#2E7D32' }}>{creditSigned(p) < 0 ? '−' : '+'}{money(p.amount)}</b></div>)}
          </div>}
        </Card>
        <div className="row gap6">
          <b className="w1" style={{ fontSize: '1.125rem' }}>سجل المستحقات</b>
          {debts.length >= 2 && Me.can('pay') && <Btn kind="out" size="sm" onClick={() => setMulti(true)}>تسديد متعدد</Btn>}
          {!readOnly && <Btn kind="out" size="sm" onClick={() => setAddDebt(true)}>اضافة دين</Btn>}
        </div>
        {debts.length === 0 && (
          <div className="col center" style={{ padding: '14px 0', gap: 10 }}>
            <div className="center row" style={{ width: 52, height: 52, borderRadius: 26, background: '#4CAF50', color: '#fff', fontSize: '1.75rem' }}>✓</div>
            <b style={{ fontSize: '1.125rem' }}>لا توجد ديون! رائع!</b><span className="sub">لا توجد اي ديون مستحقة لهذا المشترك</span>
          </div>)}
        {debts.map(d => (
          <ActionCard key={'d' + d.month + d.due + (d.manualId ?? '')} icon={d.manualId ? '✍' : '📅'} title={showDate(d.month)}
            sub={`المتبقي ${money(d.left)}${d.paid > 0 ? ` • مسدد ${money(d.paid)}` : ''}${d.note ? ` • ${d.note}` : ''}`} button="تسديد" danger
            onClick={() => { if (d.manualId && !readOnly) setDebtOpt(d); else if (Me.can('pay')) setPayFor(d) }} />))}
        {gone.length > 0 && <>
          <Btn kind="out" full onClick={() => setShowGone(!showGone)}>{(showGone ? 'إخفاء' : 'عرض') + ` التسعيرات المحذوفة (${gone.length})`}</Btn>
          {showGone && gone.map(d => <ActionCard key={'g' + d.month + d.due} icon="🗑" title={showDate(d.month)} sub={`المبلغ ${money(d.due)}`} button="محذوفة" struck note="تم حذفها من قبل المالك" onClick={() => {}} />)}
        </>}
        <b style={{ fontSize: '1.125rem', marginTop: 4 }}>سجل التسديد</b>
        {myPays.length === 0 && <div className="sub">لا توجد دفعات بعد</div>}
        {myPays.map(p => {
          const dead = goneMonths.has(p.month.slice(0, 7)), w = isWaive(p)
          return <ActionCard key={'p' + p.id} icon={w ? '⊘' : '✓'} title={(w ? 'إعفاء ' : '') + money(p.amount)}
            sub={showDate(p.month) + (w ? ' • ' + p.note.replace(WAIVE_MARK, '').trim() : '')} struck={dead}
            note={dead ? 'حُذفت تسعيرة هذا الشهر من قبل المالك، والمبلغ محسوب في رصيده' : ''} onClick={() => setDetail(p)} />
        })}
        {cancelled.length > 0 && <>
          <b style={{ fontSize: '1.125rem', marginTop: 4 }}>الوصولات الملغية</b>
          {cancelled.map(p => <ActionCard key={'x' + p.id} icon="✕" title={money(p.amount)} sub={showDate(p.month)} onClick={() => setDetail(p)} />)}
        </>}
      </div>

      {qr && link && <QrSheet link={link} token={s.token} onClose={() => setQr(false)} />}
      {multi && <MultiPaySheet s={s} b={b} debts={debts} onClose={() => setMulti(false)} />}
      {addDebt && <AddDebtSheet s={s} onClose={() => setAddDebt(false)} />}
      {debtOpt && (
        <Dialog title={'دين ' + showDate(debtOpt.month)} onClose={() => setDebtOpt(null)} actions={<>
          <Btn kind="text" onClick={() => { setPayFor(debtOpt); setDebtOpt(null) }}>تسديد</Btn>
          <Btn kind="text danger" onClick={() => { const d = debtOpt; setDebtOpt(null); guard('حذف دين', async () => { await softDelete('manual_debts', d.manualId!); ActLog.add('حذف دين ' + money(d.due)) }) }}>حذف الدين</Btn>
          <Btn kind="text" onClick={() => setDebtOpt(null)}>إغلاق</Btn></>}>
          <div>{`المبلغ ${money(debtOpt.due)} • المتبقي ${money(debtOpt.left)}`}{debtOpt.note && <div>{debtOpt.note}</div>}</div>
        </Dialog>)}
      {payFor && <PaymentSheet s={s} left={payFor.left} typeName={b.typeName(s)} month={payFor.month.slice(0, 7)} ampPrice={b.priceAt(s.typeId, payFor.month.slice(0, 7))} onClose={() => setPayFor(null)}
        onSave={async (amount, note, kind, print) => { const d = payFor; setPayFor(null); const m = await recordPayment(b, s, d.month.slice(0, 7), d.left, amount, note, kind, print); if (m) setDetail(m) }} />}
      {detail && (() => {
        const p = detail
        const grp = myPays.filter(x => x.createdAt === p.createdAt && x.subscriberId === p.subscriberId)
        const due = all.filter(c => c.month.slice(0, 7) === p.month.slice(0, 7) && !c.manualId).reduce((t, c) => t + c.due, 0)
        const who = !p.createdBy || p.createdBy === Me.owner ? 'المالك' : (Me.names[p.createdBy]?.trim() || 'محاسب')
        const text = grp.length > 1 ? multiReceiptText(b, s, grp, b.debtTotal(s)) :
          receiptText('مولدة+', s.name, money(p.amount), monthLabel(p.month), { serial: s.serial, amps: s.amps, ampPrice: b.priceAt(s.typeId, p.month), debt: b.debtTotal(s), sub: s, book: b, at: p.createdAt, acct: who !== 'المالك' ? who : '' })
        return <ReceiptSheet p={p} s={s} typeName={b.typeName(s)} ampPrice={b.priceAt(s.typeId, p.month)} due={due} who={who} canCancel={!readOnly && !Me.accountant && p.deletedAt == null} text={text}
          onCancel={() => { setDetail(null); guard('إلغاء وصل', async () => { await softDelete('payments', p.id); ActLog.add('إلغاء وصل ' + money(p.amount)) }) }}
          onClose={() => setDetail(null)} locked={OldPay.locked(p)} onAdjust={!readOnly && !Me.accountant && p.deletedAt == null ? () => { setAdjust(p); setDetail(null) } : null} />
      })()}
      {adjust && <AdjustPayDialog p={adjust} s={s} onClose={() => setAdjust(null)} />}
      {credit && <CreditSheet s={s} mode={credit} onClose={() => setCredit(null)} />}
    </div>
  )
}

/** Takes money out of the credit ledger: paid back in cash ('out'), or used to pay the debt ('use'). The ledger only ever gains rows, so nothing is lost when the option is switched. */
function CreditSheet({ s, mode, onClose }: { s: SubscriberE; mode: 'out' | 'use'; onClose: () => void }) {
  const { book: b } = useApp()
  const max = mode === 'use' ? Math.min(b.balanceOf(s), b.debtTotal(s)) : b.balanceOf(s)
  const [amount, setAmount] = useState(String(max)), [err, setErr] = useState('')
  return (
    <Sheet onClose={onClose}>
      <h3>{mode === 'use' ? 'تسديد من الرصيد' : 'سحب من الرصيد'} — {s.name}</h3>
      <div className="sub small">{mode === 'use' ? 'يُخصم المبلغ من الرصيد ويُسدَّد به أقدم دين، ولا يُحسب كنقد جديد.' : 'يُخصم المبلغ من الرصيد عند إعطائه نقداً للمشترك.'} الحد الأعلى {money(max)}.</div>
      <Field label="المبلغ" value={amount} onChange={v => setAmount(v.replace(/\D/g, '').slice(0, 10))} num />
      {err && <div className="err">{err}</div>}
      <Btn kind="round" full onClick={async () => {
        const a = +amount; if (!(a > 0)) { setErr('اكتب المبلغ'); return }
        if (a > max) { setErr('المبلغ أكبر من المتاح: ' + money(max)); return }
        const t = Date.now()
        const row = (id: string, note: string, at: number): PaymentE => ({ id, subscriberId: s.id, amount: a, month: b.month, note, createdAt: at, createdBy: Me.id, ...base(at) })
        if (mode === 'use') await put('payments', row(uuid(), WAIVE_MARK + ' تسديد من الرصيد', t + 1))
        await put('payments', row(uuid(), CREDIT_OUT + (mode === 'use' ? ' تسديد دين' : ' سحب نقدي'), t))
        ActLog.add((mode === 'use' ? 'تسديد من الرصيد ' : 'سحب من الرصيد ') + money(a) + ' — ' + s.name); onClose()
      }}>تأكيد</Btn>
    </Sheet>
  )
}

function AddDebtSheet({ s, onClose }: { s: SubscriberE; onClose: () => void }) {
  const now = new Date()
  const [amount, setAmount] = useState(''), [note, setNote] = useState('')
  const [dd, setDd] = useState(now.getDate()), [mm, setMm] = useState(now.getMonth() + 1), [yy, setYy] = useState(now.getFullYear())
  const [err, setErr] = useState('')
  return (
    <Sheet onClose={onClose}>
      <h3>اضافة دين لـ {s.name}</h3>
      <Field label="مبلغ الدين" value={amount} onChange={v => setAmount(v.slice(0, 10))} num />
      <DateSelects y={yy} m={mm} d={dd} setY={setYy} setM={setMm} setD={setDd} years={Array.from({ length: 8 }, (_, i) => now.getFullYear() + 1 - i)} />
      <Field label="ملاحظة (اختياري)" value={note} onChange={setNote} />
      {err && <div className="err">{err}</div>}
      <Btn kind="round" full onClick={async () => {
        const a = +amount; if (!(a > 0)) { setErr('اكتب مبلغ الدين'); return }
        const last = new Date(yy, mm, 0).getDate(), key = `${String(yy).padStart(4, '0')}-${String(mm).padStart(2, '0')}-${String(Math.min(dd, last)).padStart(2, '0')}`
        const t = Date.now(); const d: DebtE = { id: uuid(), subscriberId: s.id, amount: a, date: key, note: note.trim(), ...base(t) }
        await put('manual_debts', d); ActLog.add(`اضافة دين ${money(a)} على ${s.name}`); onClose()
      }}>اضافة</Btn>
    </Sheet>
  )
}

function FormField({ icon, label, value, onChange, number, max = 100, lines = 1, counter, phone }: { icon: string; label: string; value: string; onChange: (v: string) => void; number?: boolean; max?: number; lines?: number; counter?: boolean; phone?: boolean }) {
  const lim = phone ? phoneLen(value) : max
  return (
    <Field label={label} value={value} multiline={lines > 1} rows={lines} num={number || phone} sq={false}
      onChange={v => onChange(phone ? v.replace(/\D/g, '').slice(0, phoneLen(v.replace(/\D/g, ''))) : v.slice(0, max))}
      right={<span style={{ fontSize: '1.25rem' }}>{icon}</span>} hint={counter ? `${value.length}/${lim}` : undefined} />
  )
}

/** Full-screen page for adding (cur == null) or editing a subscriber. */
export function SubscriberForm({ cur, onClose, onDeleted, presetBoard = '', presetFuse = '' }: { cur: SubscriberE | null; onClose: () => void; onDeleted?: () => void; presetBoard?: string; presetFuse?: string }) {
  const { book: b } = useApp()
  const c0 = new Date(cur?.createdAt ?? Date.now())
  const [name, setName] = useState(cur?.name ?? ''), [amps, setAmps] = useState(cur ? String(cur.amps) : '')
  const [serial, setSerial] = useState(cur ? String(cur.serial) : ''), [gift, setGift] = useState(cur && cur.giftAmps > 0 ? String(cur.giftAmps) : '')
  const [free, setFree] = useState(cur?.isFree ?? false), [fixed, setFixed] = useState(cur && cur.fixedAmount > 0 ? String(cur.fixedAmount) : '')
  const [typeId, setTypeId] = useState(cur?.typeId ?? b.types[0]?.id ?? ''), [phone, setPhone] = useState(cur?.phone ?? '')
  const [off, setOff] = useState(cur ? isOff(cur) : false), [note, setNote] = useState(plainNote(cur?.note ?? '')), [house, setHouse] = useState(cur?.houseNumber ?? '')
  const [dd, setDd] = useState(c0.getDate()), [mm, setMm] = useState(c0.getMonth() + 1), [yy, setYy] = useState(c0.getFullYear())
  // billing starts in the month of the join date (stored as the 1st of that month) or in the next month (the default)
  const [fromThis, setFromThis] = useState(!cur || c0.getDate() === 1)
  const imported = !!cur && !!autoFrom(cur.note)
  const [sheet, setSheet] = useState(false), [pick, setPick] = useState('')
  const [boardId, setBoardId] = useState(cur?.boardId ?? presetBoard), [fuseId, setFuseId] = useState(cur?.fuseId ?? presetFuse)
  const [err, setErr] = useState('')
  // What a limited accountant may change: the money fields (amperes, gift, fixed amount, free, off, subscription) need the prices permission,
  // the phone number needs the phones permission, and only the boards he was given are offered.
  const moneyOk = !cur || !Me.accountant || Me.can('prices')
  const phoneOk = !cur || Me.can('phones')
  const boardScoped = Me.accountant && Me.boardIds.size > 0
  const allowedBoards = boardScoped ? b.boards.filter(x => Me.boardIds.has(x.id)) : b.boards
  useEffect(() => { if (!cur && !serial) nextSerial().then(n => setSerial(String(n))) }, []) // eslint-disable-line
  const y0 = new Date().getFullYear()
  const selBtn = (icon: string, label: string, val: string, onClick: () => void) => (
    <button className="btn out" style={{ width: '100%', height: 62, borderRadius: 20, justifyContent: 'flex-start', gap: 10, fontWeight: 400 }} onClick={onClick}>
      <span style={{ fontSize: '1.25rem' }}>{icon}</span>
      <span className="w1" style={{ textAlign: 'right' }}><div className="sub" style={{ fontSize: '.6875rem' }}>{label}</div><div className="b" style={{ fontSize: '1rem' }}>{val}</div></span><span>▾</span>
    </button>)
  const save = async () => {
    const a = +amps || 0, g = +gift || 0, fx = +fixed || 0
    if (!name.trim()) return setErr('اكتب اسم المشترك')
    if (phoneOk && phone && phone.length !== phoneLen(phone)) return setErr(PHONE_RULE)
    if (boardScoped && !Me.boardIds.has(boardId)) return setErr('اختر البورد')
    if (a <= 0 && g <= 0 && fx <= 0) return setErr('اكتب عدد الامبيرات')
    if (!typeId) return setErr('اختر الاشتراك (أضف اشتراكاً من الإعدادات أولاً)')
    const last = new Date(yy, mm, 0).getDate()
    const day = imported ? Math.min(dd, last) : fromThis ? 1 : dd === 1 ? 2 : Math.min(dd, last)
    const created = new Date(yy, mm - 1, day, 12, 0, 0).getTime()
    const sr = +serial || 0, now = Date.now()
    ActLog.add((cur ? 'تعديل مشترك: ' : 'إضافة مشترك: ') + name.trim())
    if (!cur) await put('subscribers', { id: uuid(), serial: sr || await nextSerial(), name: name.trim(), phone: phoneOk ? phone.trim() : '', amps: a, typeId, note: withOff(note, off), createdAt: created, token: '', boardId, fuseId, fixedAmount: fx, giftAmps: g, isFree: free, houseNumber: house.trim(), ...base(now) } as SubscriberE)
    else await put('subscribers', touch({ ...cur, name: name.trim(), phone: phoneOk ? phone.trim() : cur.phone, amps: a, typeId, note: withOff(note, off, cur.note), serial: sr || cur.serial, boardId, fuseId, fixedAmount: fx, giftAmps: g, isFree: free, houseNumber: house.trim(), createdAt: created }, now))
    onClose()
  }
  return (
    <div className="page">
      <PageTop title={cur ? 'تعديل المشترك' : 'إضافة مشترك'} onBack={onClose} />
      <div className="scroll">
        <div className="row gap12" style={{ background: 'color-mix(in srgb, var(--primary) 16%, transparent)', borderRadius: 24, padding: 18 }}>
          <div className="center row" style={{ width: 60, height: 60, borderRadius: 30, background: 'var(--primary)', color: 'var(--on-primary)', fontSize: '1.625rem', fontWeight: 700 }}>{name.trim().slice(0, 1) || '👤'}</div>
          <div><div className="b" style={{ fontSize: '1.1875rem' }}>{name || 'اسم المشترك'}</div>
            <div className="sub">{(b.types.find(t => t.id === typeId)?.name ?? 'اختر الاشتراك') + ` • ${amps || '0'} أمبير`}</div></div>
        </div>
        <FormField icon="👤" label="اسم المشترك" value={name} onChange={setName} max={60} />
        {moneyOk ? <>
          <FormField icon="⚡" label="عدد الامبيرات" value={amps} onChange={setAmps} number max={4} />
          <FormField icon="🎁" label="أمبير هدية (غير محسوب بالمال)" value={gift} onChange={setGift} number max={4} />
          <FormField icon="💵" label="مبلغ شهري ثابت (بدون تسعيرة)" value={fixed} onChange={setFixed} number max={9} />
          <Check label="اشتراك مجاني (لا تُحسب عليه استحقاقات)" checked={free} onChange={setFree} bold />
          <Check label="غير مفعل (يبقى في القائمة ولا يُحسب عليه ولا يدخل في الإحصائيات)" checked={off} onChange={setOff} bold />
        </> : <div className="sub small">الأمبيرات والمبلغ الثابت والمجاني والتفعيل ونوع الاشتراك تعدّلها صلاحية الأسعار فقط.</div>}
        <div className="sub small">إذا كتبت مبلغاً ثابتاً يدفعه المشترك كل شهر نفس المبلغ بغض النظر عن التسعيرة. أمبيرات الهدية لا تُحسب عليه، لكنها تظهر في الإحصائيات ضمن العدد الحقيقي.</div>
        <FormField icon="#" label="رقم الجوزة" value={serial} onChange={setSerial} number max={6} />
        {moneyOk && selBtn('🧩', 'الاشتراك', b.types.find(t => t.id === typeId)?.name ?? 'اختر الاشتراك', () => setSheet(true))}
        {allowedBoards.length > 0 && <>
          {selBtn('🔌', 'البورد', b.boards.find(x => x.id === boardId)?.name ?? 'بدون بورد', () => setPick('board'))}
          {boardId && b.fuses.some(f => f.boardId === boardId) && selBtn('🔋', 'الفيز', b.fuses.find(f => f.id === fuseId)?.name ?? 'بدون فيز', () => setPick('fuse'))}
        </>}
        {phoneOk && <FormField icon="📞" label="رقم الهاتف" value={phone} onChange={setPhone} phone max={11} counter />}
        <b style={{ fontSize: '1.0625rem', marginTop: 4 }}>تاريخ الاشتراك</b>
        <DateSelects y={yy} m={mm} d={dd} setY={setYy} setM={setMm} setD={setDd} years={Array.from({ length: 8 }, (_, i) => y0 + 1 - i)} />
        {!imported && <>
          <b style={{ fontSize: '.9375rem' }}>يبدأ حساب المشترك من</b>
          <div className="row gap12">
            <Btn kind={fromThis ? 'out' : ''} full onClick={() => setFromThis(false)}>الشهر القادم</Btn>
            <Btn kind={fromThis ? '' : 'out'} full onClick={() => setFromThis(true)}>هذا الشهر</Btn>
          </div>
          {fromThis && <div className="sub" style={{ fontSize: '.75rem' }}>يُحسب عليه من أول الشهر الذي اخترته، ويُسجَّل تاريخ اشتراكه أول ذلك الشهر.</div>}
        </>}
        <FormField icon="🏠" label="رقم الدار (اختياري)" value={house} onChange={setHouse} max={30} />
        <FormField icon="📝" label="الملاحظات" value={note} onChange={setNote} max={200} lines={3} />
        {err && <b className="err">{err}</b>}
        {cur && Me.can('manager') && <Btn kind="text danger" full onClick={() => guard('حذف مشترك', async () => { await softDelete('subscribers', cur.id); ActLog.add('حذف مشترك: ' + cur.name); onDeleted?.() })}>حذف المشترك</Btn>}
      </div>
      <div className="foot"><Btn kind="round" full style={{ minHeight: 56 }} onClick={save}>{cur ? 'حفظ التغييرات' : 'إضافة'}</Btn></div>
      {pick && (
        <Sheet title={pick === 'board' ? 'البورد' : 'الفيز'} onClose={() => setPick('')}>
          {pick === 'board' ? <>
            {!boardScoped && <ActionCard icon="➖" title="بدون بورد" sub="" button={!boardId ? '✓' : 'اختيار'} onClick={() => { setBoardId(''); setFuseId(''); setPick('') }} />}
            {allowedBoards.map(x => <ActionCard key={x.id} icon="🔌" title={x.name} sub={`${b.subs.filter(s => s.boardId === x.id).length} مشترك`} button={x.id === boardId ? '✓' : 'اختيار'} onClick={() => { if (boardId !== x.id) setFuseId(''); setBoardId(x.id); setPick('') }} />)}
          </> : <>
            <ActionCard icon="➖" title="بدون فيز" sub="" button={!fuseId ? '✓' : 'اختيار'} onClick={() => { setFuseId(''); setPick('') }} />
            {b.fuses.filter(f => f.boardId === boardId).map(f => <ActionCard key={f.id} icon="🔋" title={f.name} sub={`${b.subs.filter(s => s.fuseId === f.id).length} مشترك`} button={f.id === fuseId ? '✓' : 'اختيار'} onClick={() => { setFuseId(f.id); setPick('') }} />)}
          </>}
          <Btn kind="round" full onClick={() => setPick('')}>اغلاق</Btn>
        </Sheet>)}
      {sheet && (
        <Sheet title="الاشتراك" onClose={() => setSheet(false)}>
          {b.types.map(t => <ActionCard key={t.id} icon="🧩" title={t.name} sub={`${b.subs.filter(s => s.typeId === t.id).length} مشترك`} button={t.id === typeId ? '✓' : 'اختيار'} onClick={() => { setTypeId(t.id); setSheet(false) }} />)}
          <Btn kind="round" full onClick={() => setSheet(false)}>اغلاق</Btn>
        </Sheet>)}
    </div>
  )
}

export { copyText }
