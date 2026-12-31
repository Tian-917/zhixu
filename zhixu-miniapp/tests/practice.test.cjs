const { test, beforeEach, afterEach } = require('node:test')
const assert = require('node:assert/strict')

const storage = new Map()
let owner, cloud, offline, hold, requests, reconnect, storageFull
const event = (dataset = {}, value) => ({ currentTarget: { dataset }, detail: { value } })
const answer = text => event({}, text)
const tick = () => new Promise(resolve => setImmediate(resolve))
const key = (id = '5') => [...storage.keys()].find(k => k.endsWith(':practice:' + owner + ':' + id))

global.wx = {
  getAccountInfoSync: () => ({ miniProgram: { appId: 'practice', envVersion: 'develop' } }),
  getStorageSync: k => structuredClone(storage.get(k)),
  setStorageSync(k, v) {
    if (storageFull) throw Error('full')
    storage.set(k, structuredClone(v))
  },
  removeStorageSync: k => storage.delete(k),
  onNetworkStatusChange: fn => { reconnect = fn },
  offNetworkStatusChange: fn => { if (fn === reconnect) reconnect = null },
  getNetworkType: o => o.success({ networkType: 'none' }),
  login: o => o.success({ code: 'local' }),
  enableAlertBeforeUnload() {}, disableAlertBeforeUnload() {},
  request(o) {
    const path = new URL(o.url).pathname.slice('/api/v1'.length)
    const send = (data, statusCode = 200) => o.success({ data: structuredClone(data), statusCode })
    const user = { id: owner, currentSemesterId: null }
    if (path === '/auth/wechat') return send({ user, accessToken: 'token', expiresAt: new Date(Date.now() + 60000).toISOString() })
    if (path === '/me') return send(user)
    if (path === '/auth/logout') return send(null, 204)
    requests.push(o)
    if (offline) return o.fail()
    if (hold?.(o, send)) return
    const id = path.split('/')[2]
    if (o.method === 'GET') return send({ ...cloud, practice: { ...cloud.practice, id } })
    const p = cloud.practice
    if (p.status !== 'IN_PROGRESS') return send({ code: 'STATE_CONFLICT' }, 409)
    if (path.endsWith('/position')) {
      if (o.header['If-Match'] !== '"' + p.revision + '"') return send({ code: 'VERSION_CONFLICT' }, 412)
      p.currentPosition = o.data.position
      p.revision++
      return send(p)
    }
    const item = cloud.items.find(i => i.id === path.split('/').pop())
    if (item.answerRevision !== o.data.expectedRevision) return send({ code: 'ANSWER_VERSION_CONFLICT' }, 409)
    item.answer = o.data.answer
    send({ itemId: item.id, answer: item.answer, answerRevision: ++item.answerRevision, practiceRevision: ++p.revision })
  },
}
require('../dist/api/origins').origins.develop = 'https://unit.example.org'
const { session } = require('../dist/api/session')
const opened = []
async function open(id = '5') {
  let page
  global.Page = config => { page = config }
  const path = require.resolve('../dist/pages/practice-session/index')
  delete require.cache[path]
  require(path)
  page.setData = data => Object.assign(page.data, structuredClone(data))
  opened.push(page)
  await page.onLoad({ id })
  return page
}

beforeEach(async () => {
  owner = '41'
  storage.clear()
  requests = []
  hold = null
  offline = storageFull = false
  cloud = {
    practice: { id: '5', status: 'IN_PROGRESS', currentPosition: 1, revision: 1, answeredCount: 0, paperTitle: '样卷' },
    items: ['19', '11', '13'].map((id, i) => ({
      id, type: 'SHORT', position: i + 1, options: [], answer: null, answerRevision: 0,
    })),
  }
  await session.login()
})
afterEach(async () => {
  for (const page of opened.splice(0)) page.onUnload()
  await session.logout()
})

test('rapid navigation and edits during a slow write keep the newest text and position', async () => {
  const page = await open()
  let release
  hold = (o, send) => {
    hold = null
    release = () => {
      Object.assign(cloud.items[0], { answer: o.data.answer, answerRevision: 1 })
      send({ itemId: '19', answer: o.data.answer, answerRevision: 1, practiceRevision: ++cloud.practice.revision })
    }
    return true
  }
  page.input(answer('旧值'))
  page.step(event({ step: 1 }))
  page.input(answer('第二题'))
  page.pick(event({ index: 0 }))
  page.input(answer('新值'))
  page.pick(event({ index: 2 }))
  page.input(event({ id: '19' }, '迟到的输入'))
  assert.equal(page.data.form.text, '')
  assert.deepEqual(page.data.cards.map(i => i.state), ['待同步', '待同步', '未答'])
  release()
  await page.save()
  assert.deepEqual(cloud.items.map(i => i.answer?.text), ['新值', '第二题', undefined])
  assert.equal(cloud.practice.currentPosition, 3)
  assert.equal(cloud.items[0].answerRevision, 2)
  assert.equal(page.data.pending, 0)
  assert.equal(key(), undefined)
})

test('background offline, reopen, reconnect and check unanswered items without submitting', async () => {
  const page = await open()
  page.input(answer('已确认'))
  await page.save()
  offline = true
  page.jump(1)
  page.input(answer('断网暂存'))
  page.onHide()
  await page.checkSubmit()
  assert.match(page.data.review, /待同步/)
  assert.equal(storage.get(key()).position.to, 2)
  page.onUnload()
  const other = await open('6')
  assert.equal(other.data.item, null)
  other.onUnload()
  const resumed = await open()
  assert.equal(resumed.data.offline, true)
  assert.equal(resumed.data.form.text, '断网暂存')
  assert.equal(resumed.data.cards[0].state, '已答')
  offline = false
  reconnect({ isConnected: true })
  await tick()
  assert.equal(key(), undefined)
  assert.equal(cloud.practice.currentPosition, 2)
  await resumed.checkSubmit()
  assert.match(resumed.data.review, /未答 1 题/)
  resumed.missed()
  await resumed.save()
  assert.equal(resumed.data.index, 2)
  assert.equal(requests.some(o => o.url.endsWith('/submit')), false)
})

test('edits invalidate confirmation, stale submit reloads and requires explicit reconfirmation', async () => {
  const page = await open()
  await page.checkSubmit()
  page.input(answer('   '))
  await page.submit()
  assert.equal(requests.some(o => o.url.endsWith('/submit')), false)
  await page.checkSubmit()
  assert.equal(cloud.items[0].answer, null)
  const checked = page.data.checked
  hold = (o, send) => {
    if (!o.url.endsWith('/submit')) return false
    assert.deepEqual(o.data, { expectedRevision: checked, acceptUnanswered: true })
    Object.assign(cloud.items[0], { answer: { text: '已在另一端作答' }, answerRevision: 2 })
    cloud.practice.revision++
    send({ code: 'ANSWER_VERSION_CONFLICT' }, 409)
    return true
  }
  await page.submit()
  assert.equal(page.data.form.text, '已在另一端作答')
  assert.equal(page.data.checked, 0)
  assert.match(page.data.error, /核对/)
  await page.submit()
  assert.equal(requests.filter(o => o.url.endsWith('/submit')).length, 1)
})

test('a late receipt after logout cannot redirect the next account or expose answers', async () => {
  const page = await open()
  await page.checkSubmit()
  let release, redirected = false
  wx.redirectTo = () => { redirected = true }
  hold = (o, send) => {
    release = () => send({ id: '1', practiceId: '5' })
    return true
  }
  const pending = page.submit()
  await tick()
  await session.logout()
  release()
  await pending
  assert.equal(redirected, false)
  assert.equal(page.data.item, null)
  delete wx.redirectTo
})

test('conflict keeps both answers until explicit remote or local choice, including a clear', async () => {
  const page = await open()
  page.input(answer('本机'))
  Object.assign(cloud.items[0], { answer: { text: '异地' }, answerRevision: 1 })
  await page.checkSubmit()
  assert.equal(page.data.remote, '异地')
  assert.equal(page.data.form.text, '本机')
  assert.match(page.data.review, /冲突/)
  await page.resolve(event({ use: 'remote' }))
  assert.equal(page.data.form.text, '异地')
  page.input(answer(''))
  Object.assign(cloud.items[0], { answer: { text: '异地2' }, answerRevision: 2 })
  await page.save()
  assert.equal(page.data.conflict, true)
  await page.resolve(event({ use: 'local' }))
  assert.equal(cloud.items[0].answer, null)
  assert.equal(cloud.items[0].answerRevision, 3)
  assert.equal(page.data.message, '未答')
})

test('late acknowledgement after logout cannot alter another user or overwrite a later response', async () => {
  const page = await open()
  let late
  hold = (o, send) => {
    late = () => send({ itemId: '19', answer: o.data.answer, answerRevision: 1, practiceRevision: 2 })
    return true
  }
  page.input(answer('甲'))
  const old = page.save()
  await session.logout()
  assert.equal(page.data.item, null)
  const a = key()
  hold = null
  owner = '42'
  await session.login()
  await tick()
  assert.equal(page.data.form.text, '')
  page.input(answer('乙'))
  await page.save()
  late()
  await old
  assert.equal(page.data.form.text, '乙')
  assert.equal(storage.get(a).edits['19'].answer.text, '甲')
  assert.equal(key(), undefined)
})

test('timeout followed by cold re-login reconciles persisted edits with server revisions', async () => {
  const page = await open()
  page.input(answer('恢复'))
  offline = true
  await page.save()
  page.onUnload()
  await session.logout()
  offline = false
  await session.login()
  const next = await open()
  assert.equal(next.data.form.text, '恢复')
  assert.equal(cloud.items[0].answerRevision, 1)
  assert.equal(key(), undefined)
  next.input(answer('收到但回执丢失'))
  offline = true
  await next.save()
  next.onUnload()
  offline = false
  Object.assign(cloud.items[0], { answer: { text: '收到但回执丢失' }, answerRevision: 2 })
  const restored = await open()
  assert.equal(restored.data.pending, 0)
  assert.equal(cloud.items[0].answerRevision, 2)
})

test('empty response, storage failure and submitted session cannot be treated as editable saved work', async () => {
  const items = cloud.items
  cloud.items = []
  const page = await open()
  assert.equal(page.data.item, null)
  assert.ok(page.data.error)
  cloud.items = items
  await page.load()
  storageFull = offline = true
  page.input(answer('不可丢'))
  await page.checkSubmit()
  assert.equal(page.data.storageFailed, true)
  assert.match(page.data.review, /待同步/)
  storageFull = offline = false
  cloud.practice.status = 'SUBMITTED'
  await page.save()
  assert.equal(page.data.locked, true)
  const count = requests.length
  page.input(answer('迟到写'))
  await page.save()
  assert.equal(requests.length, count)
})

test('an old page receives revision 1 after the reopened page has already saved revision 2', async () => {
  const original = await open()
  let release
  hold = (o, send) => {
    hold = null
    Object.assign(cloud.items[0], { answer: o.data.answer, answerRevision: 1 })
    cloud.practice.revision++
    release = () => send({ itemId: '19', answer: o.data.answer, answerRevision: 1, practiceRevision: 2 })
    return true
  }
  original.input(answer('版本一'))
  const delayed = original.save()
  original.onUnload()
  const current = await open()
  assert.equal(current.data.pending, 0)
  current.input(answer('版本二'))
  await current.save()
  current.input(answer('本机待发'))
  release()
  await delayed
  assert.equal(current.data.item.answerRevision, 2)
  assert.equal(current.data.form.text, '本机待发')
  assert.equal(storage.get(key()).edits['19'].base, 2)
  assert.equal(cloud.items[0].answer.text, '版本二')
})

test('two practices can keep independent pending edits and offline preflight cannot claim success', async () => {
  const one = await open()
  offline = true
  await one.checkSubmit()
  assert.doesNotMatch(one.data.review, /已同步/)
  one.input(answer('第一份'))
  one.onUnload()
  offline = false
  const two = await open('6')
  assert.equal(two.data.form.text, '')
  two.input(answer('第二份'))
  assert.equal(storage.get(key()).edits['19'].answer.text, '第一份')
  assert.equal(storage.get(key('6')).edits['19'].answer.text, '第二份')
})
