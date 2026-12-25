import QRCode from 'qrcode'
import { Book } from './book'
import { api } from './api'
import { lp } from './prefs'
import { PaymentE, SubscriberE } from './types'
import { fmtDate, fmtTime12, money, monthLabel } from './util'

export const STATEMENT_URL = 'https://generatorplus-statement.vercel.app/s?t='
export const receiptNoOf = (createdAt: number) => String(Math.floor(createdAt / 1000) % 1_000_000).padStart(6, '0')

export interface RcOpts {
  serial?: number; amps?: number; ampPrice?: number; debt?: number; items?: [string, string][]; receiptNo?: string
  sub?: SubscriberE | null; book?: Book | null; at?: number; payType?: string; acct?: string; boardName?: string; typeName?: string
}

/** Receipt content in a small markup that the renderer draws (same as the Android app). */
export function receiptText(shop: string, name: string, amount: string, month: string, o: RcOpts = {}): string {
  const { serial = 0, amps = 0, ampPrice = 0, debt = -1, items = [], receiptNo = '', sub = null, book = null, at = Date.now(), payType = '', acct = '', boardName = '', typeName = '' } = o
  const gen = lp.gen() || shop
  let sb = '[HEAD]نظام مولدة بلس\n'
  if (lp.rf('gen') && gen) sb += `[BOX]${gen}\n`
  sb += `[RECV]${name}|${amount}\n[ROWS]\n`
  const row = (l: string, v: string) => { sb += l + '\t' + v + '\n' }
  if (sub && book) {
    const bd = book.boards.find(x => x.id === sub.boardId); if (bd && lp.rf('board')) row('البورد', bd.name)
    const fz = book.fuses.find(x => x.id === sub.fuseId); if (fz && lp.rf('fuse')) row('الفيز', fz.name)
    if (lp.rf('type')) { const t = book.typeName(sub); if (t !== '—') row('الاشتراك', t) }
  }
  if (!sub) {
    if (boardName && lp.rf('board')) row('البورد', boardName)
    if (typeName && lp.rf('type')) row('الاشتراك', typeName)
  }
  if (serial > 0 && lp.rf('serial')) row('رقم الجوزة', String(serial))
  if (sub && sub.houseNumber.trim() && lp.rf('house')) row('رقم الدار', sub.houseNumber)
  if (amps > 0 && lp.rf('amps')) row('عدد الأمبيرات', String(amps))
  if (ampPrice > 0 && lp.rf('price')) row('سعر الأمبير', money(ampPrice))
  if (lp.rf('paytype')) row('نوع التسديد', payType || (debt > 0 ? 'تسديد جزئي' : 'تسديد كامل'))
  if (lp.rf('method')) row('طريقة الدفع', 'نقداً')
  if (lp.rf('amount')) row('المبلغ الكلي', amount)
  if (items.length) items.forEach(([l, a]) => row('• ' + l, a))
  else if (lp.rf('month') && month.trim()) row('شهر التسديد', month)
  if (debt >= 0 && lp.rf('debt')) row('الديون المستحقة', money(debt))
  const who = acct || lp.accName()
  if (who.trim() && lp.rf('acct')) row('المحاسب', who)
  if (lp.rf('date')) row('تاريخ التسديد', fmtDate(at))
  if (lp.rf('time')) row('وقت التسديد', fmtTime12(at))
  if (lp.rf('device')) row('معرف الجهاز', lp.deviceId())
  if (lp.rf('no')) row('رقم الوصل', receiptNo || receiptNoOf(at))
  sb += '[/ROWS]\n'
  const foot = lp.receiptFooter(), phone = api.cachedProfile()?.phone ?? ''
  if (lp.rf('note') && (foot.trim() || phone.trim())) {
    sb += '[NOTE]\n'
    if (foot.trim()) sb += foot + '\n'
    if (phone.trim()) sb += `رقم صاحب المولدة: ${phone}\n`
    sb += '[/NOTE]\n'
  }
  return sb
}

/** One receipt listing every payment that was made together. */
export function multiReceiptText(b: Book, s: SubscriberE, group: PaymentE[], debtAfter: number) {
  const items = [...group].sort((a, c) => (a.month < c.month ? -1 : a.month > c.month ? 1 : 0)).map(p => [monthLabel(p.month.slice(0, 7)), money(p.amount)] as [string, string])
  return receiptText('مولدة بلس', s.name, money(group.reduce((n, p) => n + p.amount, 0)), '', {
    serial: s.serial, amps: s.amps, debt: debtAfter, items, receiptNo: receiptNoOf(group[0].createdAt), sub: s, book: b, at: group[0].createdAt })
}

/** Plain-text version for sharing (WhatsApp etc.). */
export function receiptPlain(text: string): string {
  const out: string[] = []
  text.split('\n').forEach(l => {
    if (!l || l === '[ROWS]' || l === '[/ROWS]' || l === '[NOTE]' || l === '[/NOTE]' || l === '[LOGO]') return
    if (l.startsWith('[HEAD]')) out.push(l.slice(6))
    else if (l.startsWith('[BOX]')) out.push(l.slice(5))
    else if (l.startsWith('[RECV]')) { const [n, a] = l.slice(6).split('|'); out.push(`استلمنا من السيد ${n}: ${a}`) }
    else if (l.includes('\t')) out.push(l.replace('\t', ': '))
    else out.push(l)
  })
  return out.join('\n')
}

let logoImg: Promise<HTMLImageElement> | null = null
const logo = () => (logoImg ??= new Promise(r => { const i = new Image(); i.onload = () => r(i); i.onerror = () => r(i); i.src = '/receipt_logo.png' }))

export const paperDots = () => ({ '80': 576, '48': 320 } as Record<string, number>)[lp.paper()] ?? 384

/** The app draws the receipt itself (Arabic text, boxes and the QR code) as a picture; the printer only prints that picture. */
export async function renderReceipt(text: string, qr: string | null, widthDots: number): Promise<HTMLCanvasElement> {
  const pad = 12, innerW = widthDots - pad * 2
  const base = widthDots >= 560 ? 28 : 24
  const fam = '"Tajawal","Noto Naskh Arabic","Noto Sans Arabic",Tahoma,Arial,sans-serif'
  const fN = `${base}px ${fam}`, fB = `bold ${base}px ${fam}`, fBig = `bold ${Math.round(base * 1.35)}px ${fam}`
  await document.fonts?.load(fN).catch(() => {}); await document.fonts?.load(fB).catch(() => {})
  const m = document.createElement('canvas').getContext('2d')!
  m.direction = 'rtl'
  const lineH = (f: string) => Math.round(parseInt(f.match(/(\d+)px/)![1]) * 1.35)
  const wrap = (t: string, f: string, w: number): string[] => {
    m.font = f
    const out: string[] = []
    t.split('\n').forEach(par => {
      const words = par.split(' '); let cur = ''
      words.forEach(wd => {
        const tr = cur ? cur + ' ' + wd : wd
        if (cur && m.measureText(tr).width > w) { out.push(cur); cur = wd } else cur = tr
      })
      out.push(cur)
    })
    return out
  }
  type Al = 'right' | 'left' | 'center'
  const drawLines = (c: CanvasRenderingContext2D, lines: string[], f: string, x: number, y: number, w: number, al: Al) => {
    c.font = f; c.direction = 'rtl'; c.textBaseline = 'top'; c.textAlign = al
    const lh = lineH(f); const ax = al === 'right' ? x + w : al === 'left' ? x : x + w / 2
    lines.forEach((l, i) => c.fillText(l, ax, y + i * lh))
  }
  interface Blk { h: number; draw: (c: CanvasRenderingContext2D, y: number) => void }
  const blocks: Blk[] = []
  const gap = 10, ip = 8, bx = pad + ip, bw = innerW - ip * 2
  const box = (c: CanvasRenderingContext2D, y: number, h: number) => {
    c.strokeStyle = '#000'; c.lineWidth = 2.5; c.beginPath(); c.roundRect(pad, y, widthDots - pad * 2, h, 10); c.stroke()
  }
  const img = await logo()
  const lines = text.split('\n'); let i = 0
  const marked = text.startsWith('[')
  while (i < lines.length) {
    const l = lines[i]
    if (l === '[LOGO]') {
      const s = Math.round(widthDots * 0.42)
      blocks.push({ h: s + 8, draw: (c, y) => { try { c.drawImage(img, (widthDots - s) / 2, y + 4, s, s) } catch { /* ignore */ } } })
    } else if (l.startsWith('[HEAD]')) {
      const s = Math.round(widthDots * 0.2), t = wrap(l.slice(6), fBig, innerW - s - 12), th = t.length * lineH(fBig), hh = Math.max(s, th)
      blocks.push({ h: hh + 6, draw: (c, y) => { try { c.drawImage(img, widthDots - pad - s, y, s, s) } catch { /* ignore */ } drawLines(c, t, fBig, pad, y + (hh - th) / 2, innerW - s - 12, 'center') } })
    } else if (l.startsWith('[BOX]')) {
      const t = wrap(l.slice(5), fBig, bw), th = t.length * lineH(fBig)
      blocks.push({ h: th + ip * 2, draw: (c, y) => { box(c, y, th + ip * 2); drawLines(c, t, fBig, bx, y + ip, bw, 'center') } })
    } else if (l.startsWith('[RECV]')) {
      const [n, a] = l.slice(6).split('|')
      const t0 = wrap('استلم من السيد', fN, bw), t1 = wrap(n ?? '', fBig, bw), t2 = wrap(a ?? '', fBig, bw)
      const h0 = t0.length * lineH(fN), h1 = t1.length * lineH(fBig), h2 = t2.length * lineH(fBig), h = h0 + h1 + h2 + ip * 2 + 6
      blocks.push({ h, draw: (c, y) => {
        box(c, y, h); let yy = y + ip
        drawLines(c, t0, fN, bx, yy, bw, 'center'); yy += h0 + 2
        drawLines(c, t1, fBig, bx, yy, bw, 'center'); yy += h1 + 2
        drawLines(c, t2, fBig, bx, yy, bw, 'center')
      } })
    } else if (l === '[ROWS]') {
      const rows: { a: string[]; b: string[]; lw: number }[] = []
      i++
      while (i < lines.length && lines[i] !== '[/ROWS]') {
        const [lb, vl] = lines[i].split('\t'); m.font = fB
        const lw = Math.min(Math.ceil(m.measureText(lb ?? '').width) + 4, Math.floor(bw * 0.55))
        rows.push({ a: wrap(lb ?? '', fB, lw), b: wrap(vl ?? '', fN, bw - lw - 12), lw }); i++
      }
      const rh = rows.map(r => Math.max(r.a.length * lineH(fB), r.b.length * lineH(fN)) + 8)
      const h = rh.reduce((s, x) => s + x, 0) + ip * 2 - 4
      blocks.push({ h, draw: (c, y) => {
        box(c, y, h); let yy = y + ip
        rows.forEach((r, k) => {
          drawLines(c, r.a, fB, bx + bw - r.lw, yy, r.lw, 'right')
          drawLines(c, r.b, fN, bx, yy, bw - r.lw - 12, 'left')
          yy += rh[k]
        })
      } })
    } else if (l === '[NOTE]') {
      const sb: string[] = []; i++
      while (i < lines.length && lines[i] !== '[/NOTE]') { sb.push(lines[i]); i++ }
      const t = wrap(sb.join('\n'), fB, bw), th = t.length * lineH(fB)
      blocks.push({ h: th + ip * 2, draw: (c, y) => { box(c, y, th + ip * 2); drawLines(c, t, fB, bx, y + ip, bw, 'right') } })
    } else if (l.startsWith('---')) {
      blocks.push({ h: 10, draw: (c, y) => { c.strokeStyle = '#000'; c.lineWidth = 2; c.beginPath(); c.moveTo(pad, y + 5); c.lineTo(widthDots - pad, y + 5); c.stroke() } })
    } else if (l.trim()) {
      const first = !marked && i === 0, f = first ? fBig : fN, t = wrap(l, f, innerW)
      blocks.push({ h: t.length * lineH(f) + 2, draw: (c, y) => drawLines(c, t, f, pad, y, innerW, first ? 'center' : 'right') })
    }
    i++
  }
  let qrCanvas: HTMLCanvasElement | null = null, qrCap: string[] = []
  if (qr) {
    const side = Math.min(widthDots - 2 * pad, 280)
    const q = QRCode.create(qr, { errorCorrectionLevel: 'M' })
    const n = q.modules.size, margin = 1, cell = Math.floor(side / (n + margin * 2))
    const px = cell * (n + margin * 2)
    qrCanvas = document.createElement('canvas'); qrCanvas.width = px; qrCanvas.height = px
    const qc = qrCanvas.getContext('2d')!; qc.fillStyle = '#fff'; qc.fillRect(0, 0, px, px); qc.fillStyle = '#000'
    for (let r = 0; r < n; r++) for (let k = 0; k < n; k++) if (q.modules.get(r, k)) qc.fillRect((k + margin) * cell, (r + margin) * cell, cell, cell)
    qrCap = wrap('امسح الرمز لعرض كشف حسابك', fN, innerW)
  }
  const tail = 170
  const qrH = qrCanvas ? qrCanvas.height + 12 + qrCap.length * lineH(fN) : 0
  const h = pad + blocks.reduce((s, b) => s + b.h + gap, 0) + qrH + tail
  const cv = document.createElement('canvas'); cv.width = widthDots; cv.height = h
  const c = cv.getContext('2d')!; c.fillStyle = '#fff'; c.fillRect(0, 0, widthDots, h); c.fillStyle = '#000'
  let y = pad
  blocks.forEach(b => { b.draw(c, y); y += b.h + gap })
  if (qrCanvas) {
    c.drawImage(qrCanvas, (widthDots - qrCanvas.width) / 2, y + 4); y += qrCanvas.height + 12
    drawLines(c, qrCap, fN, pad, y, innerW, 'center')
  }
  return cv
}

/** Converts a picture to ESC/POS raster bands (1 bit per dot). */
export function rasterBytes(cv: HTMLCanvasElement): Uint8Array {
  const w = cv.width, wb = Math.ceil(w / 8), data = cv.getContext('2d')!.getImageData(0, 0, w, cv.height).data
  const out: number[] = []
  for (let y = 0; y < cv.height; y += 64) {
    const band = Math.min(64, cv.height - y)
    out.push(0x1d, 0x76, 0x30, 0, wb & 255, wb >> 8, band & 255, band >> 8)
    for (let r = 0; r < band; r++) for (let bx = 0; bx < wb; bx++) {
      let v = 0
      for (let bit = 0; bit < 8; bit++) { const x = bx * 8 + bit; if (x < w && data[((y + r) * w + x) * 4] < 140) v |= 0x80 >> bit }
      out.push(v)
    }
  }
  return new Uint8Array(out)
}

/** Printing over Web Bluetooth (BLE printers, in browsers that support it). Safari on iPhone does not. */
export async function printText(text: string, qr: string | null = null): Promise<string> {
  const nav: any = navigator
  if (!nav.bluetooth) return 'الطباعة غير متاحة في هذا المتصفح'
  try {
    const cv = await renderReceipt(text, qr, paperDots())
    const dev = await nav.bluetooth.requestDevice({ acceptAllDevices: true, optionalServices: [
      '000018f0-0000-1000-8000-00805f9b34fb', '0000ff00-0000-1000-8000-00805f9b34fb', '0000ffe0-0000-1000-8000-00805f9b34fb',
      'e7810a71-73ae-499d-8c15-faa9aef0c3f2', '49535343-fe7d-4ae5-8fa9-9fafd205e455', '0000fee7-0000-1000-8000-00805f9b34fb'] })
    const gatt = await dev.gatt.connect()
    let ch: any = null
    for (const s of await gatt.getPrimaryServices()) {
      for (const c of await s.getCharacteristics()) if (c.properties.write || c.properties.writeWithoutResponse) { ch = c; break }
      if (ch) break
    }
    if (!ch) return 'لم يتم العثور على قناة الطباعة'
    const bytes = new Uint8Array([0x1b, 0x40, 0x1b, 0x61, 1, ...rasterBytes(cv), 0x1b, 0x64, 6])
    for (let i = 0; i < bytes.length; i += 180) {
      const part = bytes.slice(i, i + 180)
      if (ch.properties.writeWithoutResponse) await ch.writeValueWithoutResponse(part); else await ch.writeValue(part)
      await new Promise(r => setTimeout(r, 12))
    }
    gatt.disconnect()
    return 'تمت الطباعة'
  } catch { return 'تعذرت الطباعة، تأكد من تشغيل الطابعة' }
}
