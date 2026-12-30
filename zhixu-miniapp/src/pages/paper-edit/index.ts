import { session } from '../../api/session'
import { change, confirmRemoval, Creation } from '../../api/academic'
import { Course } from '../../api/contracts'
import { Detail, Form, Paper, form, isChoice, judgments, letters, move, names, option,
  pack, paperError, preview, previewPages, question, toggle, types, unpack, validate } from '../../api/paper'

type Tap = WechatMiniprogram.TouchEvent

Page({
  data: {
    title: '', instructions: '', course: '', ready: false, busy: false, error: '', published: false,
    typeNames: types.map(k => names[k]), judgments, letters, q: null as Form | null, index: 0,
    labels: [] as string[], reviewing: false, part: 0, parts: 1, rows: [] as ReturnType<typeof preview>[], total: '',
  },
  id: '', courseId: '', revision: 0, dirty: false, editing: false,
  creation: new Creation(), items: [] as Form[],
  pages: [] as ReturnType<typeof previewPages>,
  turn(e: WechatMiniprogram.TouchEvent) {
    const part = this.data.part + Number(e.currentTarget.dataset.step)
    if (this.pages[part]) {
      this.setData({ part, rows: this.pages[part] })
      wx.pageScrollTo({ scrollTop: 0, duration: 0 })
    }
  },
  onLoad(query: Record<string, string | undefined>): Promise<void> {
    this.id = query.id || ''
    this.editing = !!this.id
    this.courseId = query.courseId || ''
    this.creation = new Creation()
    return this.load()
  },
  async load() {
    if (this.data.busy) return
    this.setData({ busy: true, error: '' })
    try {
      const path = '/papers/' + encodeURIComponent(this.id)
      const paper = this.id ? await session.request<Paper>(path) : null
      this.courseId = paper?.courseId || this.courseId
      const course = await session.request<Course>('/courses/' + encodeURIComponent(this.courseId))
      const version = paper?.draftVersionId || paper?.currentVersionId
      const detail = version ? await session.request<Detail>(path + '/versions/' + version) : null
      this.revision = paper?.revision || 0
      this.items = detail?.questions.map(q => form(q.type, q)) || []
      this.setData({ ready: true, course: course.name, published: !!paper?.currentVersionId,
        title: detail?.version.title || paper?.title || '', instructions: detail?.instructions || '' })
      this.focus(0)
    } catch (error) { this.setData({ error: paperError(error) }) }
    finally { this.setData({ busy: false }) }
  },
  mark() {
    if (!this.dirty) wx.enableAlertBeforeUnload({ message: '尚未保存，确定放弃本次修改？' })
    this.dirty = true
  },
  focus(index: number) {
    this.setData({ index, q: this.items[index] || null, reviewing: false, rows: [], error: '',
      labels: this.items.map((q, i) => (i + 1) + ' · ' + names[q.type]) })
  },
  select(e: Tap) {
    if (!this.data.busy) this.focus(Number(e.currentTarget.dataset.index))
  },
  update(q: Form) {
    if (this.data.busy) return
    this.mark()
    this.items[this.data.index] = q
    this.setData({ q, error: '' })
  },
  input(e: WechatMiniprogram.Input) {
    if (this.data.busy) return
    const { field, index } = e.currentTarget.dataset
    const value = e.detail.value
    if (field === 'title' || field === 'instructions') {
      this.mark()
      this.setData({ [field]: value, error: '' })
    } else if (this.data.q) {
      const q = this.data.q
      if (field === 'body') this.update({ ...q, options: q.options.map((o, i) =>
        i === Number(index) ? { ...o, body: value } : o) })
      else this.update({ ...q, [field]: value })
    }
  },
  async chooseType(e: WechatMiniprogram.PickerChange) {
    if (this.data.busy) return
    const type = types[Number(e.detail.value)]
    const { q, index } = this.data
    if (q && e.currentTarget.dataset.edit) {
      if (type === q.type) return
      const share = isChoice(q.type) && isChoice(type)
      if ((pack(q.type, q) || (!share && q.options.some(o => o.body)))
          && !await confirmRemoval('更改题型', '保留题干、分值和解析。清空原答案及不适用的选项。')) return
      const next = form(type)
      this.update({ ...next, stem: q.stem, score: q.score, explanation: q.explanation, source: q.source,
        options: share ? unpack(null, q.options).options : next.options })
      this.focus(index)
    } else if (this.items.length < 500) {
      this.mark()
      this.items.push(form(type))
      this.focus(this.items.length - 1)
    }
  },
  shift(e: Tap) {
    if (this.data.busy) return
    const { index } = this.data
    const target = index + Number(e.currentTarget.dataset.step)
    if (target < 0 || target >= this.items.length) return
    this.mark()
    this.items = move(this.items, index, target)
    this.focus(target)
  },
  async remove() {
    if (this.data.busy || !await confirmRemoval('删除本题', '保存草稿后生效，已发布版本保留。')) return
    this.mark()
    this.items.splice(this.data.index, 1)
    this.focus(Math.max(0, Math.min(this.data.index, this.items.length - 1)))
  },
  choice(e: Tap) {
    const q = this.data.q!
    const { action, index } = e.currentTarget.dataset
    const i = Number(index)
    let options = q.options
    if (action === 'add' && options.length < 30) options = [...options, option(options)]
    else if (action === 'remove' && options.length > 2) options = options.filter((_, n) => n !== i)
    else if (action === 'answer') options = toggle(q.type, options, options[i].key)
    else if (action === 'up' || action === 'down') options = move(options, i, i + (action === 'up' ? -1 : 1))
    this.update({ ...q, options })
  },
  judge(e: WechatMiniprogram.PickerChange) { this.update({ ...this.data.q!, judgment: Number(e.detail.value) }) },
  exact() { this.update({ ...this.data.q!, exact: !this.data.q!.exact }) },
  clear() { this.update({ ...this.data.q!, ...unpack(null, this.data.q!.options), exact: false }) },
  check() {
    if (!this.data.title.trim()) return '请填写试卷标题'
    if (!this.items.length) return '请至少添加一道题'
    for (const [i, q] of this.items.entries()) {
      const error = validate(q)
      if (error) {
        this.focus(i)
        return '第 ' + (i + 1) + ' 题，' + error
      }
    }
    return ''
  },
  preview() {
    if (this.data.busy) return
    if (this.data.reviewing) return this.focus(this.data.index)
    const error = this.check()
    if (error) return this.setData({ error })
    const total = this.items.reduce((sum, q) => sum + Math.round(Number(q.score) * 100), 0) / 100
    this.pages = previewPages(this.items.map(question))
    this.setData({ reviewing: true, total: String(total), error: '', part: 0, parts: this.pages.length, rows: this.pages[0] })
    wx.pageScrollTo({ scrollTop: 0, duration: 0 })
  },
  async save() {
    if (this.data.busy || !this.data.ready) return
    const error = this.check()
    if (error) return this.setData({ error })
    this.setData({ busy: true, error: '' })
    try {
      const title = this.data.title.trim()
      if (!this.id) {
        const paper = await this.creation.submit<Paper>('/papers', { courseId: this.courseId, title })
        this.id = paper.id
        // A replay may return a paper that has since been changed by another editor.
        this.revision = 1
      }
      await change<Detail>('/papers/' + this.id + '/draft', 'PUT', {
        title, instructions: this.data.instructions.trim() || null, questions: this.items.map(question),
      }, this.revision)
      this.revision++
      wx.disableAlertBeforeUnload()
      this.dirty = false
      if (this.editing && getCurrentPages().length > 1) wx.navigateBack()
      else wx.redirectTo({ url: '/pages/paper/index?id=' + this.id })
    } catch (error) { this.setData({ error: paperError(error) }) }
    finally { this.setData({ busy: false }) }
  },
})
