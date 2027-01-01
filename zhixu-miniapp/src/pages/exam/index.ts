import { change, confirmRemoval, Creation, feedback, list, today } from '../../api/academic'
import { Course, Exam, ExamInput } from '../../api/contracts'
import { Card, card } from '../../api/exam'
import { ApiError } from '../../api/http'
import { session } from '../../api/session'
import { deadline, localMinute, paperChoices } from '../../api/todo'

function instant(date: string, time: string, original?: string) {
  return original && localMinute(original) === date + ' ' + time ? original : deadline(date, time)
}

Page({
  data: {
    papers: [] as { title: string, paperId: string | null }[], paper: 0,
    exam: null as Card | null, busy: false, ready: false, editing: false, error: '',
    conflicts: [] as string[], names: [] as string[], course: -1, title: '', location: '', seat: '', note: '',
    startDay: '', endDay: '', startTime: '09:00', endTime: '11:00',
  },
  id: '',
  courseId: '',
  date: '',
  courses: [] as Course[],
  creation: new Creation(),
  onLoad(query: Record<string, string | undefined>) {
    this.id = query.id || ''
    this.courseId = query.courseId || ''
    this.date = query.date || today()
    this.creation = new Creation()
    void this.load()
  },
  onShow() {
    if (this.data.ready && (!this.data.editing || !this.courses.length)) void this.load()
  },
  async load() {
    if (this.data.busy) return
    this.setData({ busy: true, ready: false, error: '', conflicts: [] })
    try {
      const exam = this.id ? await session.request<Exam>('/exams/' + encodeURIComponent(this.id)) : null
      const courses = await list<Course>('/courses')
      if (exam?.courseId && !courses.some(c => c.id === exam.courseId)) {
        courses.push(await session.request<Course>('/courses/' + exam.courseId))
      }
      this.courses = courses
      const course = courses.findIndex(c => c.id === (exam?.courseId || this.courseId))
      await this.choices(course, exam?.reviewPaperId)
      const start = exam ? localMinute(exam.startsAt) : this.date + ' 09:00'
      const end = exam ? localMinute(exam.endsAt) : this.date + ' 11:00'
      this.setData({ ready: true, editing: !exam, exam: exam && card(exam), course,
        names: courses.map(c => c.name + (c.teacher ? ' · ' + c.teacher : '') + ' #' + c.id),
        title: exam?.title || '', location: exam?.location || '', seat: exam?.seat || '', note: exam?.note || '',
        startDay: start.slice(0, 10), endDay: end.slice(0, 10), startTime: start.slice(11), endTime: end.slice(11) })
    } catch (error) { this.setData({ error: feedback(error) }) }
    finally { this.setData({ busy: false }) }
  },
  edit() { this.setData({ editing: true, error: '', conflicts: [] }) },
  async choices(course: number, selected?: string | null) {
    const rows = await paperChoices(this.courses[course]?.id || '', list)
    const papers: typeof this.data.papers = [{ title: '不绑定复习卷', paperId: null },
      ...rows.map(r => ({ title: r.title + ' #' + r.paperId, paperId: r.paperId }))]
    if (selected && !rows.some(r => r.paperId === selected)) {
      papers.push({ title: '原卷不可练，可重新选择', paperId: selected })
    }
    this.setData({ papers, paper: selected ? papers.findIndex(r => r.paperId === selected) : 0 })
  },
  async input(e: WechatMiniprogram.Input | WechatMiniprogram.PickerChange) {
    const field = e.currentTarget.dataset.field
    const value = String(e.detail.value)
    if (field === 'course' && (this.data.busy || this.data.course === Number(value) && this.data.papers.length)) return
    if (field === 'startDay' && this.data.startDay === this.data.endDay) this.setData({ endDay: value })
    this.setData({ [field]: field === 'course' || field === 'paper' ? Number(value) : value, conflicts: [], error: '' })
    if (field === 'course') {
      this.setData({ busy: true, paper: 0, papers: [] })
      try { await this.choices(Number(value)) }
      catch (error) { this.setData({ error: feedback(error) + '，请重新选择课程' }) }
      finally { this.setData({ busy: false }) }
    }
  },
  save() { return this.submit(false) },
  confirmOverlap() {
    if (this.data.conflicts.length) return this.submit(true)
  },
  async submit(acceptOverlap: boolean) {
    const d = this.data
    if (d.busy || !d.ready) return
    const exam = d.exam
    const course = this.courses[d.course]
    const restoring = !d.editing && exam?.status === 'CANCELLED'
    if (course && !d.papers.length && !restoring) return this.setData({ error: '请重新选择课程加载复习卷' })
    if (!course && !restoring) return this.setData({ error: '请选择课程' })
    if (!d.title.trim()) return this.setData({ error: '请填写考试名称' })
    this.setData({ busy: true, error: '' })
    try {
      const input: ExamInput = { title: d.title.trim(), courseId: course?.id,
        reviewPaperId: d.papers[d.paper]?.paperId || null,
        startsAt: instant(d.startDay, d.startTime, exam?.startsAt), endsAt: instant(d.endDay, d.endTime, exam?.endsAt),
        location: d.location.trim() || null, seat: d.seat.trim() || null, note: d.note.trim() || null }
      if (Date.parse(input.endsAt) <= Date.parse(input.startsAt)
        && !(exam && exam.startsAt === input.startsAt && exam.endsAt === input.endsAt)) {
        return this.setData({ error: '结束时间必须晚于开始时间' })
      }
      const body = restoring ? { cancelled: false, acceptOverlap } : { ...input, acceptOverlap }
      const saved = exam ? await change<Exam>('/exams/' + exam.id, 'PUT', body, exam.revision)
        : await this.creation.submit<Exam>('/exams', body)
      this.id = saved.id
      this.setData({ editing: false, exam: card(saved), conflicts: [] })
    } catch (error) {
      if (error instanceof ApiError && error.code === 'EXAM_OVERLAP') {
        this.setData({ conflicts: error.details, error: '时间冲突，请核对下列考试或修改时间' })
      } else this.setData({ error: feedback(error) })
    } finally { this.setData({ busy: false }) }
  },
  async remove(e: WechatMiniprogram.TouchEvent) {
    const { exam, busy } = this.data
    if (busy || !exam) return
    const cancel = e.currentTarget.dataset.action === 'cancel'
    this.setData({ busy: true, error: '', conflicts: [] })
    try {
      if (!await confirmRemoval(cancel ? '取消考试' : '删除考试',
        cancel ? '保留记录，移出倒计时并解除时间冲突。' : '仅删除本场考试，保留课程及复习卷。')) return
      const path = '/exams/' + exam.id
      if (cancel) {
        const saved = await change<Exam>(path, 'PUT', { cancelled: true }, exam.revision)
        this.setData({ exam: card(saved) })
      } else {
        await change(path, 'DELETE', undefined, exam.revision)
        this.setData({ ready: false })
        wx.navigateBack()
      }
    } catch (error) { this.setData({ error: feedback(error) }) }
    finally { this.setData({ busy: false }) }
  },
})
