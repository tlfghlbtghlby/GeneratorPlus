/** Compares typed names loosely: invisible marks, tashkeel, spaces and alef/yaa/taa-marbuta spellings do not matter. */
export const normName = (s: string) => s.normalize('NFKC').replace(/[\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFEFF\u0640\u064B-\u065F]/g, '')
  .replace(/[أإآٱ]/g, 'ا').replace(/ى/g, 'ي').replace(/ة/g, 'ه').replace(/\s+/g, ' ').trim().toLowerCase()
export const sameName = (a: string, b: string) => normName(a) !== '' && normName(a) === normName(b)
export const money = (v: number) => Math.round(v).toLocaleString('en-US') + ' د.ع'
const p2 = (n: number) => String(n).padStart(2, '0')
export function monthKeyOf(ms: number) { const d = new Date(ms); return `${String(d.getFullYear()).padStart(4, '0')}-${p2(d.getMonth() + 1)}` }
export const currentMonth = () => monthKeyOf(Date.now())
export function shiftMonth(key: string, delta: number) {
  const y = +key.slice(0, 4), m = +key.slice(5, 7) - 1 + delta
  return monthKeyOf(new Date(y, m, 1).getTime())
}
export const monthLabel = (key: string) => (+key.slice(5, 7)) + '/' + key.slice(0, 4)
export const ymd = (ms: number) => { const d = new Date(ms); return `${d.getFullYear()}-${p2(d.getMonth() + 1)}-${p2(d.getDate())}` }
export const uuid = () => crypto.randomUUID()
export function waLink(phone: string, text: string) {
  let d = phone.replace(/\D/g, '')
  if (d.startsWith('00')) d = d.slice(2); else if (d.startsWith('0')) d = '964' + d.slice(1)
  return 'https://wa.me/' + d + '?text=' + encodeURIComponent(text)
}
export const PHONE_RULE = 'الرقم يبدأ بـ 0 ويتكون من 11 رقماً، أو بدون الصفر ويتكون من 10 أرقام'
export const phoneLen = (s: string) => (s.startsWith('0') ? 11 : 10)
export const fmtDate = (t: number) => { const d = new Date(t); return `${p2(d.getDate())}/${p2(d.getMonth() + 1)}/${d.getFullYear()}` }
export const fmtDT = (t: number) => { const d = new Date(t); return `${d.getFullYear()}/${p2(d.getMonth() + 1)}/${p2(d.getDate())} ${p2(d.getHours())}:${p2(d.getMinutes())}` }
export function fmtTime12(t: number) {
  const d = new Date(t); let h = d.getHours() % 12; if (h === 0) h = 12
  return `${p2(h)}:${p2(d.getMinutes())} ${d.getHours() >= 12 ? 'م' : 'ص'}`
}
