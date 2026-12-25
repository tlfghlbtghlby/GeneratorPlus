export interface Base { id: string; updatedAt: number; deletedAt: number | null; dirty: boolean; pushed: boolean; attempts: number }
export interface SubTypeE extends Base { name: string; ampPrice: number }
/** A subscriber the owner stopped: kept in the list (grey, marked) but not billed or counted. Kept as the first character of the note, so every device and the server carry it without a new column. */
export const OFF_MARK = '⛔'
export const isOff = (s: { note: string }) => s.note.startsWith(OFF_MARK)
export const plainNote = (n: string) => (n.startsWith(OFF_MARK) ? n.slice(OFF_MARK.length).trim() : n)
export const withOff = (n: string, off: boolean) => ((off ? OFF_MARK + ' ' : '') + plainNote(n).trim()).trim()

export interface SubscriberE extends Base {
  serial: number; name: string; phone: string; amps: number; typeId: string; note: string; createdAt: number
  token: string; boardId: string; fuseId: string; fixedAmount: number; giftAmps: number; isFree: boolean; houseNumber: string
}
export interface PaymentE extends Base { subscriberId: string; amount: number; month: string; note: string; createdAt: number; createdBy: string }
export interface ResourceE extends Base { kind: string; amount: number; month: string; note: string; createdAt: number }
export interface OpsE extends Base { kind: string; value: number; note: string; createdAt: number }
export interface WalletE extends Base { kind: string; amount: number; note: string; createdAt: number; type: string; withAcc: string }
export interface AmpPriceE extends Base { typeId: string; month: string; price: number }
export interface DebtE extends Base { subscriberId: string; amount: number; date: string; note: string }
export interface BoardE extends Base { name: string }
export interface FuseE extends Base { boardId: string; name: string }

export const WAIVE_MARK = '⊘'
export const isWaive = (p: { note: string }) => p.note.startsWith(WAIVE_MARK)

export interface Profile { ownerName: string; phone: string; generatorName: string; governorate: string; area: string }
export interface License { plan: string; startsAt: number; expiresAt: number; active: boolean }
export const licValid = (l: License, now = Date.now()) => l.active && now >= l.startsAt && now < l.expiresAt
export const daysLeft = (l: License, now = Date.now()) => (l.expiresAt <= now ? 0 : Math.floor((l.expiresAt - now + 86399999) / 86400000))
export interface RemoteSettings {
  whatsappNumber: string; whatsappLink: string; telegramLink: string; supportLink: string; websiteLink: string; notice: string; maintenance: boolean
}
export interface Note { id: string; title: string; body: string; link: string; at: number; read: boolean }

export const ACC_PERMS: [string, string][] = [
  ['pay', 'تسديد الاشتراكات'],
  ['paycustom', 'التسديد المخصص (جزئي / مقطوع / مجاني)'],
  ['editsub', 'تعديل معلومات المشترك'],
  ['boardsmgr', 'البوردات والمشتركين (إضافة)'],
  ['prices', 'تسعيرة الأمبير والاشتراكات'],
  ['resources', 'الموارد'],
  ['stats', 'الإحصائيات'],
  ['wallet', 'إدارة المحفظة (رؤيتها)'],
  ['balance', 'إدارة الرصيد (إضافة وسحب)'],
  ['phones', 'رؤية أرقام هواتف المشتركين'],
  ['wa', 'إرسال رسائل الوتساب'],
]

export interface DebtRow { month: string; due: number; paid: number; left: number; manualId?: string | null; note: string }
export interface WRow { id: string; type: string; signed: number; title: string; desc: string; acc: string; time: number; deletable: boolean; extra: string }
