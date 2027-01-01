import { environment } from './config'
import { Creation } from './academic'
import { ApiError } from './http'
import { Answer, Item, PageResult, Practice, Run } from './paper'
import { session } from './session'

type Edit = { base: number, answer: Answer }
type Journal = { edits: Record<string, Edit>, position?: { from: number, to: number } }
type Saved = Pick<Item, 'answer' | 'answerRevision'> & { itemId: string, practiceRevision: number }
interface Submission { id: string, practiceId: string, submittedAt: string }
export interface Grade {
  id: string, practiceItemId: string, status: 'AUTO' | 'UNANSWERED' | 'PENDING_SELF' | 'SELF',
  score: number | null, revision: number
}
export interface Result {
  submission: Submission, practice: Practice, gradedScore: number, gradedMaxScore: number,
  gradedItems: number, fullScoreItems: number, correctRate: number | null, wrongItems: number,
  pendingSelfCount: number, unansweredCount: number, matchingTodoIds: string[],
  matchingTodos: { id: string, title: string, revision: number }[],
  items: { item: Item, grade: Grade, wrongItemId: string | null, referenceAnswer: Answer, explanation: string | null }[]
}

function storageKey(owner: string, id: string) {
  return [environment().storageKey, 'practice', owner, id].join(':')
}

function read(key: string): Journal {
  try {
    const data = wx.getStorageSync(key)
    if (!data) return { edits: {} }
    if (data.edits && typeof data.edits === 'object') return data
  } catch { /* A failed read must never replace an existing journal. */ }
  throw new ApiError('storage')
}

export function summary(owner: string, p: Practice) {
  const local = read(storageKey(owner, p.id))
  return { ...p, position: local.position?.to || p.currentPosition,
    pending: Object.keys(local.edits).length, moving: !!local.position }
}

export async function ongoing(cursor = '', limit = 20, submitted = false) {
  const account = session.accountCache()
  const status = submitted ? 'SUBMITTED' : 'IN_PROGRESS'
  const page = await session.request<PageResult<Practice>>('/practices?status=' + status + '&limit=' + limit
    + (cursor ? '&cursor=' + encodeURIComponent(cursor) : ''))
  account.check()
  return { rows: page.items.map(p => submitted ? { ...p, position: p.currentPosition, pending: 0, moving: false }
    : summary(account.owner, p)), next: page.nextCursor || '' }
}

export function lastAttempt() {
  const account = session.accountCache()
  const last = account.get<Run>('lastAttempt')
  if (last?.practice.status === 'IN_PROGRESS') return summary(account.owner, last.practice)
  return null
}

function same(a: Answer, b: Answer) {
  return JSON.stringify(a) === JSON.stringify(b)
}

// Only unconfirmed changes go to disk. Question text and confirmed answers stay
// in the verified session's memory and are fetched afresh on a cold start.
export class Attempt {
  private submission = new Creation()
  private account = session.accountCache()
  private key: string
  private journal: Journal
  private saving?: Promise<void>
  private verify = false
  private closed = false
  private path: string
  run!: Run
  offline = false
  storageFailed = false

  constructor(private id: string, private changed: () => void) {
    this.path = '/practices/' + id
    this.key = storageKey(this.account.owner, id)
    this.journal = read(this.key)
  }

  close() { this.closed = true }

  async submit(revision: number) {
    this.check()
    if (this.locked || this.pending || this.moving || this.storageFailed || this.offline
        || this.saving || this.run.practice.revision !== revision) throw new ApiError('invalid')
    const receipt = await this.submission.submit<Submission>(this.path + '/submit',
      { expectedRevision: revision, acceptUnanswered: this.run.items.some(item => !item.answer) })
    this.check()
    if (receipt.practiceId !== this.id) throw new ApiError('service')
    this.run.practice.status = 'SUBMITTED'
    this.persist()
  }

  private check() {
    if (this.closed) throw new ApiError('changed')
    this.account.check()
  }

  get locked() { return this.run.practice.status !== 'IN_PROGRESS' }
  get position() { return this.journal.position?.to ?? this.run.practice.currentPosition }
  get moving() { return !!this.journal.position }
  get pending() { return Object.keys(this.journal.edits).length }
  edit(item: Item) { return this.journal.edits[item.id] }
  answer(item: Item) {
    const edit = this.edit(item)
    return edit ? edit.answer : item.answer
  }
  conflict(item: Item) {
    const edit = this.edit(item)
    return !!edit && edit.base !== item.answerRevision
  }

  private persist() {
    this.check()
    try {
      if (this.pending || this.moving) wx.setStorageSync(this.key, this.journal)
      else wx.removeStorageSync(this.key)
      this.storageFailed = false
    } catch {
      this.storageFailed = true
    }
  }

  async load(fallback = true) {
    this.check()
    let run: Run
    try {
      run = await session.request<Run>(this.path)
      this.check()
      this.offline = false
    } catch (error) {
      this.check()
      const last = this.account.get<Run>('lastAttempt')
      if (!fallback || last?.practice.id !== this.id || !(error instanceof ApiError)
          || !['offline', 'network'].includes(error.kind)) throw error
      run = last
      this.offline = true
    }
    if (!run.items.length || !run.items[run.practice.currentPosition - 1] || run.practice.id !== this.id)
      throw new ApiError('invalid')
    this.run = run
    this.account.set('lastAttempt', run)
    if (this.locked) {
      this.journal = { edits: {} }
    } else {
      for (const item of run.items) {
        const edit = this.edit(item)
        // A timeout can hide a successful write. A different newer revision
        // requires an explicit choice, including when our edit clears a value.
        if (edit && item.answerRevision > edit.base && same(item.answer, edit.answer))
          delete this.journal.edits[item.id]
      }
      const move = this.journal.position
      if (move && (move.from !== run.practice.currentPosition || !run.items[move.to - 1]))
        delete this.journal.position
    }
    this.persist()
  }

  input(item: Item, answer: Answer) {
    this.check()
    if (this.locked) return
    this.journal.edits[item.id] = { base: this.edit(item)?.base ?? item.answerRevision, answer }
    this.persist()
  }

  resolve(item: Item, local: boolean) {
    this.check()
    if (this.locked || !this.conflict(item)) return
    if (local) this.edit(item).base = item.answerRevision
    else delete this.journal.edits[item.id]
    this.persist()
  }

  move(to: number) {
    this.check()
    if (!this.run.items[to - 1] || this.locked) return
    this.journal.position = { from: this.run.practice.currentPosition, to }
    this.persist()
  }

  // One writer per page. Acknowledgements advance only the sent item's base.
  // New edits made while awaiting HTTP stay queued, even if their value is null.
  flush(verify = false) {
    if (verify || this.offline) this.verify = true
    if (!this.saving) this.saving = this.drain().finally(() => { this.saving = undefined })
    return this.saving
  }

  private async drain() {
    this.check()
    let refreshes = 0
    while (!this.locked) {
      const item = this.run.items.find(i => this.edit(i) && !this.conflict(i))
      const move = this.journal.position
      if (!item && !move) {
        if (!this.verify) break
        this.verify = false
        await this.load(false)
        this.changed()
        continue
      }
      try {
        if (item) await this.save(item)
        else if (move) await this.savePosition(move.to)
        this.offline = false
        this.persist()
      } catch (error) {
        this.check()
        if (!(error instanceof ApiError) || !['ANSWER_VERSION_CONFLICT', 'VERSION_CONFLICT', 'STATE_CONFLICT']
          .includes(error.code) || ++refreshes > 3) throw error
        await this.load(false)
      }
      this.changed()
    }
    if (this.storageFailed) this.persist()
  }

  private async save(item: Item) {
    const sent = this.edit(item)
    const saved = await session.request<Saved>(this.path + '/answers/' + item.id, 'PUT',
      { expectedRevision: sent.base, answer: sent.answer })
    this.check()
    if (saved.itemId !== item.id || saved.answerRevision < item.answerRevision || !same(saved.answer, sent.answer))
      throw new ApiError('service')
    this.run.practice.answeredCount += Number(!!saved.answer) - Number(!!item.answer)
    item.answer = saved.answer
    item.answerRevision = saved.answerRevision
    this.run.practice.revision = Math.max(this.run.practice.revision, saved.practiceRevision)
    const latest = this.edit(item)
    if (same(latest.answer, sent.answer)) delete this.journal.edits[item.id]
    else latest.base = saved.answerRevision
  }

  private async savePosition(position: number) {
    const p = await session.request<Practice>(this.path + '/position', 'PUT', { position },
      { 'If-Match': '"' + this.run.practice.revision + '"' })
    this.check()
    this.run.practice = p
    const latest = this.journal.position!
    if (latest.to === position) delete this.journal.position
    else latest.from = position
  }
}
