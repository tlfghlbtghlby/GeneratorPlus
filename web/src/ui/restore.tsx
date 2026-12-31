import { useState } from 'react'
import { Book } from '../lib/book'
import { db, existingIds, put } from '../lib/db'
import { ActLog } from '../lib/prefs'
import { Me } from '../lib/api'
import { okYm } from '../lib/util'
import { SubscriberE } from '../lib/types'
import { Btn, Card, PageTop } from './kit'
import { downloadFile, pickFile } from './common'
import { useApp } from './ctx'
import { isMoli, moliImport } from '../lib/moli'

export function backupJson(b: Book): string {
  return JSON.stringify({
    app: 'GeneratorPlus', v: 2, owner: Me.owner,
    types: b.types.map(t => ({ id: t.id, name: t.name, price: t.ampPrice })),
    subs: b.subs.map(s => ({ id: s.id, serial: s.serial, name: s.name, phone: s.phone, amps: s.amps, type: s.typeId, note: s.note, c: s.createdAt, token: s.token, board: s.boardId, fuse: s.fuseId, fixed: s.fixedAmount, gift: s.giftAmps, free: s.isFree })),
    pays: [...b.pays, ...b.waives].map(p => ({ id: p.id, sub: p.subscriberId, amount: p.amount, month: p.month, note: p.note, c: p.createdAt })),
    res: b.res.map(r => ({ id: r.id, kind: r.kind, amount: r.amount, month: r.month, note: r.note, c: r.createdAt })),
    wal: b.wallet.map(w => ({ id: w.id, kind: w.kind, type: w.type, acc: w.withAcc, amount: w.amount, note: w.note, c: w.createdAt })),
    boards: b.boards.map(x => ({ id: x.id, name: x.name })),
    fuses: b.fuses.map(x => ({ id: x.id, board: x.boardId, name: x.name })),
    prices: b.prices.map(x => ({ id: x.id, type: x.typeId, date: x.month, price: x.price })),
    debts: b.manual.map(x => ({ id: x.id, sub: x.subscriberId, amount: x.amount, date: x.date, note: x.note })),
  })
}

/** Restores a backup made by this program; only items that are missing are added. */
/** MD5 of a UTF-8 text (as 16 bytes). Needed so that the id derived here equals the one the Android app derives (UUID v3). */
function md5(text: string): Uint8Array {
  const msg = new TextEncoder().encode(text), n = msg.length
  const len = (((n + 8) >> 6) + 1) << 6, buf = new Uint8Array(len)
  buf.set(msg); buf[n] = 0x80
  const dv = new DataView(buf.buffer); dv.setUint32(len - 8, (n * 8) >>> 0, true); dv.setUint32(len - 4, Math.floor((n * 8) / 4294967296), true)
  const K = Array.from({ length: 64 }, (_, i) => Math.floor(Math.abs(Math.sin(i + 1)) * 4294967296) >>> 0)
  const S = [7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21]
  let a0 = 0x67452301, b0 = 0xefcdab89, c0 = 0x98badcfe, d0 = 0x10325476
  for (let o = 0; o < len; o += 64) {
    let A = a0, B = b0, C = c0, D = d0
    for (let i = 0; i < 64; i++) {
      let F: number, g: number
      if (i < 16) { F = (B & C) | (~B & D); g = i } else if (i < 32) { F = (D & B) | (~D & C); g = (5 * i + 1) % 16 } else if (i < 48) { F = B ^ C ^ D; g = (3 * i + 5) % 16 } else { F = C ^ (B | ~D); g = (7 * i) % 16 }
      F = (F + A + K[i] + dv.getUint32(o + g * 4, true)) >>> 0
      A = D; D = C; C = B
      const sh = S[(i >> 4) * 4 + (i % 4)]
      B = (B + ((F << sh) | (F >>> (32 - sh)))) >>> 0
    }
    a0 = (a0 + A) >>> 0; b0 = (b0 + B) >>> 0; c0 = (c0 + C) >>> 0; d0 = (d0 + D) >>> 0
  }
  const out = new Uint8Array(16), ov = new DataView(out.buffer)
  ov.setUint32(0, a0, true); ov.setUint32(4, b0, true); ov.setUint32(8, c0, true); ov.setUint32(12, d0, true)
  return out
}
/** Same as Java's UUID.nameUUIDFromBytes: a stable UUID derived from a text, the same on every device. */
async function derivedId(text: string): Promise<string> {
  const h = md5(text)
  h[6] = (h[6] & 0x0f) | 0x30; h[8] = (h[8] & 0x3f) | 0x80
  const x = Array.from(h, v => v.toString(16).padStart(2, '0')).join('')
  return `${x.slice(0, 8)}-${x.slice(8, 12)}-${x.slice(12, 16)}-${x.slice(16, 20)}-${x.slice(20)}`
}

async function restoreOwn(j: any): Promise<[string, number][]> {
  const now = Date.now(), ex = await existingIds()
  const b = { updatedAt: now, deletedAt: null, dirty: true, pushed: false, attempts: 0 }
  // A backup that was made in another account gets new ids derived from this account's id, so rows that another account already holds
  // under the same id can never swallow them (the cloud keeps one id once). The same backup restored twice here still maps to the same ids.
  const srcOwner = String(j.owner ?? ''), ownerNow = Me.owner
  const remap = !!srcOwner && !!ownerNow && srcOwner !== ownerNow
  const m = async (id: string) => (!remap || !id ? id : await derivedId(ownerNow + '|' + id))
  const fresh = async (k: string): Promise<any[]> => {
    const out: any[] = []
    for (const o of Array.isArray(j[k]) ? j[k] : []) { if (o && o.id && !ex.has(await m(o.id))) out.push(o) }
    return out
  }
  // Rows whose date is not a plain yyyy-MM(-dd) are skipped: they would only break the screens that show them.
  const dateKey: Record<string, string> = { prices: 'date', pays: 'month', res: 'month', debts: 'date' }
  const run = async (t: any, k: string, f: (o: any) => any) => {
    const l = (await fresh(k)).filter(o => !dateKey[k] || okYm(String(o[dateKey[k]])))
    for (const o of l) {
      const row = f(o); row.id = await m(o.id)
      for (const fk of ['typeId', 'boardId', 'fuseId', 'subscriberId']) if (row[fk]) row[fk] = await m(row[fk])
      if (remap && 'token' in row) row.token = ''
      await put(t, { ...row, ...b })
    }
    return l.length
  }
  const out: [string, number][] = []
  out.push(['الاشتراكات', await run('sub_types', 'types', o => ({ id: o.id, name: o.name, ampPrice: +o.price || 0 }))])
  out.push(['البوردات', await run('boards', 'boards', o => ({ id: o.id, name: o.name }))])
  out.push(['الفيزات', await run('fuses', 'fuses', o => ({ id: o.id, boardId: o.board, name: o.name }))])
  out.push(['المشتركون', await run('subscribers', 'subs', (o): Partial<SubscriberE> => ({ id: o.id, serial: +o.serial || 0, name: o.name, phone: o.phone ?? '', amps: +o.amps || 0, typeId: o.type ?? '', note: o.note ?? '', createdAt: +o.c || now,
    token: o.token ?? '', boardId: o.board ?? '', fuseId: o.fuse ?? '', fixedAmount: +o.fixed || 0, giftAmps: +o.gift || 0, isFree: !!o.free, houseNumber: o.house ?? '' }))])
  out.push(['التسعيرات', await run('amp_prices', 'prices', o => ({ id: o.id, typeId: o.type, month: o.date, price: +o.price }))])
  out.push(['التسديدات', await run('payments', 'pays', o => ({ id: o.id, subscriberId: o.sub, amount: +o.amount, month: o.month, note: o.note ?? '', createdAt: +o.c || now, createdBy: '' }))])
  out.push(['المصاريف', await run('resources', 'res', o => ({ id: o.id, kind: o.kind, amount: +o.amount, month: o.month, note: o.note ?? '', createdAt: +o.c || now }))])
  out.push(['حركات المحفظة', await run('wallet_entries', 'wal', o => ({ id: o.id, kind: o.kind, amount: +o.amount, note: o.note ?? '', createdAt: +o.c || now, type: o.type ?? '', withAcc: o.acc ?? '' }))])
  out.push(['الديون', await run('manual_debts', 'debts', o => ({ id: o.id, subscriberId: o.sub, amount: +o.amount, date: o.date, note: o.note ?? '' }))])
  return out
}

const stamp = () => new Date().toISOString().slice(0, 16).replace('T', '_').replace(':', '-')
// A cell that starts with = + - @ (or a tab / line break) would be run as a formula by a spreadsheet: it gets a leading apostrophe.
// A plain phone number such as +9647... is left alone.
const q = (x0: string) => {
  const x = String(x0).replace(/\r/g, ' ')
  const bad = x !== '' && '=+-@\t'.includes(x[0]) && !(x[0] === '+' && x.length > 1 && /^\d+$/.test(x.slice(1)))
  return '"' + (bad ? "'" : '') + x.replace(/"/g, '""') + '"'
}

export function RestorePage({ onBack }: { onBack: () => void }) {
  const { book: b } = useApp()
  const [info, setInfo] = useState(''), [err, setErr] = useState(''), [busy, setBusy] = useState(false), [pct, setPct] = useState(0), [result, setResult] = useState<[string, number][] | null>(null)
  const kinds: Record<string, string> = { fuel: 'كاز', maintenance: 'صيانة', expense: 'مصروفات', salary: 'رواتب', other: 'أخرى' }
  const csv = (k: string) => {
    let s = '\uFEFF'
    if (k === 'subs') {
      s += 'رقم الجوزة,الاسم,الهاتف,الأمبير,أمبير هدية,الاشتراك,البورد,الفيز,مبلغ شهري ثابت,مجاني,الدين\n'
      b.subs.slice().sort((x, y) => x.serial - y.serial).forEach(x => { s += [x.serial, q(x.name), q(x.phone), x.amps, x.giftAmps, q(b.typeName(x)), q(b.boards.find(o => o.id === x.boardId)?.name ?? ''), q(b.fuses.find(o => o.id === x.fuseId)?.name ?? ''), x.fixedAmount, x.isFree ? 'نعم' : '', b.debtTotal(x)].join(',') + '\n' })
    } else {
      s += 'التاريخ,الشهر,النوع,المبلغ,ملاحظة\n'
      b.res.slice().sort((x, y) => x.createdAt - y.createdAt).forEach(r => { s += [new Date(r.createdAt).toISOString().slice(0, 10).replace(/-/g, '/'), q(r.month), q(kinds[r.kind] ?? r.kind), r.amount, q(r.note)].join(',') + '\n' })
    }
    downloadFile(`GeneratorPlus_${k}_${stamp().slice(0, 10)}.csv`, 'text/csv', s); setInfo('تم حفظ الملف')
  }
  const box = (icon: string, title: string, text: string, body: React.ReactNode) => (
    <Card v style={{ borderRadius: 22, padding: 18 }}><div className="col gap8"><div style={{ fontSize: '2.1rem' }}>{icon}</div><b style={{ fontSize: '1.125rem' }}>{title}</b><div className="sub">{text}</div>{body}</div></Card>)
  return (
    <div className="page"><PageTop title="النسخ الاحتياطي" onBack={onBack} />
      <div className="scroll col gap12">
        {box('💾', 'إنشاء نسخة احتياطية', 'يُحفظ كل شيء في ملف واحد بامتداد generatorplus: المشتركون والاشتراكات والبوردات والفيزات والتسعيرات والتسديدات والديون والمصاريف والمحفظة.',
          <Btn kind="round" full onClick={() => { downloadFile(`GeneratorPlus_${stamp()}.generatorplus`, 'application/octet-stream', backupJson(b)); setInfo('تم حفظ النسخة الاحتياطية'); ActLog.add('إنشاء نسخة احتياطية') }}>حفظ نسخة احتياطية</Btn>)}
        {box('📥', 'استعادة نسخة احتياطية', 'اختر ملف نسخة من هذا البرنامج وسيُضاف كل ما فيه دفعة واحدة. بياناتك الحالية لا تُحذف، وإعادة استعادة نفس الملف لا تكرّر شيئاً.',
          <Btn kind="round" full busy={busy} onClick={async () => {
            const f = await pickFile('*/*'); if (!f) return
            setBusy(true); setErr(''); setInfo(''); setResult(null); setPct(0)
            try {
              const buf = await f.arrayBuffer()
              if (isMoli(new Uint8Array(buf))) { setPct(1); setResult(await moliImport(buf, (l, p) => { setInfo(l); setPct(p) })); setInfo(''); ActLog.add('استعادة نسخة احتياطية') }
              else { const j = JSON.parse(new TextDecoder().decode(buf)); if (j.app !== 'GeneratorPlus') throw new Error(); setResult(await restoreOwn(j)); ActLog.add('استعادة نسخة احتياطية') }
            } catch (e: any) { setInfo(''); setErr(/^[\u0600-\u06FF]/.test(e?.message ?? '') ? e.message : 'تعذّرت قراءة الملف: ' + (e?.message ?? 'خطأ غير معروف')) }
            setBusy(false); setPct(0)
          }}>اختيار ملف النسخة</Btn>)}
        {box('📤', 'تصدير إلى ملف جدول', 'ملف يفتح في إكسل: قائمة المشتركين أو المصروفات.',
          <div className="row gap8"><Btn kind="out round" style={{ flex: 1 }} onClick={() => csv('subs')}>المشتركون</Btn><Btn kind="out round" style={{ flex: 1 }} onClick={() => csv('res')}>المصروفات</Btn></div>)}
        {busy && pct > 0 && <Card style={{ borderRadius: 22, padding: 18 }}><div className="col gap8"><div className="row"><b className="w1">{info || 'جاري الاستعادة'}</b><b>{pct}%</b></div>
          <div style={{ height: 12, borderRadius: 6, background: 'color-mix(in srgb, var(--primary) 20%, transparent)', overflow: 'hidden' }}><div style={{ height: '100%', width: pct + '%', background: 'var(--primary)', transition: 'width .2s' }} /></div></div></Card>}
        {!busy && info && <b>✅ {info}</b>}{err && <b className="err">{err}</b>}
        {result && <Card style={{ borderRadius: 22, padding: 18, background: 'color-mix(in srgb, var(--primary) 16%, transparent)' }}><div className="col gap6"><b style={{ fontSize: '1.125rem' }}>✅ تمت الاستعادة</b>
          {result.map(([k, v]) => <div key={k} className="row"><span className="w1">{k}</span><b>{v}</b></div>)}<Btn kind="text" onClick={() => setResult(null)}>إخفاء</Btn></div></Card>}
      </div></div>)
}
export { db }
