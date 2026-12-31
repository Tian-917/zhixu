import { ongoing, lastAttempt, summary } from '../../api/practice'
import { session } from '../../api/session'
import { daily, feedback, today } from '../../api/academic'
import { Card, card } from '../../api/exam'
import { Lesson, NextExams } from '../../api/contracts'

Page({
  data: { resume: null as ReturnType<typeof summary> | null, local: false, signed: false, date: '', week: 0, lessons: [] as Lesson[], message: '', loading: false,
    exams: [] as Card[], examError: '', examLoading: false, upcoming: false },
  off() {},
  request: 0,
  practiceRequest: 0, examRequest: 0,
  timer: 0,
  onShow() {
    this.off = session.subscribe(({ user }) => {
      this.request++
      this.setData({ signed: !!user, lessons: [], message: '', week: 0 })
      this.setData({ resume: null, local: false })
      this.practiceRequest++
      this.examRequest++
      clearTimeout(this.timer)
      this.setData({ exams: [], upcoming: false, examError: '' })
      if (user) {
        void this.refresh()
        void this.refreshExams()
        void this.refreshPractice()
      }
    })
  },
  onHide() { this.off(); this.practiceRequest++; this.request++; this.examRequest++; clearTimeout(this.timer) },
  async refreshPractice() {
    const generation = ++this.practiceRequest
    try {
      const { rows } = await ongoing('', 1)
      if (generation === this.practiceRequest) this.setData({ resume: rows[0] || null })
    } catch {
      if (generation === this.practiceRequest) {
        try { this.setData({ resume: lastAttempt(), local: true }) } catch { this.setData({ resume: null }) }
      }
    }
  },
  async refreshExams() {
    const request = ++this.examRequest
    clearTimeout(this.timer)
    this.setData({ examLoading: true, examError: '' })
    try {
      const { ongoingExams, upcomingExam } = await session.request<NextExams>('/exams/next')
      if (request !== this.examRequest) return
      const exams = ongoingExams.map(card)
      if (upcomingExam) exams.push(card(upcomingExam))
      this.setData({ exams, upcoming: !!upcomingExam })
      if (exams.length) {
        const now = Date.now()
        const midnight = Date.parse(today(now) + 'T16:00:00Z')
        const next = Math.min(midnight, ...exams.map(e => Date.parse(e.status === 'UPCOMING' ? e.startsAt : e.endsAt)))
        this.timer = setTimeout(() => void this.refreshExams(), Math.max(1000, next - now + 200))
      }
    } catch (error) {
      if (request === this.examRequest) this.setData({ examError: feedback(error), exams: [], upcoming: false })
    } finally {
      if (request === this.examRequest) this.setData({ examLoading: false })
    }
  },
  onUnload() { this.onHide() },
  async refresh() {
    const request = ++this.request
    const date = today()
    this.setData({ date, loading: true, message: '', lessons: [], week: 0 })
    try {
      const { lessons, week } = await daily(date)
      if (request === this.request) this.setData({ week, lessons })
    } catch (error) {
      if (request === this.request) this.setData({ message: feedback(error) })
    } finally {
      if (request === this.request) this.setData({ loading: false })
    }
  },
})
