import { session } from '../../api/session'
import { list } from '../../api/academic'
import { Course } from '../../api/contracts'
import { Paper, PageResult, paperError, statuses } from '../../api/paper'

const filters = ['', 'DRAFT', 'ACTIVE', 'ARCHIVED']
function card(p: Paper, courses: Course[]) {
  const course = courses.find(c => c.id === p.courseId)
  return { ...p, course: course?.name, color: course?.color, label: statuses[p.status]
    + (p.status === 'ACTIVE' && p.draftVersionId ? ' · 有新草稿' : '') }
}

Page({
  data: {
    signed: false, loading: false, error: '', names: ['全部课程'], course: 0, filter: 0,
    filters: ['全部状态', '草稿', '可练习', '已归档'], rows: [] as ReturnType<typeof card>[],
    targetNames: [] as string[], targets: [] as Course[], next: '',
  },
  off() {}, generation: 0, courses: [] as Course[],
  onShow() {
    this.off = session.subscribe(({ user }) => {
      this.generation++
      this.setData({ signed: !!user, rows: [], next: '', error: '' })
      if (user) void this.load()
      else this.setData({ names: ['全部课程'], targets: [], targetNames: [], course: 0 })
    })
  },
  onHide() { this.off(); this.generation++; this.setData({ rows: [], targets: [], targetNames: [], next: '' }) },
  onUnload() { this.onHide() },
  async load(more = false) {
    const generation = ++this.generation
    this.setData({ loading: true, error: '' })
    try {
      const selected = this.courses[this.data.course - 1]?.id
      const [courses, targets] = more ? [this.courses, this.data.targets] : await Promise.all([
        list<Course>('/courses?status=ALL'), list<Course>('/courses'),
      ])
      if (generation !== this.generation) return
      const course = courses.findIndex(c => c.id === selected) + 1
      const status = filters[this.data.filter]
      const path = '/papers?limit=20' + (course ? '&courseId=' + selected : '') + (status ? '&status=' + status : '')
        + (more ? '&cursor=' + encodeURIComponent(this.data.next) : '')
      const page = await session.request<PageResult<Paper>>(path)
      if (generation !== this.generation) return
      this.courses = courses
      this.setData({ course, targets, targetNames: targets.map(c => c.name + ' #' + c.id),
        names: ['全部课程', ...courses.map(c => c.name + ' #' + c.id)],
        rows: [...(more ? this.data.rows : []), ...page.items.map(p => card(p, courses))], next: page.nextCursor || '' })
    } catch (error) {
      if (generation === this.generation) this.setData({ error: paperError(error) })
    } finally {
      if (generation === this.generation) this.setData({ loading: false })
    }
  },
  pick(e: WechatMiniprogram.PickerChange) {
    this.setData({ [e.currentTarget.dataset.field]: Number(e.detail.value), rows: [], next: '' })
    return this.load()
  },
  create(e: WechatMiniprogram.PickerChange) {
    const course = this.data.targets[Number(e.detail.value)]
    wx.navigateTo({ url: '/pages/paper-edit/index?courseId=' + course.id })
  },
  retry() { return this.load() },
  more() { if (!this.data.loading && this.data.next) return this.load(true) },
})
