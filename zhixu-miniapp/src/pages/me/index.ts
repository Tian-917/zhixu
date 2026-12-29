import { session } from '../../api/session'

Page({
  data: { signed: false },
  off() {},
  onLoad() {
    this.off = session.subscribe(({ user }) => this.setData({ signed: !!user }))
  },
  onUnload() { this.off() },
})
