import { confirmRemoval, feedback } from '../../api/academic'
import { ApiError } from '../../api/http'
import { accepted, clearDevice, lookup, prepare, records, Scope, submit, Summary } from '../../api/privacy'
import { session } from '../../api/session'

const labels = { LEARNING: '清除学习数据', ALL_DATA: '清除全部云端数据', ACCOUNT: '注销账号' }
const states = { PENDING: '已受理', RUNNING: '清理中', FAILED: '清理遇阻，系统会自动重试', DONE: '清理完成' }
const learning = '删除全部试卷和历史版本、作答成绩、错题笔记、导入稿、文件和解析任务，以及本机该账号未同步作答。'
const impact = {
  LEARNING: learning + '保留日程，解除复习关联。',
  ALL_DATA: learning + '同时删除学期、课程、课表、待办和考试，保留账号。',
  ACCOUNT: learning + '同时删除全部日程和账号身份，所有设备立即退出。再次登录将是新账号。',
}

Page({
  data: {
    owner: '', summary: null as Summary | null, error: '', busy: false,
    receipts: [] as { id: string, label: string, state: string, retry: boolean }[],
  },
  off() {},
  onLoad() {
    this.off = session.subscribe(({ user }) => {
      const owner = user?.id || ''
      if (owner !== this.data.owner) this.setData({ owner, summary: null, receipts: [] })
    })
  },
  onUnload() { this.off() },
  onShow(): Promise<void> { return this.refresh() },
  async run(action: () => Promise<void>) {
    if (this.data.busy) return
    this.setData({ busy: true, error: '' })
    try { await action() }
    catch (error) { this.setData({ error: feedback(error) + '。请求结果不明时请刷新回执，勿重复清理。' }) }
    finally { this.setData({ busy: false }) }
  },
  refresh() {
    return this.run(async () => {
      const owner = this.data.owner
      const receipts = []
      for (const row of records()) {
        if (!row.owner && owner) continue
        if (row.owner && row.owner !== owner && (owner || row.scope !== 'ACCOUNT')) continue
        let state = '暂时无法查询'
        let retry = false
        try {
          const receipt = await lookup(row)
          if (owner !== this.data.owner) return
          if (accepted(row, receipt, owner)) {
            wx.reLaunch({ url: '/pages/privacy/index' })
            return
          }
          state = states[receipt.status]
        } catch (error) {
          if (!(error instanceof ApiError)) throw error
          if (error.status === 404) {
            state = '未查到回执，请核对后再试'
            retry = !row.accepted && owner === row.owner
          }
        }
        receipts.push({ id: row.id, label: labels[row.scope], state, retry })
      }
      if (owner !== this.data.owner) return
      this.setData({ receipts })
      if (owner) this.setData({ summary: await session.request<Summary>('/me/data-summary') })
    })
  },
  erase(e: WechatMiniprogram.TouchEvent) {
    return this.run(async () => {
      const account = session.accountCache()
      const { scope, id } = e.currentTarget.dataset
      const prior = id ? records().find(row => row.id === id) : undefined
      if (id && !prior) return
      const target: Scope = prior?.scope || scope
      if (!await confirmRemoval(labels[target] + '？', impact[target])) return
      if (!await confirmRemoval('此操作无法撤销', '再次确认要' + labels[target] + '？取消将保留原数据。')) return
      account.check()
      const row = prior || await prepare(target)
      account.check()
      let result
      try { result = await submit(row) }
      catch (error) {
        try { result = await lookup(row) } catch { throw error }
      }
      accepted(row, result, this.data.owner)
      wx.reLaunch({ url: '/pages/privacy/index' })
    })
  },
  local() {
    return this.run(async () => {
      if (!await confirmRemoval('清除此设备的数据？',
        '退出当前登录，删除此环境下所有账号的未同步作答和回执凭证。将无法再查这些回执。云端学习记录保留。')) return
      clearDevice()
      try { await session.logout() }
      catch { wx.showToast({ title: '请核对本机与服务端退出状态', icon: 'none' }) }
      wx.reLaunch({ url: '/pages/me/index' })
    })
  },
})
