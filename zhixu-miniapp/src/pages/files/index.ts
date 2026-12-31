import { session } from '../../api/session'
import { confirmRemoval, feedback, list } from '../../api/academic'
import { Course, FileAccepted } from '../../api/contracts'
import { ApiError, Upload } from '../../api/http'

const labels = { QUEUED: '排队中', RUNNING: '解析中', REVIEW: '待校对', FAILED: '解析失败',
  CANCELLED: '已取消', CONFIRMED: '已确认' }

const messages: Record<string, string> = {
  FILE_TOO_LARGE: '每份文件不能超过 5 MiB',
  FILE_TYPE: '仅支持 PDF 或 DOCX，请检查后缀与实际格式是否一致',
  ENCRYPTED_FILE: '不支持加密文件，请解除密码保护后重选',
  INVALID_FILE: '文件为空、已损坏或结构不完整，请重新导出',
  STRUCTURE_LIMIT: '文件过于复杂，请拆分。PDF 最多 30 页，DOCX 解压后最多 20 MiB',
  UPLOAD_QUOTA: '每人限一份在途文件，24 小时最多上传 20 次，请刷新状态或稍后再试',
  PARSE_CONFLICT: '任务状态已变化，请刷新查看结果',
  UPLOAD_BUSY: '文件正在上传或校验，请稍后刷新',
  RESOURCE_GONE: '原件已过期或清理，请刷新后重选',
  STORAGE_UNAVAILABLE: '私有存储暂不可用，请稍后重选或改用文本导入',
}

function message(error: unknown) {
  if (error instanceof ApiError) {
    if (error.status === 413) return messages.FILE_TOO_LARGE
    if (messages[error.code]) return messages[error.code]
  }
  return feedback(error)
}

type Attempt = Upload & { check: () => void, task?: WechatMiniprogram.UploadTask, cancelled?: boolean }

Page({
  data: {
    names: [] as string[], selected: -1, courseId: '', busy: false, uploading: false, progress: 0,
    jobLabel: '', current: null as FileAccepted | null, expires: '', error: '', notice: '', retry: false,
  },
  courses: [] as Course[],
  attempt: undefined as Attempt | undefined,
  closed: false,
  onLoad(query: Record<string, string | undefined>) {
    this.setData({ courseId: query.courseId || '' })
  },
  visible: false,
  delay: 1000,
  generation: 0,
  timer: undefined as ReturnType<typeof setTimeout> | undefined,
  onShow() {
    this.visible = true
    if (!this.data.busy) return this.refresh()
  },
  onHide() {
    this.visible = false
    this.stopPolling()
  },
  stopPolling() {
    this.generation++
    if (this.timer !== undefined) clearTimeout(this.timer)
    this.timer = undefined
  },
  schedule() {
    this.stopPolling()
    const current = this.data.current
    if (!this.visible || !current || !['QUEUED', 'RUNNING'].includes(current.job.status)) return
    const generation = this.generation
    this.timer = setTimeout(async () => {
      this.delay = Math.min(12000, this.delay * 2)
      try {
        const next = await session.request<FileAccepted | undefined>('/files/current')
        if (this.generation !== generation) return
        this.setData({ error: '' })
        this.showCurrent(next)
      } catch (error) {
        if (this.generation !== generation) return
        this.setData({ error: message(error) })
        this.schedule()
      }
    }, this.delay)
  },
  async retryJob() {
    const job = this.data.current?.job
    if (this.data.busy || !job?.failure?.retryable) return
    this.setData({ busy: true, error: '' })
    try {
      await session.request('/parse-jobs/' + job.id + '/retry', 'POST', undefined,
        { 'Idempotency-Key': 'retry-parse-' + job.id + '-attempt-' + job.attempt })
    } catch (error) {
      this.setData({ error: message(error) })
      return
    } finally { this.setData({ busy: false }) }
    await this.refresh()
  },
  onUnload() {
    this.onHide()
    this.closed = true
    if (this.data.uploading) void this.cancel()
  },
  showCurrent(current?: FileAccepted) {
    const expires = current ? new Date(Date.parse(current.file.expiresAt) + 8 * 3600000)
      .toISOString().slice(0, 16).replace('T', ' ') : ''
    if (this.data.current?.job.status !== current?.job.status) this.delay = 1000
    this.setData({ current: current || null, expires, jobLabel: current ? labels[current.job.status] : '' })
    this.schedule()
    if (current) this.clearRetry()
  },
  clearRetry() {
    this.attempt = undefined
    this.setData({ retry: false })
  },
  async refresh() {
    if (this.data.busy) return
    this.stopPolling()
    this.courses = []
    this.setData({ busy: true, error: '', notice: '', current: null, names: [], selected: -1 })
    try {
      const [courses, current] = await Promise.all([
        list<Course>('/courses'), session.request<FileAccepted | undefined>('/files/current'),
      ])
      this.courses = courses
      const selected = courses.findIndex(c => c.id === this.data.courseId)
      this.setData({ selected, names: courses.map(c => c.name + ' #' + c.id) })
      this.showCurrent(current)
    } catch (error) { this.setData({ error: message(error) }) }
    finally { this.setData({ busy: false }) }
  },
  pick(e: WechatMiniprogram.PickerChange) {
    this.clearRetry()
    const selected = Number(e.detail.value)
    this.setData({ selected, courseId: this.courses[selected].id, error: '', notice: '' })
  },
  async choose() {
    if (this.data.busy || this.data.selected < 0) return
    this.clearRetry()
    this.setData({ busy: true, error: '', notice: '' })
    let submitted = false
    try {
      const account = session.accountCache()
      if (!wx.chooseMessageFile || !wx.uploadFile || !wx.requirePrivacyAuthorize) {
        return this.setData({ error: '请更新微信后再选择文件，也可以使用手录或文本导入' })
      }
      const allowed = await new Promise<boolean>(resolve => wx.requirePrivacyAuthorize({
        success: () => resolve(true), fail: () => resolve(false),
      }))
      if (!allowed) return this.setData({ error: '隐私授权未完成，未读取文件。仍可手录或粘贴文本' })
      if (this.closed) return
      account.check()
      const file = await new Promise<WechatMiniprogram.ChooseMessageFileSuccessCallbackResult['tempFiles'][number] | undefined>(
        resolve => wx.chooseMessageFile({
          count: 1, type: 'file', extension: ['pdf', 'docx', 'PDF', 'DOCX'],
          success: result => resolve(result.tempFiles[0]),
          fail: result => {
            if (/cancel/i.test(result.errMsg)) this.setData({ notice: '已取消选择' })
            else this.setData({ error: '无法选择聊天文件，请检查隐私授权或更新微信后重试' })
            resolve(undefined)
          },
        }))
      if (this.closed || !file) return
      account.check()
      if (!/\.(pdf|docx)$/i.test(file.name)) return this.setData({ error: messages.FILE_TYPE })
      if (!file.size) return this.setData({ error: messages.INVALID_FILE })
      if (file.size > 5 * 1024 * 1024) return this.setData({ error: messages.FILE_TOO_LARGE })
      const key = Date.now().toString(36) + '-' + Math.random().toString(36).slice(2).padEnd(12, '0')
      submitted = true
      await this.sendFile({ courseId: this.data.courseId, key, filePath: file.path, originalName: file.name,
        check: account.check })
    } catch (error) { this.setData({ error: message(error) }) }
    finally { if (!submitted) this.setData({ busy: false }) }
  },
  async retryUpload() {
    if (!this.data.busy && this.attempt && this.data.retry) await this.sendFile(this.attempt)
  },
  async sendFile(attempt: Attempt) {
    this.attempt = attempt
    this.setData({ busy: true, uploading: true, progress: 0, retry: false, error: '', notice: '' })
    try {
      attempt.check()
      const accepted = await session.upload({ ...attempt, started: task => {
        if (attempt.cancelled) return task.abort()
        attempt.task = task
        task.onProgressUpdate(({ progress }) => {
          if (this.attempt === attempt && !attempt.cancelled) this.setData({ progress })
        })
      } })
      if (!attempt.cancelled) this.showCurrent(accepted)
    } catch (error) {
      if (!attempt.cancelled) {
        const retry = error instanceof ApiError && ['network', 'offline', 'confirm'].includes(error.kind)
        this.setData({ error: message(error) + (retry ? '，请先刷新确认上传结果' : ''), retry })
        if (!retry) this.clearRetry()
      }
    } finally {
      if (!attempt.cancelled) this.setData({ busy: false, uploading: false })
    }
  },
  async cancel() {
    const attempt = this.attempt
    if (!attempt || attempt.cancelled) return
    attempt.cancelled = true
    try {
      attempt.task?.abort()
      attempt.check()
      await session.request('/files/upload', 'DELETE', undefined, { 'Idempotency-Key': attempt.key })
      this.setData({ notice: '已取消上传' })
    } catch { this.setData({ error: '取消结果未知，请联网刷新并删除已接收的原件' }) }
    finally {
      this.clearRetry()
      this.setData({ busy: false, uploading: false })
    }
  },
  async remove() {
    if (this.data.busy || !this.data.current) return
    this.stopPolling()
    const { id } = this.data.current.file
    this.setData({ busy: true, error: '', notice: '' })
    try {
      const account = session.accountCache()
      if (!await confirmRemoval('删除私有原件？', '将取消此任务并清除未确认的校对稿，已确认的试卷不受影响。')) return
      account.check()
      await session.request('/files/' + id, 'DELETE')
      this.showCurrent()
      this.setData({ notice: '已取消任务，原件已停止访问并安排清理' })
    } catch (error) { this.setData({ error: message(error) }) }
    finally { this.setData({ busy: false }); this.schedule() }
  },
})
