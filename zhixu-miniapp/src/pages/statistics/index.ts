import { feedback, list, offset, today } from '../../api/academic'
import { Course } from '../../api/contracts'
import { progress, Statistics } from '../../api/overview'
import { Paper } from '../../api/paper'
import { session } from '../../api/session'
import { deadline } from '../../api/todo'

const empty = {
  busy: false, error: '', courseId: '', paperId: '', course: 0, paper: 0, period: 0,
  courseNames: ['全部课程'], paperNames: ['全部试卷'], stats: null as Statistics | null,
  rate: '', rows: [] as ReturnType<typeof progress>[],
}

Page({
  data: { ...empty, periods: ['全部时间', '今天', '近 7 天', '近 30 天'] },
  owner: '', generation: 0, timer: 0, courses: [] as Course[], papers: [] as Paper[], off() {},
  onLoad(query: Record<string, string | undefined>) {
    this.setData({ courseId: query.courseId || '', paperId: query.paperId || '' })
  },
  onShow() {
    let ready: Promise<void> | undefined
    this.off = session.subscribe(({ user }) => {
      clearTimeout(this.timer)
      this.generation++
      if (this.owner && this.owner !== user?.id) {
        this.courses = []
        this.papers = []
        this.setData(empty)
      }
      this.owner = user?.id || ''
      if (user) ready = this.reload()
      else this.setData({ error: '请登录后查看统计' })
    })
    return ready
  },
  onHide() { this.off(); this.generation++; clearTimeout(this.timer) },
  onUnload() { this.onHide() },
  available(): Paper[] { return this.papers.filter((p: Paper) => !this.data.courseId || p.courseId === this.data.courseId) },
  pick(e: WechatMiniprogram.PickerChange) {
    const index = Number(e.detail.value)
    switch (e.currentTarget.dataset.field) {
      case 'course': this.setData({ courseId: this.courses[index - 1]?.id || '', paperId: '' }); break
      case 'paper': this.setData({ paperId: this.available()[index - 1]?.id || '' }); break
      case 'period': this.setData({ period: index })
    }
    return this.load(false)
  },
  reload(): Promise<void> { return this.load(true) },
  async load(reload: boolean) {
    if (!this.owner) return
    const version = ++this.generation
    clearTimeout(this.timer)
    this.setData({ busy: true, error: '', stats: null, rows: [] })
    try {
      if (reload) {
        const [courses, papers] = await Promise.all([list<Course>('/courses?status=ALL'), list<Paper>('/papers')])
        if (version !== this.generation) return
        this.courses = courses
        this.papers = papers
      }
      const { courseId, paperId, period } = this.data
      const papers = this.available()
      const course = this.courses.findIndex((c: Course) => c.id === courseId) + 1
      const paper = papers.findIndex(p => p.id === paperId) + 1
      this.setData({ course, paper,
        courseNames: ['全部课程', ...this.courses.map((c: Course) => c.name + (c.archivedAt ? '（归档）' : '') + ' #' + c.id)],
        paperNames: ['全部试卷', ...papers.map(p => p.title + ' #' + p.id)] })
      if ((courseId && !course) || (paperId && !paper)) return this.setData({ error: '课程或试卷已失效，请重新选择' })
      const scope = [courseId && 'courseId=' + courseId, paperId && 'paperId=' + paperId].filter(Boolean)
      const day = today()
      const tomorrow = deadline(offset(day, 1), '00:00')
      if (period) scope.push('from=' + deadline(offset(day, 1 - [0, 1, 7, 30][period]), '00:00'), 'to=' + tomorrow)
      const stats = await session.request<Statistics>('/statistics' + (scope.length ? '?' + scope.join('&') : ''))
      if (version !== this.generation) return
      const rate = stats.correctRate === null ? '暂无已判数据' : Math.round(stats.correctRate * 10000) / 100 + '%'
      this.setData({ stats, rate, rows: stats.paperProgress.map(progress) })
      this.timer = setTimeout(() => void this.reload(), Math.max(1000, Date.parse(tomorrow) - Date.now() + 200))
    } catch (error) {
      if (version === this.generation) this.setData({ error: feedback(error) })
    } finally {
      if (version === this.generation) this.setData({ busy: false })
    }
  },
})
