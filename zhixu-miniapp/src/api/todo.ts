import { PaperOption, Priority, TodoView } from './contracts'

export const views: { key: TodoView, title: string }[] = [
  { key: 'ACTIVE', title: '未完成' }, { key: 'TODAY', title: '今天' },
  { key: 'FUTURE', title: '未来' }, { key: 'NO_DEADLINE', title: '无期限' },
  { key: 'OVERDUE', title: '逾期' }, { key: 'COMPLETED', title: '已完成' }, { key: 'ALL', title: '全部' },
]
export const priorities: Priority[] = ['LOW', 'NORMAL', 'HIGH']
export const labels = ['低', '普通', '高']

export function localMinute(value: string) {
  return new Date(Date.parse(value) + 8 * 3600000).toISOString().slice(0, 16).replace('T', ' ')
}

export function deadline(date: string, time: string) {
  return new Date(Date.parse(date + 'T' + time + ':00Z') - 8 * 3600000).toISOString()
}

// Step 21 supplies the authenticated paginated reader. No placeholder choices in the app.
export async function paperChoices(courseId: string, read: (path: string) => Promise<PaperOption[]>) {
  if (!courseId) return []
  const rows = await read('/papers?courseId=' + encodeURIComponent(courseId) + '&status=ACTIVE')
  return rows.filter(p => p.courseId === courseId && p.status === 'ACTIVE' && p.currentVersionId && !p.archivedAt)
    .map(p => ({ paperId: p.id, courseId, title: p.title }))
}
