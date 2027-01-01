import { change, feedback } from '../../api/academic'
import { ApiError } from '../../api/http'
import { describe, letters, names } from '../../api/paper'
import { Grade, Result } from '../../api/practice'
import { session } from '../../api/session'

type Row = Result['items'][number]
function state({ item, grade }: Row) {
  if (grade.score === null) return '待自评'
  if (grade.status === 'UNANSWERED') return '未答'
  return grade.score === item.maxScore ? '满分' : '未满分'
}

function detail(row: Row) {
  const { item, grade, referenceAnswer, explanation } = row
  return { wrongItemId: row.wrongItemId, position: item.position, label: names[item.type], stem: item.stem, options: item.options,
    grade, max: item.maxScore, state: state(row), explanation,
    editable: grade.status === 'PENDING_SELF' || grade.status === 'SELF',
    answer: describe(item.answer, item.options, '未答'),
    reference: describe(referenceAnswer, item.options, '暂无参考答案，可自行核对并自评') }
}

const empty = {
  matches: [] as Result['matchingTodos'], deferred: false,
  busy: false, error: '', notice: '', title: '', courseId: '', score: '', rate: '', pending: 0, missed: 0,
  wrong: 0, index: 0, input: '', expanded: false, row: null as ReturnType<typeof detail> | null,
  cards: [] as { id: string, label: string, wrong: boolean }[],
}

Page({
  data: { ...empty, letters },
  id: '', owner: '', generation: 0, rows: [] as Row[],
  off() {},
  onLoad(query: Record<string, string | undefined>) {
    this.id = query.id || ''
    let ready: Promise<void> | undefined
    this.off = session.subscribe(({ user, busy }) => {
      if (user && user.id === this.owner) return
      this.generation++
      this.owner = user?.id || ''
      this.rows = []
      this.setData(empty)
      if (user) ready = this.refresh()
      else this.setData({ error: busy ? '正在验证账号…' : '请登录原账号后查看结果' })
    })
    return ready
  },
  returning: false,
  onHide() { this.returning = this.rows.length > 0 },
  onShow(): Promise<void> | undefined {
    if (!this.returning) return
    this.returning = false
    const { row, input } = this.data
    // Returning from the book can invalidate a link. Keep in-progress self-grading intact.
    if (row?.editable && input !== String(row.grade.score ?? '')) return
    return this.refresh()
  },
  onUnload() { this.off(); this.generation++; this.rows = [] },
  async refresh() {
    if (!this.owner || this.data.busy) return
    if (!/^[1-9]\d{0,18}$/.test(this.id)) return this.setData({ error: '练习编号无效' })
    const generation = ++this.generation
    this.setData({ busy: true, error: '', notice: '' })
    try {
      await this.read(generation)
    } catch (error) {
      if (generation === this.generation) this.setData({
        error: error instanceof ApiError && error.code === 'NOT_SUBMITTED' ? '本次练习还没有交卷' : feedback(error),
      })
    } finally {
      if (generation === this.generation) this.setData({ busy: false })
    }
  },
  async read(generation: number) {
    const result = await session.request<Result>('/practices/' + this.id + '/result')
    if (generation !== this.generation) return
    if (result.submission.practiceId !== this.id || !result.items.length) throw new ApiError('service')
    this.rows = result.items
    const { gradedItems, fullScoreItems, gradedScore, gradedMaxScore, correctRate } = result
    this.setData({
      matches: result.matchingTodos || [], title: result.practice.paperTitle, courseId: result.practice.courseId,
      score: gradedItems ? '已判 ' + gradedScore + ' / ' + gradedMaxScore + ' 分' : '暂无已判得分',
      rate: correctRate === null ? '暂无正确率' : '正确率 ' + Math.round(correctRate * 10000) / 100 +
        '% · 满分 ' + fullScoreItems + ' / ' + gradedItems + ' 题',
      pending: result.pendingSelfCount, missed: result.unansweredCount, wrong: result.wrongItems,
      cards: result.items.map(r => ({ id: r.item.id, label: state(r),
        wrong: r.grade.score !== null && r.grade.score < r.item.maxScore })),
    })
    this.showRow(this.data.index)
  },
  later() { this.setData({ deferred: true }) },
  async complete(e: WechatMiniprogram.TouchEvent) {
    const match = this.data.matches.find(t => t.id === e.currentTarget.dataset.id)
    if (!match || this.data.busy) return
    const generation = ++this.generation
    this.setData({ busy: true, error: '' })
    try {
      await change('/todos/' + match.id, 'PUT', { completed: true }, match.revision)
      if (generation === this.generation) {
        this.setData({ matches: this.data.matches.filter(t => t.id !== match.id) })
        wx.showToast({ title: '待办已完成' })
      }
    } catch (error) {
      if (generation === this.generation) this.setData({ error: '请刷新核对待办。' + feedback(error) })
    } finally {
      if (generation === this.generation) this.setData({ busy: false })
    }
  },
  // Only send a single full question over the setData bridge.
  showRow(index: number) {
    const row = detail(this.rows[index])
    this.setData({ row, index, expanded: false, input: row.grade.score === null ? '' : String(row.grade.score) })
  },
  select(e: WechatMiniprogram.TouchEvent) {
    if (this.data.busy) return
    const { group, index } = e.currentTarget.dataset
    let next = Number(index)
    if (group) {
      const { cards, index: current } = this.data
      for (let n = 1; n <= cards.length; n++) {
        const i = (current + n) % cards.length
        if (group === 'wrong' ? cards[i].wrong : this.rows[i].grade.status === 'PENDING_SELF') {
          next = i
          break
        }
      }
    }
    if (!this.rows[next]) return
    this.setData({ notice: '' })
    this.showRow(next)
  },
  explain() { this.setData({ expanded: !this.data.expanded }) },
  input(e: WechatMiniprogram.Input) {
    if (!this.data.busy) this.setData({ input: e.detail.value, notice: '' })
  },
  async save() {
    const { row, input, busy } = this.data
    if (busy || !row?.editable) return
    if (!/^\d{1,5}(\.\d{1,2})?$/.test(input) || Number(input) > row.max) {
      this.setData({ notice: '请输入 0 至 ' + row.max + ' 分，最多两位小数' })
      return
    }
    const generation = ++this.generation
    this.setData({ busy: true, error: '', notice: '' })
    let saved = false
    try {
      await change<Grade>('/grades/' + row.grade.id, 'PUT', { score: Number(input) }, row.grade.revision)
      if (generation !== this.generation) return
      saved = true
      await this.read(generation)
      if (generation === this.generation) this.setData({ notice: '自评已保存' })
    } catch (error) {
      if (generation !== this.generation) return
      if (error instanceof ApiError && error.status === 412) {
        try {
          await this.read(generation)
          if (generation === this.generation) this.setData({ notice: '自评已在别处更新，已显示最新分数，请核对。' })
          return
        } catch { /* Keep the old version until a successful refresh. */ }
      }
      if (generation === this.generation) this.setData({
        error: saved ? '自评已保存，请刷新结果' : '未能确认自评，请刷新核对。' + feedback(error),
      })
    } finally {
      if (generation === this.generation) this.setData({ busy: false })
    }
  },
})
