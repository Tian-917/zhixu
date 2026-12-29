const { test, beforeEach } = require('node:test')
const assert = require('node:assert/strict')
const storage = new Map()
const info = { appId: 'unit', envVersion: 'develop' }
const base = 'https://api.example.org'
const origins = require('../dist/api/origins').origins
origins.develop = base
let calls, codes, respond, owner, state, client, serial
global.wx = {
  getAccountInfoSync: () => ({ miniProgram: info }),
  getStorageSync: k => storage.get(k),
  setStorageSync: (k, v) => storage.set(k, structuredClone(v)),
  removeStorageSync: k => storage.delete(k),
  login: o => o.success({ code: 'code' + (++codes) }),
  getNetworkType: o => o.success({ networkType: 'none' }),
  request: dispatch,
  uploadFile: dispatch,
}
const { Session } = require('../dist/api/session')

function dispatch(options) {
  calls.push(options)
  const path = new URL(options.url).pathname
  if (respond?.(options, path)) return
  if (path === '/api/v1/auth/wechat') {
    assert.deepEqual(options.data, { code: 'code' + codes })
    assert.equal(options.header.Authorization, undefined)
    options.success({ statusCode: 200, data: {
      accessToken: 'token' + (++serial), expiresAt: new Date(Date.now() + 3600000).toISOString(),
      user: { id: owner, currentSemesterId: null },
    } })
  } else if (path === '/api/v1/auth/logout') {
    options.success({ statusCode: 204 })
  } else {
    assert.equal(path, '/api/v1/me')
    options.success({ statusCode: 200, data: { id: owner, currentSemesterId: '21' } })
  }
}

beforeEach(() => {
  serial = codes = 0
  calls = []
  owner = '101'
  respond = null
  storage.clear()
  info.envVersion = 'develop'
  client = new Session()
  client.subscribe(s => { state = s })
})

const file = { key: 'abcdef0123456789', filePath: 'local.pdf', courseId: '121' }
const unauthorized = o => o.success({ statusCode: 401 })
const settle = () => new Promise(resolve => setImmediate(resolve))

test('guest does not silently sign in, /me wins over login snapshot, restore verifies again', async () => {
  assert.equal(await client.restore(), null)
  await assert.rejects(client.request('/me'), { kind: 'login' })
  await Promise.all([client.login(), client.login()])
  assert.equal(state.user.currentSemesterId, '21')
  assert.equal(JSON.stringify(state).includes('token'), false)
  assert.deepEqual(await new Session().restore(), state.user)
  assert.equal(codes, 1)
  assert.equal(calls.length, 3)
  info.envVersion = 'trial'
  assert.equal(await new Session().restore(), null)
  assert.equal(calls.length, 3)
})

test('concurrent 401s including a late response renew once, only GET replays', async () => {
  await client.login()
  const sent = []
  respond = o => {
    if (o.header.Authorization !== 'Bearer token1') return false
    sent.push(o)
    return true
  }
  const reads = [client.request('/me'), client.request('/me'), client.request('/me')]
  const writes = ['POST', 'PUT', 'DELETE'].map(m => client.request('/x', m))
  writes.push(client.upload(file))
  const rejected = Promise.all(writes.map(p => assert.rejects(p, { kind: 'confirm' })))
  sent.slice(1).forEach(unauthorized)
  await rejected
  unauthorized(sent[0])
  const results = await Promise.all(reads)
  assert.ok(results.every(u => u.id === owner))
  assert.equal(codes, 2)
  assert.equal(calls.filter(o => o.url.endsWith('/x')).length, 3)
  assert.equal(calls.filter(o => o.filePath).length, 1)
})

test('failed renewal and another 401 after replay are bounded', async () => {
  await client.login()
  respond = o => { unauthorized(o); return true }
  const results = await Promise.allSettled([client.request('/me'), client.request('/me')])
  assert.ok(results.every(r => r.status === 'rejected'))
  assert.equal(codes, 2)
  assert.equal(state.user, null)
  assert.ok(state.error)
  assert.equal(storage.size, 0)
  respond = null
  await client.login()
  respond = (o, path) => {
    if (!path.endsWith('/data')) return false
    unauthorized(o)
    return true
  }
  await assert.rejects(client.request('/data'), { status: 401 })
  assert.equal(codes, 4)
  assert.equal(state.user, null)
})

test('logout clears all observers immediately and ignores late A data and login', async () => {
  await client.login()
  const cache = client.accountCache()
  cache.set('courses', ['private'])
  let second
  client.subscribe(s => { second = s.user })
  const delayed = []
  respond = (o, path) => {
    if (path.endsWith('/auth/logout')) return false
    delayed.push(o)
    return true
  }
  const old = client.request('/me')
  const expired = client.request('/me')
  unauthorized(delayed[1])
  await settle()
  const leaving = client.logout()
  assert.equal(storage.size, 0)
  assert.equal(second, null)
  await leaving
  respond = null
  owner = '202'
  await client.login()
  delayed[0].success({ statusCode: 200, data: { id: '101' } })
  delayed[2].success({ statusCode: 200, data: {} })
  for (const p of [old, expired]) await assert.rejects(p, { kind: 'changed' })
  assert.equal(client.accountCache().get('courses'), undefined)
  assert.throws(() => cache.get('courses'), { kind: 'changed' })
  assert.throws(() => cache.set('courses', ['old']), { kind: 'changed' })
  assert.equal(second.id, owner)
  assert.equal(state.user.id, owner)
  assert.equal((await new Session().restore()).id, owner)
})

test('mismatched /me is discarded and the unverified ticket is revoked', async () => {
  respond = (o, path) => {
    if (!path.endsWith('/me')) return false
    o.success({ statusCode: 200, data: { id: '202', currentSemesterId: null } })
    return true
  }
  await assert.rejects(client.login(), { kind: 'changed' })
  assert.equal(state.user, null)
  assert.equal(storage.size, 0)
  assert.equal(calls.at(-1).url, base + '/api/v1/auth/logout')
})

test('already expired storage renews once before any protected request', async () => {
  await client.login()
  const saved = [...storage.values()][0]
  saved.expiresAt = '2020-01-01T00:00:00Z'
  const next = new Session()
  calls = []
  await Promise.all([next.restore(), next.restore(), next.request('/me')])
  assert.equal(codes, 2)
  assert.equal(calls.filter(o => o.header.Authorization === 'Bearer token1').length, 0)
})

test('a different identity on renewal never replays a request under B', async () => {
  await client.login()
  owner = '202'
  respond = (o, path) => {
    if (!path.endsWith('/private')) return false
    unauthorized(o)
    return true
  }
  await assert.rejects(client.request('/private'), { kind: 'changed' })
  assert.equal(storage.size, 0)
  assert.equal(calls.filter(o => o.url.endsWith('/private')).length, 1)
})

test('offline restore hides cached data and can retry, offline logout stays local', async () => {
  await client.login()
  respond = o => { o.fail({}); return true }
  const next = new Session()
  next.subscribe(s => { state = s })
  await assert.rejects(next.restore(), { kind: 'offline' })
  assert.equal(state.user, null)
  respond = null
  await next.login()
  assert.equal(codes, 1)
  respond = o => { o.fail({}); return true }
  await assert.rejects(next.logout(), { kind: 'offline' })
  assert.equal(storage.size, 0)
  assert.equal(state.user, null)
})

test('401, 429 and 5xx are distinct, no raw error text, fresh code on manual retry', async () => {
  for (const [statusCode, kind] of [[401, 'login'], [429, 'limit'], [503, 'service'], [500, 'service']]) {
    respond = o => { o.success({ statusCode, data: { message: 'secret-marker' } }); return true }
    await assert.rejects(client.login(), { kind })
    assert.ok(!state.error.includes('secret-marker'))
    assert.equal(state.busy, false)
  }
  assert.equal(codes, 4)
  respond = null
  await client.login()
  assert.equal(codes, 5)
})

test('upload follows multipart contract and does not replay network failures', async () => {
  await client.login()
  await assert.rejects(client.upload({ ...file, key: 'short' }), { kind: 'invalid' })
  for (const statusCode of [200, 202]) {
    respond = o => {
      assert.equal(o.url, base + '/api/v1/files')
      assert.equal(o.name, 'file')
      assert.deepEqual(o.formData, { courseId: file.courseId })
      assert.equal(o.header['Idempotency-Key'], file.key)
      assert.equal(o.header.Authorization, 'Bearer token1')
      o.success({ statusCode, data: '{"job":{"id":"211"}}' })
      return true
    }
    assert.equal((await client.upload(file)).job.id, '211')
  }
  respond = o => { o.fail({}); return true }
  await assert.rejects(client.upload(file), { kind: 'offline' })
  assert.equal(calls.filter(o => o.filePath).length, 3)
})
