import { session } from '../../api/session'
import { feedback, list, offset, today, weekdays } from '../../api/academic'
import { Course, Lesson, Semester, Timetable } from '../../api/contracts'
import { ApiError } from '../../api/http'

interface Day { shortDate: string, name: string, date: string, lessons: Lesson[] }

Page({
  data: {
    signed: false, loading: false, message: '', outside: false, week: 0, date: '', today: '',
    term: null as Semester | null, courses: [] as Course[], days: [] as Day[], history: false,
  },
  off() {},
  request: 0,
  onShow() {
    this.off = session.subscribe(({ user }) => {
      this.request++
      this.setData({ signed: !!user })
      if (user) void this.load()
      else this.setData({ days: [], term: null, courses: [], week: 0, date: '', history: false })
    })
  },
  onHide() {
    this.off()
    this.request++
    this.setData({ days: [], courses: [] })
  },
  onUnload() { this.onHide() },
  async load() {
    const request = ++this.request
    this.setData({ loading: true, message: '', days: [], courses: [], outside: false })
    try {
      const terms = await list<Semester>('/semesters')
      if (request !== this.request) return
      const term = terms.find(t => t.isCurrent) || null
      const same = term && this.data.term?.id === term.id
      const date = same && this.data.date && this.data.date !== this.data.today ? this.data.date : today()
      this.setData({ term, date, today: today(), week: 0 })
      if (!term) return
      const courses = await list<Course>('/courses?semesterId=' + term.id + '&status=ALL')
      if (request !== this.request) return
      this.setData({ courses })
      await this.showWeek(date)
    } catch (error) {
      if (request === this.request) this.setData({ message: feedback(error) })
    } finally {
      if (request === this.request) this.setData({ loading: false })
    }
  },
  async showWeek(date: string) {
    const term = this.data.term
    if (!term) return
    const request = ++this.request
    this.setData({ date, days: [], week: 0, loading: true, message: '', outside: false })
    try {
      const result = await session.request<Timetable>('/timetable?semesterId=' + term.id + '&date=' + date)
      if (request !== this.request) return
      const days = weekdays.map((name, index) => {
        const day = offset(result.firstDay, index)
        return { name, shortDate: day.slice(5), date: day, lessons: result.lessons.filter(l => l.onDate === day) }
      })
      this.setData({ days, week: result.week })
    } catch (error) {
      if (request !== this.request) return
      if (error instanceof ApiError && error.code === 'OUTSIDE_TEACHING_WEEKS') this.setData({ outside: true })
      else this.setData({ message: feedback(error) })
    } finally {
      if (request === this.request) this.setData({ loading: false })
    }
  },
  pick(e: WechatMiniprogram.PickerChange) { void this.showWeek(String(e.detail.value)) },
  shift(e: WechatMiniprogram.TouchEvent) { void this.showWeek(offset(this.data.date, Number(e.currentTarget.dataset.days))) },
  now() { void this.showWeek(today()) },
  first() { if (this.data.term) void this.showWeek(this.data.term.firstMonday) },
  toggle() { this.setData({ history: !this.data.history }) },
  conflict(e: WechatMiniprogram.TouchEvent) {
    const lesson = e.currentTarget.dataset.lesson as Lesson
    const day = this.data.days.find(d => d.date === lesson.onDate)
    if (!day) return
    const content = day.lessons.filter(l => lesson.conflictScheduleIds.includes(l.scheduleId))
      .map(l => l.startsAt + '–' + l.endsAt + '  ' + l.courseName).join('\n')
    wx.showModal({ title: '与以下排课冲突', content, showCancel: false })
  },
})
