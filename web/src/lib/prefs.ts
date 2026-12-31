/** Small per-device settings (never uploaded). */
const g = (k: string) => localStorage.getItem('gp_' + k)
const s = (k: string, v: string) => localStorage.setItem('gp_' + k, v)
const gb = (k: string, d: boolean) => { const v = g(k); return v == null ? d : v === '1' }
const sb = (k: string, v: boolean) => s(k, v ? '1' : '0')

export const DEFAULT_TEMPLATE = 'السلام عليكم {الاسم}، نذكّرك بأن المتبقي عليك {المبلغ} عن شهر {الشهر}. شكراً لك.'
export const DEFAULT_PAY_TEMPLATE = 'السلام عليكم {الاسم}، استلمنا منك {المبلغ} عن شهر {الشهر}. المتبقي عليك {المتبقي}. شكراً لك.'

export const lp = {
  template: () => g('wa_template') ?? DEFAULT_TEMPLATE, setTemplate: (v: string) => s('wa_template', v),
  paper: () => g('paper') ?? '58', setPaper: (v: string) => s('paper', v),
  receiptTitle: () => g('receipt_title') ?? '', setReceiptTitle: (v: string) => s('receipt_title', v),
  guardOn: () => gb('guard', false), setGuard: (v: boolean) => sb('guard', v),
  printer: () => g('printer') ?? '', setPrinter: (v: string) => s('printer', v),
  serviceInterval: () => +(g('service_hours') ?? 100), setServiceInterval: (v: number) => s('service_hours', String(v)),
  receiptFooter: () => g('receipt_footer') ?? 'شكراً لكم', setReceiptFooter: (v: string) => s('receipt_footer', v),
  gen: () => g('gen_name') ?? '', setGen: (v: string) => s('gen_name', v),
  accName: () => g('acc_name') ?? '', setAccName: (v: string) => s('acc_name', v),
  autoSync: () => gb('auto_sync', true), setAutoSync: (v: boolean) => sb('auto_sync', v),
  autoPrint: () => (g('auto_print') != null ? gb('auto_print', false) : lp.printer() !== ''), setAutoPrint: (v: boolean) => sb('auto_print', v),
  /** When on, a subscriber's credit balance is taken off his debt (the credit ledger itself is never touched). */
  creditNet: () => gb('credit_net', false), setCreditNet: (v: boolean) => sb('credit_net', v),
  waOn: () => gb('wa_on', true), setWaOn: (v: boolean) => sb('wa_on', v),
  waAfterPay: () => gb('wa_after_pay', false), setWaAfterPay: (v: boolean) => sb('wa_after_pay', v),
  payTemplate: () => g('wa_pay_template') ?? DEFAULT_PAY_TEMPLATE, setPayTemplate: (v: string) => s('wa_pay_template', v),
  rf: (k: string) => gb('rf_' + k, true), setRf: (k: string, v: boolean) => sb('rf_' + k, v),
  deviceId() {
    const c = g('device_id'); if (c) return c
    const chars = 'abcdefghijklmnopqrstuvwxyz0123456789'
    const id = Array.from({ length: 12 }, () => chars[Math.floor(Math.random() * chars.length)]).join('')
    s('device_id', id); return id
  },
  /** Values that belong to one account (its log, generator and accountant names, receipt texts) never show up for another account on the same browser. */
  bindUser(uid: string) {
    if (!uid) return
    const prev = g('bound_uid') ?? ''
    if (prev && prev !== uid) ['act_log', 'gen_name', 'acc_name', 'receipt_title', 'receipt_footer', 'wa_template', 'wa_pay_template'].forEach(k => localStorage.removeItem('gp_' + k))
    s('bound_uid', uid)
  },
  /** What is erased from this browser when the account is deleted (the cloud copy is handled by the service). */
  forgetUser() { ['act_log', 'gen_name', 'acc_name', 'receipt_title', 'receipt_footer', 'wa_template', 'wa_pay_template', 'bound_uid'].forEach(k => localStorage.removeItem('gp_' + k)) },
  theme: () => g('theme') ?? 'system', setTheme: (v: string) => s('theme', v),
  font: () => g('font') ?? 'default', setFont: (v: string) => s('font', v),
  fontScale: () => +(g('font_scale') ?? 1), setFontScale: (v: number) => s('font_scale', String(v)),
  fontBold: () => gb('font_bold', false), setFontBold: (v: boolean) => sb('font_bold', v),
}

export const reminderText = (name: string, amount: string, month: string) =>
  lp.template().replace('{الاسم}', name).replace('{المبلغ}', amount).replace('{الشهر}', month)

/** Local activity log (latest 150 actions, kept on this device). */
export const ActLog = {
  add(text: string) {
    try {
      const arr = JSON.parse(g('act_log') ?? '[]')
      s('act_log', JSON.stringify([{ t: Date.now(), x: text }, ...arr.slice(0, 149)]))
    } catch { /* ignore */ }
  },
  all(): [number, string][] { try { return JSON.parse(g('act_log') ?? '[]').map((o: any) => [o.t, o.x]) } catch { return [] } },
}
