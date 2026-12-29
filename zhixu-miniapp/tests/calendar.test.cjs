const { test } = require('node:test')
const assert = require('node:assert/strict')
global.wx = {
  getAccountInfoSync: () => ({ miniProgram: { appId: 'calendar', envVersion: 'develop' } }),
  pageScrollTo() {},
}
const { session } = require('../dist/api/session')
const { today, offset, daily, change, Creation } = require('../dist/api/academic')
const { ApiError } = require('../dist/api/http')

function page(name) {
  let page
  global.Page = config => { page = config }
  require('../dist/pages/' + name + '/index')
  page.setData = data => Object.assign(page.data, data)
  return page
}

test('Shanghai calendar rolls over at UTC 16:00, including Sunday to Monday', () => {
  assert.equal(today(Date.parse('2027-03-07T15:59:59Z')), '2027-03-07')
  assert.equal(today(Date.parse('2027-03-07T16:00:00Z')), '2027-03-08')
  assert.equal(offset('2027-03-01', -1), '2027-02-28')
  assert.equal(offset('2028-02-28', 1), '2028-02-29')
})

test('a stale read finishing after an edit cannot cache its previous lesson', async () => {
  const cache = new Map()
  session.accountCache = () => cache
  const date = '2027-03-08'
  let release
  let reads = 0
  session.request = async (path, method) => {
    if (method === 'PUT') return
    if (++reads === 1) return new Promise(resolve => { release = resolve })
    return { week: 2, lessons: [{ onDate: date, courseName: '新课' }, { onDate: '2027-03-09' }] }
  }
  const late = daily(date)
  await change('/courses/1', 'PUT', { name: '新课' }, 1)
  release({ week: 2, lessons: [{ onDate: date, courseName: '旧课' }] })
  assert.deepEqual((await late).lessons, [{ onDate: date, courseName: '新课' }])
  assert.equal((await daily(date)).lessons[0].courseName, '新课')
  assert.equal(reads, 2)
  await daily('2027-03-09')
  assert.equal(reads, 3)
})

test('ambiguous create retry keeps the key and successful creates rotate it', async () => {
  const keys = []
  session.accountCache = () => new Map()
  session.request = async (_, method, body, headers) => {
    keys.push(headers['Idempotency-Key'])
    if (keys.length === 1) throw new ApiError('network')
  }
  const form = new Creation()
  const save = () => form.submit('/courses', { name: '数学', semesterId: '1' })
  await assert.rejects(save(), { kind: 'network' })
  await save()
  await save()
  assert.equal(keys[0], keys[1])
  assert.notEqual(keys[1], keys[2])
})

test('semester and course editors flag invalid fields before sending', () => {
  const term = page('semester')
  term.edit()
  term.setData({ name: '春季', firstMonday: '2027-03-02' })
  term.save()
  assert.match(term.data.error, /周一/)
  term.setData({ firstMonday: '2027-03-01' })
  term.data.slots[1].startsAt = '08:15'
  term.save()
  assert.match(term.data.error, /第 2 节/)
  const course = page('course')
  course.setData({ term: { totalWeeks: 3, slots: term.data.slots }, course: { id: '1' } })
  course.setData({ slotForm: { ...course.data.slotForm, startWeek: '2', endWeek: '2', pattern: 1 } })
  course.saveSlot()
  assert.match(course.data.error, /单双周/)
  course.setData({ slotForm: { ...course.data.slotForm, startSlot: '2', endSlot: '1' } })
  course.saveSlot()
  assert.match(course.data.error, /节/)
})

test('week view clears stale lessons outside the semester and names conflicts', async () => {
  const calendar = page('schedule')
  const lessons = ['高数', '线代'].map((courseName, i) => ({
    courseName, onDate: '2027-03-01', startsAt: '08:00', endsAt: '08:45',
    scheduleId: String(i), conflictScheduleIds: [String(1 - i)],
  }))
  session.request = async path => {
    if (path.endsWith('02-28')) throw new ApiError('invalid', 422, '', 'OUTSIDE_TEACHING_WEEKS')
    return { week: 1, firstDay: '2027-03-01', lessons }
  }
  calendar.setData({ term: { id: '1' } })
  await calendar.showWeek('2027-03-01')
  assert.equal(calendar.data.days.length, 7)
  assert.equal(calendar.data.days[6].date, '2027-03-07')
  let modal
  wx.showModal = options => { modal = options }
  calendar.conflict({ currentTarget: { dataset: { lesson: lessons[0] } } })
  assert.match(modal.content, /08:00–08:45  线代/)
  await calendar.showWeek('2027-02-28')
  assert.equal(calendar.data.outside, true)
  assert.deepEqual(calendar.data.days, [])
})
