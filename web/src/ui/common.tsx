import { ReactNode, useState } from 'react'
import { Book } from '../lib/book'
import { SubscriberE, isOff } from '../lib/types'
import { money, monthLabel, shiftMonth } from '../lib/util'
import { Btn, toast } from './kit'

export function openLink(url: string) {
  if (!url.startsWith('https://')) return
  window.open(url, '_blank', 'noopener')
}
export async function copyText(t: string) {
  try { await navigator.clipboard.writeText(t); toast('تم النسخ') }
  catch {
    const a = document.createElement('textarea'); a.value = t; document.body.appendChild(a); a.select()
    try { document.execCommand('copy'); toast('تم النسخ') } catch { toast('تعذر النسخ') }
    a.remove()
  }
}
export async function shareText(t: string) {
  const n: any = navigator
  if (n.share) { try { await n.share({ text: t }); return } catch { return } }
  await copyText(t)
}
export function downloadFile(name: string, mime: string, content: string | Blob) {
  const blob = content instanceof Blob ? content : new Blob([content], { type: mime })
  const u = URL.createObjectURL(blob), a = document.createElement('a')
  a.href = u; a.download = name; document.body.appendChild(a); a.click(); a.remove()
  setTimeout(() => URL.revokeObjectURL(u), 3000)
}
export function pickFile(accept: string): Promise<File | null> {
  return new Promise(res => {
    const i = document.createElement('input'); i.type = 'file'; i.accept = accept
    i.onchange = () => res(i.files?.[0] ?? null); i.oncancel = () => res(null); i.click()
  })
}

export type PayStateKey = 'FREE' | 'PAID' | 'PARTIAL' | 'OWES' | 'OFF'
export const PAY_STATES: Record<PayStateKey, { label: string; color: string }> = {
  FREE: { label: 'مجاني', color: '#8A8F98' }, PAID: { label: 'مسدد', color: '#2E9E5B' },
  PARTIAL: { label: 'مسدد جزئياً', color: '#E08A1E' }, OWES: { label: 'عليه دين', color: '#D64545' }, OFF: { label: 'غير مفعل', color: '#5F6368' },
}
export function payState(b: Book, s: SubscriberE): PayStateKey {
  if (isOff(s)) return 'OFF'
  const ch = b.charges(s), left = ch.reduce((n, c) => n + c.left, 0)
  if (left <= 0) return s.isFree && ch.length === 0 ? 'FREE' : 'PAID'
  if (ch.some(c => c.paid > 0 && c.left > 0)) return 'PARTIAL'
  return 'OWES'
}

export function MonthBar({ month, onChange }: { month: string; onChange: (m: string) => void }) {
  return (
    <div className="row" style={{ justifyContent: 'space-between' }}>
      <button className="btn text" style={{ fontSize: '1.6rem' }} onClick={() => onChange(shiftMonth(month, 1))}>‹</button>
      <b style={{ fontSize: '1.0625rem' }}>{monthLabel(month)}</b>
      <button className="btn text" style={{ fontSize: '1.6rem' }} onClick={() => onChange(shiftMonth(month, -1))}>›</button>
    </div>
  )
}
export function StatCard({ label, value, accent }: { label: string; value: string; accent?: boolean }) {
  return (
    <div className="card w1"><div className="sub">{label}</div>
      <div className="b" style={{ fontSize: '1.1875rem', marginTop: 6, color: accent ? 'var(--secondary)' : undefined }}>{value}</div></div>
  )
}
export function BigCard({ title, value, onClick }: { title: string; value: string; onClick?: () => void }) {
  return (
    <div className={`card col center w1 ${onClick ? 'click' : ''}`} style={{ padding: '22px 8px', borderRadius: 24, gap: 18 }} onClick={onClick}>
      <div className="b" style={{ fontSize: '1.125rem' }}>{title}</div>
      <div className="b pri" style={{ fontSize: '2.125rem' }}>{value}</div>
    </div>
  )
}
export function Donut({ frac, color, count, size = 130 }: { frac: number; color: string; count: number; size?: number }) {
  const sw = 20, r = (size - sw) / 2, c = 2 * Math.PI * r
  return (
    <div style={{ position: 'relative', width: size, height: size }}>
      <svg width={size} height={size} style={{ transform: 'rotate(-90deg)' }}>
        <circle cx={size / 2} cy={size / 2} r={r} fill="none" stroke={color} strokeOpacity={0.25} strokeWidth={sw} />
        {frac > 0 && <circle cx={size / 2} cy={size / 2} r={r} fill="none" stroke={color} strokeWidth={sw} strokeDasharray={`${c * Math.min(frac, 1)} ${c}`} />}
      </svg>
      <div className="col center" style={{ position: 'absolute', inset: 0 }}>
        <b style={{ fontSize: '1.5rem' }}>{count}</b><span className="sub small">مشترك</span>
      </div>
    </div>
  )
}
export function InfoRow({ icon, k, v, color }: { icon: string; k: string; v: ReactNode; color?: string }) {
  return (
    <div className="row gap12" style={{ padding: '7px 0' }}>
      <div style={{ width: 42, height: 42, borderRadius: 14, background: 'color-mix(in srgb, var(--primary) 18%, transparent)', display: 'flex', alignItems: 'center', justifyContent: 'center', fontSize: '1.2rem', flex: 'none' }}>{icon}</div>
      <b style={{ fontSize: '.9375rem' }}>{k}:</b>
      <span className="w1" style={{ fontSize: '.9375rem', color }}>{v}</span>
    </div>
  )
}
export function SheetRow({ k, v }: { k: string; v: ReactNode }) {
  return <div className="row gap8" style={{ padding: '5px 0', fontSize: '1rem' }}><b>{k}:</b><span>{v}</span></div>
}
export const WaBtn = ({ onClick, children }: { onClick: () => void; children: ReactNode }) =>
  <Btn onClick={onClick} full style={{ background: '#25D366', color: '#fff' }} kind="round">{children}</Btn>

export { money }
export function useBusy() {
  const [busy, set] = useState(false)
  const run = async (f: () => Promise<void>) => { set(true); try { await f() } finally { set(false) } }
  return [busy, run] as const
}
