import { ReactNode, useEffect, useState, useRef, InputHTMLAttributes, CSSProperties } from 'react'
import { lp } from '../lib/prefs'

type CP = { children?: ReactNode; className?: string; style?: CSSProperties }

export function Btn({ onClick, children, kind = '', size = '', full, disabled, style, busy }: { onClick?: () => void; children?: ReactNode; kind?: string; size?: string; full?: boolean; disabled?: boolean; style?: CSSProperties; busy?: boolean }) {
  return <button className={`btn ${kind} ${size} ${full ? 'full' : ''}`} style={style} disabled={disabled || busy} onClick={onClick}>{busy ? <span className="spin" /> : children}</button>
}

export function Field({ label, value, onChange, hint, bad, error, type = 'text', multiline, rows = 3, num, placeholder, max, dir, inputMode, right, onEnter, autoFocus, disabled, sq }: {
  label?: string; value: string; onChange?: (v: string) => void; hint?: ReactNode; bad?: boolean; error?: string; type?: string; multiline?: boolean; rows?: number
  num?: boolean; placeholder?: string; max?: number; dir?: string; inputMode?: InputHTMLAttributes<HTMLInputElement>['inputMode']; right?: ReactNode; onEnter?: () => void; autoFocus?: boolean; disabled?: boolean; sq?: boolean
}) {
  const common = {
    value, placeholder, disabled, autoFocus, dir: dir ?? (num ? 'ltr' : undefined),
    onChange: (e: any) => { let v: string = e.target.value; if (num) v = v.replace(/[^\d]/g, ''); if (max) v = v.slice(0, max); onChange?.(v) },
  }
  return (
    <div>
      <div className={`field ${bad || error ? 'bad' : ''} ${sq ? 'sq' : ''}`}>
        {label && <span className="lbl">{label}</span>}
        {multiline ? <textarea rows={rows} {...common} /> :
          <input type={type} inputMode={num ? 'numeric' : inputMode} {...common} style={num ? { textAlign: 'right' } : undefined}
            onKeyDown={e => { if (e.key === 'Enter') onEnter?.() }} />}
        {right && <div style={{ position: 'absolute', left: 8, top: 8 }}>{right}</div>}
      </div>
      {(hint || error) && <div className={`hint ${error ? 'bad' : ''}`}>{error ?? hint}</div>}
    </div>
  )
}

export function Select({ label, value, onChange, options }: { label?: string; value: string; onChange: (v: string) => void; options: [string, string][] }) {
  return (
    <div className="field">
      {label && <span className="lbl">{label}</span>}
      <select value={value} onChange={e => onChange(e.target.value)}>{options.map(([k, l]) => <option key={k} value={k}>{l}</option>)}</select>
    </div>
  )
}

export function Check({ label, checked, onChange, surface, disabled, bold }: { label: ReactNode; checked: boolean; onChange: (v: boolean) => void; surface?: boolean; disabled?: boolean; bold?: boolean }) {
  return (
    <div className={`chk ${surface ? 's' : ''} ${disabled ? 'dis' : ''}`} onClick={() => onChange(!checked)}>
      <span className={`box ${checked ? 'on' : ''}`} />
      <span className="w1" style={bold ? { fontWeight: 700 } : undefined}>{label}</span>
    </div>
  )
}
export function CheckRight({ label, checked, onChange, disabled }: { label: ReactNode; checked: boolean; onChange: (v: boolean) => void; disabled?: boolean }) {
  return (
    <div className={`chk s ${disabled ? 'dis' : ''}`} style={{ padding: '6px 14px' }} onClick={() => onChange(!checked)}>
      <span className="w1 b">{label}</span><span className={`box ${checked ? 'on' : ''}`} />
    </div>
  )
}
export const Switch = ({ on, onChange }: { on: boolean; onChange: (v: boolean) => void }) => <button className={`sw ${on ? 'on' : ''}`} onClick={() => onChange(!on)} aria-pressed={on} />

export function Sheet({ title, onClose, children }: { title?: string; onClose: () => void; children: ReactNode }) {
  return (
    <div className="scrim" onClick={onClose}>
      <div className="sheet" onClick={e => e.stopPropagation()}>
        <div className="grab" />
        {title && <h3 className="center">{title}</h3>}
        {children}
      </div>
    </div>
  )
}
export function Dialog({ title, onClose, children, actions }: { title?: ReactNode; onClose?: () => void; children?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="scrim" onClick={onClose}>
      <div className="sheet dsheet" onClick={e => e.stopPropagation()}>
        <div className="grab" />
        {title && <h3>{title}</h3>}
        <div className="dbody">{children}</div>
        {actions && <div className="acts">{actions}</div>}
      </div>
    </div>
  )
}

export function PageTop({ title, onBack, actions }: { title: string; onBack: () => void; actions?: ReactNode }) {
  return (
    <div className="top">
      <button className="back" onClick={onBack} aria-label="رجوع">→</button>
      <h1>{title}</h1>
      {actions}
    </div>
  )
}

export function ActionCard({ icon, title, sub, button = 'التفاصيل', danger, struck, note, onClick }: { icon: string; title: string; sub?: string; button?: string; danger?: boolean; struck?: boolean; note?: string; onClick: () => void }) {
  return (
    <div className="action">
      <div className={`ic ${danger ? 'd' : ''}`}>{icon}</div>
      <div className="w1">
        <div className={`t ${struck ? 'strike' : ''}`}>{title}</div>
        {sub != null && <div className={`st ${struck ? 'strike' : ''}`}>{sub}</div>}
        {note && <div className="small err">{note}</div>}
      </div>
      <Btn onClick={onClick} size="sm" style={{ borderRadius: 18, minHeight: 44, padding: '0 22px' }}>{button}</Btn>
    </div>
  )
}

export function Card({ children, v, onClick, style, className = '' }: CP & { v?: boolean; onClick?: () => void }) {
  return <div className={`card ${v ? 'v' : ''} ${onClick ? 'click' : ''} ${className}`} onClick={onClick} style={style}>{children}</div>
}

export function SGroup({ title, children }: { title: string; children: ReactNode }) {
  return <><div className="sgroup">{title}</div><div className="card" style={{ padding: 0, overflow: 'hidden' }}>{children}</div></>
}
export function SRow({ icon, title, value, danger, last, onClick }: { icon: string; title: string; value?: string; danger?: boolean; last?: boolean; onClick: () => void }) {
  return (
    <>
      <button className={`srow ${danger ? 'danger' : ''}`} onClick={onClick}>
        <span style={{ fontSize: '1.25rem' }}>{icon}</span><span className="t">{title}</span>
        {value && <span className="v">{value}</span>}<span className="ar">‹</span>
      </button>
      {!last && <div className="divider" />}
    </>
  )
}

export function Empty({ children }: { children: ReactNode }) { return <div className="sub center" style={{ padding: 24 }}>{children}</div> }

// ---------- toast ----------
let toastFn: (m: string) => void = () => {}
export const toast = (m: string) => toastFn(m)
export function ToastHost() {
  const [m, setM] = useState('')
  const t = useRef<number | undefined>(undefined)
  useEffect(() => { toastFn = (x: string) => { setM(x); window.clearTimeout(t.current); t.current = window.setTimeout(() => setM(''), 2500) } }, [])
  return m ? <div className="toast">{m}</div> : null
}

// ---------- confirm host ----------
interface Ask { title: string; text?: ReactNode; ok?: string; danger?: boolean; cancel?: string; res: (v: boolean) => void }
let askFn: (a: Omit<Ask, 'res'>) => Promise<boolean> = async () => false
export const confirmAsk = (a: Omit<Ask, 'res'>) => askFn(a)
/** Asks for confirmation before a critical delete, when the owner turned that on (the web replacement of the fingerprint prompt). */
export async function guard(title: string, action: () => void | Promise<void>) {
  if (lp.guardOn() && !(await confirmAsk({ title, text: 'أكّد لإتمام الحذف', ok: 'تأكيد', danger: true }))) return
  await action()
}
export function ConfirmHost() {
  const [a, setA] = useState<Ask | null>(null)
  useEffect(() => { askFn = x => new Promise(res => setA({ ...x, res })) }, [])
  if (!a) return null
  const done = (v: boolean) => { a.res(v); setA(null) }
  return (
    <Dialog title={a.title} onClose={() => done(false)}
      actions={<><Btn kind={`text ${a.danger ? 'danger' : ''}`} onClick={() => done(true)}>{a.ok ?? 'موافق'}</Btn><Btn kind="text" onClick={() => done(false)}>{a.cancel ?? 'إلغاء'}</Btn></>}>
      {a.text && <div>{a.text}</div>}
    </Dialog>
  )
}

export function Info({ title, text, onClose }: { title: string; text: ReactNode; onClose: () => void }) {
  return <Dialog title={title} onClose={onClose} actions={<Btn kind="text" onClick={onClose}>حسناً</Btn>}><div>{text}</div></Dialog>
}

/** Day / month / year selects. */
export function DateSelects({ y, m, d, setY, setM, setD, years }: { y: number; m: number; d: number; setY: (n: number) => void; setM: (n: number) => void; setD: (n: number) => void; years: number[] }) {
  return (
    <div className="row gap8">
      <div className="w1"><Select label="اليوم" value={String(d)} onChange={v => setD(+v)} options={Array.from({ length: 31 }, (_, i) => [String(i + 1), String(i + 1)] as [string, string])} /></div>
      <div className="w1"><Select label="الشهر" value={String(m)} onChange={v => setM(+v)} options={Array.from({ length: 12 }, (_, i) => [String(i + 1), String(i + 1)] as [string, string])} /></div>
      <div className="w1"><Select label="السنة" value={String(y)} onChange={v => setY(+v)} options={years.map(x => [String(x), String(x)] as [string, string])} /></div>
    </div>
  )
}

/** تحميل تدريجي للقوائم الطويلة: يعرض أول دفعة ثم يزيد عند الاقتراب من نهاية التمرير */
export function useChunk<T>(list: T[], step = 40, resetKey: string = ''): { items: T[]; more: ReactNode } {
  const [n, setN] = useState(step)
  useEffect(() => { setN(step) }, [resetKey, step])
  const total = list.length
  const sentinel = useRef<HTMLDivElement>(null)
  useEffect(() => {
    const el = sentinel.current
    if (!el || n >= total) return
    const io = new IntersectionObserver(es => { if (es[0].isIntersecting) setN(x => x + step) }, { rootMargin: '700px' })
    io.observe(el)
    return () => io.disconnect()
  }, [n, total, step])
  return { items: n >= total ? list : list.slice(0, n), more: n < total ? <div ref={sentinel} style={{ height: 1 }} /> : null }
}
