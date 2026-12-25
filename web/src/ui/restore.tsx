import { useState } from 'react'
import { Book } from '../lib/book'
import { db, existingIds, put } from '../lib/db'
import { ActLog } from '../lib/prefs'
import { SubscriberE } from '../lib/types'
import { Btn, Card, PageTop } from './kit'
import { downloadFile, pickFile } from './common'
import { useApp } from './ctx'
import { isMoli, moliImport } from '../lib/moli'

export function backupJson(b: Book): string {
  return JSON.stringify({
    app: 'GeneratorPlus', v: 2,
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
async function restoreOwn(j: any): Promise<[string, number][]> {
  const now = Date.now(), ex = await existingIds()
  const b = { updatedAt: now, deletedAt: null, dirty: true, pushed: false, attempts: 0 }
  const fresh = (k: string): any[] => (Array.isArray(j[k]) ? j[k] : []).filter((o: any) => o && o.id && !ex.has(o.id))
  const run = async (t: any, k: string, f: (o: any) => any) => { const l = fresh(k); for (const o of l) await put(t, { ...f(o), ...b }); return l.length }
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
const q = (x: string) => '"' + x.replace(/"/g, '""') + '"'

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
      b.res.slice().sort((x, y) => x.createdAt - y.createdAt).forEach(r => { s += [new Date(r.createdAt).toISOString().slice(0, 10).replace(/-/g, '/'), r.month, q(kinds[r.kind] ?? r.kind), r.amount, q(r.note)].join(',') + '\n' })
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
