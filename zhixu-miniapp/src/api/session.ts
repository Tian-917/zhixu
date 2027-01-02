import { Me, LoginResult, WechatLogin, FileAccepted } from './contracts'
import { ApiError, Body, Headers, Method, Upload, loginCode, send } from './http'
import { environment } from './config'

interface Ticket {
  id: string
  token: string
  expiresAt: string
}

interface State {
  user: Me | null
  busy: boolean
  error: string
  canLogout: boolean
}

function isId(id: unknown): id is string {
  return typeof id === 'string' && /^[1-9]\d{0,18}$/.test(id)
    && (id.length < 19 || id <= '9223372036854775807')
}

function isTicket(ticket: Ticket) {
  return ticket && isId(ticket.id) && typeof ticket.token === 'string'
    && /^[A-Za-z0-9_-]+$/.test(ticket.token) && Number.isFinite(Date.parse(ticket.expiresAt))
}

function unauthorized(error: unknown) {
  return error instanceof ApiError && error.status === 401
}

type Listener = (state: State) => void

export class Session {
  private readonly config = environment()
  private epoch = 0
  private cache = new Map<string, unknown>()
  private ticket?: Ticket
  private pending?: Promise<Me>
  private listeners = new Set<Listener>()
  private state: State = { user: null, busy: false, error: '', canLogout: false }

  subscribe(listener: Listener) {
    this.listeners.add(listener)
    listener(this.state)
    return () => this.listeners.delete(listener)
  }

  // Capture this handle before awaiting work. A callback from a previous
  // login can neither read nor populate the next account's cache.
  accountCache() {
    const epoch = this.epoch
    const owner = this.state.user?.id
    if (!owner) throw new ApiError('login')
    const check = () => {
      this.check(epoch)
      if (this.state.user?.id !== owner) throw new ApiError('changed')
    }
    return {
      check,
      owner,
      get: <T>(key: string) => {
        check()
        return this.cache.get(key) as T | undefined
      },
      set: (key: string, value: unknown) => {
        check()
        this.cache.set(key, value)
      },
    }
  }

  private publish(user: Me | null, busy = false, error = '') {
    this.state = { user, busy, error, canLogout: !!this.ticket }
    this.listeners.forEach(listener => listener(this.state))
  }

  private check(epoch: number) {
    if (epoch !== this.epoch) throw new ApiError('changed')
  }

  private clear() {
    this.epoch++
    this.cache.clear()
    this.pending = undefined
    this.ticket = undefined
    this.publish(null)
    try {
      wx.removeStorageSync(this.config.storageKey)
    } catch {
      try { wx.setStorageSync(this.config.storageKey, '') } catch { throw new ApiError('storage') }
    }
  }

  // Only a verified /me result can populate the in-memory user cache.
  restore() {
    if (this.pending || this.ticket) return this.login()
    try {
      const saved: Ticket = wx.getStorageSync(this.config.storageKey)
      if (!isTicket(saved)) {
        if (saved) this.clear()
        return Promise.resolve(null)
      }
      this.ticket = saved
    } catch {
      this.publish(null, false, new ApiError('storage').message)
      return Promise.resolve(null)
    }
    return this.login()
  }

  login(): Promise<Me> {
    if (this.pending) return this.pending
    if (this.state.user && this.ticket && Date.parse(this.ticket.expiresAt) > Date.now()) {
      return Promise.resolve(this.state.user)
    }
    return this.authenticate(this.ticket)
  }

  private authenticate(previous?: Ticket, expired = false): Promise<Me> {
    if (this.pending) return this.pending
    const epoch = this.epoch
    this.pending = this.verify(epoch, previous, expired).then(({ ticket, user }) => {
      this.check(epoch)
      try {
        wx.setStorageSync(this.config.storageKey, ticket)
      } catch {
        throw new ApiError('storage')
      }
      this.ticket = ticket
      this.publish(user)
      return user
    }).catch(error => {
      this.check(epoch)
      const reason = error instanceof ApiError ? error : new ApiError('service')
      if (expired || reason.kind === 'login' || reason.kind === 'changed') this.clear()
      this.publish(null, false, reason.message)
      throw reason
    }).finally(() => {
      if (epoch === this.epoch) this.pending = undefined
    })
    this.publish(null, true)
    return this.pending
  }

  private async verify(epoch: number, previous?: Ticket, expired = false) {
    const base = this.config.baseUrl()
    const read = async (ticket: Ticket) => {
      const user = await send<Me>(base + '/me', 'GET', ticket.token)
      if (user.id !== ticket.id) throw new ApiError('changed')
      if (user.currentSemesterId !== null && !isId(user.currentSemesterId)) throw new ApiError('service')
      return { ticket, user: { id: user.id, currentSemesterId: user.currentSemesterId } }
    }
    if (previous && !expired && Date.parse(previous.expiresAt) > Date.now()) {
      try { return await read(previous) } catch (error) {
        if (!unauthorized(error)) throw error
      }
    }
    this.check(epoch)
    const body: WechatLogin = { code: await loginCode() }
    this.check(epoch)
    const result = await send<LoginResult>(base + '/auth/wechat', 'POST', undefined, body)
    const ticket = { id: result.user?.id, token: result.accessToken, expiresAt: result.expiresAt }
    if (!isTicket(ticket) || Date.parse(ticket.expiresAt) <= Date.now()) throw new ApiError('service')
    try {
      this.check(epoch)
      if (previous && previous.id !== ticket.id) throw new ApiError('changed')
      const verified = await read(ticket)
      this.check(epoch)
      return verified
    } catch (error) {
      // Do not keep a newly issued, unverified session.
      void send(base + '/auth/logout', 'POST', ticket.token).catch(() => {})
      throw error
    }
  }

  private async authorized<T>(read: boolean, run: (token: string) => Promise<T>): Promise<T> {
    const epoch = this.epoch
    if (this.pending) await this.pending
    this.check(epoch)
    const original = this.ticket
    if (!original || !this.state.user) throw new ApiError('login')
    if (Date.parse(original.expiresAt) <= Date.now()) await this.authenticate(original, true)
    this.check(epoch)
    for (let attempt = 0; ; attempt++) {
      const sent = this.ticket!
      try {
        const result = await run(sent.token)
        this.check(epoch)
        return result
      } catch (error) {
        this.check(epoch)
        if (!unauthorized(error)) throw error
        // A late 401 from an old token must not replace an already renewed session.
        if (this.ticket === sent) {
          if (attempt > 0) {
            this.clear()
            throw error
          }
          await this.authenticate(sent, true)
        }
        this.check(epoch)
        if (!read) throw new ApiError('confirm')
        if (attempt > 0) throw error
      }
    }
  }

  request<T>(path: string, method: Method = 'GET', data?: Body, headers?: Headers) {
    return this.authorized(method === 'GET', token =>
      send<T>(this.config.baseUrl() + path, method, token, data, headers))
  }

  upload(file: Upload): Promise<FileAccepted> {
    if (!isId(file.courseId) || !/^[A-Za-z0-9_-]{16,80}$/.test(file.key) || !file.filePath) {
      return Promise.reject(new ApiError('invalid'))
    }
    return this.authorized(false, token => send<FileAccepted>(this.config.baseUrl() + '/files',
      'POST', token, undefined, { 'Idempotency-Key': file.key }, file))
  }

  currentSemester(currentSemesterId: string | null) {
    if (this.state.user) this.publish({ ...this.state.user, currentSemesterId })
  }

  invalidate(scope: 'LEARNING' | 'ALL_DATA' | 'ACCOUNT' | 'PAPER') {
    if (scope === 'ACCOUNT') return this.clear()
    this.epoch++
    this.pending = undefined
    this.cache.clear()
    if (scope === 'ALL_DATA') this.currentSemester(null)
  }

  async logout() {
    const old = this.ticket
    try {
      this.clear()
    } finally {
      if (old) {
        try {
          await send<void>(this.config.baseUrl() + '/auth/logout', 'POST', old.token)
        } catch (error) {
          if (!unauthorized(error)) throw error
        }
      }
    }
  }
}

export const session = new Session()
