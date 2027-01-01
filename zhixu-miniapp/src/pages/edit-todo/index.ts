import { session } from '../../api/session'
import { change, confirmRemoval, Creation, feedback, list, today } from '../../api/academic'
import { Course, Todo, TodoSeries, TodoTemplate } from '../../api/contracts'
import { WrongItem } from '../../api/wrong'
import { deadline, labels, localMinute, priorities, paperChoices } from '../../api/todo'

interface Target { title: string, paperId: string | null, wrongItemId: string | null, invalid?: boolean }
const none: Target = { title: '不设置复习目标', paperId: null, wrongItemId: null }

function blank() {
  return { title: '', note: '', course: 0, priority: 1, dated: false, date: today(), time: '20:00',
    target: 0, targets: [none], weekly: false, lastDate: '', following: false }
}

Page({
  data: {
    ...blank(), labels, busy: false, ready: false, error: '', names: ['不关联课程'],
    todo: null as Todo | null, series: null as TodoSeries | null,
  },
  id: '', preset: {} as Record<string, string | undefined>,
  courses: [] as Course[],
  creation: new Creation(),
  onLoad(query: Record<string, string | undefined>) {
    this.id = query.id || ''
    this.creation = new Creation()
    this.preset = query
    return this.load()
  },
  async load() {
    if (this.data.busy) return
    this.setData({ busy: true, ready: false, error: '' })
    try {
      const todo = this.id ? await session.request<Todo>('/todos/' + encodeURIComponent(this.id)) : null
      const series = todo?.seriesId ? await session.request<TodoSeries>('/todo-series/' + todo.seriesId) : null
      const courses = await list<Course>('/courses')
      if (todo?.courseId && !courses.some(c => c.id === todo.courseId)) {
        courses.push(await session.request<Course>('/courses/' + todo.courseId))
      }
      this.courses = courses
      const courseId = todo ? todo.courseId : this.preset.courseId
      const course = courses.findIndex(c => c.id === courseId) + 1
      if (courseId && !course) return this.setData({ error: '课程已失效，请返回重新选择' })
      const due = todo?.dueAt ? localMinute(todo.dueAt) : ''
      this.setData({ ...blank(), todo, series, title: todo?.title || '', note: todo?.note || '',
        names: ['不关联课程', ...courses.map(c => c.name + ' #' + c.id + (c.archivedAt ? '（归档）' : ''))],
        course,
        priority: todo ? priorities.indexOf(todo.priority) : 1, dated: !!due, date: due.slice(0, 10) || today(),
        time: due.slice(11) || '20:00', weekly: !!series, lastDate: series?.lastDate || '' })
      await this.targets(todo || this.preset)
      this.setData({ ready: true })
    } catch (error) { this.setData({ error: feedback(error) }) }
    finally { this.setData({ busy: false }) }
  },
  async targets(source: { paperId?: string | null, wrongItemId?: string | null } = {}) {
    const id = this.courses[this.data.course - 1]?.id
    const targets: Target[] = [none]
    if (id) {
      const [papers, wrong] = await Promise.all([paperChoices(id, list),
        list<WrongItem>('/wrong-items?courseId=' + id)])
      for (const row of papers) targets.push({ title: '复习 · ' + row.title + ' #' + row.paperId,
        paperId: row.paperId, wrongItemId: null })
      for (const row of wrong) if (!row.archived && row.courseId === id) targets.push({
        title: '重练 · ' + row.paperTitle.slice(0, 40) + ' v' + row.versionNo + ' · ' + row.stem.slice(0, 50) + ' #' + row.id,
        wrongItemId: row.id, paperId: null })
    }
    let target = targets.findIndex(t => t.paperId === (source.paperId || null) && t.wrongItemId === (source.wrongItemId || null))
    if (target < 0) {
      target = targets.length
      targets.push({ ...none, title: '目标已失效，请解除或重选', invalid: true })
    }
    this.setData({ targets, target })
    if (!this.data.todo && target && !targets[target].invalid && !this.data.title) {
      this.setData({ title: targets[target].title.slice(0, 160) })
    }
  },
  async input(e: WechatMiniprogram.Input | WechatMiniprogram.PickerChange) {
    const key = e.currentTarget.dataset.field
    const value = e.detail.value
    if (key === 'course' && (this.data.busy || this.data.course === Number(value) && !this.data.targets[0].invalid)) return
    this.setData({ [key]: ['course', 'priority', 'target'].includes(key) ? Number(value) : String(value) })
    if (key === 'course') {
      this.setData({ target: 0, targets: [none], busy: true, error: '' })
      try { await this.targets() }
      catch (error) {
        this.setData({ targets: [{ ...none, title: '请重新选择课程加载目标', invalid: true }], error: feedback(error) })
      }
      finally { this.setData({ busy: false }) }
    }
  },
  toggle(e: WechatMiniprogram.SwitchChange) {
    const key = e.currentTarget.dataset.field
    const value = e.detail.value
    this.setData({ [key]: value })
    if (value && (key === 'following' || key === 'weekly')) {
      const original = this.data.todo?.occurrenceAt
      if (!this.data.dated && original) {
        const local = localMinute(original)
        this.setData({ date: local.slice(0, 10), time: local.slice(11) })
      }
      this.setData({ dated: true })
    }
  },
  clearEnd() { this.setData({ lastDate: '' }) },
  seriesPath() {
    return '/todo-series/' + this.data.series!.id + '?fromOccurrenceAt=' + encodeURIComponent(this.data.todo!.occurrenceAt!)
  },
  async save() {
    if (!this.data.ready || this.data.busy) return
    const d = this.data
    if (!d.title.trim()) return this.setData({ error: '请填写待办标题' })
    const group = d.following || (!d.todo && d.weekly)
    if (group && d.lastDate && d.lastDate < d.date) return this.setData({ error: '结束日不能早于首次截止日' })
    const target = d.targets[d.target]
    if (!target || target.invalid) return this.setData({ error: '请解除或重新选择复习目标' })
    const template: TodoTemplate = { title: d.title.trim(), note: d.note.trim() || null,
      priority: priorities[d.priority], courseId: this.courses[d.course - 1]?.id || null,
      paperId: target.paperId, wrongItemId: target.wrongItemId }
    this.setData({ busy: true, error: '' })
    try {
      if (group) {
        const body = { template, firstDate: d.date, localTime: d.time, lastDate: d.lastDate || null }
        if (d.series) await change(this.seriesPath(), 'PUT', body, d.series.revision)
        else await this.creation.submit('/todo-series', body)
      } else {
        const original = d.todo?.dueAt
        const dueAt = !d.dated ? null : original && localMinute(original) === d.date + ' ' + d.time
          ? original : deadline(d.date, d.time)
        const body = { ...template, dueAt }
        if (d.todo) await change('/todos/' + d.todo.id, 'PUT', body, d.todo.revision)
        else await this.creation.submit('/todos', body)
      }
      this.setData({ ready: false })
      wx.navigateBack()
    } catch (error) { this.setData({ error: feedback(error) }) }
    finally { this.setData({ busy: false }) }
  },
  async remove() {
    const { todo, series, following, busy } = this.data
    if (!todo || busy) return
    this.setData({ busy: true, error: '' })
    try {
      const ok = await confirmRemoval(following ? '停止每周重复' : '删除待办',
        following ? '删除本次和后续未完成的任务，保留已完成记录。' : '仅删除这条待办，其他任务不受影响。')
      if (!ok) return
      if (following && series) await change(this.seriesPath(), 'DELETE', undefined, series.revision)
      else await change('/todos/' + todo.id, 'DELETE', undefined, todo.revision)
      this.setData({ ready: false })
      wx.navigateBack()
    } catch (error) { this.setData({ error: feedback(error) }) }
    finally { this.setData({ busy: false }) }
  },
})
