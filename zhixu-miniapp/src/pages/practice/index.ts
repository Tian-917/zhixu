import { lastAttempt, ongoing, summary } from '../../api/practice'
import { paperError } from '../../api/paper'
import { session } from '../../api/session'

Page({
  data: {
    signed: false, busy: false, history: false, error: '', next: '', rows: [] as ReturnType<typeof summary>[],
    modes: { RANDOM: '随机', BY_TYPE: '按题型', ORDERED: '顺序', WRONG_RETRY: '重练' },
  },
  off() {}, generation: 0,
  onShow() {
    this.off = session.subscribe(({ user }) => {
      this.generation++
      this.setData({ signed: !!user, rows: [], error: '', next: '' })
      if (user) void this.load()
    })
  },
  onHide() { this.off(); this.generation++; this.setData({ rows: [], next: '' }) },
  onUnload() { this.onHide() },
  async load(more = false) {
    const generation = ++this.generation
    this.setData({ busy: true, error: '' })
    try {
      const { rows, next } = await ongoing(more ? this.data.next : '', 20, this.data.history)
      if (generation === this.generation) this.setData({ rows: more ? this.data.rows.concat(rows) : rows, next })
    } catch (error) {
      if (generation !== this.generation) return
      this.setData({ error: paperError(error) })
      if (!more && !this.data.history) {
        try {
          const last = lastAttempt()
          this.setData({ rows: last ? [last] : [] })
        } catch { this.setData({ rows: [] }) }
      }
    } finally {
      if (generation === this.generation) this.setData({ busy: false })
    }
  },
  retry() { return this.load() },
  toggle() {
    this.setData({ history: !this.data.history, rows: [], next: '' })
    return this.load()
  },
  more() { if (!this.data.busy && this.data.next) return this.load(true) },
})
