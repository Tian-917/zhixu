import { change, confirmRemoval, Creation, list } from '../../api/academic'
import { Course, Semester } from '../../api/contracts'
import { Detail, Paper, Practice, Run, Version, names, types, paperError, preview, previewPages } from '../../api/paper'
import { clearDevice, Preview } from '../../api/privacy'
import { ApiError } from '../../api/http'
import { session } from '../../api/session'

Page({
  data: {
    paper: null as Paper | null, versions: [] as Version[], selected: null as Version | null,
    part: 0, parts: 1, rows: [] as ReturnType<typeof preview>[], history: [] as Practice[],
    modes: ['顺序练习', '随机练习'], mode: 0,
    course: '', courseArchived: false, instructions: '', busy: false, error: '', total: '', self: 0, summary: '', reveal: false,
  },
  review: false, available: [] as typeof types, path: '', creation: new Creation(),
  pages: [] as ReturnType<typeof previewPages>,
  turn(e: WechatMiniprogram.TouchEvent) {
    const part = this.data.part + Number(e.currentTarget.dataset.step)
    if (this.pages[part]) {
      this.setData({ part, rows: this.pages[part] })
      wx.pageScrollTo({ scrollTop: 0, duration: 0 })
    }
  },
  onLoad(query: Record<string, string | undefined>): void {
    this.review = query.review === '1'
    this.path = '/papers/' + encodeURIComponent(query.id || '')
    this.creation = new Creation()
  },
  onShow(): Promise<void> { return this.reload() },
  async run(action: () => Promise<void>) {
    if (this.data.busy) return
    this.setData({ busy: true, error: '' })
    try { await action() }
    catch (error) { this.setData({ error: paperError(error) }) }
    finally { this.setData({ busy: false }) }
  },
  reload() { return this.run(() => this.load()) },
  async load() {
    this.setData({ paper: null, selected: null, history: [], rows: [] })
    const paper = await session.request<Paper>(this.path)
    const [course, versions, history] = await Promise.all([
      session.request<Course>('/courses/' + paper.courseId), list<Version>(this.path + '/versions'),
      list<Practice>('/practices?paperId=' + paper.id),
    ])
    const courseArchived = !!course.archivedAt ||
      (await session.request<Semester>('/semesters/' + course.semesterId)).archived
    if (versions.length) await this.showVersion(this.review && paper.currentVersionId || versions[0].id)
    this.setData({ paper, versions, history, course: course.name, courseArchived })
  },
  async showVersion(id: string) {
    const detail = await session.request<Detail>(this.path + '/versions/' + id)
    const total = detail.questions.reduce((sum, q) => sum + Math.round(q.maxScore * 100), 0) / 100
    const summary = types.map(type => {
      const count = detail.questions.filter(q => q.type === type).length
      return count ? names[type] + ' ' + count : ''
    }).filter(Boolean).join('　')
    this.available = types.filter(type => detail.questions.some(q => q.type === type))
    this.setData({ modes: ['顺序练习', '随机练习', ...this.available.map(type => '只练' + names[type] + '题')], mode: 0 })
    this.pages = previewPages(detail.questions)
    this.setData({ selected: detail.version, summary, rows: this.pages[0], part: 0, parts: this.pages.length,
      reveal: !detail.version.publishedAt, instructions: detail.instructions || '',
      total: String(total), self: detail.questions.filter(q => !q.autoRule).length })
  },
  revealAnswers() { this.setData({ reveal: !this.data.reveal }) },
  select(e: WechatMiniprogram.TouchEvent) {
    return this.run(() => this.showVersion(e.currentTarget.dataset.id))
  },
  publish() {
    return this.run(async () => {
      const { paper, selected } = this.data
      if (!paper || !selected || selected.id !== paper.draftVersionId) return
      if (!await confirmRemoval('发布供本人练习', '发布后仅自己可练。新练习使用此版本，原练习继续使用旧版。')) return
      await this.creation.submit<Version>(this.path + '/publish', {}, paper.revision)
      await this.load()
    })
  },
  copy() {
    return this.run(async () => {
      const version = this.data.selected!
      const title = Array.from(version.title).slice(0, 155).join('') + ' · 副本'
      const paper = await this.creation.submit<Paper>(this.path + '/copy', { title, versionId: version.id })
      wx.navigateTo({ url: '/pages/paper/index?id=' + paper.id })
    })
  },
  remove() {
    return this.run(async () => {
      const account = session.accountCache()
      const paper = this.data.paper!
      const p = await session.request<Preview>(this.path + '/deletion-preview')
      if (!await confirmRemoval('彻底删除这份试卷？',
        '将永久删除 ' + p.versionCount + ' 个版本、' + p.questionCount + ' 道题、' + p.practiceCount
        + ' 次练习及成绩、' + p.wrongItemCount + ' 条错题和笔记。统计重算。保留考试和待办，解除 '
        + p.examLinkCount + ' 个考试关联及 ' + p.todoLinkCount + ' 个待办或重复规则关联。')) return
      account.check()
      try {
        await session.request(this.path, 'DELETE', undefined, { 'If-Match': '"' + paper.revision + '"',
          'X-Deletion-Confirmation': p.confirmationToken })
      } catch (error) {
        if (!(error instanceof ApiError) || error.status > 0 && error.status < 500) throw error
        try { await session.request(this.path); throw error } catch (check) {
          if (!(check instanceof ApiError) || check.status !== 404) throw check
        }
      }
      account.check()
      session.invalidate('PAPER')
      try { clearDevice(account.owner, this.data.history.map(item => item.id)) }
      catch {
        await new Promise<void>(resolve => wx.showModal({
          title: '试卷已删除', content: '本机缓存未能清除。请到「我的」检查并清除本机数据。',
          showCancel: false, complete: () => resolve(),
        }))
      }
      this.pages = []
      this.setData({ paper: null, history: [], rows: [], selected: null, versions: [] })
      wx.reLaunch({ url: '/pages/bank/index' })
    })
  },
  archive() {
    return this.run(async () => {
      const paper = this.data.paper!
      const archived = !paper.archivedAt
      if (archived && !await confirmRemoval('归档试卷', '暂停编辑与新练习，保留所有版本和作答。')) return
      await change(this.path, 'PUT', { archived }, paper.revision)
      await this.load()
    })
  },
  chooseMode(e: WechatMiniprogram.PickerChange) { this.setData({ mode: Number(e.detail.value) }) },
  start() {
    return this.run(async () => {
      const paper = this.data.paper!
      const index = this.data.mode
      const choice = index < 2 ? { mode: index ? 'RANDOM' : 'ORDERED' }
        : { mode: 'BY_TYPE', type: this.available[index - 2] }
      const result = await this.creation.submit<Run>('/practices', { paperId: paper.id, ...choice })
      session.accountCache().set('lastAttempt', result)
      wx.navigateTo({ url: '/pages/practice-session/index?id=' + result.practice.id })
    })
  },
})
