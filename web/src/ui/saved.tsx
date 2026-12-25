import { useRef, useState } from 'react'
import { api } from '../lib/api'
import { SavedAcc, SavedGen, notePhone, removeAcc, removeGen, savedAll } from '../lib/saved'
import { Btn, Card, Dialog, Field } from './kit'

function Person({ label, size, onClick, onHold }: { label: string; size: number; onClick: () => void; onHold: () => void }) {
  const t = useRef<any>(null), held = useRef(false)
  const start = () => { held.current = false; t.current = setTimeout(() => { held.current = true; onHold() }, 600) }
  const end = () => clearTimeout(t.current)
  return (
    <div className="col" style={{ alignItems: 'center', padding: 6, cursor: 'pointer', userSelect: 'none' }}
      onClick={() => { if (!held.current) onClick() }} onContextMenu={e => { e.preventDefault(); onHold() }}
      onTouchStart={start} onTouchEnd={end} onTouchMove={end}>
      <div style={{ width: size, height: size, borderRadius: '50%', border: '3px solid var(--blue)', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
        <svg width={size / 2} height={size / 2} viewBox="0 0 100 100" fill="var(--blue)"><circle cx="50" cy="28" r="24" /><path d="M4 100 C4 62 96 62 96 100 Z" /></svg>
      </div>
      <b style={{ marginTop: 8, fontSize: '.9375rem', maxWidth: size + 24, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap', textAlign: 'center' }}>{label}</b>
    </div>)
}

export function SavedScreen({ onDone, onOther }: { onDone: () => void; onOther: () => void }) {
  const [tick, setTick] = useState(0)
  const gens = savedAll(); void tick
  const [sel, setSel] = useState<string | null>(gens.length === 1 ? gens[0].owner : null)
  const [ask, setAsk] = useState<{ g: SavedGen; a: SavedAcc | null } | null>(null)
  const [drop, setDrop] = useState<{ g: SavedGen; a: SavedAcc | null } | null>(null)
  const [pw, setPw] = useState(''), [err, setErr] = useState(''), [busy, setBusy] = useState(false)
  const cur = gens.find(g => g.owner === sel) ?? null
  if (gens.length === 0) { setTimeout(onOther, 0); return null }
  const cannot = ask ? (ask.a ? !ask.a.phone : !ask.g.who) : false
  const go = async () => {
    if (!ask) return
    setBusy(true); setErr('')
    try {
      if (!ask.a) await api.login(ask.g.who, pw)
      else { const o = await api.accountantLoginPhone(ask.a.phone, pw); localStorage.setItem('gp_acc_' + api.userId, o); api.setOwner(o); notePhone(api.userId!, ask.a.phone) }
      setAsk(null); onDone()
    } catch (e: any) { setErr(e.message || 'تعذر الدخول') }
    setBusy(false)
  }
  const place = (g: SavedGen) => [g.gov, g.area].filter(Boolean).join(' - ')
  return (
    <div className="grad scroll" style={{ minHeight: '100%', padding: '24px 20px' }}>
      <div className="row" style={{ alignItems: 'flex-start' }}>
        <div className="w1">
          <div style={{ fontSize: '1.75rem', fontWeight: 800 }}>{cur ? cur.name || 'المولدة' : 'الحسابات المحفوظة'}</div>
          {cur && place(cur) && <div className="sub">{place(cur)}</div>}
          {cur && gens.length > 1 && <Btn kind="text" size="sm" onClick={() => setSel(null)}>‹ كل المولدات</Btn>}
        </div>
        <div className="col" style={{ alignItems: 'center' }}>
          <img src="/icon-512.png" width={58} height={58} style={{ borderRadius: 14 }} alt="مولدة بلس" />
          <b className="small" style={{ color: 'var(--blue)' }}>مولدة بلس</b>
          <Btn kind="text" size="sm" onClick={onOther}>حساب آخر</Btn>
        </div>
      </div>
      <div className="col gap10" style={{ marginTop: 24, alignItems: 'center' }}>
        {!cur && gens.map(g => (
          <Card key={g.owner} style={{ width: '100%', maxWidth: 440, borderRadius: 18, padding: 16, cursor: 'pointer' }} onClick={() => setSel(g.owner)}>
            <b style={{ fontSize: '1.125rem' }}>{g.name || 'مولدة'}</b>
            {place(g) && <div className="sub small">{place(g)}</div>}
            <div className="small" style={{ color: 'var(--secondary)' }}>{g.accs.length} محاسب</div>
          </Card>))}
        {cur && <>
          <b style={{ fontSize: '1.25rem' }}>تسجيل دخول المدير</b>
          <Person label="المدير" size={110} onClick={() => { setPw(''); setErr(''); setAsk({ g: cur, a: null }) }} onHold={() => setDrop({ g: cur, a: null })} />
          {cur.accs.length > 0 && <>
            <b style={{ fontSize: '1.25rem', marginTop: 16 }}>المحاسبون</b>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 10, width: '100%', maxWidth: 440 }}>
              {cur.accs.map(a => <Person key={a.id} label={a.name || 'محاسب'} size={84} onClick={() => { setPw(''); setErr(''); setAsk({ g: cur, a }) }} onHold={() => setDrop({ g: cur, a })} />)}</div></>}
          <div className="sub small" style={{ marginTop: 10 }}>اضغط مطولاً على دائرة لإزالتها من هذا الجهاز</div></>}
      </div>
      {ask && <Dialog title={ask.a ? `كلمة سر ${ask.a.name || 'المحاسب'}` : 'كلمة سر المدير'} onClose={() => !busy && setAsk(null)} actions={<>
        {!cannot && <Btn kind="text" busy={busy} disabled={!pw} onClick={go}>دخول</Btn>}
        <Btn kind="text" disabled={busy} onClick={() => setAsk(null)}>{cannot ? 'حسناً' : 'إلغاء'}</Btn></>}>
        {cannot
          ? (ask.a ? 'لا يوجد رقم هاتف محفوظ لهذا المحاسب على هذا الجهاز. ادخل من «حساب آخر» برقمه وكلمة سره أو برمزه.' : 'لا يوجد حساب محفوظ للمدير على هذا الجهاز. ادخل من «حساب آخر».')
          : <Field label="كلمة السر" type="password" value={pw} onChange={v => { setPw(v); setErr('') }} />}
        {err && <div className="err small">{err}</div>}</Dialog>}
      {drop && <Dialog title="إزالة من هذا الجهاز" onClose={() => setDrop(null)} actions={<>
        <Btn kind="text danger" onClick={() => { if (!drop.a) { removeGen(drop.g.owner); setSel(null) } else removeAcc(drop.g.owner, drop.a.id); setDrop(null); setTick(x => x + 1) }}>إزالة</Btn>
        <Btn kind="text" onClick={() => setDrop(null)}>إلغاء</Btn></>}>
        {drop.a ? `يُزال «${drop.a.name}» من هذه القائمة فقط، ولا يتأثر حسابه.` : `تُزال المولدة «${drop.g.name}» بكل محاسبيها من هذا الجهاز فقط، ولا يتأثر حسابها.`}</Dialog>}
    </div>)
}
