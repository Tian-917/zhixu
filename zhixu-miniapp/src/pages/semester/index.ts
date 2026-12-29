import { session } from '../../api/session'
import { change, confirmRemoval, Creation, feedback, list, offset, today } from '../../api/academic'
import { Removal, Semester, Slot } from '../../api/contracts'

function initialSlots() {
  return ['08:00','08:55','10:00','10:55','14:00','14:55','16:00','16:55','19:00','19:55'].map((startsAt, i) => {
    const minutes = Date.parse('2000-01-01T' + startsAt + ':00Z') + 45 * 60000
    return { slotNo: i + 1, startsAt, endsAt: new Date(minutes).toISOString().slice(11, 16) }
  })
}

function monday() {
  const day = today()
  return offset(day, -((new Date(day + 'T00:00:00Z').getUTCDay() + 6) % 7))
}

Page({
  data: {
    terms: [] as Semester[], editing: null as Semester | null, open: false, busy: false, error: '',
    name: '', firstMonday: '', totalWeeks: '18', slots: [] as Slot[],
  },
  creation: new Creation(),
  onLoad() { void this.refresh() },
  async refresh() {
    this.setData({ busy: true, error: '' })
    try {
      const terms = await list<Semester>('/semesters')
      this.setData({ terms, open: false, editing: null })
      if (!terms.length) this.edit()
    } catch (error) { this.setData({ error: feedback(error) }) }
    finally { this.setData({ busy: false }) }
  },
  edit(e?: WechatMiniprogram.TouchEvent) {
    const term = this.data.terms.find(t => t.id === e?.currentTarget.dataset.id)
    this.creation = new Creation()
    this.setData({ open: true, editing: term || null, error: '', name: term?.name || '',
      firstMonday: term?.firstMonday || monday(), totalWeeks: String(term?.totalWeeks || 18),
      slots: term ? term.slots.map(s => ({ ...s })) : initialSlots() })
    wx.pageScrollTo({ scrollTop: 0 })
  },
  cancel() { this.setData({ open: false, error: '' }) },
  input(e: WechatMiniprogram.Input | WechatMiniprogram.PickerChange) {
    this.setData({ [e.currentTarget.dataset.field]: String(e.detail.value) })
  },
  slot(e: WechatMiniprogram.PickerChange) {
    const { index, field } = e.currentTarget.dataset
    this.setData({ ['slots[' + index + '].' + field]: e.detail.value })
  },
  resize(e: WechatMiniprogram.TouchEvent) {
    const slots = [...this.data.slots]
    if (e.currentTarget.dataset.add) {
      const last = slots[slots.length - 1].endsAt
      const time = (minutes: number) => new Date(Math.min(Date.parse('2000-01-01T' + last + ':00Z') +
        minutes * 60000, Date.parse('2000-01-01T23:59:00Z'))).toISOString().slice(11, 16)
      slots.push({ slotNo: slots.length + 1, startsAt: time(10), endsAt: time(55) })
    } else slots.pop()
    this.setData({ slots })
  },
  async run(action: () => Promise<void>) {
    if (this.data.busy) return
    this.setData({ busy: true, error: '' })
    try { await action(); await this.refresh() }
    catch (error) { this.setData({ error: feedback(error), busy: false }) }
  },
  async select(id: string | null) {
    await change('/me/current-semester', 'PUT', { semesterId: id })
    session.currentSemester(id)
  },
  save() {
    const { editing, firstMonday, slots, totalWeeks } = this.data
    const name = this.data.name.trim()
    const fail = (error: string) => this.setData({ error })
    if (!name) return fail('请填写学期名称')
    if (new Date(firstMonday + 'T00:00:00Z').getUTCDay() !== 1) return fail('第 1 周起始日须为周一')
    if (!/^([1-9]|[12][0-9]|30)$/.test(totalWeeks)) return fail('总周数应为 1 至 30 的整数')
    const bad = slots.find((s, i) => s.startsAt >= s.endsAt || (i > 0 && slots[i - 1].endsAt > s.startsAt))
    if (bad) return fail('第 ' + bad.slotNo + ' 节时间无效，请检查起止时间和上一节结束时间')
    void this.run(async () => {
      const body = { name, firstMonday, totalWeeks: Number(totalWeeks), slots }
      if (editing) await change('/semesters/' + editing.id, 'PUT', body, editing.revision)
      else {
        const created = await this.creation.submit<Semester>('/semesters', body)
        this.setData({ editing: created, open: false })
        if (!this.data.terms.some(t => t.isCurrent)) {
          try { await this.select(created.id) }
          catch (error) {
            await this.refresh()
            this.setData({ error: '学期已创建，当前学期切换未确认。' + feedback(error) })
            return
          }
        }
      }
      wx.showToast({ title: '学期已保存' })
    })
  },
  action(e: WechatMiniprogram.TouchEvent) {
    const { id, action } = e.currentTarget.dataset
    const term = this.data.terms.find(t => t.id === id)!
    void this.run(async () => {
      if (action === 'current') return this.select(term.isCurrent ? null : id)
      const path = '/semesters/' + id
      if (action === 'delete') {
        if (!await confirmRemoval('删除学期？', '空学期将被删除。已有课程时只归档，保留课程、排课和试卷。')) return
        const result = await change<Removal>(path, 'DELETE', undefined, term.revision)
        wx.showToast({ title: result.archived ? '学期已归档' : '已删除' })
      } else await change(path, 'PUT', { archived: !term.archived }, term.revision)
      if (term.isCurrent) session.currentSemester(null)
    })
  },
})
