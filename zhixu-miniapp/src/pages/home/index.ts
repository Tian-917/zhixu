import { session } from '../../api/session'
import { daily, feedback, today } from '../../api/academic'
import { Lesson } from '../../api/contracts'

Page({
  data: { signed: false, date: '', week: 0, lessons: [] as Lesson[], message: '', loading: false },
  off() {},
  request: 0,
  onShow() {
    this.off = session.subscribe(({ user }) => {
      this.request++
      this.setData({ signed: !!user, lessons: [], message: '', week: 0 })
      if (user) void this.refresh()
    })
  },
  onHide() { this.off(); this.request++ },
  onUnload() { this.onHide() },
  async refresh() {
    const request = ++this.request
    const date = today()
    this.setData({ date, loading: true, message: '', lessons: [], week: 0 })
    try {
      const { lessons, week } = await daily(date)
      if (request === this.request) this.setData({ week, lessons })
    } catch (error) {
      if (request === this.request) this.setData({ message: feedback(error) })
    } finally {
      if (request === this.request) this.setData({ loading: false })
    }
  },
})
