import { change, confirmRemoval } from '../../api/academic'
import { session } from '../../api/session'
import { questionEditor, retype } from '../../api/question-editor'
import { Form, judgments, letters, names, pack, paperError, preview, previewPages, question, types, validate } from '../../api/paper'
import { Draft, Receipt, Row, excerpt, merge, openRow, serialize, split } from '../../api/draft'

const labels = { READY: '已就绪', REVIEW: '待校对', EXCLUDED: '已排除' }
type Snapshot = { rows: Row[], index: number, title: string }

Page({
  data: {
    title: '', busy: false, error: '', ready: false, index: 0, count: 0, pending: 0, kept: 0, undoable: false,
    q: null as Form | null, excluded: false, needsReview: false, status: '', reason: '', source: '', answer: '', location: '', full: false,
    previewing: false, part: 0, parts: 0, visible: [] as ReturnType<typeof preview>[],
    cuts: [] as string[], typeNames: types.map(k => names[k]), judgments, letters, label: '',
  },
  ...questionEditor,
  pages: [] as ReturnType<typeof previewPages>,
  path: '', revision: 0, dirty: false, rows: [] as Row[], lines: [] as string[], history: [] as Snapshot[],
  onLoad(query: Record<string, string | undefined>): Promise<void> {
    this.path = '/drafts/' + encodeURIComponent(query.id || '')
    this.history = []
    return this.load()
  },
  async load() {
    if (this.data.busy) return
    this.setData({ busy: true, error: '' })
    try {
      const draft = await session.request<Draft>(this.path)
      if (draft.paperId) return this.showPaper(draft.paperId)
      this.revision = draft.revision
      this.lines = (draft.sourceExcerpt || '').split(/\r\n|[\n\r\v\f\u0085\u2028\u2029]/)
      this.rows = draft.candidates.map(c => openRow(c, this.lines))
      this.setData({ title: draft.title, ready: true })
      this.focus(0)
    } catch (error) { this.setData({ error: paperError(error) }) }
    finally { this.setData({ busy: false }) }
  },
  showPaper(id: string) {
    wx.redirectTo({ url: '/pages/paper/index?id=' + id })
  },
  focus(index: number) {
    const row = this.rows[index]
    const range = row?.source
    const answer = row?.answerSource
    const pending = this.rows.filter(r => r.status === 'REVIEW').length
    const kept = this.rows.filter(r => r.status !== 'EXCLUDED').length
    this.setData({ index, count: this.rows.length, pending, kept, q: row?.q || null, full: false, error: '',
      excluded: row?.status === 'EXCLUDED', needsReview: row?.status === 'REVIEW',
      status: row ? labels[row.status] : '', reason: row?.issues.join(' · ') || '',
      location: range ? [range.section, range.originalNumber && '原题 ' + range.originalNumber,
        range.kind === 'PDF' && '第 ' + range.firstPage + '–' + range.lastPage + ' 页',
        range.kind === 'DOCX' && '第 ' + range.firstParagraph + '–' + range.lastParagraph + ' 段',
        '第 ' + range.firstLine + '–' + range.lastLine + ' 行'].filter(Boolean).join(' · ') : '',
      source: range ? excerpt(this.lines, range) : '',
      answer: answer ? '答案第 ' + answer.firstLine + ' 行 · ' + excerpt(this.lines, answer) : '',
      label: row ? names[row.q.type] : '', cuts: row ? this.cuts(row.q) : [], undoable: !!this.history.length })
  },
  cuts(q: Form) {
    return q.stem.split('\n').slice(1).map((s, i) => '从第 ' + (i + 2) + ' 行拆出 · ' + s.slice(0, 18))
  },
  original() {
    this.setData({ full: !this.data.full, source: this.data.full
      ? excerpt(this.lines, this.rows[this.data.index].source) : this.lines.join('\n') })
  },
  preview() {
    if (this.data.busy || this.data.pending || !this.data.kept) return
    if (this.data.previewing) {
      this.pages = []
      this.setData({ previewing: false, visible: [] })
    } else {
      this.pages = previewPages(this.rows.filter(r => r.status === 'READY').map(r => r.q).map(question))
      this.setData({ previewing: true, part: 0, parts: this.pages.length, visible: this.pages[0] })
    }
    wx.pageScrollTo({ scrollTop: 0, duration: 0 })
  },
  turn(e: WechatMiniprogram.TouchEvent) {
    if (this.data.busy) return
    const step = Number(e.currentTarget.dataset.step)
    if (this.data.previewing) {
      const part = this.data.part + step
      if (this.pages[part]) this.setData({ part, visible: this.pages[part] })
      wx.pageScrollTo({ scrollTop: 0, duration: 0 })
      return
    }
    const index = step ? this.data.index + step : this.rows.findIndex(r => r.status === 'REVIEW')
    if (this.rows[index]) this.focus(index)
  },
  mark() {
    if (!this.dirty) wx.enableAlertBeforeUnload({ message: '还有未保存的校对，确定离开？' })
    this.dirty = true
    this.history.push({ rows: this.rows, index: this.data.index, title: this.data.title })
    if (this.history.length > 20) this.history.shift()
    this.setData({ undoable: true })
  },
  undo() {
    if (this.data.busy) return
    const snapshot = this.history.pop()
    if (!snapshot) return
    this.rows = snapshot.rows
    this.setData({ title: snapshot.title })
    this.focus(snapshot.index)
  },
  replace(count: number, ...next: Row[]) {
    this.mark()
    const index = this.data.index
    this.rows = [...this.rows.slice(0, index), ...next, ...this.rows.slice(index + count)]
  },
  update(q: Form) {
    if (this.data.busy) return
    const row = this.rows[this.data.index]
    this.replace(1, { ...row, q, fragment: false, status: 'REVIEW' })
    this.setData({ q, label: names[q.type], cuts: this.cuts(q), status: labels.REVIEW, needsReview: true, error: '',
      pending: this.data.pending + Number(row.status !== 'REVIEW') })
  },
  async chooseType(e: WechatMiniprogram.PickerChange) {
    if (this.data.busy) return
    const next = await retype(this.data.q!, types[Number(e.detail.value)])
    if (next) this.update(next)
  },
  split(e: WechatMiniprogram.PickerChange) {
    if (this.data.busy || this.rows.length >= 500) return
    const index = this.data.index
    const key = 's' + Date.now().toString(36) + '_' + this.rows.length
    this.replace(1, ...split(this.rows[index], Number(e.detail.value) + 1, key))
    this.focus(index)
  },
  async merge() {
    const index = this.data.index
    if (this.data.busy || !this.rows[index + 1] || !await confirmRemoval('合并下一题',
      '下一题的题干和选项会并入本题题干，保留本题分值，清空两题答案。请重新核对。')) return
    const row = merge(this.rows[index], this.rows[index + 1])
    if (row.q.stem.length > 10000 || row.q.explanation.length > 10000)
      return this.setData({ error: '合并后题干或解析超过一万字，请先精简' })
    this.replace(2, row)
    this.focus(index)
  },
  exclude() {
    if (this.data.busy) return
    const row = this.rows[this.data.index]
    this.replace(1, { ...row, status: row.status === 'EXCLUDED' ? 'REVIEW' : 'EXCLUDED' })
    this.focus(this.data.index)
  },
  accept() {
    if (this.data.busy) return
    const row = this.rows[this.data.index]
    const error = validate(row.q)
    if (error) return this.setData({ error })
    this.replace(1, { ...row, fragment: false, status: 'READY', issues: [] })
    this.focus(this.data.index)
  },
  async save(): Promise<void> { return this.submit(false) },
  async confirm(): Promise<void> { return this.submit(true) },
  async submit(confirming: boolean): Promise<void> {
    if (this.data.busy || !this.data.ready) return
    const title = this.data.title.trim()
    if (!title) return this.setData({ error: '请填写试卷标题' })
    if (confirming && (this.data.pending || !this.data.kept))
      return this.setData({ error: '请处理所有待校对题目，并至少保留一题' })
    for (const [i, row] of this.rows.entries()) {
      if (!row.fragment && row.status !== 'EXCLUDED' && validate(row.q)) {
        this.focus(i)
        return this.setData({ error: validate(row.q) })
      }
    }
    this.setData({ busy: true, error: '' })
    try {
      const self = this.rows.filter(r => r.status === 'READY' && !pack(r.q.type, r.q)).length
      if (confirming && !await confirmRemoval('确认导入《' + title + '》',
        '保留 ' + this.data.kept + ' 题，其中 ' + self + ' 题无答案。确认后发布首版并清除草稿原文。')) return
      if (this.dirty) {
        const candidates = this.rows.map((row, i) => serialize(row.status === 'EXCLUDED' && validate(row.q)
          ? { ...row, fragment: true } : row, i))
        const saved = await change<Draft>(this.path, 'PUT', { title, candidates }, this.revision)
        this.revision = saved.revision
        this.dirty = false
        this.history = []
        this.setData({ undoable: false })
        wx.disableAlertBeforeUnload()
      }
      if (confirming) {
        const result = await change<Receipt>(this.path + '/confirm', 'POST', undefined, this.revision)
        this.showPaper(result.paperId)
      } else wx.showToast({ title: '草稿已保存' })
    } catch (error) { this.setData({ error: paperError(error) }) }
    finally { this.setData({ busy: false }) }
  },
  async remove() {
    if (this.data.busy || !await confirmRemoval('删除导入草稿', '将清除原文与全部校对结果，无法恢复。')) return
    this.setData({ busy: true })
    try {
      await change(this.path, 'DELETE', undefined, this.revision)
      wx.disableAlertBeforeUnload()
      wx.navigateBack()
    } catch (error) { this.setData({ error: paperError(error) }) }
    finally { this.setData({ busy: false }) }
  },
})
