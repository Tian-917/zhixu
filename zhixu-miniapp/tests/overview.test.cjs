const test = require('node:test')
const assert = require('node:assert/strict')

global.wx = { getAccountInfoSync: () => ({ miniProgram: { appId: 'test', envVersion: 'develop' } }) }
const { session } = require('../dist/api/session')
function homePage() {
  let page
  global.Page = config => { page = config }
  const path = require.resolve('../dist/pages/home/index')
  delete require.cache[path]
  require(path)
  page.setData = patch => Object.assign(page.data, patch)
  session.accountCache = () => ({ owner: '1', check() {} })
  return page
}

const empty = { today: '2027-03-01', semesterId: null, lessons: [], week: 0, upcomingExam: null,
  ongoingExams: [], todos: [], resumePractice: null, paperProgress: [] }

test('Shanghai midnight refreshes home with no exam, and hidden pages cancel timers', async t => {
  const page = homePage()
  let calls = 0
  session.request = async path => {
    assert.equal(path, '/home')
    return ++calls === 1 ? empty : { ...empty, today: '2027-03-02', semesterId: '11', week: 1 }
  }
  t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: Date.parse('2027-03-01T15:59:58Z') })
  await page.refresh()
  assert.match(page.data.message, /学期/)
  t.mock.timers.tick(1900)
  assert.equal(calls, 1)
  t.mock.timers.tick(400)
  await Promise.resolve()
  assert.equal(calls, 2)
  assert.equal(page.data.date, '2027-03-02')
  assert.equal(page.data.message, '')
  page.onHide()
  t.mock.timers.tick(86400000)
  assert.equal(calls, 2)
})

test('a late home response cannot replace a newer semester or repopulate a hidden account', async () => {
  const page = homePage()
  const requests = []
  session.request = () => new Promise(resolve => requests.push(resolve))
  const stale = page.refresh()
  const recent = page.refresh()
  requests[1]({ ...empty, semesterId: '12', week: 2 })
  await recent
  requests[0]({ ...empty, semesterId: '11', week: 1 })
  await stale
  assert.equal(page.data.week, 2)
  const hidden = page.refresh()
  page.onHide()
  requests[2]({ ...empty, week: 3 })
  await hidden
  assert.equal(page.data.week, 2)
})

test('failed target lookup never detaches an existing task, retry restores the selected paper', async () => {
  let page, offline = true, writes = 0
  global.Page = config => { page = config }
  require('../dist/pages/edit-todo/index')
  page.setData = patch => Object.assign(page.data, patch)
  const api = require('../dist/api/http')
  session.request = async (path, method) => {
    if (method) { writes++; return }
    if (path === '/todos/42') return { id: '42', title: '高数复习', courseId: '1', paperId: '9', revision: 1 }
    if (path.startsWith('/courses?')) return { items: [{ id: '1', name: '高数' }] }
    if (path.startsWith('/papers?')) {
      if (offline) throw new api.ApiError('offline')
      return { items: [{ id: '9', courseId: '1', status: 'ACTIVE', currentVersionId: '10', title: '期末' }] }
    }
    return { items: [] }
  }
  await page.onLoad({ id: '42' })
  assert.match(page.data.error, /无网络/)
  await page.save()
  assert.equal(writes, 0)
  offline = false
  await page.load()
  assert.equal(page.data.ready, true)
  const selected = () => page.data.targets[page.data.target].paperId
  assert.equal(selected(), '9')
  const pick = value => page.input({ currentTarget: { dataset: { field: 'course' } }, detail: { value } })
  await pick('1')
  assert.equal(selected(), '9')
  await pick('0')
  assert.equal(selected(), null)
})
