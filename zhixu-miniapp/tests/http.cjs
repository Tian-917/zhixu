// Executed by WechatLoginIT with its loopback port and single-use test codes.
const assert = require('node:assert/strict')
const port = Number(process.argv[2])
assert.ok(Number.isInteger(port) && port > 0 && port <= 65535)
const codes = require('node:fs').readFileSync(0, 'utf8').trim().split(/\s+/)
const store = new Map()
const calls = []
global.wx = {
  getAccountInfoSync: () => ({ miniProgram: { appId: 'test', envVersion: 'develop' } }),
  getStorageSync: k => store.get(k),
  setStorageSync: (k, v) => store.set(k, v),
  removeStorageSync: k => store.delete(k),
  login: o => o.success({ code: codes.shift() }),
  request: async ({ url, method, header, data, success }) => {
    const response = await fetch(url, {
      method, headers: { ...header, 'Content-Type': 'application/json' },
      body: JSON.stringify(data), redirect: 'error', signal: AbortSignal.timeout(5000),
    })
    calls.push([method, new URL(url).pathname, response.status])
    success({ statusCode: response.status, data: await response.text() })
  },
}
require('../dist/api/origins').origins.develop = 'http://127.0.0.1:' + port
const { session, Session } = require('../dist/api/session')

async function run() {
  const a = await session.login()
  assert.equal(a.currentSemesterId, null)
  const restored = new Session()
  assert.deepEqual(await restored.restore(), a)
  await restored.logout()
  assert.equal(store.size, 0)
  // The first client still holds the revoked token.
  const results = await Promise.all([session.request('/me'), session.request('/me')])
  for (const result of results) assert.deepEqual(result, a)
  const todos = require('./todo-http.cjs')
  const form = await todos.beforeSemester(session)
  const verifyIsolation = await require('./academic-http.cjs').exercise(session)
  const verifyTodoIsolation = await todos.exercise(session, form)
  const verifyPaperIsolation = await require('./paper-http.cjs').exercise(session)
  const verifyDraftIsolation = await require('./draft-http.cjs').exercise(session)
  const verifyFiles = await require('./files-http.cjs').exercise(session)
  const verifyExamIsolation = await require('./exam-http.cjs').exercise(session)
  await session.logout()
  const b = await session.login()
  assert.notEqual(b.id, a.id)
  await verifyIsolation()
  await verifyTodoIsolation()
  await verifyExamIsolation()
  await verifyPaperIsolation()
  await verifyDraftIsolation()
  await verifyFiles()
  await session.logout()
  assert.equal(codes.length, 0)
  assert.equal(store.size, 0)
  assert.equal(calls.filter(([, , status]) => status === 401).length, 2)
  assert.equal(calls.filter(([, path]) => path === '/api/v1/auth/wechat').length, 3)
  assert.equal(calls.filter(([, path, status]) => path.endsWith('/logout') && status === 204).length, 3)
}
run().catch(error => {
  console.error(error.name, error.code, error.status, error.stack.split('\n').filter(line => line.includes('at ')))
  process.exitCode = 1
})
