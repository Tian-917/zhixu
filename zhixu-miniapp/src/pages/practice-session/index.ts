import { Attempt } from '../../api/practice'
import { describe, Item, judgments, letters, names, pack, paperError, toggle, unpack } from '../../api/paper'
import { session } from '../../api/session'

const empty = {
  title: '', index: 0, count: 0, label: '', item: null as Item | null, form: unpack(null, []),
  cards: [] as { id: string, state: string, pending: boolean }[], answered: 0, pending: 0, moving: false,
  locked: false, conflict: false, remote: '', error: '', message: '', storageFailed: false,
  busy: false, syncing: false, card: false, review: '', offline: false, checked: 0, submitting: false,
}

Page({
  data: { ...empty, letters, judgments: ['未作答', ...judgments.slice(1)] },
  id: '', path: '', owner: '', timer: 0, hidden: false,
  attempt: undefined as Attempt | undefined,
  off() {}, disconnect() {},
  onLoad(query: Record<string, string | undefined>): Promise<void> | undefined {
    this.id = query.id || ''
    this.path = '/practices/' + this.id
    const reconnect = (event: object) => {
      if ('isConnected' in event && event.isConnected && !this.hidden) void this.save(true)
    }
    wx.onNetworkStatusChange?.(reconnect)
    this.disconnect = () => wx.offNetworkStatusChange?.(reconnect)
    let ready: Promise<void> | undefined
    this.off = session.subscribe(({ user, busy }) => {
      if (user && this.owner === user.id) return
      this.reset()
      if (!user) {
        this.setData({ error: busy ? '正在验证账号…' : '请登录原账号后继续' })
        return
      }
      this.owner = user.id
      ready = this.load()
    })
    return ready
  },
  reset() {
    clearTimeout(this.timer)
    this.attempt?.close()
    this.attempt = undefined
    this.owner = ''
    this.setData(empty)
  },
  onHide() {
    this.hidden = true
    void this.save()
  },
  onShow() {
    if (this.hidden) {
      this.hidden = false
      return this.save(true)
    }
  },
  onUnload() {
    this.off()
    this.disconnect()
    this.reset()
  },
  async load() {
    if (!this.owner || this.data.busy) return
    if (!/^[1-9]\d{0,18}$/.test(this.id)) {
      this.setData({ error: '练习编号无效' })
      return
    }
    this.setData({ busy: true, error: '' })
    let attempt: Attempt | undefined
    try {
      this.attempt?.close()
      attempt = new Attempt(this.id, () => this.render())
      this.attempt = attempt
      await attempt.load()
      if (this.attempt !== attempt) return
      this.render(true)
      if (attempt.locked) return this.result()
      if (!attempt.offline) await this.save()
    } catch (error) {
      if (!attempt || this.attempt === attempt) this.setData({ error: paperError(error) })
    } finally {
      if (!attempt || this.attempt === attempt) this.setData({ busy: false })
    }
  },
  render(resetForm = false) {
    const a: Attempt = this.attempt!
    const { practice, items } = a.run
    const index = a.position - 1
    const item = items[index]
    const cards = items.map(i => ({
      id: i.id, pending: !!a.edit(i),
      state: a.conflict(i) ? '待处理' : a.edit(i) ? '待同步' : i.answer ? '已答' : '未答',
    }))
    const conflict = a.conflict(item)
    const reset = resetForm || item.id !== this.data.item?.id || a.locked
      || !a.edit(item) && item.answerRevision !== this.data.item?.answerRevision
    if (a.storageFailed !== this.data.storageFailed) {
      if (a.storageFailed) wx.enableAlertBeforeUnload({ message: '暂存失败，请先同步再退出' })
      else wx.disableAlertBeforeUnload()
    }
    this.setData({
      index, item: { ...item }, cards, count: items.length, title: practice.paperTitle, label: names[item.type],
      answered: items.filter(i => a.answer(i)).length, pending: a.pending, moving: a.moving,
      storageFailed: a.storageFailed, offline: a.offline, locked: a.locked, conflict,
      remote: conflict ? describe(item.answer, item.options, '未答') : '', message: cards[index].state,
      ...(reset ? { form: unpack(a.answer(item), item.options) } : {}),
    })
  },
  toggleCard() { this.setData({ card: !this.data.card }) },
  jump(index: number) {
    const a = this.attempt
    if (!a?.run?.items[index] || a.locked || this.data.submitting) return
    a.move(index + 1)
    this.setData({ card: false, review: '' })
    this.render(true)
    void this.save()
  },
  step(e: WechatMiniprogram.TouchEvent) { this.jump(this.data.index + Number(e.currentTarget.dataset.step)) },
  pick(e: WechatMiniprogram.TouchEvent) { this.jump(Number(e.currentTarget.dataset.index)) },
  missed() {
    const a: Attempt = this.attempt!
    this.jump(a.run.items.findIndex(item => !a.answer(item)))
  },
  input(e: WechatMiniprogram.Input | WechatMiniprogram.PickerChange | WechatMiniprogram.TouchEvent) {
    const { form, item, locked } = this.data
    const { key, id } = e.currentTarget.dataset
    if (!item || locked || this.data.submitting || (id && id !== item.id)) return
    const next = key ? { options: toggle(item.type, form.options, key) }
      : item.type === 'TRUE_FALSE' ? { judgment: Number(e.detail.value) } : { text: String(e.detail.value) }
    const updated = { ...form, ...next }
    this.attempt!.input(item, pack(item.type, updated))
    this.setData({ form: updated, review: '', checked: 0, error: '' })
    this.render()
    clearTimeout(this.timer)
    this.timer = setTimeout(() => void this.save(), 450)
  },
  resolve(e: WechatMiniprogram.TouchEvent) {
    this.attempt!.resolve(this.data.item!, e.currentTarget.dataset.use === 'local')
    this.setData({ review: '' })
    this.render(true)
    return this.save()
  },
  retry() { return this.save(true) },
  async save(verify = false) {
    clearTimeout(this.timer)
    const a = this.attempt
    if (!a?.run || a.locked || this.data.submitting) return
    this.setData({ syncing: true, error: '', review: '', checked: 0 })
    try {
      await a.flush(verify)
      if (this.attempt === a) {
        this.render()
        if (a.locked && !this.hidden) this.result()
      }
    } catch (error) {
      if (this.attempt === a) this.setData({ error: paperError(error) })
    } finally {
      if (this.attempt === a) this.setData({ syncing: false })
    }
  },
  async checkSubmit() {
    const a = this.attempt
    if (!a?.run || a.locked || this.data.submitting) return
    await this.save(true)
    if (this.attempt !== a || a.locked) return
    if (this.data.error && !a.pending && !a.moving) {
      this.setData({ review: '尚未核实云端记录，请联网后重新检查。' })
      return
    }
    if (a.pending || a.moving || a.storageFailed) {
      this.setData({ review: '仍有待同步或冲突项，请处理后再交卷。', card: true })
      return
    }
    this.setData({ checked: a.run.practice.revision,
      review: '已同步，未答 ' + (this.data.count - this.data.answered) + ' 题。交卷后无法修改作答，可自动判分的未答题记 0 分。' })
  },
  result() {
    wx.redirectTo?.({ url: '/pages/practice-result/index?id=' + this.id })
  },
  async submit() {
    const a = this.attempt
    const { checked, submitting, syncing } = this.data
    if (!a || !checked || submitting || syncing || a.locked) return
    this.setData({ submitting: true, checked: 0, error: '', review: '' })
    try {
      await a.submit(checked)
    } catch {
      if (this.attempt !== a) return
      // A lost response can mean the transaction already committed.
      try {
        await a.load(false)
        if (this.attempt !== a) return
        if (!a.locked) this.setData({ error: '尚未交卷，已更新云端记录，请核对后重新检查。' })
      } catch {
        if (this.attempt === a) this.setData({ error: '交卷状态未知，请联网后重新检查。', submitting: false })
        return
      }
    }
    if (this.attempt !== a) return
    this.setData({ submitting: false })
    this.render(true)
    if (a.locked && !this.hidden) this.result()
  },
  async exit() {
    if (this.data.submitting) return
    const a = this.attempt
    await this.save()
    if (!a || a !== this.attempt || a.storageFailed) return
    wx.showToast({ title: a.pending || a.moving ? '已暂存，待同步' : '已保存', icon: 'none' })
    if (getCurrentPages().length > 1) wx.navigateBack()
    else wx.switchTab({ url: '/pages/practice/index' })
  },
})
