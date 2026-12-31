const { test } = require('node:test')
const assert = require('node:assert/strict')
global.wx = { getAccountInfoSync: () => ({ miniProgram: { appId: 'test', envVersion: 'develop' } }) }
const { session } = require('../dist/api/session')
const { ApiError } = require('../dist/api/http')
let page
global.Page = config => { page = config }
require('../dist/pages/files/index')
page.setData = data => Object.assign(page.data, data)
session.accountCache = () => ({ check() {} })

function setup() {
  page.onLoad({ courseId: '1' })
  page.setData({ selected: 0, current: null })
  wx.requirePrivacyAuthorize = o => o.success()
  wx.chooseMessageFile = o => {
    assert.equal(o.count, 1)
    assert.equal(o.type, 'file')
    assert.ok(o.extension.includes('docx'))
    o.success({ tempFiles: [{ name: '自编.docx', size: 256, path: 'wx-temp' }] })
  }
  wx.uploadFile = () => {}
}

test('privacy denial, cancellation and local size checks do not submit a file', async () => {
  setup()
  let uploads = 0
  session.upload = () => { uploads++ }
  wx.requirePrivacyAuthorize = o => o.fail()
  await page.choose()
  assert.match(page.data.error, /隐私授权/)
  setup()
  wx.chooseMessageFile = o => o.fail({ errMsg: 'chooseMessageFile:fail cancel' })
  await page.choose()
  assert.match(page.data.notice, /取消/)
  wx.chooseMessageFile = o => o.success({ tempFiles: [{ name: 'too.pdf', size: 5242881 }] })
  await page.choose()
  assert.match(page.data.error, /5 MiB/)
  assert.equal(uploads, 0)
})

test('explicit retry keeps the key and gives actionable file rejection messages', async () => {
  setup()
  const sent = []
  session.upload = async file => {
    sent.push(file)
    throw sent.length === 1 ? new ApiError('offline') : new ApiError('invalid', 422, '', 'ENCRYPTED_FILE')
  }
  await page.choose()
  assert.equal(page.data.retry, true)
  await page.retryUpload()
  assert.equal(sent[0].key, sent[1].key)
  assert.equal(sent[0].originalName, '自编.docx')
  assert.match(page.data.error, /加密/)
  assert.equal(page.data.retry, false)
})

test('abort uses the same request key and ignores late completion', async () => {
  setup()
  let finish, aborted, cancel, key
  session.upload = file => new Promise(resolve => {
    finish = resolve
    key = file.key
    file.started({ onProgressUpdate: fn => fn({ progress: 42 }), abort() { aborted = true } })
  })
  session.request = async (...args) => { cancel = args }
  const pending = page.choose()
  await new Promise(resolve => setImmediate(resolve))
  assert.equal(page.data.progress, 42)
  await page.cancel()
  assert.ok(aborted)
  assert.deepEqual(cancel, ['/files/upload', 'DELETE', undefined, { 'Idempotency-Key': key }])
  finish({ file: { id: '42' } })
  await pending
  assert.equal(page.data.current, null)
  assert.match(page.data.notice, /已取消/)
})

test('polling backs off, stops when hidden and discards late responses', async t => {
  setup()
  const timers = []
  t.mock.method(global, 'setTimeout', (fn, delay) => { timers.push({ fn, delay }); return timers.length })
  t.mock.method(global, 'clearTimeout', () => {})
  page.visible = true
  const current = { file: { expiresAt: '2027-01-01T00:00:00Z' }, job: { id: '2', status: 'QUEUED' } }
  session.request = async () => current
  page.showCurrent(current)
  assert.equal(timers[0].delay, 1000)
  await timers[0].fn()
  assert.equal(timers[1].delay, 2000)
  let finish
  session.request = () => new Promise(resolve => { finish = resolve })
  const pending = timers[1].fn()
  page.onHide()
  finish(undefined)
  await pending
  assert.equal(page.data.current, current)
  assert.equal(timers.length, 2)
})
