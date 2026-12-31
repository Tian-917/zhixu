import { session } from '../../api/session'
import { Me } from '../../api/contracts'

Component({
  options: { styleIsolation: 'apply-shared' },
  properties: { manage: Boolean },
  data: {
    user: null as Me | null, busy: false, error: '', canLogout: false,
  },
  lifetimes: {
    attached() {
      this.unsubscribe = session.subscribe(state => this.setData(state))
    },
    detached() { this.unsubscribe() },
  },
  methods: {
    unsubscribe() {},
    login() {
      session.login().catch(() => {})
    },
    logout() {
      wx.showModal({
        title: '退出登录？',
        content: '将清除本机登录信息。待同步作答仅保留在本机，请用原账号重新打开相应练习同步。',
        confirmText: '退出',
        confirmColor: '#176955',
        success: async ({ confirm }) => {
          if (!confirm) return
          try {
            const result = session.logout()
            wx.reLaunch({ url: '/pages/home/index' })
            await result
          } catch {
            wx.showModal({
              title: '退出未完全确认',
              content: '请检查本机存储和网络。服务端会话可能仍然有效。',
              showCancel: false,
            })
          }
        },
      })
    },
  },
})
