import { useState } from 'react'
import { Me, api } from '../lib/api'
import { dropRows, put, restore, softDelete, restoreFusesOf, TName } from '../lib/db'
import { ActLog, lp } from '../lib/prefs'
import { OpsE, ResourceE } from '../lib/types'
import { money, uuid, ymd } from '../lib/util'
import { Btn, Check, Dialog, Field, Card, guard, toast, useChunk } from './kit'
import { MonthBar, StatCard } from './common'
import { OpsStats, num } from './stats'
import { AmountDialog } from './wallet'
import { useApp } from './ctx'

export const KINDS: [string, string][] = [['fuel', 'كاز'], ['maintenance', 'صيانة'], ['expense', 'مصروفات'], ['salary', 'رواتب'], ['other', 'أخرى']]
export const kindLabel = (k: string) => KINDS.find(x => x[0] === k)?.[1] ?? k
const rb = (now: number) => ({ updatedAt: now, deletedAt: null, dirty: true, pushed: false, attempts: 0 })

export function FinanceTab() {
  const { book: b, month, setMonth } = useApp()
  const [sel, setSel] = useState<string | null>(null)
  if (sel) return (
    <div className="page" style={{ paddingTop: 'calc(8px + var(--sat))' }}>
      <div><Btn kind="text" onClick={() => setSel(null)}>→ رجوع إلى الموارد</Btn></div>
      <h2 style={{ margin: '4px 0 8px', color: 'var(--secondary)' }}>{sel === 'ops' ? 'التشغيل' : kindLabel(sel)}</h2>
      <div className="scroll">{sel === 'ops' ? <OpsSection /> : <ResourcesSection only={sel} />}</div>
    </div>)
  const icons: Record<string, string> = { fuel: '⛽', maintenance: '🔧', expense: '＄', salary: '👤', other: '⋮' }
  const ResCard = ({ icon, title, sub, value, k }: { icon: string; title: string; sub: string; value: string; k: string }) => (
    <div className="card" style={{ borderRadius: 24 }}>
      <div className="row gap12"><div style={{ width: 52, height: 52, borderRadius: 16, background: 'var(--sv)', fontSize: '1.5rem' }} className="center row">{icon}</div>
        <b className="w1" style={{ fontSize: '1.1875rem' }}>{title}</b><Btn onClick={() => setSel(k)} style={{ borderRadius: 18, minHeight: 48, padding: '0 22px' }}>التفاصيل</Btn></div>
      <hr className="divider" style={{ margin: '14px 0' }} />
      <div className="row"><b className="w1" style={{ fontSize: '1rem' }}>{sub}</b>{value && <b className="pri" style={{ fontSize: '1.0625rem' }}>{value}</b>}</div>
    </div>)
  return (
    <div className="scroll" style={{ padding: 'calc(16px + var(--sat)) 16px 16px' }}><div className="col gap12">
      <h1 style={{ margin: 0, fontSize: '1.5rem' }}>الموارد</h1>
      <MonthBar month={month} onChange={setMonth} />
      {KINDS.map(([k, l]) => <ResCard key={k} icon={icons[k] ?? '•'} title={l} sub="هذا الشهر" value={money(b.res.filter(r => r.month === month && r.kind === k).reduce((n, r) => n + r.amount, 0))} k={k} />)}
      <ResCard icon="⚙️" title="التشغيل" sub="خزان الوقود وساعات التشغيل والصيانة الدورية" value="" k="ops" />
    </div></div>
  )
}

export function ResourcesSection({ only }: { only: string }) {
  const { book: b, month, setMonth } = useApp()
  const [adding, setAdding] = useState(false)
  const list = b.res.filter(r => r.month === month && r.kind === only)
  const ch = useChunk(list, 40, month + only)
  return (
    <div className="col gap8">
      <MonthBar month={month} onChange={setMonth} />
      <b className="sec">إجمالي {kindLabel(only)}: {money(list.reduce((n, r) => n + r.amount, 0))}</b>
      <Btn full style={{ borderRadius: 14 }} onClick={() => setAdding(true)}>+ إضافة</Btn>
      {list.length === 0 && <div className="sub" style={{ padding: 16 }}>لا توجد مصروفات في هذا الشهر</div>}
      {ch.items.map(r => (
        <Card key={r.id} style={{ borderRadius: 16, padding: '8px 4px 8px 14px' }}>
          <div className="row"><div className="w1"><b>{kindLabel(r.kind)} • {money(r.amount)}</b>{r.note.trim() && <div className="sub small">{r.note}</div>}</div>
            <Btn kind="text danger" onClick={() => guard('حذف مصروف', async () => { await softDelete('resources', r.id); ActLog.add('حذف مصروف ' + money(r.amount)) })}>حذف</Btn></div>
        </Card>))}
      {ch.more}
      {adding && <AmountDialog title="إضافة جديدة" kinds={KINDS.filter(k => k[0] === only)} onClose={() => setAdding(false)} onSave={async (kind, amount, note) => {
        const now = Date.now(); await put('resources', { id: uuid(), kind, amount, month, note, createdAt: now, ...rb(now) } as ResourceE); ActLog.add('إضافة مصروف ' + money(amount)); setAdding(false) }} />}
    </div>
  )
}

export function OpsSection() {
  const { data } = useApp()
  const ops = data.ops
  const och = useChunk(ops, 40)
  const [interval, setIntervalV] = useState(lp.serviceInterval())
  const st = new OpsStats(ops, interval)
  const [dlg, setDlg] = useState('')
  const d = st.daysLeft
  return (
    <div className="col gap8">
      <div className="row gap12" style={{ alignItems: 'stretch' }}><StatCard label="وقود الخزان" value={num(st.tank) + ' لتر'} accent /><StatCard label="ساعات التشغيل" value={num(st.hours) + ' س'} /></div>
      <Card v style={{ borderRadius: 14, padding: 12 }}><div className="col gap4">
        <div style={{ fontSize: '.875rem' }}>{d != null ? `يكفي الوقود نحو ${d} يوم (حسب استهلاك آخر 7 أيام)` : 'سجّل استهلاك الوقود ليظهر لك كم يوماً يكفي.'}</div>
        <b style={{ fontSize: '.875rem', color: st.serviceDue ? 'var(--error)' : 'var(--secondary)' }}>{`منذ آخر صيانة: ${num(st.hoursSinceService)} من ${interval} ساعة` + (st.serviceDue ? ' — حان الموعد' : '')}</b>
      </div></Card>
      <div className="row gap8"><Btn style={{ flex: 1, borderRadius: 14, padding: 4, fontSize: '.8125rem' }} onClick={() => setDlg('fuel_in')}>+ تعبئة</Btn>
        <Btn kind="out" style={{ flex: 1, borderRadius: 14, padding: 4, fontSize: '.8125rem' }} onClick={() => setDlg('fuel_out')}>استهلاك</Btn>
        <Btn kind="out" style={{ flex: 1, borderRadius: 14, padding: 4, fontSize: '.8125rem' }} onClick={() => setDlg('run')}>ساعات</Btn></div>
      <div className="row gap8">
        <Btn kind="out" style={{ flex: 1, borderRadius: 14 }} onClick={async () => { const now = Date.now(); await put('ops_entries', { id: uuid(), kind: 'service', value: 1, note: 'صيانة', createdAt: now, ...rb(now) } as OpsE); ActLog.add('تسجيل صيانة') }}>تمت الصيانة</Btn>
        <Btn kind="out" style={{ flex: 1, borderRadius: 14 }} onClick={() => setDlg('interval')}>موعد الصيانة</Btn></div>
      <b>السجل</b>
      {ops.length === 0 && <div className="sub">لا توجد سجلات بعد</div>}
      {och.items.map(o => (
        <Card key={o.id} style={{ borderRadius: 14, padding: '6px 4px 6px 14px' }}>
          <div className="row"><div className="w1"><b>{o.kind === 'fuel_in' ? `تعبئة ${num(o.value)} لتر` : o.kind === 'fuel_out' ? `استهلاك ${num(o.value)} لتر` : o.kind === 'run' ? `تشغيل ${num(o.value)} ساعة` : 'صيانة'}</b>
            <div className="sub small">{ymd(o.createdAt).replace(/-/g, '/')}{o.note.trim() && o.kind !== 'service' ? ` • ${o.note}` : ''}</div></div>
            <Btn kind="text danger" onClick={() => guard('حذف سجل', async () => { await softDelete('ops_entries', o.id) })}>حذف</Btn></div>
        </Card>))}
      {och.more}
      {dlg === 'interval' && <IntervalDlg v0={interval} onClose={() => setDlg('')} onSave={n => { lp.setServiceInterval(n); setIntervalV(n) }} />}
      {dlg && dlg !== 'interval' && <OpsDlg kind={dlg} onClose={() => setDlg('')} />}
    </div>
  )
}
function IntervalDlg({ v0, onClose, onSave }: { v0: number; onClose: () => void; onSave: (n: number) => void }) {
  const [v, setV] = useState(String(v0))
  return <Dialog title="كل كم ساعة تحتاج صيانة؟" onClose={onClose} actions={<><Btn kind="text" onClick={() => { const n = +v || 0; if (n > 0) onSave(n); onClose() }}>حفظ</Btn><Btn kind="text" onClick={onClose}>إلغاء</Btn></>}>
    <Field label="ساعات" value={v} onChange={x => setV(x.slice(0, 5))} num /></Dialog>
}
function OpsDlg({ kind, onClose }: { kind: string; onClose: () => void }) {
  const [v, setV] = useState(''), [note, setNote] = useState('')
  const title = kind === 'fuel_in' ? 'تعبئة وقود (لتر)' : kind === 'fuel_out' ? 'استهلاك وقود (لتر)' : 'ساعات التشغيل'
  return <Dialog title={title} onClose={onClose} actions={<><Btn kind="text" onClick={async () => {
    const n = parseFloat(v); if (n > 0) { const now = Date.now(); await put('ops_entries', { id: uuid(), kind, value: n, note: note.trim(), createdAt: now, ...rb(now) } as OpsE); ActLog.add(`${title}: ${num(n)}`); onClose() }
  }}>حفظ</Btn><Btn kind="text" onClick={onClose}>إلغاء</Btn></>}>
    <Field label="الكمية" value={v} onChange={x => setV(x.replace(/[^\d.]/g, '').slice(0, 8))} inputMode="decimal" dir="ltr" />
    <Field label="ملاحظة (اختياري)" value={note} onChange={setNote} /></Dialog>
}

/** Recycle bin: deleted items stay 15 days and can be restored. */
export function RecycleDialog({ onClose }: { onClose: () => void }) {
  const { data: d, book: b, sync } = useApp()
  const names: Record<string, string> = { ...Object.fromEntries(b.subs.map(s => [s.id, s.name])), ...Object.fromEntries(d.binSubs.map(s => [s.id, s.name])) }
  type R = { t: TName; id: string; title: string; sub: string; back: () => Promise<void> }
  const rows: R[] = []
  d.binSubs.forEach(x => rows.push({ t: 'subscribers', id: x.id, title: `مشترك: ${x.name}`, sub: '', back: () => restore('subscribers', x.id) }))
  d.binPays.forEach(x => rows.push({ t: 'payments', id: x.id, title: `دفعة ${money(x.amount)}`, sub: names[x.subscriberId] ?? '', back: () => restore('payments', x.id) }))
  d.binRes.forEach(x => rows.push({ t: 'resources', id: x.id, title: `مصروف ${kindLabel(x.kind)} ${money(x.amount)}`, sub: x.note, back: () => restore('resources', x.id) }))
  d.binWallet.forEach(x => rows.push({ t: 'wallet_entries', id: x.id, title: (x.kind === 'deposit' ? 'إيداع ' : 'سحب ') + money(x.amount), sub: x.note, back: () => restore('wallet_entries', x.id) }))
  d.binBoards.forEach(x => rows.push({ t: 'boards', id: x.id, title: `بورد: ${x.name}`, sub: 'يُسترجع مع فيزاته، وتُعاد نسبة المشتركين إليه يدوياً', back: async () => { const t = Date.now(); await restore('boards', x.id, t); if (x.deletedAt != null) await restoreFusesOf(x.id, x.deletedAt, t) } }))
  d.binFuses.forEach(x => rows.push({ t: 'fuses', id: x.id, title: `فيز: ${x.name}`, sub: '', back: () => restore('fuses', x.id) }))
  d.binDebts.forEach(x => rows.push({ t: 'manual_debts', id: x.id, title: `دين ${money(x.amount)}`, sub: (names[x.subscriberId] ?? '') + (x.note.trim() ? ` • ${x.note}` : ''), back: () => restore('manual_debts', x.id) }))
  d.binTypes.forEach(x => rows.push({ t: 'sub_types', id: x.id, title: `اشتراك: ${x.name}`, sub: '', back: () => restore('sub_types', x.id) }))
  d.binAmps.forEach(x => rows.push({ t: 'amp_prices', id: x.id, title: `تسعيرة ${money(x.price)}`, sub: x.month, back: () => restore('amp_prices', x.id) }))
  const owner = !Me.accountant   // only the owner (manager) may erase for good
  const [sel, setSel] = useState<Set<string>>(new Set()), [ask, setAsk] = useState(false), [busy, setBusy] = useState(false)
  const key = (r: R) => r.t + ':' + r.id
  const chosen = rows.filter(r => sel.has(key(r)))
  const allOn = rows.length > 0 && chosen.length === rows.length
  const erase = async () => {
    setBusy(true)
    try {
      sync.stop(); await new Promise(r => setTimeout(r, 400))
      const by = new Map<TName, string[]>()
      chosen.forEach(r => by.set(r.t, [...(by.get(r.t) ?? []), r.id]))
      const subIds = by.get('subscribers') ?? []
      // a subscriber erased for good takes his payments and debts with him
      for (const [t, ids] of by) await api.deleteRows(t, 'id', ids)
      if (subIds.length) { await api.deleteRows('payments', 'subscriber_id', subIds); await api.deleteRows('manual_debts', 'subscriber_id', subIds) }
      for (const [t, ids] of by) await dropRows(t, 'id', ids)
      if (subIds.length) { await dropRows('payments', 'subscriberId', subIds); await dropRows('manual_debts', 'subscriberId', subIds) }
      ActLog.add(`حذف نهائي من سلة المحذوفات: ${chosen.length} عنصر`)
      setSel(new Set()); setAsk(false); toast('تم الحذف نهائياً')
    } catch (e: any) { toast(e?.message ? String(e.message) : 'تعذر الحذف النهائي من السيرفر') }
    setBusy(false); sync.run(true)
  }
  const rch = useChunk(rows, 40)
  return (
    <Dialog title="سلة المحذوفات" onClose={() => !busy && onClose()} actions={ask
      ? <><Btn kind="text danger" disabled={busy} onClick={erase}>{busy ? 'جاري الحذف…' : `حذف نهائي (${chosen.length})`}</Btn><Btn kind="text" disabled={busy} onClick={() => setAsk(false)}>رجوع</Btn></>
      : <><Btn kind="text" onClick={onClose}>إغلاق</Btn>{owner && chosen.length > 0 && <Btn kind="text danger" onClick={() => setAsk(true)}>حذف المحدد نهائياً ({chosen.length})</Btn>}</>}>
      {ask ? <div>سيتم حذف {chosen.length} عنصر <b>نهائياً</b> من هذا الجهاز ومن كل الأجهزة، ولا يمكن استرجاعها أبداً.{chosen.some(r => r.t === 'subscribers') && ' حذف مشترك نهائياً يحذف كل دفعاته وديونه معه.'}</div>
      : rows.length === 0 ? <div>السلة فارغة</div> : <>
        <div className="sub small">تُحذف العناصر نهائياً بعد 15 يوماً من حذفها.{owner ? ' ويمكنك حذفها الآن نهائياً بتحديدها.' : ''}</div>
        {owner && <Check label={allOn ? 'إلغاء تحديد الكل' : `تحديد الكل (${rows.length})`} checked={allOn} onChange={v => setSel(v ? new Set(rows.map(key)) : new Set())} bold />}
        {rch.items.map(r => (
          <div key={key(r)} className="row">
            {owner && <input type="checkbox" checked={sel.has(key(r))} style={{ width: 22, height: 22, marginInlineEnd: 8 }} onChange={e => { const n = new Set(sel); e.target.checked ? n.add(key(r)) : n.delete(key(r)); setSel(n) }} />}
            <div className="w1"><b style={{ fontSize: '.875rem' }}>{r.title}</b>{r.sub.trim() && <div className="sub small">{r.sub}</div>}</div>
            <Btn kind="text" onClick={() => r.back()}>استعادة</Btn></div>))}
        {rch.more}
      </>}
    </Dialog>
  )
}
