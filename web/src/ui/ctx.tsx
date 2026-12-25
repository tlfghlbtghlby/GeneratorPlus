import { createContext, useContext } from 'react'
import { Book } from '../lib/book'
import { Data } from '../lib/db'
import { SyncEngine } from '../lib/sync'
import { License, Profile, RemoteSettings } from '../lib/types'

export interface AppCtx {
  data: Data; book: Book; month: string; setMonth: (m: string) => void
  limited: boolean; sync: SyncEngine; profile: Profile | null; license: License; settings: RemoteSettings
  onRefresh: () => void; onLogout: () => void; rerender: () => void
}
export const Ctx = createContext<AppCtx>(null as any)
export const useApp = () => useContext(Ctx)
