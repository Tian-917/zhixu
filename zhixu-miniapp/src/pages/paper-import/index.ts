import { session } from '../../api/session'
import { Creation, list } from '../../api/academic'
import { Course } from '../../api/contracts'
import { paperError } from '../../api/paper'
import { Draft, Summary, sample } from '../../api/draft'

Page({
  data: {
    courseId: '', names: [] as string[], selected: -1, drafts: [] as Summary[], title: '', text: '', busy: false, error: '',
  },
  courses: [] as Course[], creation: new Creation(),
  onLoad(query: Record<string, string | undefined>) {
    this.setData({ courseId: query.courseId || '' })
    this.creation = new Creation()
  },
  async onShow() {
    this.setData({ busy: true, error: '' })
    try {
      const [courses, drafts] = await Promise.all([list<Course>('/courses'), list<Summary>('/drafts?status=REVIEW')])
      this.courses = courses
      const selected = courses.findIndex(c => c.id === this.data.courseId)
      this.setData({ drafts, selected, names: courses.map(c => c.name + ' #' + c.id) })
    } catch (error) { this.setData({ error: paperError(error) }) }
    finally { this.setData({ busy: false }) }
  },
  pick(e: WechatMiniprogram.PickerChange) {
    const selected = Number(e.detail.value)
    this.setData({ selected, courseId: this.courses[selected].id })
  },
  input(e: WechatMiniprogram.Input) {
    this.setData({ [e.currentTarget.dataset.field]: e.detail.value, error: '' })
  },
  copy() {
    wx.setClipboardData({ data: sample, fail: () => this.setData({ error: '复制失败，请重试' }) })
  },
  async parse() {
    if (this.data.busy) return
    const title = this.data.title.trim()
    const text = this.data.text
    if (this.data.selected < 0 || !title || !text.trim()) return this.setData({ error: '请选择课程，填写标题并粘贴题目' })
    this.setData({ busy: true, error: '' })
    try {
      const draft = await this.creation.submit<Draft>('/drafts/text', { courseId: this.data.courseId, title, text })
      const { sourceExcerpt, candidates, ...summary } = draft
      this.setData({ title: '', text: '', drafts: [summary, ...this.data.drafts.filter(d => d.id !== draft.id)] })
      wx.navigateTo({ url: '/pages/paper-review/index?id=' + draft.id })
    } catch (error) { this.setData({ error: paperError(error) }) }
    finally { this.setData({ busy: false }) }
  },
})
