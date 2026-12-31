import { feedback, list } from '../../api/academic'
import { Course } from '../../api/contracts'
import { names, PageResult, Paper, types } from '../../api/paper'
import { session } from '../../api/session'
import { localTime, WrongItem, WrongSummary } from '../../api/wrong'

const empty = {
  busy: false, error: '', next: '', courseId: '', paperId: '', type: 0, status: 0, sort: 0,
  courseNames: ['全部课程'], paperNames: ['全部试卷'], course: 0, paper: 0,
  rows: [] as ReturnType<typeof card>[], summary: null as WrongSummary | null,
}
function card(w: WrongItem) {
  return { id: w.id, title: w.courseName + ' · ' + w.paperTitle + ' v' + w.versionNo,
    type: names[w.type], count: w.count, time: localTime(w.lastWrongAt),
    stem: Array.from(w.stem).slice(0, 100).join(''), archived: w.archived }
}

Page({
  data: { ...empty, kinds: ['全部题型', ...types.map(t => names[t])], sorts: ['高频优先', '最近出错'] },
  owner: '', generation: 0, courses: [] as Course[], papers: [] as Paper[], off() {},
  onLoad(query: Record<string, string | undefined>) {
    this.setData({ courseId: query.courseId || '', paperId: query.paperId || '' })
  },
  onShow() {
    let ready: Promise<void> | undefined
    this.off = session.subscribe(({ user }) => {
      this.generation++
      if (this.owner && this.owner !== user?.id) {
        this.courses = []
        this.papers = []
        this.setData(empty)
      }
      this.owner = user?.id || ''
      if (user) ready = this.load(false, true)
      else this.setData({ error: '请登录后查看错题本' })
    })
    return ready
  },
  onHide() { this.off(); this.generation++ },
  onUnload() { this.onHide() },
  async load(more = false, reload = false) {
    if (!this.owner) return
    const generation = ++this.generation
    this.setData({ busy: true, error: '', ...(!more ? { rows: [], next: '', summary: null } : {}) })
    try {
      const { courseId, paperId, status, type, sort, next } = this.data
      if (reload) {
        const [courses, papers] = await Promise.all([list<Course>('/courses?status=ALL'), list<Paper>('/papers')])
        if (generation !== this.generation) return
        this.courses = courses
        this.papers = papers
      }
      const papers = this.available()
      const course = this.courses.findIndex(c => c.id === courseId) + 1
      const paper = papers.findIndex(p => p.id === paperId) + 1
      if ((courseId && !course) || (paperId && !paper)) {
        this.setData({ error: '该课程或试卷不可用，请返回刷题重新进入' })
        return
      }
      this.setData({ course, paper, courseNames: ['全部课程', ...this.courses.map(c => c.name + ' #' + c.id)],
        paperNames: ['全部试卷', ...papers.map(p => p.title + ' #' + p.id)] })
      const scope = [courseId && 'courseId=' + courseId, paperId && 'paperId=' + paperId].filter(Boolean)
      const query = [...scope, 'status=' + (status ? 'MASTERED' : 'LEARNING'), 'sort=' + (sort ? 'RECENT' : 'FREQUENCY')]
      if (type) query.push('type=' + types[type - 1])
      if (more) query.push('cursor=' + encodeURIComponent(next))
      const [page, summary] = await Promise.all([
        session.request<PageResult<WrongItem>>('/wrong-items?' + query.join('&')),
        more ? this.data.summary : session.request<WrongSummary>('/wrong-items/summary' + (scope.length ? '?' + scope.join('&') : '')),
      ])
      if (generation === this.generation) this.setData({ summary,
        rows: [...(more ? this.data.rows : []), ...page.items.map(card)], next: page.nextCursor || '' })
    } catch (error) {
      if (generation === this.generation) this.setData({ error: feedback(error) })
    } finally {
      if (generation === this.generation) this.setData({ busy: false })
    }
  },
  available() { return this.papers.filter(p => !this.data.courseId || p.courseId === this.data.courseId) },
  pick(e: WechatMiniprogram.PickerChange) {
    const value = Number(e.detail.value)
    const field = e.currentTarget.dataset.field
    if (field === 'course') this.setData({ courseId: this.courses[value - 1]?.id || '', paperId: '' })
    else if (field === 'paper') this.setData({ paperId: this.available()[value - 1]?.id || '' })
    else this.setData({ [field]: value })
    return this.load()
  },
  toggle(e: WechatMiniprogram.TouchEvent) {
    this.setData({ status: Number(e.currentTarget.dataset.status) })
    return this.load()
  },
  retry() { return this.load(false, true) },
  more() { if (!this.data.busy && this.data.next) return this.load(true) },
})
