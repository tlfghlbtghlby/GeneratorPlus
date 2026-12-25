import { PaymentE } from './types'
const K = 'gp_retention_months'
/** Payments older than the online retention period are folded into one carried-forward row on the server, so they are locked. */
export const OldPay = {
  months: () => +(localStorage.getItem(K) ?? 6),
  setMonths(m: number) { if (m >= 1 && m <= 60) localStorage.setItem(K, String(m)) },
  locked(p: PaymentE) {
    if (p.note.startsWith('⊕') || p.note.startsWith('⊘ ⊕')) return true
    const cut = new Date(); cut.setMonth(cut.getMonth() - OldPay.months())
    return p.createdAt < cut.getTime()
  },
  LOCK_TEXT: 'هذه الدفعة أقدم من مدة الحفظ فلا يمكن تعديلها أو حذفها. لتصحيح خطأ أضف دفعة تعديل جديدة.',
}
