import { useState } from 'react'
import { assignBoard, clearBoard, clearFuse, deleteFusesOf, put, softDelete, touch } from '../lib/db'
import { Me } from '../lib/api'
import { ActLog } from '../lib/prefs'
import { printText } from '../lib/receipt'
import { BoardE, FuseE } from '../lib/types'
import { uuid } from '../lib/util'
import { ActionCard, Btn, Card, Check, Field, PageTop, Sheet, Select, guard, toast, useChunk } from './kit'
import { SubscriberForm } from './subscribers'
import { useApp } from './ctx'

const rb = (now: number) => ({ updatedAt: now, deletedAt: null, dirty: true, pushed: false, attempts: 0 })

/** Boards (البوردات) contain fuses (الفيزات); subscribers are linked to a board and optionally a fuse. */
export function BoardsPage({ onBack }: { onBack: () => void }) {
  const { book: b } = useApp()
  const [view, setView] = useState('list') // list | board | fuse | import | addsub | addsubfuse
  const [boardId, setBoardId] = useState(''), [fuseId, setFuseId] = useState(''), [sheet, setSheet] = useState('')
  const board = b.boards.find(x => x.id === boardId), fuse = b.fuses.find(x => x.id === fuseId)
  let body
  if (view === 'addsubfuse' && fuse) body = <SubscriberForm cur={null} onClose={() => setView('fuse')} presetBoard={fuse.boardId} presetFuse={fuse.id} />
  else if (view === 'addsub' && board) body = <SubscriberForm cur={null} onClose={() => setView('board')} presetBoard={board.id} />
  else if (view === 'list' || !board) body = (
    <div className="page">
      <PageTop title="ادارة البوردات" onBack={onBack} />
      <div className="scroll">
        {b.boards.length === 0 && <div className="sub" style={{ padding: 20 }}>لا توجد بوردات بعد. أضف بورداً ثم اربط به المشتركين.</div>}
        {b.boards.map(bd => <ActionCard key={bd.id} icon="🔌" title={bd.name} sub={`${b.subs.filter(s => s.boardId === bd.id).length} مشترك`} onClick={() => { setBoardId(bd.id); setView('board') }} />)}
      </div>
      <div className="foot"><Btn kind="round" full onClick={() => setSheet('board')}>اضافة بورد  +</Btn></div>
    </div>)
  else if (view === 'import') body = <ImportView boardId={board.id} boardName={board.name} onBack={() => setView('board')} />
  else if (view === 'fuse' && fuse) body = <FuseView fuse={fuse} onBack={() => setView('board')} onAdd={() => setView('addsubfuse')} onMoved={id => setBoardId(id)} />
  else body = <BoardView board={board} onBack={() => setView('list')} setView={setView} openFuse={id => { setFuseId(id); setView('fuse') }} openSheet={() => setSheet('fuse')} />
  return <>
    {body}
    {sheet && <AddSheet kind={sheet} boardId={board?.id ?? ''} onClose={() => setSheet('')} />}
  </>
}

function AddSheet({ kind, boardId, onClose }: { kind: string; boardId: string; onClose: () => void }) {
  const [v, setV] = useState('')
  return (
    <Sheet title={kind === 'board' ? 'اضافة بورد' : 'اضافة فيز'} onClose={onClose}>
      <Field label={kind === 'board' ? 'اسم البورد' : 'اسم الفيز'} value={v} onChange={setV} />
      <Btn kind="round" full onClick={async () => {
        if (!v.trim()) return
        const now = Date.now(), id = uuid()
        if (kind === 'board') { await put('boards', { id, name: v.trim(), ...rb(now) } as BoardE); ActLog.add('إضافة بورد ' + v.trim()) }
        else { await put('fuses', { id, boardId, name: v.trim(), ...rb(now) } as FuseE); ActLog.add('إضافة فيز ' + v.trim()) }
        onClose()
      }}>اضافة</Btn>
    </Sheet>)
}

function BoardView({ board, onBack, setView, openFuse, openSheet }: { board: BoardE; onBack: () => void; setView: (v: string) => void; openFuse: (id: string) => void; openSheet: () => void }) {
  const { book: b } = useApp()
  const [name, setName] = useState(board.name)
  const myFuses = b.fuses.filter(f => f.boardId === board.id)
  return (
    <div className="page">
      <PageTop title={board.name} onBack={onBack} actions={<>
        <button style={{ fontSize: '1.3rem', padding: 10 }} onClick={async () => {
          const subs = b.subs.filter(s => s.boardId === board.id).sort((x, y) => x.serial - y.serial)
          toast(await printText(board.name + '\n' + '-'.repeat(30) + '\n' + subs.map(s => `${s.serial}. ${s.name} - ${s.amps}`).join('\n')))
        }}>🖨</button>
        {Me.can('manager') && <button style={{ fontSize: '1.3rem', padding: 10, color: 'var(--error)' }} onClick={() => guard('حذف بورد', async () => {
          const t = Date.now(); await clearBoard(board.id, t); await deleteFusesOf(board.id, t); await softDelete('boards', board.id, t); ActLog.add('حذف بورد ' + board.name); onBack()
        })}>🗑</button>}</>} />
      <Field label="اسم البورد" value={name} onChange={setName}
        right={Me.can('manager') && name.trim() !== board.name && name.trim() ? <Btn kind="text" onClick={() => put('boards', touch({ ...board, name: name.trim() }))}>حفظ</Btn> : undefined} />
      <b style={{ fontSize: '1.125rem', padding: '16px 0 6px' }}>الفيزات</b>
      <div className="scroll" style={{ flex: 1 }}>
        {myFuses.length === 0 ? <div className="col center" style={{ flex: 1, padding: 30 }}><div style={{ fontSize: '1.125rem' }}>لا يوجد فيزات</div><div className="sub">هذا البورد لا يحتوي على اي فيز</div></div>
          : myFuses.map(f => <ActionCard key={f.id} icon="🔋" title={f.name} sub={`${b.subs.filter(s => s.fuseId === f.id).length} مشترك`} onClick={() => openFuse(f.id)} />)}
      </div>
      <div className="col gap8 foot">
        <Btn kind="out round" full onClick={openSheet}>اضافة فيز</Btn>
        {Me.can('manager') && <Btn kind="out round" full onClick={() => setView('import')}>استيراد المشتركين</Btn>}
        <Btn kind="round" full onClick={() => setView('addsub')}>اضافة مشترك</Btn>
      </div>
    </div>)
}

function FuseView({ fuse, onBack, onAdd, onMoved }: { fuse: FuseE; onBack: () => void; onAdd: () => void; onMoved: (id: string) => void }) {
  const { book: b } = useApp()
  const [name, setName] = useState(fuse.name), [target, setTarget] = useState(fuse.boardId)
  return (
    <div className="page">
      <PageTop title={fuse.name} onBack={onBack} />
      <div className="scroll" style={{ flex: 1 }}>
        <Field label="اسم الفيز" value={name} onChange={setName} />
        <div className="sub">{b.subs.filter(s => s.fuseId === fuse.id).length} مشترك على هذا الفيز</div>
        <Select label="البورد" value={target} onChange={setTarget} options={b.boards.map(x => [x.id, x.name])} />
      </div>
      <div className="col gap10 foot">
        <Btn kind="round" full onClick={onAdd}>إضافة مشترك</Btn>
        {Me.can('manager') && <Btn kind="out round danger" full onClick={() => guard('حذف فيز', async () => { const t = Date.now(); await clearFuse(fuse.id, t); await softDelete('fuses', fuse.id, t); ActLog.add('حذف فيز ' + fuse.name); onBack() })}>حذف الفيز</Btn>}
        <Btn kind="round" full onClick={async () => {
          if (name.trim()) await put('fuses', touch({ ...fuse, name: name.trim(), boardId: target }))
          if (target !== fuse.boardId) onMoved(target)
          onBack()
        }}>حفظ التغييرات</Btn>
      </div>
    </div>)
}

function ImportView({ boardId, boardName, onBack }: { boardId: string; boardName: string; onBack: () => void }) {
  const { book: b } = useApp()
  const [sel, setSel] = useState<string[]>([]), [q, setQ] = useState('')
  const cand = b.subs.filter(s => s.boardId !== boardId && (!q.trim() || s.name.includes(q.trim()) || String(s.serial) === q.trim()))
  const ch = useChunk(cand, 40, q)
  return (
    <div className="page">
      <PageTop title="استيراد المشتركين" onBack={onBack} />
      <Field label="" value={q} onChange={setQ} placeholder="بحث" />
      <div className="row"><span className="w1" style={{ padding: 8 }}>{sel.length} محدد</span><Btn kind="text" onClick={() => setSel(sel.length === cand.length ? [] : cand.map(s => s.id))}>تحديد الكل</Btn></div>
      <div className="scroll">
        {ch.items.map(s => <Card key={s.id} v style={{ borderRadius: 16, padding: '4px 6px' }}>
          <div className="row gap6" style={{ cursor: 'pointer' }} onClick={() => setSel(sel.includes(s.id) ? sel.filter(x => x !== s.id) : [...sel, s.id])}>
            <span className={`box ${sel.includes(s.id) ? 'on' : ''}`} />
            <div className="w1"><b>{s.serial}. {s.name}</b>{b.boards.find(x => x.id === s.boardId) && <div className="sub small">حالياً: {b.boards.find(x => x.id === s.boardId)!.name}</div>}</div></div></Card>)}
        {ch.more}
      </div>
      <div className="foot"><Btn kind="round" full disabled={sel.length === 0} onClick={async () => { await assignBoard(boardId, sel); ActLog.add(`نقل ${sel.length} مشترك إلى ${boardName}`); onBack() }}>{`استيراد (${sel.length})`}</Btn></div>
    </div>)
}
export { Check }
