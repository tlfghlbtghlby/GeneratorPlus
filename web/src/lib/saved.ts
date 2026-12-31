import { Profile } from './types'

export interface SavedAcc { id: string; name: string; phone: string }
export interface SavedGen { owner: string; name: string; gov: string; area: string; who: string; accs: SavedAcc[] }

/** Accounts remembered on this device: names and identifiers only, never a password. */
const K = 'gp_saved'
export const savedAll = (): SavedGen[] => { try { const a = JSON.parse(localStorage.getItem(K) ?? '[]'); return Array.isArray(a) ? a : [] } catch { return [] } }
const save = (l: SavedGen[]) => { try { localStorage.setItem(K, JSON.stringify(l)) } catch { /* ignore */ } }
const phoneOf = (id: string) => { try { return localStorage.getItem('gp_ph_' + id) ?? '' } catch { return '' } }

function upsert(owner: string, p: Profile | null, who: string | null, accs: ((old: SavedAcc[]) => SavedAcc[]) | null) {
  const l = savedAll(), i = l.findIndex(g => g.owner === owner), old = l[i]
  const g: SavedGen = {
    owner,
    name: p?.generatorName?.trim() || old?.name || '',
    gov: (p?.governorate && p.governorate !== '—' ? p.governorate : '') || old?.gov || '',
    area: p?.area?.trim() || old?.area || '',
    who: who?.trim() || old?.who || '',
    accs: accs ? accs(old?.accs ?? []) : old?.accs ?? [],
  }
  if (i >= 0) l[i] = g; else l.push(g)
  save(l)
}
export const rememberOwner = (owner: string, p: Profile | null, who: string) => upsert(owner, p, who, null)
export const setAccountants = (owner: string, accs: SavedAcc[]) => upsert(owner, null, null, old => accs.map(a => a.phone ? a : { ...a, phone: old.find(o => o.id === a.id)?.phone ?? '' }))
export const rememberAccountant = (owner: string, p: Profile | null, id: string, name: string) => upsert(owner, p, null, old => {
  const cur = old.find(a => a.id === id)
  return [...old.filter(a => a.id !== id), { id, name: name || cur?.name || '', phone: phoneOf(id) || cur?.phone || '' }]
})
/** The phone number an accountant typed to sign in, kept so that their circle asks for the password only. */
export const notePhone = (id: string, phone: string) => { try { localStorage.setItem('gp_ph_' + id, phone) } catch { /* ignore */ } }
const forgetPhone = (id: string) => { try { localStorage.removeItem('gp_ph_' + id) } catch { /* ignore */ } }
export const removeGen = (owner: string) => { savedAll().filter(g => g.owner === owner).forEach(g => g.accs.forEach(a => forgetPhone(a.id))); save(savedAll().filter(g => g.owner !== owner)) }
export const removeAcc = (owner: string, id: string) => { forgetPhone(id); save(savedAll().map(g => g.owner === owner ? { ...g, accs: g.accs.filter(a => a.id !== id) } : g)) }
