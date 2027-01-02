const messages = {
  login: '登录已失效，请重新登录',
  offline: '当前无网络，请联网后重试',
  network: '连接失败，请检查网络和服务域名',
  limit: '操作太频繁，请稍后重试',
  service: '服务暂时不可用，请稍后重试',
  config: '尚未配置服务域名，请联系管理员',
  invalid: '请求未完成，请检查输入或刷新页面',
  changed: '账号已变更，请重新进入',
  confirm: '登录已恢复，请核对操作结果后再决定是否提交',
  storage: '本机存储异常，请清理空间后重试',
}

export class ApiError extends Error {
  constructor(readonly kind: keyof typeof messages, readonly status = 0, readonly requestId = '', readonly code = '',
              readonly details: string[] = []) {
    super(messages[kind])
  }
}

export type Method = 'GET' | 'POST' | 'DELETE' | 'PUT'
export type Body = string | object
export type Headers = { 'If-Match'?: string, 'Idempotency-Key'?: string,
  'X-Deletion-Receipt'?: string, 'X-Deletion-Confirmation'?: string }

function failure(reject: (error: ApiError) => void, fallback: 'network' | 'login') {
  wx.getNetworkType({
    success: ({ networkType }) => reject(new ApiError(networkType === 'none' ? 'offline' : fallback)),
    fail: () => reject(new ApiError(fallback)),
  })
}

export function loginCode(): Promise<string> {
  return new Promise((resolve, reject) => wx.login({
    timeout: 10000,
    success: ({ code }) => code ? resolve(code) : reject(new ApiError('login')),
    fail: () => failure(reject, 'login'),
  }))
}

interface Response {
  statusCode: number
  data: unknown
}

function decode<T>({ statusCode: status, data }: Response): T {
  if (status === 204) return undefined as T
  if (typeof data === 'string') {
    try { data = JSON.parse(data) } catch { data = null }
  }
  if (status >= 200 && status < 300 && data != null) return data as T
  const id = (data as { requestId?: string } | null)?.requestId
  const kind = status === 401 ? 'login' : status === 429 ? 'limit'
    : status >= 400 && status < 500 ? 'invalid' : 'service'
  const code = (data as { code?: string } | null)?.code
  const details = (data as { details?: { reason: string }[] } | null)?.details
  throw new ApiError(kind, status, typeof id === 'string' && /^[a-f0-9-]{36}$/i.test(id) ? id : '',
    typeof code === 'string' ? code : '',
    Array.isArray(details) ? details.map(d => d?.reason).filter(v => typeof v === 'string') : [])
}

export interface Upload {
  courseId: string
  filePath: string
  originalName?: string
  started?: (task: WechatMiniprogram.UploadTask) => void
  key: string
}

export function send<T>(url: string, method: Method, token?: string, data?: Body,
                        headers: Headers = {}, upload?: Upload): Promise<T> {
  return new Promise<Response>((resolve, reject) => {
    const header: Record<string, string> = { ...headers }
    if (token) header.Authorization = 'Bearer ' + token
    const options = { url, header, success: resolve, fail: () => failure(reject, 'network') }
    if (upload) {
      const task = wx.uploadFile({
        ...options, name: 'file', filePath: upload.filePath,
        formData: { courseId: upload.courseId, ...(upload.originalName ? { originalName: upload.originalName } : {}) },
        timeout: 60000,
      })
      upload.started?.(task)
    } else {
      wx.request({ ...options, method, data, timeout: 12000 })
    }
  }).then(decode<T>)
}
