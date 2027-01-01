import { lastAttempt, summary } from '../../api/practice'
import { session } from '../../api/session'
import { feedback, today } from '../../api/academic'
import { Card, card } from '../../api/exam'
import { Lesson } from '../../api/contracts'
import { Home, progress, task } from '../../api/overview'

const empty = {
  resume: null as ReturnType<typeof summary> | null, local: false, date: '', week: 0,
  lessons: [] as Lesson[], message: '', loading: false, exams: [] as Card[], upcoming: false,
  error: '', todos: [] as ReturnType<typeof task>[], progress: [] as ReturnType<typeof progress>[],
}

Page({
  data: { ...empty, signed: false },
  off() {},
  request: 0, timer: 0,
  onShow() {
    this.off = session.subscribe(({ user }) => {
      this.request++
      clearTimeout(this.timer)
      this.setData({ ...empty, signed: !!user })
      if (user) void this.refresh()
    })
  },
  onHide() { this.off(); this.request++; clearTimeout(this.timer) },
  onUnload() { this.onHide() },
  async refresh() {
    const generation = ++this.request
    const requestedDay = today()
    clearTimeout(this.timer)
    this.setData({ loading: true, error: '' })
    try {
      const account = session.accountCache()
      const data = await session.request<Home>('/home')
      if (generation !== this.request) return
      account.check()
      const exams = data.ongoingExams.map(card)
      if (data.upcomingExam) exams.push(card(data.upcomingExam))
      const run = data.resumePractice
      let resume = null
      if (run) {
        try { resume = summary(account.owner, run) }
        catch { resume = { ...run, position: run.currentPosition, pending: 0, moving: false } }
      }
      this.setData({ date: data.today, week: data.week, lessons: data.lessons, exams, upcoming: !!data.upcomingExam,
        todos: data.todos.map(task), progress: data.paperProgress.map(progress), resume, local: false,
        message: !data.semesterId ? '请先设置当前学期' : !data.week ? '今天不在本学期教学周内' : '' })
      const now = Date.now()
      const midnight = Date.parse(requestedDay + 'T16:00:00Z')
      const boundaries = exams.map(e => Date.parse(e.status === 'UPCOMING' ? e.startsAt : e.endsAt))
      const deadlines = data.todos.map(t => t.dueAt ? Date.parse(t.dueAt) : 0).filter(t => t > now)
      const next = Math.min(midnight, ...boundaries, ...deadlines)
      this.timer = setTimeout(() => void this.refresh(), Math.max(1000, next - now + 200))
    } catch (error) {
      if (generation !== this.request) return
      let resume = null
      try { resume = lastAttempt() } catch { /* No verified local attempt. */ }
      this.setData({ ...empty, error: feedback(error), resume, local: true })
    } finally {
      if (generation === this.request) this.setData({ loading: false })
    }
  },
})
