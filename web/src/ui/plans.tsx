import { useState } from 'react'
import { put, softDelete, touch } from '../lib/db'
import { ActLog } from '../lib/prefs'
import { AmpPriceE, SubTypeE } from '../lib/types'
import { currentMonth, money, uuid } from '../lib/util'
import { ActionCard, Btn, Check, Field, PageTop, Select, Sheet, guard, toast, useChunk } from './kit'
import { SubscriberForm } from './subscribers'
import { useApp } from './ctx'

const rb = (now: number) => ({ updatedAt: now, deletedAt: null, dirty: true, pushed: false, attempts: 0 })
const dLabel = (m: string) => (m.length >= 10 ? +m.slice(8, 10) + '/' : '') + +m.slice(5, 7) + '/' + m.slice(0, 4)

/** Subscriptions (mode "types") and amp pricing (mode "prices"). Every subscription automatically appears in the pricing list. */
export function PlansPage({ mode, onBack }: { mode: 'types' | 'prices'; onBack: () => void }) {
  const { book: b } = useApp()
  const [view, setView] = useState('list'), [curId, setCurId] = useState(''), [priceId, setPriceId] = useState(''), [adding, setAdding] = useState(false)
  const [editSub, setEditSub] = useState<string | null>(null)
  const cur = b.types.find(t => t.id === curId)
  const membersOf = (t: SubTypeE) => b.subs.filter(s => s.typeId === t.id)
  const back = () => setView(view === 'detail' || view === 'addprice' ? 'list' : 'detail')

  if (editSub && b.subs.find(s => s.id === editSub)) return <SubscriberForm cur={b.subs.find(s => s.id === editSub)!} onClose={() => setEditSub(null)} onDeleted={() => setEditSub(null)} />
  let body
  if (view === 'list') body = (
    <div className="page">
      <PageTop title={mode === 'prices' ? 'تسعيرة الأمبير' : 'الاشتراكات'} onBack={onBack} />
      {mode === 'prices' && <div className="sub small" style={{ paddingBottom: 8 }}>سعر الأمبير الواحد لكل اشتراك. أي اشتراك جديد يظهر هنا تلقائياً لتحدد سعره.</div>}
      <div className="scroll">{b.types.map(t => <ActionCard key={t.id} icon="🧩" title={t.name}
        sub={mode === 'prices' ? `${b.prices.filter(p => p.typeId === t.id).length + (t.ampPrice > 0 ? 1 : 0)} تسعيرة` : `${membersOf(t).length} مشترك`} onClick={() => { setCurId(t.id); setView('detail') }} />)}</div>
      <div className="foot">{mode === 'prices' ? <Btn kind="round" full onClick={() => { setView('addprice'); setCurId('') }}>إضافة تسعيرة</Btn> : <Btn kind="round" full onClick={() => setAdding(true)}>إضافة اشتراك</Btn>}</div>
    </div>)
  else if (view === 'addprice') body = <AddPrice curId={curId} onBack={() => setView(curId ? 'detail' : 'list')} onDone={id => { setCurId(id); setView('detail') }} />
  else if (!cur) { setTimeout(() => setView('list')); body = null }
  else if (view === 'detail' && mode === 'prices') {
    const rows = b.prices.filter(p => p.typeId === cur.id)
    body = (
      <div className="page"><PageTop title={cur.name} onBack={() => setView('list')} />
        <div className="scroll">
          {cur.ampPrice > 0 && <ActionCard icon="＄" title="السعر الأساسي" sub={money(cur.ampPrice)} onClick={() => setView('editbase')} />}
          {rows.map(r => <ActionCard key={r.id} icon="＄" title={dLabel(r.month)} sub={money(r.price)} onClick={() => { setPriceId(r.id); setView('editprice') }} />)}</div>
        <div className="foot"><Btn kind="round" full onClick={() => setView('addprice')}>إضافة تسعيرة</Btn></div></div>)
  } else if (view === 'editbase') body = <EditPrice title="السعر الأساسي" v0={cur.ampPrice} note="يُستخدم للأشهر التي لا توجد لها تسعيرة محددة."
    onBack={() => setView('detail')} onSave={async p => { await put('sub_types', touch({ ...cur, ampPrice: p })); setView('detail') }} allowZero />
  else if (view === 'editprice') {
    const r = b.prices.find(p => p.id === priceId)
    body = !r ? (setTimeout(() => setView('detail')), null) : <EditPrice title={dLabel(r.month)} v0={r.price} onBack={() => setView('detail')}
      onSave={async p => { if (p > 0) await put('amp_prices', touch({ ...r, price: p })); setView('detail') }}
      onDelete={() => guard('حذف تسعيرة', async () => { await softDelete('amp_prices', r.id); ActLog.add('حذف تسعيرة ' + r.month); setView('detail') })} />
  } else if (view === 'detail') body = <TypeDetail cur={cur} onBack={() => setView('list')} setView={setView} members={membersOf(cur).length} />
  else if (view === 'members') {
    const ms = membersOf(cur)
    body = (<div className="page"><PageTop title={cur.name} onBack={() => setView('detail')} />
      <div className="scroll">{ms.length === 0 && <div className="sub" style={{ padding: 24 }}>لا يوجد مشتركون في هذا الاشتراك</div>}
        {ms.map(s => <ActionCard key={s.id} icon="👤" title={s.name} sub={`${s.amps} أمبير`} onClick={() => setEditSub(s.id)} />)}</div></div>)
  } else body = <MoveView cur={cur} onBack={() => setView('detail')} />
  return <>
    {body}
    {adding && <AddType onClose={() => setAdding(false)} />}
  </>
}

function AddType({ onClose }: { onClose: () => void }) {
  const [name, setName] = useState('')
  return <Sheet title="إضافة اشتراك" onClose={onClose}><Field label="اسم الاشتراك" value={name} onChange={setName} />
    <Btn kind="round" full onClick={async () => { if (name.trim()) { await put('sub_types', { id: uuid(), name: name.trim(), ampPrice: 0, ...rb(Date.now()) } as SubTypeE); onClose() } }}>إضافة</Btn></Sheet>
}

function TypeDetail({ cur, onBack, setView, members }: { cur: SubTypeE; onBack: () => void; setView: (v: string) => void; members: number }) {
  const [name, setName] = useState(cur.name)
  return (
    <div className="page"><PageTop title={cur.name} onBack={onBack} />
      <Field label="اسم الاشتراك" value={name} onChange={setName} />
      <div className="sp" />
      <div className="col gap10 foot">
        <Btn kind="out round" full onClick={() => setView('members')}>عرض مشتركين الاشتراك</Btn>
        <Btn kind="out round" full onClick={() => setView('move')}>نقل المشتركين</Btn>
        <Btn kind="round" full onClick={async () => { if (name.trim()) await put('sub_types', touch({ ...cur, name: name.trim() })); onBack() }}>حفظ التغييرات</Btn>
        <Btn kind="text danger" full onClick={() => { if (members > 0) toast('انقل مشتركي هذا الاشتراك أولاً'); else guard('حذف اشتراك', async () => { await softDelete('sub_types', cur.id); ActLog.add('حذف اشتراك: ' + cur.name); onBack() }) }}>حذف الاشتراك</Btn>
      </div></div>)
}

function EditPrice({ title, v0, note, onBack, onSave, onDelete, allowZero }: { title: string; v0: number; note?: string; onBack: () => void; onSave: (p: number) => void; onDelete?: () => void; allowZero?: boolean }) {
  const [p, setP] = useState(String(v0))
  return (
    <div className="page"><PageTop title={title} onBack={onBack} />
      <Field label="سعر الأمبير الواحد (د.ع)" value={p} onChange={v => setP(v.slice(0, 9))} num />
      {note && <div className="sub small" style={{ padding: 8 }}>{note}</div>}
      <div className="sp" />
      <div className="col gap8 foot"><Btn kind="round" full onClick={() => onSave(+p || 0)}>حفظ التغييرات</Btn>
        {onDelete && <Btn kind="text danger" full onClick={onDelete}>حذف التسعيرة</Btn>}</div></div>)
}

function AddPrice({ curId, onBack, onDone }: { curId: string; onBack: () => void; onDone: (id: string) => void }) {
  const { book: b } = useApp()
  const cm = currentMonth(), y0 = +cm.slice(0, 4)
  const [price, setPrice] = useState(''), [mm, setMm] = useState(+cm.slice(5, 7)), [yy, setYy] = useState(y0), [dd, setDd] = useState(new Date().getDate())
  const [tid, setTid] = useState(curId || b.types[0]?.id || ''), [err, setErr] = useState('')
  const opts = (n: number, from = 1) => Array.from({ length: n }, (_, i) => [String(from + i), String(from + i)] as [string, string])
  return (
    <div className="page"><PageTop title="إضافة تسعيرة" onBack={onBack} />
      <div className="scroll">
        <b style={{ fontSize: '1.125rem' }}>سعر الأمبير</b>
        <Field label="" value={price} onChange={v => setPrice(v.slice(0, 9))} num placeholder="سعر الأمبير" />
        <b style={{ fontSize: '1.125rem' }}>شهر التسعيرة</b>
        <div className="row gap10"><div className="w1"><Select label="الشهر" value={String(mm)} onChange={v => setMm(+v)} options={opts(12)} /></div>
          <div className="w1"><Select label="السنة" value={String(yy)} onChange={v => setYy(+v)} options={opts(4, y0 - 2)} /></div></div>
        <Select label="اليوم" value={String(dd)} onChange={v => setDd(+v)} options={opts(31)} />
        <b style={{ fontSize: '1.125rem' }}>الاشتراك</b>
        <Select label="" value={tid} onChange={setTid} options={b.types.map(t => [t.id, t.name])} />
        {err && <div className="err">{err}</div>}
      </div>
      <div className="foot"><Btn kind="round" full onClick={async () => {
        const pr = +price; if (!(pr > 0)) return setErr('اكتب سعر الأمبير'); if (!tid) return setErr('اختر الاشتراك')
        const cap = 28 + ([1, 3, 5, 7, 8, 10, 12].includes(mm) ? 3 : mm === 2 ? 0 : 2)
        const key = `${String(yy).padStart(4, '0')}-${String(mm).padStart(2, '0')}-${String(Math.min(dd, cap)).padStart(2, '0')}`
        await put('amp_prices', { id: uuid(), typeId: tid, month: key, price: pr, ...rb(Date.now()) } as AmpPriceE)
        ActLog.add(`إضافة تسعيرة ${money(pr)} لشهر ${key}`); onDone(tid)
      }}>إضافة</Btn></div></div>)
}

function MoveView({ cur, onBack }: { cur: SubTypeE; onBack: () => void }) {
  const { book: b } = useApp()
  const [q, setQ] = useState(''), [picked, setPicked] = useState<string[]>([]), [target, setTarget] = useState('')
  const list = b.subs.filter(s => s.typeId === cur.id && (!q.trim() || s.name.toLowerCase().includes(q.toLowerCase()) || String(s.serial) === q.trim()))
  const ch = useChunk(list, 40, q)
  const tt = b.types.find(t => t.id === target)
  return (
    <div className="page"><PageTop title="نقل المشتركين" onBack={onBack} />
      <div className="sub" style={{ padding: '0 12px 6px' }}>{cur.name}</div>
      <Field label="" value={q} onChange={setQ} placeholder="ابحث بالاسم أو رقم الجوزة..." />
      <div className="row" style={{ padding: '8px 0' }}><Btn kind="text" onClick={() => setPicked(picked.length === list.length ? [] : list.map(s => s.id))}>اختيار الكل</Btn><div className="sp" /><b>{picked.length} محدد</b></div>
      <hr className="divider" style={{ margin: 0 }} />
      <div className="scroll" style={{ flex: 1 }}>
        {ch.items.map(s => (
          <div key={s.id} className="row gap8" style={{ padding: '10px 0', borderBottom: '1px solid color-mix(in srgb, var(--outline) 30%, transparent)', cursor: 'pointer' }} onClick={() => setPicked(picked.includes(s.id) ? picked.filter(x => x !== s.id) : [...picked, s.id])}>
            <span className={`box ${picked.includes(s.id) ? 'on' : ''}`} /><b>#{s.serial}</b><span className="w1">{s.name}</span><span>{s.amps} أمبير</span></div>))}
        {ch.more}
      </div>
      <Select value={target} onChange={setTarget} options={[['', 'اختر الاشتراك الذي سينقلون إليه'], ...b.types.filter(t => t.id !== cur.id).map(t => [t.id, 'نقل إلى: ' + t.name] as [string, string])]} />
      <div className="foot"><Btn kind="round" full disabled={!picked.length || !tt} onClick={async () => {
        const now = Date.now()
        for (const s of b.subs.filter(x => picked.includes(x.id))) await put('subscribers', touch({ ...s, typeId: tt!.id }, now))
        ActLog.add(`نقل ${picked.length} مشترك إلى ${tt!.name}`); onBack()
      }}>نقل المشتركين</Btn></div></div>)
}
export { Check }
