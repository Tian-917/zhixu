import { confirmRemoval } from './academic'
import { Form, Kind, form, isChoice, move, option, pack, toggle, unpack } from './paper'

type Tap = WechatMiniprogram.TouchEvent
interface Editor {
  data: { busy: boolean, q: Form | null }
  setData(data: Record<string, unknown>): void
  mark(): void
  update(q: Form): void
}

export async function retype(q: Form, type: Kind) {
  if (type === q.type) return
  const share = isChoice(q.type) && isChoice(type)
  if ((pack(q.type, q) || (!share && q.options.some(o => o.body)))
      && !await confirmRemoval('更改题型', '保留题干、分值和解析。清空原答案及不适用的选项。')) return
  const next = form(type)
  return { ...next, stem: q.stem, score: q.score, explanation: q.explanation, source: q.source,
    options: share ? unpack(null, q.options).options : next.options }
}

export const questionEditor = {
  input(this: Editor, e: WechatMiniprogram.Input) {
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
  choice(this: Editor, e: Tap) {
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
  judge(this: Editor, e: WechatMiniprogram.PickerChange) { this.update({ ...this.data.q!, judgment: Number(e.detail.value) }) },
  exact(this: Editor) { this.update({ ...this.data.q!, exact: !this.data.q!.exact }) },
  clear(this: Editor) { this.update({ ...this.data.q!, ...unpack(null, this.data.q!.options), exact: false }) },
}
