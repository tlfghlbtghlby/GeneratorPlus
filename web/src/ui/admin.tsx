import { PageTop } from './kit'
export function AccountantsPage({ onBack }: { onBack: () => void }) { return <div className="page"><PageTop title="المحاسبون" onBack={onBack} /></div> }
export function SessionsPage({ onBack }: { onBack: () => void }) { return <div className="page"><PageTop title="الجلسات" onBack={onBack} /></div> }
export function RestorePage({ onBack }: { onBack: () => void }) { return <div className="page"><PageTop title="النسخ الاحتياطي" onBack={onBack} /></div> }
