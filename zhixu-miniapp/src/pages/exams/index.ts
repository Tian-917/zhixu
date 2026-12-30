import { feedback, list, today, weekdays } from '../../api/academic'
import { Course, Exam } from '../../api/contracts'
import { calendar, Card, card, onDay, shiftMonth } from '../../api/exam'
import { session } from '../../api/session'

const filters = [
  { value: '', label: '全部' }, { value: 'UPCOMING', label: '待考' },
  { value: 'IN_PROGRESS', label: '进行中' }, { value: 'ENDED', label: '已结束' },
  { value: 'CANCELLED', label: '已取消' },
]

Page({
  data: {
    filters, weekdays, filter: '', monthly: false, month: '', day: '', courseId: '', courseName: '',
    days: [] as ReturnType<typeof calendar>, rows: [] as Card[], loading: false, error: '', next: '',
  },
  exams: [] as Card[],
  request: 0,
  onLoad(query: Record<string, string | undefined>) {
    const day = today()
    this.setData({ day, month: day.slice(0, 7), courseId: query.courseId || '' })
  },
  onShow() { void this.load() },
  onHide() { this.request++ },
  onUnload() { this.onHide() },
  load() { return this.fetchPage(false) },
  more() { if (this.data.next && !this.data.loading) return this.fetchPage(true) },
  async fetchPage(more: boolean) {
    const id = ++this.request
    const { courseId, filter, monthly, day, month } = this.data
    const params = []
    if (courseId) params.push('courseId=' + encodeURIComponent(courseId))
    if (filter) params.push('status=' + filter)
    if (monthly) params.push('month=' + month)
    if (more) params.push('cursor=' + encodeURIComponent(this.data.next))
    const path = '/exams' + (params.length ? '?' + params.join('&') : '')
    if (!more) this.setData({ rows: [], days: [], next: '' })
    this.setData({ loading: true, error: '' })
    try {
      // Load the whole month for accurate day counts. History is paginated on demand.
      const [page, course] = await Promise.all([
        monthly ? list<Exam>(path).then(items => ({ items, nextCursor: null }))
          : session.request<{ items: Exam[], nextCursor: string | null }>(path),
        courseId && !more ? session.request<Course>('/courses/' + encodeURIComponent(courseId)) : null,
      ])
      if (id !== this.request) return
      const rows = page.items.map(row => card({ ...row, note: null }))
      this.exams = more ? this.exams.concat(rows) : rows
      this.setData({ courseName: course?.name || this.data.courseName, next: page.nextCursor || '',
        days: monthly ? calendar(month, this.exams) : [],
        rows: monthly ? onDay(this.exams, day) : this.exams })
    } catch (error) {
      if (id === this.request) this.setData({ error: feedback(error) })
    } finally {
      if (id === this.request) this.setData({ loading: false })
    }
  },
  view(e: WechatMiniprogram.TouchEvent) {
    this.setData({ monthly: e.currentTarget.dataset.mode === 'month' })
    void this.load()
  },
  filterBy(e: WechatMiniprogram.TouchEvent) {
    this.setData({ filter: e.currentTarget.dataset.value })
    void this.load()
  },
  move(e: WechatMiniprogram.TouchEvent) {
    const delta = Number(e.currentTarget.dataset.delta)
    const day = delta ? shiftMonth(this.data.month, delta) + '-01' : today()
    this.setData({ day, month: day.slice(0, 7) })
    void this.load()
  },
  select(e: WechatMiniprogram.TouchEvent) {
    const day = e.currentTarget.dataset.day
    this.setData({ day, rows: onDay(this.exams, day) })
  },
  allCourses() {
    this.setData({ courseId: '', courseName: '' })
    void this.load()
  },
})
