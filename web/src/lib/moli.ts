import initSqlJs from 'sql.js'
import wasmUrl from 'sql.js/dist/sql-wasm-browser.wasm?url'
import { md5 } from 'js-md5'
import { db } from './db'
import { monthKeyOf, shiftMonth } from './util'
import { CREDIT_MARK, DEBT_PAY_TAG, withOff } from './types'

/** Same ids as the Android app makes (a name-based UUID), so the same backup restored on two devices never doubles. */
function uid(s: string | null | undefined): string {
  const h = new Uint8Array(md5.arrayBuffer('moalida:' + s))
  h[6] = (h[6] & 0x0f) | 0x30; h[8] = (h[8] & 0x3f) | 0x80
  const x = Array.from(h, b => b.toString(16).padStart(2, '0')).join('')
  return `${x.slice(0, 8)}-${x.slice(8, 12)}-${x.slice(12, 16)}-${x.slice(16, 20)}-${x.slice(20)}`
}
/** The backup writes UTC times such as "2024-12-21 10:16:53.755". */
function ts(s: any, fallback: number): number {
  if (typeof s !== 'string') return fallback
  const t = Date.parse(s.trim().slice(0, 19).replace(' ', 'T') + 'Z')
  return Number.isNaN(t) ? fallback : t
}
type Row = Record<string, any>
const str = (v: any): string | null => (typeof v === 'string' && v.trim() ? v : null)
const num = (v: any) => (typeof v === 'number' ? v : 0)

export const isMoli = (b: Uint8Array) => b.length > 100 && String.fromCharCode(b[0], b[1], b[2], b[3]) === 'MOLI'

export async function moliImport(buf: ArrayBuffer, progress: (p: string, pct: number) => void): Promise<[string, number][]> {
  const bytes = new Uint8Array(buf)
  if (!isMoli(bytes)) throw new Error('هذا الملف ليس نسخة احتياطية صالحة')
  const dataLen = new DataView(buf).getUint32(12, true)
  let gs = -1
  for (let i = 16; i < bytes.length - 3; i++) if (bytes[i] === 0x1f && bytes[i + 1] === 0x8b && bytes[i + 2] === 0x08) { gs = i; break }
  if (gs < 0) throw new Error('بنية الملف غير مدعومة')
  progress('فك الضغط', 5)
  const raw = await new Response(new Blob([bytes.subarray(gs, gs + dataLen > gs && gs + dataLen <= bytes.length ? gs + dataLen : bytes.length)]).stream().pipeThrough(new DecompressionStream('gzip'))).arrayBuffer()
  progress('قراءة الملف', 15)
  const SQL = await initSqlJs({ locateFile: () => wasmUrl })
  const sdb = new SQL.Database(new Uint8Array(raw))
  const rows = (t: string): Row[] => {
    try {
      const r = sdb.exec(`SELECT * FROM "${t}"`)[0]; if (!r) return []
      return r.values.map(v => Object.fromEntries(r.columns.map((c, i) => [c, v[i]])))
    } catch { return [] }
  }
  try {
    let total = 1, done = 0, cur = ''
    const now = Date.now()
    const progress0 = progress; progress = (l: string, p: number) => { cur = l || cur; progress0(cur, p) }
    const base = { updatedAt: now, dirty: true, pushed: false, attempts: 0 }
    const D = db(), out: [string, number][] = []
    // rows written so far out of all rows, so the bar moves smoothly from 20% to 99%
    
    const save = async (t: string, list: any[]) => {
      for (let i = 0; i < list.length; i += 500) {
        await D.tbl(t as any).bulkPut(list.slice(i, i + 500)); done += Math.min(500, list.length - i)
        progress(cur, 20 + Math.round(79 * Math.min(done, total) / total))
        await new Promise(r => setTimeout(r, 0))   // let the screen redraw
      }
    }

    const subscriptions = rows('Subscription')
    total = ['Subscription', 'Board', 'Phase', 'Rate', 'Subscriber', 'Invoice', 'Expense', 'WalletTransaction'].reduce((n, t) => n + rows(t).length, 0) || 1
    progress('الاشتراكات والبوردات', 20)
    await save('sub_types', subscriptions.map(o => ({ id: uid(o.id), name: str(o.name) ?? 'اشتراك', ampPrice: 0, deletedAt: null, ...base })))
    out.push(['الاشتراكات', subscriptions.length])
    const boards = rows('Board').sort((a, b) => num(a.orderIndex) - num(b.orderIndex))
    await save('boards', boards.map(o => ({ id: uid(o.id), name: str(o.name) ?? 'بورد', deletedAt: null, ...base })))
    out.push(['البوردات', boards.length])
    const phases = rows('Phase')
    await save('fuses', phases.map(o => ({ id: uid(o.id), boardId: uid(o.boardId), name: str(o.name) ?? 'فيز', deletedAt: null, ...base })))
    out.push(['الفيزات', phases.length])
    const rates = rows('Rate')
    await save('amp_prices', rates.map(o => ({ id: uid(o.id), typeId: uid(o.subscriptionId), month: String(o.date ?? '').slice(0, 10), price: num(o.amperCost), deletedAt: null, ...base })))
    out.push(['التسعيرات', rates.length])
    const rateById = new Map(rates.map(r => [r.id, r]))

    progress('المشتركون', 20)
    const subs = rows('Subscriber'), subById = new Map<string, any>(), subRows: any[] = []
    // every due of the backup is saved as it was issued; automatic charges only begin the month after the last one
    let lastDue = ''
    for (const d of rows('RateDue')) {
      if (num(d.isCanceled) || String(d.type) !== 'SUBSCRIPTION') continue
      const r = rateById.get(d.rateId); const m = r ? String(r.date ?? '').slice(0, 7) : ''
      if (m > lastDue) lastDue = m
    }
    const autoMonth = lastDue ? shiftMonth(lastDue, 1) : ''
    for (const o of subs) {
      const extra: string[] = []
      if (str(o.notes)) extra.push(o.notes)
      if (num(o.amperDiscount) > 0) extra.push(`خصم ${num(o.amperDiscount)} أمبير`)
      const inactive = !num(o.isActive)
      const e = { id: uid(o.id), serial: num(o.index), name: str(o.name) ?? 'مشترك', phone: str(o.phoneNumber) ?? '', amps: num(o.amperCount), typeId: uid(o.subscriptionId),
        note: withOff((autoMonth && !num(o.isFree) ? `⏩${autoMonth}⏩ ` : '') + extra.join(' | '), inactive), createdAt: ts(o.createdAt, now), updatedAt: now, deletedAt: null, dirty: true, pushed: false, attempts: 0, token: '',
        boardId: str(o.boardId) ? uid(o.boardId) : '', fuseId: str(o.phaseId) ? uid(o.phaseId) : '', fixedAmount: num(o.fixedDueAmount), giftAmps: 0, isFree: !!num(o.isFree), houseNumber: str(o.houseNumber) ?? '' }
      subById.set(o.id, e); subRows.push(e)
    }
    await save('subscribers', subRows); out.push(['المشتركون', subs.length])

    progress('التسديدات', 20)
    const invoices = rows('Invoice'), pays: any[] = []
    const dueById = new Map(rows('RateDue').map(d => [d.id, d]))
    // a payment with no month of its own (paying an old debt) belongs to the month of the due it settles
    // a payment belongs to the month of the due it settles; payments of older debts are tagged so they stay out of a month's cards
    const monthOf = (o: Row, created: number) => {
      const d = dueById.get(o.rateDueId), r = d ? rateById.get(d.rateId) : null
      if (d && String(d.type) === 'SUBSCRIPTION' && r) return String(r.date ?? '').slice(0, 7)
      if (d) return String(d.createdAt ?? '').slice(0, 7) || monthKeyOf(created)
      const rd = String(o.rateDate ?? '').slice(0, 7); if (rd) return rd
      return monthKeyOf(created)
    }
    const isDebtDue = (o: Row) => { const d = dueById.get(o.rateDueId); return !!d && String(d.type) !== 'SUBSCRIPTION' }
    for (const o of invoices) {
      const sub = subById.get(o.subscriberId); if (!sub) continue
      const method = str(o.paymentMethod) ?? 'CASH'
      const created = ts(o.createdAt, now)
      pays.push({ id: uid(o.id), subscriberId: sub.id, amount: num(o.amount), month: monthOf(o, created),
        note: (`وصل ${str(o.number) ?? ''}` + (method !== 'CASH' ? ` (${method})` : '')).trim() + (isDebtDue(o) ? DEBT_PAY_TAG : ''), createdAt: created, createdBy: '', ...base, deletedAt: num(o.isCanceled) ? ts(o.canceledAt, now) : null })
    }
    // credit balances kept in the backup (a stored balance per subscriber, apart from debts)
    const credits = new Map<string, { amount: number; at: number }>()
    for (const o of rows('SubscriberCredit')) {
      if (num(o.isCanceled) || !subById.has(o.subscriberId)) continue
      const c = credits.get(o.subscriberId) ?? { amount: 0, at: 0 }
      credits.set(o.subscriberId, { amount: c.amount + num(o.amount), at: Math.max(c.at, ts(o.createdAt, now)) })
    }
    for (const [sid, c] of credits) if (c.amount > 0)
      pays.push({ id: uid('credit:' + sid), subscriberId: subById.get(sid).id, amount: c.amount, month: lastDue || monthKeyOf(now), note: CREDIT_MARK + ' رصيد سابق', createdAt: c.at, createdBy: '', ...base, deletedAt: null })
    await save('payments', pays); out.push(['التسديدات', invoices.length])

    progress('المستحقات', 20)
    const debts: any[] = []
    for (const d of rows('RateDue')) {
      if (num(d.isCanceled) || num(d.amount) <= 0) continue
      const sub = subById.get(d.subscriberId); if (!sub) continue
      const rate = rateById.get(d.rateId), sd = String(d.type) === 'SUBSCRIPTION'
      const date = (sd && rate ? String(rate.date ?? '').slice(0, 10) : '') || String(d.createdAt ?? '').slice(0, 10) || new Date(sub.createdAt).toISOString().slice(0, 10)
      const note = sd ? `اشتراك ${num(d.amperCount) || sub.amps} أمبير` : (str(d.description) ?? (String(d.type) === 'OLD_VERSION' ? 'دين سابق' : 'دين مستورد'))
      debts.push({ id: uid('due:' + d.id), subscriberId: sub.id, amount: num(d.amount), date, note, deletedAt: null, ...base })
    }
    await save('manual_debts', debts); out.push(['المستحقات', debts.length])

    progress('المصاريف والمحفظة', 20)
    const exps = rows('Expense')
    await save('resources', exps.map(o => {
      const t = String(o.type ?? '').toUpperCase()
      const kind = /FUEL|GAS|DIESEL/.test(t) ? 'fuel' : /MAINT|REPAIR/.test(t) ? 'maintenance' : /SALAR|WAGE/.test(t) ? 'salary' : t.includes('EXPENSE') ? 'expense' : 'other'
      const created = ts(o.createdAt, now), q = num(o.quantity) > 0 ? ` (الكمية ${num(o.quantity)})` : ''
      return { id: uid(o.id), kind, amount: num(o.cost), month: monthKeyOf(created), note: ((str(o.description) ?? str(o.type) ?? '') + q).trim(), createdAt: created, deletedAt: null, ...base }
    }))
    out.push(['المصاريف', exps.length])
    // the wallet is what has not been settled yet
    const wal = rows('WalletTransaction').filter(o => !num(o.isCanceled) && !num(o.isReversed) && !num(o.isSettled))
    await save('wallet_entries', wal.map(o => {
      const t = String(o.type ?? '').toUpperCase()
      return { id: uid(o.id), kind: /WITHDRAW|EXPENSE|SETTLE/.test(t) ? 'withdraw' : 'deposit', amount: num(o.amount), note: str(o.description) ?? (t.includes('INVOICE') ? 'تسديد فاتورة' : String(o.type ?? '')),
        createdAt: ts(o.createdAt, now), type: '', withAcc: '', deletedAt: null, ...base }
    }))
    out.push(['حركات المحفظة', wal.length])
    return out
  } finally { sdb.close() }
}
