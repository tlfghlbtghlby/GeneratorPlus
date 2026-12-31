import { useState } from 'react'
import { Me } from '../lib/api'
import { Book } from '../lib/book'
import { ActLog, lp, reminderText } from '../lib/prefs'
import { softDelete } from '../lib/db'
import { OldPay } from '../lib/oldpay'
import { receiptText, printText, STATEMENT_URL } from '../lib/receipt'
import { OpsE, PaymentE, SubscriberE } from '../lib/types'
import { money, monthLabel, monthKeyOf, shiftMonth, waLink } from '../lib/util'
import { Btn, Card, Dialog, Empty, guard, toast, useChunk } from './kit'
import { BigCard, Donut, MonthBar, StatCard, openLink, shareText } from './common'
import { AdjustPayDialog, PaymentSheet, recordPayment } from './pay'
import { useApp } from './ctx'
import { WalletSection } from './wallet'

export class OpsStats {
  constructor(public ops: OpsE[], public interval: number) {}
  get fuelIn() { return this.ops.filter(o => o.kind === 'fuel_in').reduce((n, o) => n + o.value, 0) }
  get fuelOut() { return this.ops.filter(o => o.kind === 'fuel_out').reduce((n, o) => n + o.value, 0) }
  get tank() { return this.fuelIn - this.fuelOut }
  get hours() { return this.ops.filter(o => o.kind === 'run').reduce((n, o) => n + o.value, 0) }
  private get lastService() { return Math.max(0, ...this.ops.filter(o => o.kind === 'service').map(o => o.createdAt)) }
  get hoursSinceService() { const l = this.lastService; return this.ops.filter(o => o.kind === 'run' && o.createdAt > l).reduce((n, o) => n + o.value, 0) }
  get serviceDue() { return this.hours > 0 && this.hoursSinceService >= this.interval }
  get daysLeft(): number | null {
    const week = Date.now() - 7 * 86400000
    const used = this.ops.filter(o => o.kind === 'fuel_out' && o.createdAt >= week).reduce((n, o) => n + o.value, 0)
    return used <= 0 || this.tank <= 0 ? null : Math.floor(this.tank / (used / 7))
  }
}
export const num = (v: number) => (v % 1 === 0 ? Math.round(v).toLocaleString('en-US') : v.toLocaleString('en-US', { minimumFractionDigits: 1, maximumFractionDigits: 1 }))
export function opsAlerts(ops: OpsE[]): string[] {
  const st = new OpsStats(ops, lp.serviceInterval()), out: string[] = []
  if (st.serviceDue) out.push(`حان موعد صيانة المولدة: عملت ${num(st.hoursSinceService)} ساعة منذ آخر صيانة.`)
  const d = st.daysLeft
  if (d != null && d <= 3) out.push(`وقود الخزان يكفي نحو ${d} يوم فقط حسب استهلاك آخر أسبوع.`)
  else if (ops.some(o => o.kind === 'fuel_in' || o.kind === 'fuel_out') && st.tank <= 0) out.push('خزان الوقود فارغ حسب السجل.')
  return out
}

/** Statistics for the chosen month; tapping the paid / unpaid rings opens the dues and payments. */
export function StatsTab({ alerts }: { alerts: string[] }) {
  const { book: b, month, setMonth, limited } = useApp()
  const [page, setPage] = useState(0) // 0 stats, 1 dues, 2 wallet, 3 credit, 4 amps
  const [reports, setReports] = useState(false)
  if (page !== 0) return (
    <div className="col w1" style={{ minHeight: 0, flex: 1 }}>
      <div style={{ paddingTop: 'var(--sat)' }}><Btn kind="text" onClick={() => setPage(0)} style={{ marginRight: 8 }}>→ رجوع إلى الإحصائيات</Btn></div>
      <div className="col" style={{ flex: 1, minHeight: 0 }}>
        {page === 1 ? <DuesTab /> : page === 2 ? (Me.can('wallet') ? <div className="page" style={{ paddingTop: 0 }}><h2 style={{ margin: '0 0 10px' }}>المحفظة</h2><WalletSection /></div> : null) : page === 4 ? <AmpsBreakdown /> : <CreditList />}
      </div>
    </div>)
  const billable = b.active.filter(s => b.due(s) > 0)
  const paidCount = billable.filter(s => b.paid(s) > 0).length, unpaidCount = billable.filter(s => b.left(s) > 0).length
  const total = Math.max(billable.length, 1)
  const dark = document.documentElement.dataset.dark === '1'
  const red = dark ? '#E57373' : '#C0392B'
  const ring = (title: string, frac: number, color: string, count: number, amount: number) => (
    <div className="card click col center w1" style={{ borderRadius: 24, padding: '18px 8px', gap: 12 }} onClick={() => setPage(1)}>
      <b style={{ fontSize: '1.0625rem' }}>{title}</b><Donut frac={frac} color={color} count={count} /><b style={{ fontSize: '1.125rem', color }}>{money(amount)}</b>
    </div>)
  return (
    <div className="scroll" style={{ padding: 'calc(16px + var(--sat)) 16px 16px' }}>
      <div className="col gap12">
        <div className="card row" style={{ justifyContent: 'space-between', padding: '4px 6px' }}>
          <button className="btn text" style={{ fontSize: '1.75rem' }} onClick={() => setMonth(shiftMonth(month, 1))}>‹</button>
          <b className="pri" style={{ fontSize: '1.125rem' }}>📅 {month.slice(5, 7)}/{month.slice(0, 4)}</b>
          <button className="btn text" style={{ fontSize: '1.75rem' }} onClick={() => setMonth(shiftMonth(month, -1))}>›</button>
        </div>
        {alerts.map((a, i) => <div key={i} className="card" style={{ background: 'var(--error-c)', color: 'var(--error)', padding: 14, fontSize: '.875rem' }}>{a}</div>)}
        <div className="row gap12" style={{ alignItems: 'stretch' }}>
          <BigCard title="عدد المشتركين" value={String(b.active.length)} />
          <BigCard title="عدد الأمبيرات" value={String(b.totalAmps)} onClick={() => setPage(4)} />
        </div>
        <div className="row gap12" style={{ alignItems: 'stretch' }}>
          {ring('تم التسديد', paidCount / total, 'var(--primary)', paidCount, b.cardPaid)}
          {ring('مستحق التسديد', unpaidCount / total, red, unpaidCount, b.totalLeft)}
        </div>
        <BigCard title="المبلغ الكلي" value={money(b.cardPaid + b.totalLeft)} />
        {(!limited || Me.can('wallet')) && <BigCard title="المحفظة" value={money(b.walletBalance)} onClick={() => setPage(2)} />}
        <BigCard title="مجموع أرصدة المشتركين المتبقية" value={money(b.totalCredit)} onClick={() => setPage(3)} />
        <Btn kind="out round" full onClick={() => setPage(1)}>المستحقات والدفعات وتسجيل دفعة</Btn>
        {!limited && <div className="row gap12" style={{ alignItems: 'stretch' }}><StatCard label="المصروفات" value={money(b.totalExpenses)} /><StatCard label="الصافي" value={money(b.net)} accent /></div>}
        {!limited && <Btn full kind="round" style={{ minHeight: 50, borderRadius: 14 }} onClick={() => setReports(true)}>التقارير الذكية</Btn>}
        {b.types.every(t => t.ampPrice === 0) && <Card v style={{ fontSize: '.875rem' }}>ابدأ بتحديد سعر الأمبير لكل نوع اشتراك من الإعدادات ← تسعيرة الأمبير، ليحسب التطبيق المستحقات.</Card>}
      </div>
      {reports && <ReportsDialog b={b} onClose={() => setReports(false)} />}
    </div>
  )
}

function CreditList() {
  const { book: b } = useApp()
  const rows = b.subs.map(s => [s, b.creditOf(s)] as [SubscriberE, number]).filter(r => r[1] > 0).sort((x, y) => y[1] - x[1])
  const ch = useChunk(rows, 40)
  return (
    <div className="page"><h2 style={{ margin: '0 0 12px' }}>المشتركون أصحاب الرصيد</h2>
      <div className="scroll">
        {rows.length === 0 ? <div className="col center" style={{ padding: 40, gap: 12 }}><div style={{ fontSize: '3.5rem' }}>📭</div><b style={{ fontSize: '1.125rem' }}>لا يوجد أي بيانات لعرضها</b><span className="sub">لا توجد حركات رصيد.</span></div>
          : <>{ch.items.map(([s, x]) => <Card key={s.id} style={{ borderRadius: 16 }}><div className="row"><b className="w1">{s.serial}. {s.name}</b><b className="pri">{money(x)}</b></div></Card>)}{ch.more}</>}
      </div></div>
  )
}

function AmpsBreakdown() {
  const { book: b } = useApp()
  const gifted = b.active.filter(s => s.giftAmps > 0).sort((x, y) => y.giftAmps - x.giftAmps)
  return (
    <div className="scroll" style={{ padding: 16 }}><div className="col gap12">
      <BigCard title="العدد الحقيقي للأمبيرات" value={String(b.totalAmps)} />
      <div className="row gap12" style={{ alignItems: 'stretch' }}><BigCard title="أمبيرات مدفوعة" value={String(b.paidAmps)} /><BigCard title="أمبيرات هدية" value={String(b.giftAmps)} /></div>
      <div className="sub small">المدفوعة هي التي تُحسب بالمال، والهدية لا تُحسب على المشترك لكنها تستهلك من المولدة.</div>
      <b style={{ fontSize: '1.0625rem' }}>{gifted.length === 0 ? 'لا توجد أمبيرات هدية. تضيفها من تعديل المشترك.' : 'المشتركون الذين لديهم هدية'}</b>
      {gifted.map(s => <Card key={s.id} style={{ borderRadius: 18 }}><div className="row gap10"><span style={{ fontSize: '1.4rem' }}>🎁</span>
        <div className="w1"><b>{s.name}</b><div className="sub small">مدفوعة {s.amps} + هدية {s.giftAmps}</div></div><b className="pri">{s.amps + s.giftAmps} أمبير</b></div></Card>)}
    </div></div>
  )
}

/** Dues and payments for the month; a payment can be registered from here. */
export function DuesTab() {
  const { book: b, month, setMonth, limited } = useApp()
  const [adjusting, setAdjusting] = useState<PaymentE | null>(null), [paying, setPaying] = useState<SubscriberE | null>(null)
  const unpaid = b.active.filter(s => b.left(s) > 0).sort((x, y) => b.left(y) - b.left(x))
  const monthPays = b.pays.filter(p => p.month === month)
  const uch = useChunk(unpaid, 40, month), pch = useChunk(monthPays, 40, month)
  const byId = Object.fromEntries(b.subs.map(s => [s.id, s]))
  const canDelete = !limited
  return (
    <div className="page" style={{ paddingTop: 0 }}>
      <h2 style={{ margin: '0 0 8px', color: 'var(--secondary)' }}>المستحقات</h2>
      <MonthBar month={month} onChange={setMonth} />
      <div className="scroll">
        <b>غير المسددين ({unpaid.length}) • {money(b.totalLeft)}</b>
        {unpaid.length === 0 && <div className="sub">لا توجد مبالغ متبقية لهذا الشهر</div>}
        {uch.items.map(s => (
          <Card key={s.id} className={Me.can('pay') ? 'click' : ''} style={{ borderRadius: 16, padding: 14 }} onClick={() => { if (Me.can('pay')) setPaying(s) }}>
            <div className="row gap8"><div className="w1"><b>{s.serial}. {s.name}</b><div className="small sec">المتبقي {money(b.left(s))}</div></div>
              {s.phone.trim() && lp.waOn() && Me.can('wa') && Me.can('phones') && <Btn kind="text" onClick={() => openLink(waLink(s.phone, reminderText(s.name, money(b.left(s)), monthLabel(month))))}>تذكير</Btn>}
              {Me.can('pay') && <Btn size="sm" onClick={() => setPaying(s)}>دفعة</Btn>}</div>
          </Card>))}
        {uch.more}
        <b style={{ marginTop: 6 }}>دفعات الشهر ({monthPays.length}) • {money(b.totalPaid)}</b>
        {pch.items.map(p => {
          const sub = byId[p.subscriberId]
          return (
            <Card key={p.id} v style={{ borderRadius: 16, padding: '6px 4px 6px 14px' }}>
              <div className="row"><div className="w1"><b>{sub?.name ?? 'مشترك محذوف'}</b><div className="small">{money(p.amount)}{p.note.trim() ? ` • ${p.note}` : ''}</div></div>
                <Btn kind="text" onClick={async () => {
                  const t = receiptText('مولدة+', sub?.name ?? '', money(p.amount), monthLabel(month), { serial: sub?.serial ?? 0, amps: sub?.amps ?? 0, ampPrice: sub ? b.priceAt(sub.typeId, month) : 0, debt: sub ? b.debtTotal(sub) : -1, sub, book: b, at: p.createdAt })
                  toast(await printText(t, sub?.token ? STATEMENT_URL + sub.token : null))
                }}>طباعة</Btn>
                {OldPay.locked(p) ? (!Me.accountant && sub ? <Btn kind="text" onClick={() => setAdjusting(p)}>تعديل</Btn> : <span className="small sec" style={{ padding: '0 10px' }}>مقفلة</span>)
                  : canDelete && <Btn kind="text danger" onClick={() => guard('حذف دفعة', async () => { await softDelete('payments', p.id); ActLog.add('حذف دفعة ' + money(p.amount)) })}>حذف</Btn>}
              </div>
            </Card>)
        })}
        {pch.more}
      </div>
      {adjusting && byId[adjusting.subscriberId] && <AdjustPayDialog p={adjusting} s={byId[adjusting.subscriberId]} onClose={() => setAdjusting(null)} />}
      {paying && <PaymentSheet s={paying} left={b.left(paying)} typeName={b.typeName(paying)} month={month} ampPrice={b.priceAt(paying.typeId, month)} onClose={() => setPaying(null)}
        onSave={(amount, note, kind, print) => { const s = paying; setPaying(null); recordPayment(b, s, month, b.left(s), amount, note, kind, print) }} />}
    </div>
  )
}

interface Arrear { sub: SubscriberE; total: number; months: number }
function arrears(b: Book): Arrear[] {
  const out: Arrear[] = []
  for (const s of b.subs) {
    let m = monthKeyOf(s.createdAt), total = 0, n = 0, g = 0
    while (m <= b.month && g++ < 36) {
      const left = Math.max(b.due(s) - b.paidIn(s, m), 0)
      if (left > 0) { total += left; n++ }
      m = shiftMonth(m, 1)
    }
    if (total > 0) out.push({ sub: s, total, months: n })
  }
  return out.sort((x, y) => y.total - x.total)
}

function ReportsDialog({ b, onClose }: { b: Book; onClose: () => void }) {
  const ar = arrears(b)
  const months = Array.from({ length: 12 }, (_, i) => shiftMonth(b.month, -(11 - i)))
  const paidBy = months.map(m => b.pays.filter(p => p.month === m).reduce((n, p) => n + p.amount, 0))
  const spentBy = months.map(m => b.res.filter(r => r.month === m).reduce((n, r) => n + r.amount, 0))
  const peak = Math.max(1, ...paidBy, ...spentBy)
  const costPerAmp = b.totalAmps > 0 ? Math.floor(b.totalExpenses / b.totalAmps) : 0
  const avgPrice = b.paidAmps > 0 ? Math.floor(b.totalDue / b.paidAmps) : 0
  const ratio = b.totalDue > 0 ? Math.floor(b.totalPaid * 100 / b.totalDue) : 0
  const W = 300, H = 110, slot = W / 12, bw = slot * 0.32
  const share = () => shareText([`تقرير ${monthLabel(b.month)}`, `المشتركون: ${b.active.length} • الأمبيرات: ${b.totalAmps}`, `المستحق: ${money(b.totalDue)}`, `المحصَّل: ${money(b.totalPaid)} (${ratio}%)`,
    `المتبقي: ${money(b.totalLeft)}`, `المصروفات: ${money(b.totalExpenses)}`, `الصافي: ${money(b.net)}`, `رصيد المحفظة: ${money(b.walletBalance)}`, `الديون المتراكمة: ${money(ar.reduce((n, a) => n + a.total, 0))}`].join('\n'))
  return (
    <Dialog title={`تقرير ${monthLabel(b.month)}`} onClose={onClose} actions={<><Btn kind="text" onClick={share}>مشاركة التقرير</Btn><Btn kind="text" onClick={onClose}>إغلاق</Btn></>}>
      <div className="sub small">آخر 12 شهراً: المحصَّل (لون التطبيق) والمصروفات (أحمر)</div>
      <svg viewBox={`0 0 ${W} ${H}`} style={{ width: '100%', direction: 'ltr' }}>
        {months.map((_, i) => { const h1 = H * paidBy[i] / peak, h2 = H * spentBy[i] / peak; return <g key={i}>
          <rect x={i * slot + slot * 0.1} y={H - h1} width={bw} height={h1} fill="var(--primary)" />
          <rect x={i * slot + slot * 0.1 + bw + 2} y={H - h2} width={bw} height={h2} fill="var(--error)" /></g> })}
      </svg>
      <Card v style={{ borderRadius: 14, padding: 12 }}><div className="col gap4">
        <b>نسبة التحصيل: {ratio}%</b><div>كلفة الأمبير الواحد هذا الشهر: {money(costPerAmp)}</div><div>متوسط سعر الأمبير لديك: {money(avgPrice)}</div>
        <div className="small sec">{b.totalAmps === 0 || b.totalExpenses === 0 ? 'أضف المصروفات ليظهر لك سعر التعادل.' : avgPrice >= costPerAmp ? `أنت فوق سعر التعادل بـ ${money(avgPrice - costPerAmp)} للأمبير.` : `تنبيه: سعرك أقل من الكلفة بـ ${money(costPerAmp - avgPrice)} للأمبير.`}</div>
      </div></Card>
      <b>الديون المتراكمة ({ar.length} مشترك) • {money(ar.reduce((n, a) => n + a.total, 0))}</b>
      {ar.length === 0 && <div>لا ديون متراكمة</div>}
      {ar.slice(0, 25).map(a => (
        <div key={a.sub.id} className="row"><div className="w1"><b>{a.sub.name}</b><div className="sub small">{money(a.total)} • {a.months} شهر</div></div>
          {a.sub.phone.trim() && Me.can('phones') && <Btn kind="text" onClick={() => openLink(waLink(a.sub.phone, `السلام عليكم ${a.sub.name}، المتراكم عليك ${money(a.total)} عن ${a.months} شهر. نرجو التسديد، شكراً لك.`))}>تذكير</Btn>}</div>))}
    </Dialog>
  )
}
export { Empty }
