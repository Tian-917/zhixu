import { ApiError } from './http'
import { session } from './session'
import { Lesson, Timetable } from './contracts'

const messages: Record<string, string> = {
  NO_CURRENT_SEMESTER: '请先设置当前学期',
  OUTSIDE_TEACHING_WEEKS: '所选日期不在本学期教学周内',
  INVALID_SLOT: '请检查节次范围、时间顺序与重叠',
  INVALID_WEEK: '请选择学期内有效的周次，至少包含一个符合单双周要求的教学周',
  INVALID_MONDAY: '第 1 周起始日必须为周一',
  STATE_CONFLICT: '已归档，请先恢复学期或课程',
  SCHEDULE_IN_USE: '已有排课使用这些周次或节次，请先调整排课',
  VERSION_CONFLICT: '数据已更新，请刷新后再操作',
}

export function feedback(error: unknown) {
  return error instanceof ApiError ? messages[error.code] || error.message : '操作失败，请重试'
}

export function today(now = Date.now()) {
  return new Date(now + 8 * 3600000).toISOString().slice(0, 10)
}

export function offset(day: string, days: number) {
  return new Date(Date.parse(day + 'T00:00:00Z') + days * 86400000).toISOString().slice(0, 10)
}

export const weekdays = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']

export async function list<T>(path: string) {
  const result: T[] = []
  const url = path + (path.includes('?') ? '&' : '?') + 'limit=100'
  let cursor = ''
  do {
    const page = await session.request<{ items: T[], nextCursor: string | null }>(url + cursor)
    result.push(...page.items)
    cursor = page.nextCursor ? '&cursor=' + encodeURIComponent(page.nextCursor) : ''
  } while (cursor)
  return result
}

// A form keeps its key for a manual retry with the same payload, until success.
export class Creation {
  private input = ''
  private key = ''
  async submit<T>(path: string, data: object, revision?: number) {
    const input = JSON.stringify([path, data, revision])
    if (input !== this.input) {
      this.input = input
      this.key = Date.now().toString(36) + '-' + Math.random().toString(36).slice(2).padEnd(12, '0')
    }
    const result = await change<T>(path, 'POST', data, revision, this.key)
    this.input = ''
    return result
  }
}

export async function change<T>(path: string, method: 'PUT' | 'POST' | 'DELETE', data?: object,
                                revision?: number, key?: string) {
  const cache = session.accountCache()
  const headers = { ...(key ? { 'Idempotency-Key': key } : {}),
    ...(revision ? { 'If-Match': '"' + revision + '"' } : {}) }
  try {
    return await session.request<T>(path, method, data, headers)
  } finally {
    // Also invalidate on an ambiguous timeout. A late read cannot repopulate this generation.
    cache.set('calendarVersion', (cache.get<number>('calendarVersion') || 0) + 1)
    cache.set('today', undefined)
  }
}

interface Daily { date: string, week: number, lessons: Lesson[], until: number }

export async function daily(date = today()): Promise<Daily> {
  const cache = session.accountCache()
  const version = cache.get<number>('calendarVersion')
  const hit = cache.get<Daily>('today')
  if (hit && hit.date === date && hit.until > Date.now()) return hit
  const table = await session.request<Timetable>('/timetable?date=' + date)
  if (version !== cache.get<number>('calendarVersion')) return daily(date)
  const result = { date, week: table.week, lessons: table.lessons.filter(l => l.onDate === date),
    until: Date.now() + 30000 }
  cache.set('today', result)
  return result
}

export function confirmRemoval(title: string, content: string) {
  return new Promise<boolean>(resolve => wx.showModal({
    title, content, confirmText: '确认', confirmColor: '#963c20',
    success: result => resolve(result.confirm), fail: () => resolve(false),
  }))
}
