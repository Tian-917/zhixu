import { CourseSummary, task } from '../../api/overview'
import { ApiError } from '../../api/http'
import { card } from '../../api/exam'
import { statuses } from '../../api/paper'
import { session } from '../../api/session'
import { change, confirmRemoval, Creation, feedback, list, weekdays } from '../../api/academic'
import { Course, Removal, Schedule, Semester } from '../../api/contracts'

const patterns = ['ALL', 'ODD', 'EVEN'] as const
const blank = { name: '', teacher: '', location: '', color: '#176955' }
const empty = { weekday: 1, startSlot: '1', endSlot: '1', startWeek: '1', endWeek: '1', pattern: 0, room: '' }

Page({
  data: {
    summary: null as CourseSummary | null, statuses, exams: [] as ReturnType<typeof card>[],
    tasks: [] as ReturnType<typeof task>[], busy: false, error: '', term: null as Semester | null, course: null as Course | null,
    rows: [] as Schedule[], editing: false, form: blank, slotForm: empty,
    opened: false, selected: null as Schedule | null, weekdays,
    labels: ['每周', '单周', '双周'], colors: ['#176955', '#4363A3', '#9B5D29', '#834E89', '#A64156'],
  },
  id: '', examId: '',
  semesterId: '',
  creation: new Creation(),
  onLoad(query: Record<string, string | undefined>): Promise<void> {
    this.examId = query.examId || ''
    this.id = query.id || ''
    this.semesterId = query.semesterId || ''
    this.creation = new Creation()
    return this.refresh()
  },
  onShow(): Promise<void> | undefined {
    if (!this.data.busy && (!this.data.term || (!this.data.editing && !this.data.opened))) return this.refresh()
  },
  async run(action: () => Promise<void>) {
    if (this.data.busy) return
    this.setData({ busy: true, error: '' })
    try { await action() }
    catch (error) { this.setData({ error: feedback(error) }) }
    finally { this.setData({ busy: false }) }
  },
  refresh(): Promise<void> { return this.run(() => this.load()) },
  async load() {
    const source = this.examId ? '?examId=' + encodeURIComponent(this.examId) : ''
    const path = '/courses/' + encodeURIComponent(this.id) + '/summary'
    let summary: CourseSummary | null = null
    if (this.id) {
      try { summary = await session.request<CourseSummary>(path + source) }
      catch (error) {
        // The source exam may have moved or been deleted while its editor was open.
        if (!source || !(error instanceof ApiError) || error.status !== 404) throw error
        this.examId = ''
        summary = await session.request<CourseSummary>(path)
      }
    }
    const course = summary?.course || null
    const semesterId = course?.semesterId || this.semesterId
    const term = semesterId ? await session.request<Semester>('/semesters/' + encodeURIComponent(semesterId))
      : (await list<Semester>('/semesters')).find(t => t.isCurrent) || null
    const rows = summary?.schedules || []
    this.setData({ summary, tasks: summary?.todos.map(task) || [], exams: summary?.exams.map(card) || [] })
    this.setData({ course, term, rows, editing: !course, opened: false, selected: null,
      form: course ? { name: course.name, teacher: course.teacher || '', location: course.location || '',
        color: course.color || '' } : { ...blank } })
  },
  edit() { this.setData({ editing: true, opened: false, error: '' }) },
  input(e: WechatMiniprogram.Input) {
    this.setData({ [e.currentTarget.dataset.field]: e.detail.value })
  },
  color(e: WechatMiniprogram.TouchEvent) { this.setData({ 'form.color': e.currentTarget.dataset.color }) },
  save() {
    const { term, course, form } = this.data
    if (!term || !form.name.trim()) return this.setData({ error: '请填写课程名称' })
    void this.run(async () => {
      const body = { name: form.name.trim(), teacher: form.teacher.trim() || null,
        location: form.location.trim() || null, color: form.color || null }
      if (course) await change('/courses/' + course.id, 'PUT', body, course.revision)
      else {
        const result = await this.creation.submit<Course>('/courses', { ...body, semesterId: term.id })
        this.id = result.id
        this.setData({ editing: false, course: result })
      }
      await this.load()
      wx.showToast({ title: '课程已保存' })
    })
  },
  archive() {
    const course = this.data.course!
    void this.run(async () => {
      await change('/courses/' + course.id, 'PUT', { archived: !course.archivedAt }, course.revision)
      await this.load()
    })
  },
  remove() {
    const course = this.data.course!
    void this.run(async () => {
      if (!await confirmRemoval('删除课程？', '无关联数据时永久删除。有排课、试卷等关联时只归档，可恢复。')) return
      const result = await change<Removal>('/courses/' + course.id, 'DELETE', undefined, course.revision)
      if (result.archived) {
        await this.load()
        wx.showToast({ title: '已归档，历史保留', icon: 'none' })
      } else wx.navigateBack()
    })
  },
  open(e: WechatMiniprogram.TouchEvent) {
    const selected = this.data.rows.find(s => s.id === e.currentTarget.dataset.id) || null
    this.creation = new Creation()
    this.setData({ opened: true, selected, error: '', slotForm: selected ? {
      weekday: selected.weekday, pattern: patterns.indexOf(selected.weekPattern), room: selected.location || '',
      startSlot: String(selected.startSlot), endSlot: String(selected.endSlot),
      startWeek: String(selected.startWeek), endWeek: String(selected.endWeek),
    } : { ...empty, endWeek: String(this.data.term!.totalWeeks) } })
  },
  pick(e: WechatMiniprogram.PickerChange) {
    const field = e.currentTarget.dataset.field
    this.setData({ ['slotForm.' + field]: Number(e.detail.value) + (field === 'weekday' ? 1 : 0) })
  },
  saveSlot() {
    const { term, course, selected, slotForm: f } = this.data
    const startSlot = Number(f.startSlot), endSlot = Number(f.endSlot)
    const startWeek = Number(f.startWeek), endWeek = Number(f.endWeek)
    const weekPattern = patterns[f.pattern]
    if (!term || !course) return
    if (!(startSlot >= 1 && startSlot <= endSlot && endSlot <= term.slots.length)) {
      return this.setData({ error: '请按顺序填写第 1 至 ' + term.slots.length + ' 节' })
    }
    if (!(startWeek >= 1 && startWeek <= endWeek && endWeek <= term.totalWeeks)
        || (startWeek === endWeek && f.pattern && f.pattern !== (startWeek % 2 ? 1 : 2))) {
      return this.setData({ error: '周次须在学期内，且至少有一周符合所选单双周' })
    }
    const body = { weekday: f.weekday, startSlot, endSlot, startWeek, endWeek, weekPattern, location: f.room.trim() || null }
    void this.run(async () => {
      if (selected) await change('/schedules/' + selected.id, 'PUT', body, selected.revision)
      else await this.creation.submit('/courses/' + course.id + '/schedules', body)
      this.setData({ opened: false })
      await this.load()
    })
  },
  removeSlot() {
    const selected = this.data.selected!
    void this.run(async () => {
      if (!await confirmRemoval('移除此时段？', '仅移除这一条排课，课程和其他时段会保留。')) return
      await change('/schedules/' + selected.id, 'DELETE', undefined, selected.revision)
      await this.load()
    })
  },
})
