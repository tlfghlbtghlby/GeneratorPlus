/** Compares typed names loosely: invisible marks, tashkeel, spaces and alef/yaa/taa-marbuta spellings do not matter. */
export const normName = (s: string) => s.normalize('NFKC').toLowerCase()
  .replace(/[أإآٱ]/g, 'ا').replace(/[ىیئ]/g, 'ي').replace(/ک/g, 'ك').replace(/[ةہھ]/g, 'ه').replace(/ؤ/g, 'و')
  .replace(/[^\p{L}\p{N}]/gu, '').replace(/\p{M}/gu, '')
export const sameName = (a: string, b: string) => normName(a) !== '' && normName(a) === normName(b)
export const money = (v: number) => Math.round(v).toLocaleString('en-US') + ' د.ع'
const p2 = (n: number) => String(n).padStart(2, '0')
export function monthKeyOf(ms: number) { const d = new Date(ms); return `${String(d.getFullYear()).padStart(4, '0')}-${p2(d.getMonth() + 1)}` }
export const currentMonth = () => monthKeyOf(Date.now())
export function shiftMonth(key: string, delta: number) {
  const y = Number.isFinite(+key.slice(0, 4)) && key.length >= 4 ? +key.slice(0, 4) : +currentMonth().slice(0, 4), m = (Number.isFinite(+key.slice(5, 7)) && key.length >= 7 ? +key.slice(5, 7) : 1) - 1 + delta
  return monthKeyOf(new Date(y, m, 1).getTime())
}
const digitsAt = (k: string, a: number, b: number) => k.length >= b && /^\d+$/.test(k.slice(a, b))
/** True for a date that starts with a 4-digit year, a dash and a 2-digit month (yyyy-MM or yyyy-MM-dd). */
export const okYm = (s: string) => s.length >= 7 && s[4] === '-' && digitsAt(s, 0, 4) && digitsAt(s, 5, 7)
/** "yyyy-MM" -> "M/yyyy". Text that does not have that shape (a damaged or foreign row) is shown as it is and never breaks a screen. */
export const monthLabel = (key: string) => (okYm(key) ? (+key.slice(5, 7)) + '/' + key.slice(0, 4) : key)
/** "yyyy-MM-dd" -> "d/M/yyyy", "yyyy-MM" -> "M/yyyy", anything else as it is. */
export const dayLabel = (key: string) => (key.length >= 10 && okYm(key) && key[7] === '-' && digitsAt(key, 8, 10) ? (+key.slice(8, 10)) + '/' + (+key.slice(5, 7)) + '/' + key.slice(0, 4) : monthLabel(key))
/** A typed note must never start with one of the internal marks (write-off, credit, carried-forward): it would change what the row means. */
export const cleanNote = (n: string) => n.trim().replace(/^[⊘◈⊕−\s]+/, '')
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
