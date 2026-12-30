import { offset, today } from './academic'
import { Exam } from './contracts'
import { localMinute } from './todo'

export function card(exam: Exam) {
  const start = localMinute(exam.startsAt)
  const end = localMinute(exam.endsAt)
  const range = start + '–' + (start.slice(0, 10) === end.slice(0, 10) ? end.slice(11) : end)
  const labels = { UPCOMING: exam.remainingDays ? '还有 ' + exam.remainingDays + ' 天' : '今天待考',
    IN_PROGRESS: '进行中', ENDED: '已结束', CANCELLED: '已取消' }
  const detail = '/pages/exam/index?id=' + exam.id
  const course = exam.courseId ? '/pages/course/index?id=' + exam.courseId + '&examId=' + exam.id : detail
  return { ...exam, range, label: labels[exam.status], detail, course }
}

export type Card = ReturnType<typeof card>

export function shiftMonth(month: string, delta: number) {
  const first = new Date(month + '-01T00:00:00Z')
  first.setUTCMonth(first.getUTCMonth() + delta)
  return first.toISOString().slice(0, 7)
}

// Compare UTC dates at Shanghai midnight. An exact 00:00 end belongs only to the previous day.
export function onDay(rows: Card[], day: string) {
  const midnight = Date.parse(day + 'T00:00:00Z') - 8 * 3600000
  return rows.filter(row => Date.parse(row.startsAt) < midnight + 86400000 &&
    (Date.parse(row.endsAt) > midnight ||
      (Date.parse(row.endsAt) === midnight && /\.000[0-9]*[1-9][0-9]*Z$/.test(row.endsAt))))
}

export function calendar(month: string, rows: Card[]) {
  const first = month + '-01'
  const pad = (new Date(first + 'T00:00:00Z').getUTCDay() + 6) % 7
  const last = offset(shiftMonth(month, 1) + '-01', -1)
  const current = today()
  return Array.from({ length: pad + Number(last.slice(8)) }, (_, i) => {
    const day = offset(first, i - pad)
    return { day, number: i < pad ? 0 : i - pad + 1, today: day === current,
      count: i < pad ? 0 : onDay(rows, day).length }
  })
}
