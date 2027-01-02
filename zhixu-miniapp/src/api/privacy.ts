import { environment } from './config'
import { ApiError, send } from './http'
import { session } from './session'

export type Scope = 'LEARNING' | 'ALL_DATA' | 'ACCOUNT'
export interface Summary {
  semesterCount: number, courseCount: number, scheduleCount: number, todoCount: number, examCount: number,
  paperCount: number, practiceCount: number, wrongItemCount: number, fileCount: number, draftCount: number
}
export interface Preview {
  paperId: string, confirmationToken: string, expiresAt: string, versionCount: number, questionCount: number,
  practiceCount: number, wrongItemCount: number, examLinkCount: number, todoLinkCount: number
}
export interface Receipt {
  id: string, scope: Scope, status: 'PENDING' | 'RUNNING' | 'FAILED' | 'DONE',
  createdAt: string, expiresAt: string, finishedAt: string | null
}
interface Proof {
  id: string, secret: string, owner?: string, scope: Scope, expires: number, accepted: boolean
}

const config = environment()
const prefix = config.storageKey + ':'
const proofs = prefix + 'receipts'

function save(records: Proof[]) {
  try { wx.setStorageSync(proofs, records) } catch { throw new ApiError('storage') }
}

export function records(): Proof[] {
  try {
    const items: Proof[] = wx.getStorageSync(proofs) || []
    const active = items.filter(row => row.expires > Date.now())
    if (active.length !== items.length) save(active)
    return active
  } catch { throw new ApiError('storage') }
}

export function clearDevice(owner?: string, practices?: string[]) {
  const keys = wx.getStorageInfoSync().keys
  const base = prefix + 'practice:' + (owner ? owner + ':' : '')
  for (const key of keys) {
    if (key.startsWith(base) && (!practices || practices.includes(key.slice(base.length)))) wx.removeStorageSync(key)
  }
  if (!owner) wx.removeStorageSync(proofs)
}

export async function prepare(scope: Scope) {
  const account = session.accountCache()
  const bytes = await new Promise<ArrayBuffer>((resolve, reject) => wx.getRandomValues({
    length: 48, success: result => resolve(result.randomValues), fail: () => reject(new ApiError('service')),
  }))
  account.check()
  const data = new Uint8Array(bytes)
  if (data.length !== 48) throw new ApiError('service')
  data[6] = (data[6] & 15) | 64
  data[8] = (data[8] & 63) | 128
  const id = Array.from(data.slice(0, 16), (byte, i) =>
    ([4, 6, 8, 10].includes(i) ? '-' : '') + byte.toString(16).padStart(2, '0')).join('')
  const secret = wx.arrayBufferToBase64(bytes.slice(16)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
  const proof = { id, secret, owner: account.owner, scope, expires: Date.now() + 30 * 86400000, accepted: false }
  save([proof, ...records()])
  return proof
}

export function submit(row: Proof) {
  if (row.accepted || session.accountCache().owner !== row.owner) throw new ApiError('changed')
  return session.request<Receipt>('/me/deletion-requests', 'POST',
    { scope: row.scope, receiptId: row.id, confirm: true }, { 'X-Deletion-Receipt': row.secret })
}

export function lookup(row: Proof) {
  return send<Receipt>(config.baseUrl() + '/deletion-receipts/' + encodeURIComponent(row.id),
    'GET', undefined, undefined, { 'X-Deletion-Receipt': row.secret })
}

// Also runs after an ambiguous POST when the next lookup proves acceptance.
export function accepted(row: Proof, receipt: Receipt, current: string) {
  if (receipt.id !== row.id || receipt.scope !== row.scope) throw new ApiError('service')
  if (row.accepted || !row.owner) return false
  const owner = row.owner
  const active = owner === current
  if (active) session.invalidate(row.scope)
  clearDevice(owner)
  save(records().filter(item => row.scope !== 'ACCOUNT' || item.owner !== owner || item.id === row.id)
    .map(item => item.id !== row.id ? item :
      { ...item, owner: row.scope === 'ACCOUNT' ? undefined : owner, accepted: true, expires: Date.parse(receipt.expiresAt) }))
  return active
}
