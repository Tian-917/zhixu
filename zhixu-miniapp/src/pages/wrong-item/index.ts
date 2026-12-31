import { change, confirmRemoval, Creation, feedback } from '../../api/academic'
import { ApiError } from '../../api/http'
import { describe, letters, names, PageResult, Run } from '../../api/paper'
import { session } from '../../api/session'
import { localTime, WrongAttempt, WrongDetail, WrongItem } from '../../api/wrong'

const empty = {
  entry: null as WrongItem | null, question: null as WrongDetail['question'] | null,
  note: '', dirty: false, reference: '', time: '', next: '', busy: false, error: '', notice: '',
  history: [] as { id: string, practice: string, time: string, answer: string, score: string }[],
}

Page({
  data: { ...empty, letters, names },
  path: '', owner: '', generation: 0, creation: new Creation(), off() {},
  onLoad(query: Record<string, string | undefined>) {
    if (/^[1-9]\d{0,18}$/.test(query.id || '')) this.path = '/wrong-items/' + query.id
  },
  onShow() {
    let ready: Promise<void> | undefined
    this.off = session.subscribe(({ user }) => {
      if (!user || this.owner !== user.id) {
        this.generation++
        this.creation = new Creation()
        this.setData(empty)
      }
      this.owner = user?.id || ''
      if (user) ready = this.refresh()
      else this.setData({ error: '请登录原账号后查看错题' })
    })
    return ready
  },
  onHide() { this.off(); this.generation++; this.setData({ busy: false }) },
  onUnload() { this.onHide() },
  async run(action: (generation: number) => Promise<void>) {
    if (!this.owner || this.data.busy) return
    if (!this.path) return this.setData({ error: '错题编号无效' })
    const generation = ++this.generation
    this.setData({ busy: true, error: '', notice: '' })
    try {
      await action(generation)
    } catch (error) {
      if (generation !== this.generation) return
      if (error instanceof ApiError && error.status === 404) {
        this.setData({ ...empty, error: '该错题已移出或不可用，请返回错题本' })
      } else if (error instanceof ApiError && error.status === 412) {
        try {
          await this.read(generation)
          if (generation === this.generation) this.setData({ notice: '错题已在别处更新，请核对最新内容后再操作。' })
        } catch {
          if (generation === this.generation) this.setData({ error: '错题已更新，请刷新后再操作' })
        }
      } else this.setData({ error: feedback(error) })
    } finally {
      if (generation === this.generation) this.setData({ busy: false })
    }
  },
  refresh() { return this.run(g => this.read(g)) },
  async read(g: number) {
    const { wrongItem: entry, question } = await session.request<WrongDetail>(this.path)
    if (g !== this.generation) return
    const dirty = this.data.dirty && this.data.note !== (entry.note || '')
    this.setData({ entry, question, time: localTime(entry.lastWrongAt), dirty,
      note: dirty ? this.data.note : entry.note || '', history: [], next: '',
      reference: describe(question.referenceAnswer, question.options, '暂无参考答案') })
    await this.attempts(g)
  },
  async attempts(g: number) {
    const { question, history, next } = this.data
    if (!question) return
    const page = await session.request<PageResult<WrongAttempt>>(this.path + '/attempts?limit=5' +
      (next ? '&cursor=' + encodeURIComponent(next) : ''))
    if (g !== this.generation) return
    const rows = page.items.map(a => ({ id: a.practiceItemId, practice: a.practiceId,
      time: localTime(a.submittedAt), answer: describe(a.answer, question.options, '未答'),
      score: a.grade.score === null ? '待自评' : a.grade.score + ' / ' + question.maxScore + ' 分' }))
    this.setData({ history: history.concat(rows), next: page.nextCursor || '' })
  },
  more() { if (this.data.next) return this.run(g => this.attempts(g)) },
  input(e: WechatMiniprogram.Input) {
    if (!this.data.busy) this.setData({ note: e.detail.value, dirty: true, notice: '' })
  },
  update(patch: Partial<Pick<WrongItem, 'note' | 'status'>>, message: string) {
    return this.run(async g => {
      const entry = await change<WrongItem>(this.path, 'PUT', patch, this.data.entry!.revision)
      if (g === this.generation) this.setData({ entry, notice: message,
        ...('note' in patch ? { note: entry.note || '', dirty: false } : {}) })
    })
  },
  save() { return this.update({ note: this.data.note.trim() || null }, '笔记已保存') },
  toggle() {
    const learning = this.data.entry?.status === 'LEARNING'
    return this.update({ status: learning ? 'MASTERED' : 'LEARNING' }, learning ? '已标为掌握' : '已恢复待掌握')
  },
  remove() {
    return this.run(async g => {
      const confirmed = await confirmRemoval('移出错题本？', '清除本条错误次数与笔记，保留原练习、作答和成绩。下次答错将重新计数。')
      if (!confirmed || g !== this.generation) return
      await change(this.path, 'DELETE', undefined, this.data.entry!.revision)
      if (g === this.generation) {
        this.setData(empty)
        wx.navigateBack()
      }
    })
  },
  retry() {
    return this.run(async g => {
      const run = await this.creation.submit<Run>('/practices', { mode: 'WRONG_RETRY', wrongItemId: this.data.entry!.id })
      if (g === this.generation) wx.navigateTo({ url: '/pages/practice-session/index?id=' + run.practice.id })
    })
  },
})
