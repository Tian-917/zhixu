import { change, confirmRemoval } from '../../api/academic'
import { Answer, Item, Run, judgments, letters, names, pack, paperError, toggle, unpack } from '../../api/paper'
import { session } from '../../api/session'

Page({
  data: {
    title: '', index: 0, count: 0, label: '', item: null as Item | null, letters,
    judgments: ['未作答', ...judgments.slice(1)], form: unpack(null, []),
    busy: false, dirty: false, error: '', message: '',
  },
  path: '', items: [] as Item[],
  onLoad(query: Record<string, string | undefined>): Promise<void> {
    this.path = '/practices/' + encodeURIComponent(query.id || '')
    return this.load()
  },
  async load() {
    if (this.data.busy) return
    this.setData({ busy: true, error: '' })
    try {
      const { practice, items } = await session.request<Run>(this.path)
      this.items = items
      this.setData({ title: practice.paperTitle, count: items.length })
      this.focus(0)
    } catch (error) { this.setData({ error: paperError(error) }) }
    finally { this.setData({ busy: false }) }
  },
  focus(index: number) {
    const item = this.items[index]
    this.setData({ index, item, label: names[item.type], form: unpack(item.answer, item.options),
      dirty: false, error: '', message: item.answer ? '已保存' : '未作答' })
  },
  async step(e: WechatMiniprogram.TouchEvent) {
    if (this.data.busy) return
    const target = this.data.index + Number(e.currentTarget.dataset.step)
    if (!this.items[target]) return
    if (this.data.dirty && !await confirmRemoval('放弃未保存的作答？', '确认后切换题目，本次修改将丢失。')) return
    wx.disableAlertBeforeUnload()
    this.focus(target)
  },
  input(e: WechatMiniprogram.Input | WechatMiniprogram.PickerChange | WechatMiniprogram.TouchEvent) {
    if (this.data.busy) return
    const { form, item } = this.data
    const key = e.currentTarget.dataset.key
    const next = key ? { options: toggle(item!.type, form.options, key) }
      : item?.type === 'TRUE_FALSE' ? { judgment: Number(e.detail.value) } : { text: String(e.detail.value) }
    if (!this.data.dirty) wx.enableAlertBeforeUnload({ message: '离开将丢失未保存的作答' })
    this.setData({ form: { ...form, ...next }, dirty: true, message: '尚未保存', error: '' })
  },
  async save() {
    if (this.data.busy || !this.data.dirty) return
    const { item, index, form } = this.data
    if (!item) return
    this.setData({ busy: true, error: '' })
    try {
      const saved = await change<{answer: Answer, answerRevision: number}>(this.path + '/answers/' + item.id,
        'PUT', { answer: pack(item.type, form), expectedRevision: item.answerRevision })
      this.items[index] = { ...item, answer: saved.answer, answerRevision: saved.answerRevision }
      wx.disableAlertBeforeUnload()
      this.focus(index)
      this.setData({ message: saved.answer ? '已保存' : '已清空作答' })
    } catch (error) { this.setData({ error: paperError(error) }) }
    finally { this.setData({ busy: false }) }
  },
})
