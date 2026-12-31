import { AmpPriceE, BoardE, DebtE, DebtRow, FuseE, PaymentE, ResourceE, SubscriberE, SubTypeE, WalletE, WRow, SUB_DUE_RE, autoFrom, creditSigned, isCredit, isDebtPay, isOff, isWaive } from './types'
import { currentMonth, monthKeyOf, shiftMonth, ymd } from './util'

class Ch { constructor(public date: string, public amount: number, public manualId: string | null = null, public note = '') {} }
const sum = <T,>(a: T[], f: (x: T) => number) => a.reduce((s, x) => s + f(x), 0)

/** Everything the screens need, worked out once per change (a faithful port of the Android `Book`). */
export class Book {
  private eff: PaymentE[]
  pays: PaymentE[]
  waives: PaymentE[]
  private price: Record<string, number>
  active: SubscriberE[]
  // lookup tables built once, so long lists (hundreds of subscribers, thousands of payments) stay smooth
  private paysBySub = new Map<string, PaymentE[]>()
  private storedCredit = new Map<string, number>()
  private paidTotal = new Map<string, number>()
  private manualBySub = new Map<string, DebtE[]>()
  private pricesByType = new Map<string, AmpPriceE[]>()
  private subDues = new Map<string, { amount: number; amps: number }>()   // saved monthly dues, key = subscriber|month
  private chargeCache = new Map<SubscriberE, DebtRow[]>()
  private priceCache = new Map<string, number>()
  private memo: Record<string, unknown> = {}
  constructor(
    public types: SubTypeE[], public subs: SubscriberE[], allPays: PaymentE[], public month: string,
    public res: ResourceE[] = [], public wallet: WalletE[] = [], public prices: AmpPriceE[] = [], public manual: DebtE[] = [],
    public boards: BoardE[] = [], public fuses: FuseE[] = [], public removed: AmpPriceE[] = [], public creditNet = false,
  ) {
    const isAgg = (p: PaymentE) => p.note.startsWith('⊕') || p.note.startsWith('⊘ ⊕')
    const aggs = allPays.filter(isAgg)
    if (aggs.length === 0) this.eff = allPays
    else {
      const firstOrig = new Map<string, number>()
      allPays.filter(p => !isAgg(p)).forEach(p => { const c = firstOrig.get(p.subscriberId); if (c === undefined || p.createdAt < c) firstOrig.set(p.subscriberId, p.createdAt) })
      const keep = new Set<string>()
      const bySub = new Map<string, PaymentE[]>()
      aggs.forEach(p => { const l = bySub.get(p.subscriberId) ?? []; l.push(p); bySub.set(p.subscriberId, l) })
      bySub.forEach((list, sid) => {
        for (const w of [true, false]) {
          const l = list.filter(p => isWaive(p) === w); if (!l.length) continue
          const latest = l.reduce((a, b) => (b.createdAt > a.createdAt ? b : a))
          const fo = firstOrig.get(sid)
          if (fo === undefined || fo > latest.createdAt) keep.add(latest.id)
        }
      })
      this.eff = allPays.filter(p => !isAgg(p) || keep.has(p.id))
    }
    this.pays = this.eff.filter(p => !isWaive(p) && !isCredit(p))
    this.waives = this.eff.filter(p => isWaive(p) && !isCredit(p))
    for (const p of this.eff) if (isCredit(p)) this.storedCredit.set(p.subscriberId, (this.storedCredit.get(p.subscriberId) ?? 0) + creditSigned(p))
    this.price = Object.fromEntries(types.map(t => [t.id, t.ampPrice]))
    for (const p of [...this.pays, ...this.waives]) {
      const l = this.paysBySub.get(p.subscriberId); if (l) l.push(p); else this.paysBySub.set(p.subscriberId, [p])
      this.paidTotal.set(p.subscriberId, (this.paidTotal.get(p.subscriberId) ?? 0) + p.amount)
    }
    for (const d of manual) {
      const l = this.manualBySub.get(d.subscriberId); if (l) l.push(d); else this.manualBySub.set(d.subscriberId, [d])
      const m = SUB_DUE_RE.exec(d.note)
      if (m) { const k = d.subscriberId + '|' + d.date.slice(0, 7), c = this.subDues.get(k); this.subDues.set(k, { amount: (c?.amount ?? 0) + d.amount, amps: (c?.amps ?? 0) + +m[1] }) }
    }
    for (const p of prices) { const l = this.pricesByType.get(p.typeId); if (l) l.push(p); else this.pricesByType.set(p.typeId, [p]) }
    // the subscribers of the month: whoever has a due in it (a subscriber stopped later still counts for the months he was billed); free ones never
    this.active = subs.filter(s => !s.isFree && (this.dueIn(s, month) > 0 || (!autoFrom(s.note) && !isOff(s) && this.fixedStart(s) <= month)))
  }
  private once<V>(k: string, f: () => V): V { if (!(k in this.memo)) this.memo[k] = f(); return this.memo[k] as V }
  /** Price for a month = sum of all pricings added for that month; if none, the type's base price. */
  priceAt(typeId: string, m: string): number {
    const key = typeId + '|' + m, c = this.priceCache.get(key); if (c !== undefined) return c
    const l = (this.pricesByType.get(typeId) ?? []).filter(p => p.month.startsWith(m))
    const v = l.length ? sum(l, p => p.price) : (this.price[typeId] ?? 0)
    this.priceCache.set(key, v); return v
  }
  fixedStart(s: SubscriberE) {
    const k = monthKeyOf(s.createdAt)
    return new Date(s.createdAt).getDate() === 1 ? k : shiftMonth(k, 1)
  }
  /** Automatic charges start here: after the last due saved by a backup import, otherwise his first full month. */
  chargeStart(s: SubscriberE) { const a = autoFrom(s.note), f = this.fixedStart(s); return a && a > f ? a : f }
  private autoDue(s: SubscriberE, m: string) {
    if (s.isFree || isOff(s) || m < this.chargeStart(s)) return 0
    return s.fixedAmount > 0 ? s.fixedAmount : s.amps * this.priceAt(s.typeId, m)
  }
  dueIn(s: SubscriberE, m: string) { return this.autoDue(s, m) + (this.subDues.get(s.id + '|' + m)?.amount ?? 0) }
  /** Amps of his due in a month: as saved when it was issued, not as they are today. */
  ampsIn(s: SubscriberE, m: string) { const d = this.subDues.get(s.id + '|' + m); return (d?.amps ?? 0) + (this.autoDue(s, m) > 0 ? s.amps : 0) }
  paidIn(s: SubscriberE, m: string) { return sum((this.paysBySub.get(s.id) ?? []).filter(p => p.month === m && !isDebtPay(p.note)), p => p.amount) }
  charges(s: SubscriberE): DebtRow[] {
    let r = this.chargeCache.get(s)
    if (!r) { r = this.computeCharges(s); this.chargeCache.set(s, r) }
    return r
  }
  private computeCharges(s: SubscriberE): DebtRow[] {
    const start = this.chargeStart(s), end = currentMonth(), from = autoFrom(s.note)
    const since = ymd(s.createdAt)
    const full = (m: string) => (m.length === 7 ? m + '-01' : m)
    const typePrices = this.pricesByType.get(s.typeId) ?? []
    const own = typePrices.filter(p => p.month.slice(0, 7) <= end && (full(p.month) >= since || p.month.slice(0, 7) > start) && (!from || p.month.slice(0, 7) >= from))
    const list: Ch[] = []
    if (s.isFree || isOff(s)) { /* no automatic charges */ }
    else if (s.fixedAmount > 0) {
      let m = start, n = 0
      while (m <= end && n < 240) { list.push(new Ch(m + '-01', s.fixedAmount)); m = shiftMonth(m, 1); n++ }
    } else {
      own.forEach(p => list.push(new Ch(full(p.month), s.amps * p.price)))
      const base = this.price[s.typeId] ?? 0
      if (base > 0) {
        let m = start, n = 0
        const pricedMonths = new Set(typePrices.map(p => p.month.slice(0, 7)))
        while (m <= end && n < 120) {
          if (!pricedMonths.has(m)) list.push(new Ch(m + '-01', s.amps * base))
          m = shiftMonth(m, 1); n++
        }
      }
    }
    ;(this.manualBySub.get(s.id) ?? []).forEach(d => list.push(new Ch(d.date, d.amount, d.id, d.note)))
    const led = this.storedCredit.get(s.id) ?? 0
    // credit ledger: taken off the debt only when the option is on; money paid out of a derived balance always counts
    let rest = (this.paidTotal.get(s.id) ?? 0) + (this.creditNet ? led : from ? 0 : Math.min(0, led))
    const sorted = list.map((c, i) => ({ c, i })).sort((a, b) => (a.c.date < b.c.date ? -1 : a.c.date > b.c.date ? 1 : a.i - b.i)).map(x => x.c)
    // Step 1: a payment (or write-off) made for a month settles that month's charges first, preferring the charge whose remaining amount equals it,
    // so paying one of several same-month dues clears that one and not an older one. Step 2: what is left settles the oldest charges, as before.
    const room = sorted.map(c => c.amount)
    const byMonth = new Map<string, PaymentE[]>()
    for (const p of this.paysBySub.get(s.id) ?? []) if (p.amount > 0) { const k = p.month.slice(0, 7); const l = byMonth.get(k); if (l) l.push(p); else byMonth.set(k, [p]) }
    byMonth.forEach((ps, m) => {
      const idx: number[] = []
      sorted.forEach((c, i) => { if (c.date.slice(0, 7) === m) idx.push(i) })
      if (!idx.length) return
      for (const p of [...ps].sort((a, b) => a.createdAt - b.createdAt)) {
        let r = p.amount
        const exact = idx.find(i => room[i] === r)
        if (exact !== undefined) { room[exact] = 0; rest -= r; continue }
        for (const i of idx) { if (r <= 0) break; const t = Math.min(r, room[i]); room[i] -= t; r -= t; rest -= t }
      }
    })
    return sorted.map((c, i) => {
      const p = Math.min(rest, room[i]); rest -= p
      const left = room[i] - p
      return { month: c.date, due: c.amount, paid: c.amount - left, left, manualId: c.manualId, note: c.note }
    })
  }
  removedFor(s: SubscriberE): DebtRow[] {
    if (s.isFree || isOff(s) || s.fixedAmount > 0) return []
    const start = monthKeyOf(s.createdAt), end = currentMonth(), since = ymd(s.createdAt), from = autoFrom(s.note)
    const full = (m: string) => (m.length === 7 ? m + '-01' : m)
    return this.removed.filter(p => p.typeId === s.typeId && p.month.slice(0, 7) <= end && (full(p.month) >= since || p.month.slice(0, 7) > start) && (!from || p.month.slice(0, 7) >= from))
      .sort((a, b) => (a.month < b.month ? -1 : a.month > b.month ? 1 : 0))
      .map(p => ({ month: full(p.month), due: s.amps * p.price, paid: 0, left: 0, note: '' }))
  }
  removedMonths(s: SubscriberE): Set<string> {
    return new Set(this.removed.filter(r => r.typeId === s.typeId && !this.prices.some(p => p.typeId === s.typeId && p.month.slice(0, 7) === r.month.slice(0, 7)) && (this.price[s.typeId] ?? 0) <= 0).map(r => r.month.slice(0, 7)))
  }
  debts(s: SubscriberE) { return this.charges(s).filter(c => c.left > 0) }
  debtTotal(s: SubscriberE) { return sum(this.debts(s), d => d.left) }
  /** A subscriber brought from a backup keeps the credit balance he had there; others have what he paid beyond everything due. */
  balanceOf(s: SubscriberE) {
    const led = this.storedCredit.get(s.id) ?? 0
    const paid = this.paidTotal.get(s.id) ?? 0, due = sum(this.charges(s), c => c.due)
    // a subscriber brought from a backup keeps exactly his ledger balance (less his debt when the option is on)
    if (autoFrom(s.note)) return Math.max(0, this.creditNet ? led - Math.max(0, due - paid) : led)
    return Math.max(0, paid + led - due)
  }
  /** The credit ledger of one subscriber, newest first. */
  ledgerOf(s: SubscriberE) { return this.eff.filter(p => isCredit(p) && p.subscriberId === s.id).sort((x, y) => y.createdAt - x.createdAt) }
  creditLedger(s: SubscriberE) { return this.storedCredit.get(s.id) ?? 0 }
  /** Credit shown in the month's list: the stored balance (plus what he overpaid in a month after the import), or the month's overpayment. */
  creditOf(s: SubscriberE) {
    const over = Math.max(0, this.paid(s) - this.due(s)), a = autoFrom(s.note)
    if (a) return this.creditNet ? this.balanceOf(s) : Math.max(0, this.storedCredit.get(s.id) ?? 0) + (this.month >= a ? over : 0)
    return this.active.includes(s) ? over : 0
  }
  typeName(s: SubscriberE) { return this.types.find(t => t.id === s.typeId)?.name ?? '—' }
  due(s: SubscriberE) { return this.dueIn(s, this.month) }
  paid(s: SubscriberE) { return this.paidIn(s, this.month) }
  left(s: SubscriberE) { return Math.max(0, this.due(s) - this.paid(s)) }
  get totalDue() { return sum(this.active, s => this.due(s)) }
  get totalPaid() { return this.once('totalPaid', () => sum(this.pays.filter(p => p.month === this.month), p => p.amount)) }
  get totalLeft() { return sum(this.active, s => this.left(s)) }
  get totalCredit() { return this.once('totalCredit', () => sum(this.subs, s => this.creditOf(s))) }
  get paidAmps() { return this.once('paidAmps', () => sum(this.active, s => this.ampsIn(s, this.month))) }
  /** What the month's cards show, as the other program does: payments made on the month's dues, plus what is still owed. */
  get cardPaid() { return this.once('cardPaid', () => sum(this.active, s => this.paid(s))) }
  get giftAmps() { return sum(this.active, s => s.giftAmps) }
  get totalAmps() { return this.paidAmps + this.giftAmps }
  get totalExpenses() { return sum(this.res.filter(r => r.month === this.month), r => r.amount) }
  get net() { return this.totalPaid - this.totalExpenses }
  get walletStart() { const l = this.wallet.filter(w => w.type === 'start'); return l.length ? Math.min(...l.map(w => w.createdAt)) : Number.MAX_SAFE_INTEGER }
  walletRows(owner: string): WRow[] {
    const st = this.walletStart, out: WRow[] = []
    const names = new Map(this.subs.map(s => [s.id, s.name]))
    this.wallet.filter(w => w.type !== 'start').forEach(w => {
      if (w.type.startsWith('settle')) {
        const label = w.type === 'settle_full' ? 'تحاسب كامل' : 'تحاسب جزئي'
        out.push({ id: w.id, type: 'settle', signed: -w.amount, title: label, desc: w.note, acc: w.withAcc, time: w.createdAt, deletable: true, extra: '' })
        out.push({ id: w.id, type: 'settle_in', signed: w.amount, title: `استلام من محاسب (${label})`, desc: w.note, acc: '', time: w.createdAt, deletable: false, extra: w.withAcc })
      } else if (w.kind === 'deposit') out.push({ id: w.id, type: 'deposit', signed: w.amount, title: 'إيداع', desc: w.note, acc: '', time: w.createdAt, deletable: true, extra: '' })
      else out.push({ id: w.id, type: 'withdraw', signed: -w.amount, title: 'سحب', desc: w.note, acc: '', time: w.createdAt, deletable: true, extra: '' })
    })
    this.pays.filter(p => p.deletedAt == null && p.createdAt >= st).forEach(p => {
      const acc = !p.createdBy || p.createdBy === owner ? '' : p.createdBy
      out.push({ id: p.id, type: 'payment', signed: p.amount, title: 'تسديد', desc: names.get(p.subscriberId) ?? '', acc, time: p.createdAt, deletable: false, extra: p.month })
    })
    this.res.filter(r => r.deletedAt == null && r.createdAt >= st).forEach(r => {
      out.push({ id: r.id, type: 'expense', signed: -r.amount, title: 'مصروفات', desc: r.note, acc: '', time: r.createdAt, deletable: false, extra: r.kind })
    })
    return out.sort((a, b) => b.time - a.time)
  }
  get walletBalance() { return this.once('walletBalance', () => sum(this.walletRows(''), r => r.signed)) }
}
