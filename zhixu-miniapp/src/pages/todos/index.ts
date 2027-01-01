import { session } from '../../api/session'
import { change, feedback, list } from '../../api/academic'
import { Course, Todo } from '../../api/contracts'
import { task } from '../../api/overview'
import { labels, localMinute, priorities, views } from '../../api/todo'

function present(row: Todo, courses: Course[]) {
  return { url: task(row).target, courseId: row.courseId, id: row.id, title: row.title, revision: row.revision, done: !!row.completedAt, weekly: !!row.seriesId,
    overdue: row.overdue, due: row.dueAt ? localMinute(row.dueAt) : '无期限',
    course: courses.find(c => c.id === row.courseId)?.name || '',
    level: labels[priorities.indexOf(row.priority)], high: row.priority === 'HIGH',
    target: row.paperId ? '试卷复习' : row.wrongItemId ? '错题重练' : '' }
}

Page({
  data: {
    views, filter: 0, course: 0, names: ['全部课程'], rows: [] as ReturnType<typeof present>[],
    loading: false, saving: '', error: '', next: '',
  },
  courses: [] as Course[],
  version: 0,
  timer: 0,
  visible: true, initialCourse: '',
  onLoad(query: Record<string, string | undefined>) { this.initialCourse = query.courseId || '' },
  onShow() {
    this.visible = true
    void this.load()
    this.timer = setInterval(() => {
      if (!this.data.loading && !this.data.saving && !this.data.error && this.data.rows.length <= 20) void this.load()
    }, 60000)
  },
  onHide() {
    this.visible = false
    clearInterval(this.timer)
    this.version++
    this.setData({ rows: [], next: '', saving: '', names: ['全部课程'] })
  },
  onUnload() { this.onHide() },
  async onPullDownRefresh() {
    try { await this.load() } finally { wx.stopPullDownRefresh() }
  },
  async load(more = false) {
    const version = ++this.version
    this.setData({ loading: true, error: '' })
    try {
      const selected = this.initialCourse || this.courses[this.data.course - 1]?.id
      const courses = more ? this.courses : await list<Course>('/courses?status=ALL')
      if (version !== this.version) return
      const course = courses.findIndex(c => c.id === selected) + 1
      const path = '/todos?view=' + views[this.data.filter].key + (course ? '&courseId=' + selected : '')
        + (more ? '&cursor=' + encodeURIComponent(this.data.next) : '')
      const page = await session.request<{ items: Todo[], nextCursor: string | null }>(path)
      if (version !== this.version) return
      this.initialCourse = ''
      this.courses = courses
      this.setData({ course, names: ['全部课程', ...courses.map(c => c.name + (c.archivedAt ? '（归档）' : ''))],
        rows: [...(more ? this.data.rows : []), ...page.items.map(row => present(row, courses))],
        next: page.nextCursor || '' })
    } catch (error) {
      if (version === this.version) this.setData({ error: feedback(error), rows: [], next: '' })
    } finally {
      if (version === this.version) this.setData({ loading: false })
    }
  },
  retry() { void this.load() },
  more() { if (!this.data.loading && this.data.next) void this.load(true) },
  filterBy(e: WechatMiniprogram.TouchEvent) {
    this.setData({ filter: Number(e.currentTarget.dataset.index), rows: [], next: '' })
    void this.load()
  },
  pick(e: WechatMiniprogram.PickerChange) {
    this.setData({ course: Number(e.detail.value), rows: [], next: '' })
    void this.load()
  },
  async toggle(e: WechatMiniprogram.TouchEvent) {
    const row = this.data.rows.find(t => t.id === e.currentTarget.dataset.id)
    if (!row || this.data.saving || this.data.loading) return
    this.setData({ saving: row.id, error: '' })
    try {
      await change('/todos/' + row.id, 'PUT', { completed: !row.done }, row.revision)
      if (this.visible) await this.load()
    } catch (error) {
      if (this.visible) this.setData({ error: feedback(error) })
    } finally {
      if (this.visible) this.setData({ saving: '' })
    }
  },
})
