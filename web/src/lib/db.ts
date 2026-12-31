import Dexie, { Table, liveQuery } from 'dexie'
import { useEffect, useState } from 'react'
import { AmpPriceE, BoardE, DebtE, FuseE, OpsE, PaymentE, ResourceE, SubscriberE, SubTypeE, WalletE } from './types'
import { Frozen, FrozenError } from './frozen'

export const TABLES = ['sub_types', 'subscribers', 'payments', 'resources', 'ops_entries', 'wallet_entries', 'amp_prices', 'manual_debts', 'boards', 'fuses'] as const
export type TName = (typeof TABLES)[number]

/** One database per account, so two accounts on one phone never mix data. */
export class AppDb extends Dexie {
  sub_types!: Table<SubTypeE, string>; subscribers!: Table<SubscriberE, string>; payments!: Table<PaymentE, string>
  resources!: Table<ResourceE, string>; ops_entries!: Table<OpsE, string>; wallet_entries!: Table<WalletE, string>
  amp_prices!: Table<AmpPriceE, string>; manual_debts!: Table<DebtE, string>; boards!: Table<BoardE, string>; fuses!: Table<FuseE, string>
  constructor(name: string) {
    super(name)
    this.version(1).stores(Object.fromEntries(TABLES.map(t => [t, 'id'])))
  }
  tbl(t: TName): Table<any, string> { return (this as any)[t] }
}

let cur: AppDb | null = null
export const db = () => cur!
export function openDb(userId: string, limited: boolean) {
  cur?.close()
  cur = new AppDb('gp_' + userId + (limited ? '_acc' : ''))
  for (const t of TABLES) {
    const tb = cur.tbl(t)
    const block = () => { if (Frozen.on) throw new FrozenError() }
    tb.hook('creating', block); tb.hook('updating', block); tb.hook('deleting', block)
  }
  return cur
}

/** After the account is deleted, its local copy (the owner's and the accountant view) is erased from this browser. */
export async function wipeLocalAccount(uid: string) {
  if (!uid) return
  try { cur?.close(); cur = null } catch { /* ignore */ }
  for (const n of ['gp_' + uid, 'gp_' + uid + '_acc']) { try { await Dexie.delete(n) } catch { /* ignore */ } }
  try { localStorage.removeItem('gp_acc_' + uid) } catch { /* ignore */ }
}

const live = (r: { deletedAt: number | null }) => r.deletedAt == null
const byDel = (a: { deletedAt: number | null }, b: { deletedAt: number | null }) => (b.deletedAt ?? 0) - (a.deletedAt ?? 0)

export interface Data {
  types: SubTypeE[]; subs: SubscriberE[]; pays: PaymentE[]; res: ResourceE[]; wallet: WalletE[]; prices: AmpPriceE[]; manual: DebtE[]
  boards: BoardE[]; fuses: FuseE[]; ops: OpsE[]; removedAmps: AmpPriceE[]
  binSubs: SubscriberE[]; binPays: PaymentE[]; binRes: ResourceE[]; binWallet: WalletE[]; binBoards: BoardE[]; binFuses: FuseE[]
  binDebts: DebtE[]; binTypes: SubTypeE[]; binAmps: AmpPriceE[]; dirty: number
}

async function loadAll(d: AppDb): Promise<Data> {
  const [types, subs, pays, res, wallet, prices, manual, boards, fuses, ops] = await Promise.all([
    d.sub_types.toArray(), d.subscribers.toArray(), d.payments.toArray(), d.resources.toArray(), d.wallet_entries.toArray(),
    d.amp_prices.toArray(), d.manual_debts.toArray(), d.boards.toArray(), d.fuses.toArray(), d.ops_entries.toArray()])
  const dirty = [types, subs, pays, res, wallet, prices, manual, boards, fuses, ops].reduce((n, l) => n + l.filter((r: any) => r.dirty).length, 0)
  return {
    types: types.filter(live).sort((a, b) => a.name.localeCompare(b.name, 'ar')),
    subs: subs.filter(live).sort((a, b) => a.serial - b.serial),
    pays: pays.filter(live).sort((a, b) => b.createdAt - a.createdAt),
    res: res.filter(live).sort((a, b) => b.createdAt - a.createdAt),
    wallet: wallet.filter(live).sort((a, b) => b.createdAt - a.createdAt),
    prices: prices.filter(live).sort((a, b) => (a.month < b.month ? 1 : a.month > b.month ? -1 : 0)),
    manual: manual.filter(live),
    boards: boards.filter(live).sort((a, b) => a.name.localeCompare(b.name, 'ar')),
    fuses: fuses.filter(live).sort((a, b) => a.name.localeCompare(b.name, 'ar')),
    ops: ops.filter(live).sort((a, b) => b.createdAt - a.createdAt),
    removedAmps: prices.filter(r => !live(r)).sort(byDel),
    binSubs: subs.filter(r => !live(r)).sort(byDel), binPays: pays.filter(r => !live(r)).sort(byDel),
    binRes: res.filter(r => !live(r)).sort(byDel), binWallet: wallet.filter(r => !live(r)).sort(byDel),
    binBoards: boards.filter(r => !live(r)).sort(byDel), binFuses: fuses.filter(r => !live(r)).sort(byDel),
    binDebts: manual.filter(r => !live(r)).sort(byDel), binTypes: types.filter(r => !live(r)).sort(byDel),
    binAmps: prices.filter(r => !live(r)).sort(byDel), dirty,
  }
}

export function useData(d: AppDb | null): Data | null {
  const [v, setV] = useState<Data | null>(null)
  useEffect(() => {
    if (!d) return
    // The first result shows at once; later bursts of changes are merged into one refresh so the screen stays smooth.
    let timer: any = null, latest: Data | null = null, first = true
    const sub = liveQuery(() => loadAll(d)).subscribe({
      next: v => {
        if (first) { first = false; setV(v); return }
        latest = v
        if (!timer) timer = setTimeout(() => { timer = null; if (latest) setV(latest) }, 150)
      }, error: () => {} })
    return () => { sub.unsubscribe(); if (timer) clearTimeout(timer) }
  }, [d])
  return v
}

// ---------- writes ----------
export const touch = <T extends { updatedAt: number; dirty: boolean; attempts: number }>(r: T, now = Date.now()): T => ({ ...r, updatedAt: now, dirty: true, attempts: 0 })
export const base = (now = Date.now()) => ({ updatedAt: now, deletedAt: null, dirty: true, pushed: false, attempts: 0 })
export const put = <T extends { id: string }>(t: TName, r: T) => db().tbl(t).put(r)
export async function softDelete(t: TName, id: string, now = Date.now()) {
  await db().tbl(t).where('id').equals(id).modify({ deletedAt: now, updatedAt: now, dirty: true, attempts: 0 })
}
export async function restore(t: TName, id: string, now = Date.now()) {
  await db().tbl(t).where('id').equals(id).modify({ deletedAt: null, updatedAt: now, dirty: true, attempts: 0 })
}
export async function wipeAll(now = Date.now()) {
  // rows that never reached the server are simply erased here: nothing to upload, nothing to delete there
  for (const t of ['payments', 'manual_debts', 'subscribers', 'fuses', 'boards', 'resources', 'ops_entries', 'wallet_entries', 'amp_prices', 'sub_types'] as TName[])
    await db().tbl(t).toCollection().filter((r: any) => !r.pushed).delete()
  for (const t of ['payments', 'manual_debts', 'subscribers', 'fuses', 'boards', 'resources', 'ops_entries', 'wallet_entries', 'amp_prices', 'sub_types'] as TName[]) {
    await db().tbl(t).toCollection().filter((r: any) => r.deletedAt == null).modify({ deletedAt: now, updatedAt: now, dirty: true, attempts: 0 })
  }
}
/** Removes rows from this device for good (after the server erased them). */
export async function dropRows(t: TName, col: 'id' | 'subscriberId', ids: string[]) {
  if (ids.length) await db().tbl(t).where(col).anyOf(ids).delete()
}
export async function nextSerial() { const l = await db().subscribers.toArray(); return l.reduce((m, s) => Math.max(m, s.serial), 0) + 1 }
export async function purgeOld() {
  const t = Date.now() - 15 * 86400000
  for (const n of ['boards', 'fuses', 'manual_debts', 'sub_types', 'amp_prices'] as TName[])
    await db().tbl(n).toCollection().filter((r: any) => r.deletedAt != null && r.deletedAt < t && !r.dirty).delete()
}
export async function dropClean(t: TName, id: string) { await db().tbl(t).where('id').equals(id).filter((r: any) => !r.dirty).delete() }
export async function clearBoard(b: string, now = Date.now()) { await db().subscribers.toCollection().filter(s => s.boardId === b).modify({ boardId: '', fuseId: '', updatedAt: now, dirty: true, attempts: 0 }) }
export async function clearFuse(f: string, now = Date.now()) { await db().subscribers.toCollection().filter(s => s.fuseId === f).modify({ fuseId: '', updatedAt: now, dirty: true, attempts: 0 }) }
export async function assignBoard(b: string, ids: string[], now = Date.now()) { await db().subscribers.where('id').anyOf(ids).modify({ boardId: b, fuseId: '', updatedAt: now, dirty: true, attempts: 0 }) }
export async function deleteFusesOf(b: string, now = Date.now()) { await db().fuses.toCollection().filter(f => f.boardId === b && f.deletedAt == null).modify({ deletedAt: now, updatedAt: now, dirty: true, attempts: 0 }) }
export async function restoreFusesOf(b: string, da: number, now = Date.now()) { await db().fuses.toCollection().filter(f => f.boardId === b && f.deletedAt === da).modify({ deletedAt: null, updatedAt: now, dirty: true, attempts: 0 }) }
export async function resetAttempts() { for (const t of TABLES) await db().tbl(t).toCollection().filter((r: any) => r.dirty).modify({ attempts: 0 }) }
export async function existingIds(): Promise<Set<string>> {
  const s = new Set<string>()
  for (const t of TABLES as readonly TName[]) (await db().tbl(t).toCollection().primaryKeys()).forEach((k: string) => s.add(k))
  return s
}
