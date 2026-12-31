import { api, ApiException, isOffline } from './api'
import { db, dropClean, resetAttempts, put } from './db'
import type { TName } from './db'
import { AmpPriceE, BoardE, DebtE, FuseE, OpsE, PaymentE, ResourceE, SubscriberE, SubTypeE, WalletE } from './types'
import { Frozen } from './frozen'
import { okYm } from './util'

export interface SyncState { running: boolean; lastOk: number; error: string; phase?: 'down' | 'up'; pct?: number; detail?: string }
const MAX_TRIES = 5, OVERLAP_MS = 120_000, PAGE = 500

type T_ = { id: string; updatedAt: number }
const iso = (ms: number) => new Date(ms).toISOString()
const fullDate = (m: string) => (m.length === 7 ? m + '-01' : m)
const isoOrNull = (ms: number | null) => (ms == null ? null : iso(ms))
const nn = (v: any) => (v == null ? '' : v)
const num = (v: any) => Math.trunc(Number(v) || 0)

/**
 * Local-first sync: every change is saved on the device first, marked "dirty", then sent in the background.
 * Changes made elsewhere are fetched by "updated_at" with a small overlap. Rows that keep failing are skipped after
 * a few tries; the "sync now" button gives them another chance.
 */
export class SyncEngine {
  state: SyncState
  private listeners = new Set<() => void>()
  private busy = false
  /** After a full reset: delete everything on the server in a few requests instead of uploading thousands of rows one by one. */
  async wipeOnServer(now: number): Promise<boolean> {
    if (!api.userId) return false
    try {
      const e = iso(this.editMs(now))
      const all = ['payments', 'manual_debts', 'subscribers', 'fuses', 'boards', 'resources', 'ops_entries', 'wallet_entries', 'amp_prices', 'sub_types'] as TName[]
      for (const t of all) await api.softDeleteAll(t, e)
      for (const t of all) await db().tbl(t).toCollection().filter((r: any) => r.deletedAt === now).modify({ dirty: false })
      return true
    } catch { return false }
  }
  private cancelled = false
  private paused = false
  /** Stops the running sync at the next safe point and keeps automatic syncing off until the owner presses «مزامنة الآن». */
  stop() { this.paused = true; this.cancelled = true }
  private check() { if (this.cancelled) throw new Error('STOPPED') }
  private key: string
  constructor(private limited: boolean) {
    this.key = `sync_${api.userId}${limited ? '_acc' : ''}_`
    if (localStorage.getItem(this.key + 'tok_v1') !== '1') { localStorage.removeItem(this.key + 'cursor_subscribers'); localStorage.setItem(this.key + 'tok_v1', '1') }
    this.state = { running: false, lastOk: +(localStorage.getItem(this.key + 'lastOk') ?? 0), error: '' }
  }
  subscribe(f: () => void) { this.listeners.add(f); return () => { this.listeners.delete(f) } }
  private upTotal = 0; private upDone = 0; private downTables = 0; private downRows = 0
  private prog(phase: 'down' | 'up', pct: number, detail: string) { this.set({ ...this.state, running: true, error: '', phase, pct: Math.max(0, Math.min(100, Math.round(pct))), detail }) }
  private set(s: SyncState) { this.state = s; this.listeners.forEach(f => f()) }
  private get = (k: string) => localStorage.getItem(this.key + k)
  private setp = (k: string, v: string) => localStorage.setItem(this.key + k, v)
  private get owner() { return api.dataOwner ?? api.userId }
  private editMs = (local: number) => Math.min(local + api.clockOffset, Date.now() + api.clockOffset)
  private srvEdit(o: any) { return api.parseServerTime(o.edited_at == null ? o.updated_at : o.edited_at) }
  private editTime(o: any) { return this.srvEdit(o) - api.clockOffset }
  private localWins(dirty: boolean | undefined, localUpdated: number, o: any) { return dirty === true && localUpdated + api.clockOffset >= this.srvEdit(o) }
  private insertEd(table: string, updatedAt: number, row: any) { return api.insertRow(table, { ...row, edited_at: iso(this.editMs(updatedAt)) }) }
  private async patchNew(table: string, id: string, updatedAt: number, fields: any) {
    const e = iso(this.editMs(updatedAt))
    const ok = await api.patchRowIfNewer(table, id, { ...fields, edited_at: e }, e)
    if (!ok) this.rewind(table, updatedAt)
    return ok
  }
  private rewind(table: string, updatedAt: number) {
    const k = 'cursor_' + table, back = iso(this.editMs(updatedAt) - 10 * 60_000), cur = this.get(k)
    if (cur == null || api.parseServerTime(cur) > api.parseServerTime(back)) this.setp(k, back)
  }

  async run(force = false) {
    if (!api.userId || this.busy || Frozen.on) return
    if (force) this.paused = false
    else if (this.paused) return
    this.busy = true; this.cancelled = false
    try {
      this.set({ running: true, lastOk: this.state.lastOk, error: '' })
      if (force) await resetAttempts()
      this.downTables = 0; this.downRows = 0; this.upDone = 0
      this.prog('down', 0, 'جاري استلام البيانات')
      await this.pull()
      this.settleErr = ''
      await this.settleDeleted()
      await this.markKnown()
      this.upTotal = 0
      for (const t of ['sub_types', 'boards', 'fuses', 'subscribers', 'payments', 'resources', 'ops_entries', 'manual_debts', 'amp_prices', 'wallet_entries'] as TName[]) this.upTotal += (await this.dirtyOf<any>(t)).length
      if (this.upTotal > 0) this.prog('up', 0, 'جاري رفع البيانات')
      await this.push(); await this.pushMore()
      try { await this.pullPurged() } catch (e) { if (isOffline(e)) throw e }
      const now = Date.now(); this.setp('lastOk', String(now)); this.set({ running: false, lastOk: now, error: this.settleErr ? 'تعذر حذف السجلات المحذوفة من السيرفر: ' + this.settleErr : '' })
    } catch (e) {
      if (e instanceof Error && e.message === 'STOPPED') { this.set({ running: false, lastOk: this.state.lastOk, error: 'تم إيقاف المزامنة. اضغط «مزامنة الآن» لتشغيلها.' }); return }
      this.set({ running: false, lastOk: this.state.lastOk, error: e instanceof ApiException ? e.message : 'تعذرت المزامنة، سنعيد المحاولة تلقائياً' })
    } finally { this.busy = false }
  }

  /** Deleted rows waiting to upload: ones the server never saw are simply dropped; the rest are marked deleted in bulk. */
  private async settleDeleted() {
    const all = ['payments', 'manual_debts', 'subscribers', 'fuses', 'boards', 'resources', 'ops_entries', 'wallet_entries', 'amp_prices', 'sub_types'] as TName[]
    for (const t of all) {
      this.check()
      const tb = db().tbl(t)
      await tb.toCollection().filter((r: any) => r.deletedAt != null && !r.pushed).delete()
      const rows: any[] = await tb.toArray().then(l => l.filter((r: any) => r.dirty && r.deletedAt != null && r.pushed))
      if (rows.length < 20) continue
      const by = new Map<number, any[]>()
      for (const r of rows) { const k = r.deletedAt as number; (by.get(k) ?? by.set(k, []).get(k)!).push(r) }
      for (const [k, list] of by) {
        this.check()
        try {
          await api.softDeleteIds(t, list.map(r => r.id), iso(this.editMs(k)))
          const ids = list.map(r => r.id)
          for (let i = 0; i < ids.length; i += 300) await tb.where('id').anyOf(ids.slice(i, i + 300)).modify((x: any) => { if (x.deletedAt === k) x.dirty = false })
        } catch (e) { if (isOffline(e)) throw e; this.settleErr = e instanceof ApiException ? e.message : 'خطأ غير معروف' }
      }
    }
  }
  /** A backup imported again has the same ids as before: rows the cloud already holds are marked done instead of being uploaded again. */
  private async markKnown() {
    for (const t of ['subscribers', 'payments', 'manual_debts'] as TName[]) {
      this.check()
      const tb = db().tbl(t)
      const local: string[] = await tb.toArray().then(l => l.filter((r: any) => !r.pushed).map((r: any) => r.id as string))
      if (local.length < 200) continue
      try {
        const there = new Set<string>()
        for (let off = 0; ; off += 1000) { this.check(); const page = await api.listIds(t, off); page.forEach(i => there.add(i)); if (page.length < 1000) break }
        const known = local.filter(i => there.has(i))
        for (let i = 0; i < known.length; i += 300) await tb.where('id').anyOf(known.slice(i, i + 300)).modify((x: any) => { if (!x.pushed) { x.pushed = true; x.dirty = false } })
      } catch (e) { if (isOffline(e)) throw e }
    }
  }
  private settleErr = ''
  private dirtyOf<T>(t: TName): Promise<T[]> { return db().tbl(t).toArray().then(l => l.filter((r: any) => r.dirty && r.attempts < MAX_TRIES)) }
  private noCreatedPatch = false
  private subFields(s: SubscriberE) {
    return { name: s.name, phone: s.phone, amps: s.amps, serial: s.serial, notes: s.note,
      sub_type_id: s.typeId || null, board_id: s.boardId || null, fuse_id: s.fuseId || null,
      fixed_amount: s.fixedAmount, gift_amps: s.giftAmps, is_free: s.isFree, house_number: s.houseNumber, deleted_at: isoOrNull(s.deletedAt) }
  }
  /** Marks are written in groups (one database change per group) so the screens do not refresh after every single row. */
  private async mark(t: TName, ok: T_[], failed: string[]) {
    if (!ok.length && !failed.length) return
    this.upDone += ok.length
    if (this.upTotal > 0) { const d = Math.min(this.upDone, this.upTotal); this.prog('up', 100 * d / this.upTotal, `جاري رفع البيانات (${d} من ${this.upTotal})`) }
    const D = db()
    await D.transaction('rw', D.tbl(t), async () => {
      for (const r of ok) await D.tbl(t).where('id').equals(r.id).modify((x: any) => { x.pushed = true; x.attempts = 0; if (x.updatedAt === r.updatedAt) x.dirty = false })
      for (const id of failed) await D.tbl(t).where('id').equals(id).modify((x: any) => { x.attempts = (x.attempts ?? 0) + 1 })
    })
  }
  private async step<T extends { id: string; updatedAt: number }>(t: TName, rows: T[], f: (r: T) => Promise<void>) {
    let ok: T_[] = [], failed: string[] = []
    try {
      for (const r of rows) {
        this.check()
        try { await f(r); ok.push(r) }
        catch (e) { if (isOffline(e)) throw e; failed.push(r.id) }
        if (ok.length + failed.length >= 50) { await this.mark(t, ok, failed); ok = []; failed = [] }
      }
    } finally { await this.mark(t, ok, failed) }
  }
  /** New rows go up in batches of 200 (a restored backup has thousands); rows the batch did not take fall through to the per-row path. */
  private async bulkNew<T extends { id: string; updatedAt: number; pushed?: boolean }>(t: TName, table: string, rows: T[], build: (r: T) => object, existingIsDone = false, sendable: (r: T) => boolean = () => true) {
    const fresh = rows.filter(r => !r.pushed)
    for (let i = 0; i < fresh.length; i += 200) {
      this.check()
      const chunk = fresh.slice(i, i + 200)
      try {
        const send = chunk.filter(sendable)
        const ok = send.length ? await api.insertRows(table, send.map(build), !existingIsDone) : new Set<string>()
        await this.mark(t, existingIsDone ? chunk : chunk.filter(r => ok.has(r.id)), [])
      } catch (e) { if (isOffline(e)) throw e }
    }
  }

  private async push() {
    const owner = this.owner; if (!owner) return
    await this.step('sub_types', await this.dirtyOf<SubTypeE>('sub_types'), async t => {
      if (!t.pushed) await this.insertEd('sub_types', t.updatedAt, { id: t.id, owner_id: owner, name: t.name, amp_price: t.ampPrice })
      await this.patchNew('sub_types', t.id, t.updatedAt, { name: t.name, amp_price: t.ampPrice, deleted_at: isoOrNull(t.deletedAt) })
    })
    await this.step('boards', await this.dirtyOf<BoardE>('boards'), async b => {
      if (!b.pushed) await this.insertEd('boards', b.updatedAt, { id: b.id, owner_id: owner, name: b.name })
      await this.patchNew('boards', b.id, b.updatedAt, { name: b.name, deleted_at: isoOrNull(b.deletedAt) })
    })
    await this.step('fuses', await this.dirtyOf<FuseE>('fuses'), async f => {
      if (!f.pushed) await this.insertEd('fuses', f.updatedAt, { id: f.id, owner_id: owner, board_id: f.boardId, name: f.name })
      await this.patchNew('fuses', f.id, f.updatedAt, { name: f.name, board_id: f.boardId, deleted_at: isoOrNull(f.deletedAt) })
    })
    await this.bulkNew('subscribers', 'subscribers', await this.dirtyOf<SubscriberE>('subscribers'), s => ({ ...this.subFields(s), id: s.id, owner_id: owner, created_at: iso(s.createdAt), edited_at: iso(this.editMs(s.updatedAt)) }))
    await this.bulkNew('payments', 'payments', await this.dirtyOf<PaymentE>('payments'), p => ({ id: p.id, owner_id: owner, subscriber_id: p.subscriberId, amount: p.amount, month: p.month + '-01', note: p.note, paid_at: iso(p.createdAt), deleted_at: isoOrNull(p.deletedAt) }), true, p => p.amount > 0) // the cloud refuses a payment of zero (it spoils the whole batch); it changes no total so it stays local. A payment can never be edited in the cloud, so one already there is done
    await this.step('subscribers', await this.dirtyOf<SubscriberE>('subscribers'), async s => {
      const mutable = { name: s.name, phone: s.phone, amps: s.amps, serial: s.serial, notes: s.note,
        sub_type_id: s.typeId || null, board_id: s.boardId || null, fuse_id: s.fuseId || null,
        fixed_amount: s.fixedAmount, gift_amps: s.giftAmps, is_free: s.isFree, house_number: s.houseNumber, deleted_at: isoOrNull(s.deletedAt) }
      if (!s.pushed) await this.insertEd('subscribers', s.updatedAt, { ...mutable, id: s.id, owner_id: owner, created_at: iso(s.createdAt) })
      await this.patchNew('subscribers', s.id, s.updatedAt, mutable)
      // A restored subscriber keeps his real start date on the server too (best effort; never blocks the upload).
      if (!this.noCreatedPatch && s.createdAt < s.updatedAt - 86_400_000) {
        try { await api.patchRow('subscribers', s.id, { created_at: iso(s.createdAt) }) } catch (e) { if (isOffline(e)) throw e; this.noCreatedPatch = true }
      }
    })
    await this.step('payments', await this.dirtyOf<PaymentE>('payments'), async p => {
      if (p.amount <= 0) return
      if (!p.pushed) await api.insertRow('payments', { id: p.id, owner_id: owner, subscriber_id: p.subscriberId, amount: p.amount, month: p.month + '-01', note: p.note, paid_at: iso(p.createdAt) })
      // A payment's amount can never be edited; only its deletion mark changes.
      if (p.pushed || p.deletedAt != null) await api.patchRow('payments', p.id, { deleted_at: isoOrNull(p.deletedAt) })
    })
  }

  private async pushMore() {
    const owner = this.owner; if (!owner) return
    await this.step('resources', await this.dirtyOf<ResourceE>('resources'), async r => {
      if (!r.pushed) await api.insertRow('resources', { id: r.id, owner_id: owner, kind: r.kind, amount: r.amount, month: r.month + '-01', note: r.note })
      if (r.pushed || r.deletedAt != null) await api.patchRow('resources', r.id, { deleted_at: isoOrNull(r.deletedAt) })
    })
    await this.step('ops_entries', await this.dirtyOf<OpsE>('ops_entries'), async e => {
      if (!e.pushed) await api.insertRow('ops_entries', { id: e.id, owner_id: owner, kind: e.kind, value: e.value, note: e.note })
      if (e.pushed || e.deletedAt != null) await api.patchRow('ops_entries', e.id, { deleted_at: isoOrNull(e.deletedAt) })
    })
    await this.bulkNew('manual_debts', 'manual_debts', await this.dirtyOf<DebtE>('manual_debts'), a => ({ id: a.id, owner_id: owner, subscriber_id: a.subscriberId, amount: a.amount, due_date: a.date, note: a.note, edited_at: iso(this.editMs(a.updatedAt)) }))
    await this.step('manual_debts', await this.dirtyOf<DebtE>('manual_debts'), async a => {
      if (!a.pushed) await this.insertEd('manual_debts', a.updatedAt, { id: a.id, owner_id: owner, subscriber_id: a.subscriberId, amount: a.amount, due_date: a.date, note: a.note })
      await this.patchNew('manual_debts', a.id, a.updatedAt, { amount: a.amount, due_date: a.date, note: a.note, deleted_at: isoOrNull(a.deletedAt) })
    })
    await this.step('amp_prices', await this.dirtyOf<AmpPriceE>('amp_prices'), async a => {
      if (!a.pushed) await this.insertEd('amp_prices', a.updatedAt, { id: a.id, owner_id: owner, sub_type_id: a.typeId, month: fullDate(a.month), price: a.price })
      await this.patchNew('amp_prices', a.id, a.updatedAt, { price: a.price, month: fullDate(a.month), deleted_at: isoOrNull(a.deletedAt) })
    })
    await this.step('wallet_entries', await this.dirtyOf<WalletE>('wallet_entries'), async w => {
      if (!w.pushed) await api.insertRow('wallet_entries', { id: w.id, owner_id: owner, kind: w.kind, amount: w.amount, note: w.note, type: w.type, with_acc: w.withAcc })
      if (w.pushed || w.deletedAt != null) await api.patchRow('wallet_entries', w.id, { deleted_at: isoOrNull(w.deletedAt) })
    })
  }

  private async pullTable(table: string, apply: (o: any) => Promise<void>) {
    const key = 'cursor_' + table, cur = this.get(key)
    const since = cur ? iso(api.parseServerTime(cur) - OVERLAP_MS) : null
    let offset = 0, newest = cur
    for (;;) {
      this.check()
      const page = await api.pull(table, since, offset, PAGE)
      // one database change per page: the screens refresh once per page instead of once per row
      const D = db()
      await D.transaction('rw', D.tables, async () => {
        for (const o of page) { await apply(o); const ts: string = o.updated_at; if (newest == null || ts > newest) newest = ts }
      })
      this.downRows += page.length
      this.prog('down', 100 * (this.downTables + Math.min(0.9, page.length / PAGE)) / 10, `جاري استلام البيانات (${this.downRows} سجل)`)
      if (newest != null) this.setp(key, newest)   // progress is kept, so an interrupted first download continues where it stopped
      if (page.length < PAGE) break
      offset += PAGE
    }
    if (newest != null) this.setp(key, newest)
    this.downTables++
  }
  private del = (o: any) => (o.deleted_at == null ? null : api.parseServerTime(o.deleted_at))

  private async pullPurged() {
    const key = 'cursor_purged', cur = this.get(key); let newest = cur, offset = 0
    for (;;) {
      const page = await api.purgedSince(cur, offset)
      for (const o of page) {
        const m: Record<string, TName> = { boards: 'boards', fuses: 'fuses', manual_debts: 'manual_debts', sub_types: 'sub_types', amp_prices: 'amp_prices', subscribers: 'subscribers', payments: 'payments', resources: 'resources', ops_entries: 'ops_entries', wallet_entries: 'wallet_entries' }
        if (m[o.tbl]) await dropClean(m[o.tbl], o.row_id)
        if (newest == null || o.purged_at > newest) newest = o.purged_at
      }
      if (page.length < 1000) break
      offset += 1000
    }
    if (newest != null) this.setp(key, newest)
  }

  private async pull() {
    const D = db()
    await this.pullTable('sub_types', async o => {
      const l = await D.sub_types.get(o.id); if (l && this.localWins(l.dirty, l.updatedAt, o)) return
      await put('sub_types', { id: o.id, name: o.name, ampPrice: num(o.amp_price), updatedAt: this.editTime(o), deletedAt: this.del(o), dirty: false, pushed: true, attempts: 0 } as SubTypeE)
    })
    await this.pullTable('boards', async o => {
      const l = await D.boards.get(o.id); if (l && this.localWins(l.dirty, l.updatedAt, o)) return
      await put('boards', { id: o.id, name: o.name, updatedAt: this.editTime(o), deletedAt: this.del(o), dirty: false, pushed: true, attempts: 0 } as BoardE)
    })
    await this.pullTable('fuses', async o => {
      const l = await D.fuses.get(o.id); if (l && this.localWins(l.dirty, l.updatedAt, o)) return
      await put('fuses', { id: o.id, boardId: o.board_id, name: o.name, updatedAt: this.editTime(o), deletedAt: this.del(o), dirty: false, pushed: true, attempts: 0 } as FuseE)
    })
    await this.pullTable('subscribers', async o => {
      const l = await D.subscribers.get(o.id); if (l && this.localWins(l.dirty, l.updatedAt, o)) return
      await put('subscribers', { id: o.id, serial: num(o.serial), name: o.name, phone: nn(o.phone), amps: Math.round(Number(o.amps) || 0),
        typeId: nn(o.sub_type_id), note: nn(o.notes), createdAt: api.parseServerTime(o.created_at), updatedAt: this.editTime(o), deletedAt: this.del(o),
        dirty: false, pushed: true, attempts: 0, token: nn(o.public_token), boardId: nn(o.board_id), fuseId: nn(o.fuse_id),
        fixedAmount: num(o.fixed_amount), giftAmps: num(o.gift_amps), isFree: o.is_free === true, houseNumber: nn(o.house_number) } as SubscriberE)
    })
    await this.pullTable('payments', async o => {
      if (!okYm(String(o.month))) return   // a date outside yyyy-MM-dd (for example a 5-digit year) is never stored
      if ((await D.payments.get(o.id))?.dirty) return
      await put('payments', { id: o.id, subscriberId: o.subscriber_id, amount: num(o.amount), month: String(o.month).slice(0, 7), note: nn(o.note),
        createdAt: api.parseServerTime(o.created_at), updatedAt: api.parseServerTime(o.updated_at), deletedAt: this.del(o), dirty: false, pushed: true, attempts: 0, createdBy: nn(o.created_by) } as PaymentE)
    })
    await this.pullTable('resources', async o => {
      if (!okYm(String(o.month))) return
      if ((await D.resources.get(o.id))?.dirty) return
      await put('resources', { id: o.id, kind: o.kind, amount: num(o.amount), month: String(o.month).slice(0, 7), note: nn(o.note),
        createdAt: api.parseServerTime(o.created_at), updatedAt: api.parseServerTime(o.updated_at), deletedAt: this.del(o), dirty: false, pushed: true, attempts: 0 } as ResourceE)
    })
    await this.pullTable('ops_entries', async o => {
      if ((await D.ops_entries.get(o.id))?.dirty) return
      await put('ops_entries', { id: o.id, kind: o.kind, value: Number(o.value) || 0, note: nn(o.note),
        createdAt: api.parseServerTime(o.created_at), updatedAt: api.parseServerTime(o.updated_at), deletedAt: this.del(o), dirty: false, pushed: true, attempts: 0 } as OpsE)
    })
    await this.pullTable('manual_debts', async o => {
      if (!okYm(String(o.due_date))) return
      const l = await D.manual_debts.get(o.id); if (l && this.localWins(l.dirty, l.updatedAt, o)) return
      await put('manual_debts', { id: o.id, subscriberId: o.subscriber_id, amount: num(o.amount), date: o.due_date, note: nn(o.note),
        updatedAt: this.editTime(o), deletedAt: this.del(o), dirty: false, pushed: true, attempts: 0 } as DebtE)
    })
    await this.pullTable('amp_prices', async o => {
      if (!okYm(String(o.month))) return
      const l = await D.amp_prices.get(o.id); if (l && this.localWins(l.dirty, l.updatedAt, o)) return
      await put('amp_prices', { id: o.id, typeId: o.sub_type_id, month: String(o.month).slice(0, 10), price: num(o.price),
        updatedAt: this.editTime(o), deletedAt: this.del(o), dirty: false, pushed: true, attempts: 0 } as AmpPriceE)
    })
    await this.pullTable('wallet_entries', async o => {
      if ((await D.wallet_entries.get(o.id))?.dirty) return
      await put('wallet_entries', { id: o.id, kind: o.kind, amount: num(o.amount), note: nn(o.note),
        createdAt: api.parseServerTime(o.created_at), updatedAt: api.parseServerTime(o.updated_at), deletedAt: this.del(o), dirty: false, pushed: true, attempts: 0,
        type: nn(o.type), withAcc: nn(o.with_acc) } as WalletE)
    })
  }
}
