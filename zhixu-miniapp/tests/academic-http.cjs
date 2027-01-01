// Runs against the Spring Boot loopback server and an isolated MySQL schema.
const assert = require('node:assert/strict')
const { change, Creation, list, daily } = require('../dist/api/academic')
const slots = [
  { slotNo: 1, startsAt: '08:00', endsAt: '08:45' },
  { slotNo: 2, startsAt: '08:45', endsAt: '09:30' },
  { slotNo: 3, startsAt: '09:45', endsAt: '10:30' },
]
const term = { firstMonday: '2027-03-01', totalWeeks: 3, name: '春季', slots }
const create = (path, body) => new Creation().submit(path, body)
const put = (path, data, revision) => change(path, 'PUT', data, revision)
const remove = (path, revision) => change(path, 'DELETE', undefined, revision)
const rejects = (promise, status, code) => assert.rejects(promise, { status, code })

exports.exercise = async session => {
  const read = path => session.request(path)
  const day = date => read('/timetable?date=' + date)
  await rejects(day('2027-03-01'), 404, 'NO_CURRENT_SEMESTER')
  const addTerm = data => create('/semesters', { ...term, ...data })
  await rejects(addTerm({ firstMonday: '2027-03-02' }), 422, 'INVALID_MONDAY')
  await rejects(addTerm({ slots: [slots[0], { ...slots[1], startsAt: '08:44' }] }), 422, 'INVALID_SLOT')
  await rejects(addTerm({ slots: [{ ...slots[0], endsAt: '08:00' }] }), 422, 'INVALID_SLOT')
  const key = { 'Idempotency-Key': 'calendar-repeat-01' }
  const first = await session.request('/semesters', 'POST', term, key)
  assert.deepEqual(await session.request('/semesters', 'POST', term, key), first)
  await rejects(session.request('/semesters', 'POST', { ...term, name: '其他' }, key), 409, 'IDEMPOTENCY_CONFLICT')
  const semesterId = first.id
  const termPath = '/semesters/' + semesterId
  const select = semesterId => put('/me/current-semester', { semesterId })
  assert.equal((await select(semesterId)).currentSemesterId, semesterId)
  await select(semesterId)
  assert.equal((await read(termPath)).revision, 2)
  assert.equal((await list('/semesters'))[0].isCurrent, true)
  const math = await create('/courses', { semesterId, name: '高数', teacher: '王老师', location: '一教' })
  const lab = await create('/courses', { semesterId, name: '实验' })
  const path = '/courses/' + math.id
  const schedulePath = path + '/schedules'
  const slot = { weekday: 1, startSlot: 1, endSlot: 2, startWeek: 1, endWeek: 3, weekPattern: 'ODD' }
  const add = (values, course = math) => create('/courses/' + course.id + '/schedules', { ...slot, ...values })
  for (const values of [{ endSlot: 4 }, { startSlot: 3 }, { startSlot: 0 }]) {
    await rejects(add(values), 422, 'INVALID_SLOT')
  }
  for (const values of [{ endWeek: 4 }, { startWeek: 2, endWeek: 2 }, { startWeek: 3, endWeek: 1 }, { startWeek: 0 }]) {
    await rejects(add(values), 422, 'INVALID_WEEK')
  }
  await rejects(add({ weekday: 8 }), 400, 'VALIDATION_ERROR')
  const odd = await add({})
  const even = await add({ weekPattern: 'EVEN', location: '机房' }, lab)
  const adjacent = await add({ startSlot: 3, endSlot: 3 })
  const overlap = await add({ startSlot: 2 }, lab)
  const sunday = await add({ weekday: 7, weekPattern: 'ALL' })
  const saturday = await add({ weekday: 6, weekPattern: 'EVEN' })
  assert.equal((await list(schedulePath)).length, 4)
  const march1 = await day('2027-03-01')
  assert.equal(march1.week, 1)
  assert.deepEqual(march1.lessons.map(l => [l.scheduleId, l.conflictScheduleIds]), [
    [odd.id, [overlap.id]], [overlap.id, [odd.id]], [adjacent.id, []], [sunday.id, []],
  ])
  assert.equal(march1.lessons[0].endsAt, '09:30')
  assert.equal(march1.lessons[0].location, '一教')
  assert.equal(march1.lessons[3].onDate, '2027-03-07')
  const march8 = await day('2027-03-08')
  assert.equal(march8.week, 2)
  let pageView
  global.Page = options => { pageView = options }
  require('../dist/pages/schedule/index')
  pageView.setData = data => Object.assign(pageView.data, data)
  await pageView.load()
  assert.equal(pageView.data.term.id, semesterId)
  await pageView.showWeek('2027-03-08')
  assert.equal(pageView.data.week, 2)
  assert.deepEqual(pageView.data.days[0].lessons.map(l => l.scheduleId), [even.id])
  await pageView.showWeek('2027-02-28')
  assert.equal(pageView.data.outside, true)
  assert.deepEqual(march8, await read('/timetable?week=2'))
  assert.deepEqual(march8.lessons.map(l => l.scheduleId), [even.id, saturday.id, sunday.id])
  assert.equal(march8.lessons[0].location, '机房')
  assert.equal(march8.lessons[1].onDate, '2027-03-13')
  assert.equal((await day('2027-03-21')).week, 3)
  for (const date of ['2027-02-28', '2027-03-22']) await rejects(day(date), 422, 'OUTSIDE_TEACHING_WEEKS')
  await rejects(read('/timetable?date=2027-03-08&week=1'), 400, 'VALIDATION_ERROR')
  await rejects(put(termPath, { totalWeeks: 2 }, 2), 409, 'SCHEDULE_IN_USE')
  await rejects(put(termPath, { slots: slots.slice(0, 2) }, 2), 409, 'SCHEDULE_IN_USE')
  assert.equal((await daily('2027-03-01')).lessons.length, 3)
  await put(termPath, { slots: [{ ...slots[0], startsAt: '07:30' }, ...slots.slice(1)] }, 2)
  assert.equal((await daily('2027-03-01')).lessons[0].startsAt, '07:30')
  await put(path, { name: '微积分' }, 1)
  assert.equal((await daily('2027-03-01')).lessons[0].courseName, '微积分')
  const oddPath = '/schedules/' + odd.id
  await put(oddPath, { weekday: 3 }, 1)
  assert.equal((await daily('2027-03-01')).lessons.length, 2)
  assert.equal((await read(oddPath)).weekday, 3)
  await rejects(remove(oddPath, 1), 412, 'VERSION_CONFLICT')
  await remove(oddPath, 2)
  await rejects(read(oddPath), 404, 'NOT_FOUND')
  const page = await read('/courses?limit=1')
  const next = '?cursor=' + page.nextCursor
  assert.equal((await read('/courses' + next)).items[0].id, lab.id)
  await rejects(read('/courses' + next + '&status=ALL'), 400, 'INVALID_CURSOR')
  assert.deepEqual(await remove(path, 2), { archived: true })
  assert.equal((await list('/courses?status=ARCHIVED'))[0].id, math.id)
  assert.equal((await list(schedulePath)).length, 3)
  assert.equal((await daily('2027-03-01')).lessons.length, 1)
  await rejects(add({}), 409, 'STATE_CONFLICT')
  await put(path, { archived: false }, 3)
  const other = await addTerm({ name: '秋季', firstMonday: '2027-09-06' })
  const terms = await read('/semesters?limit=1')
  assert.equal(terms.items[0].id, other.id)
  assert.equal((await read('/semesters?cursor=' + terms.nextCursor)).items[0].id, semesterId)
  await select(other.id)
  assert.equal((await read('/home')).semesterId, other.id)
  assert.equal((await read('/timetable?week=1')).lessons.length, 0)
  await select(semesterId)
  assert.equal((await read('/home')).semesterId, semesterId)
  assert.deepEqual(await remove('/semesters/' + other.id, 3), { archived: false })
  const unassigned = { semesterId, name: '未排课' }
  const unused = await session.request('/courses', 'POST', unassigned, key)
  assert.deepEqual(await remove('/courses/' + unused.id, 1), { archived: false })
  await rejects(session.request('/courses', 'POST', unassigned, key), 410, 'RESOURCE_GONE')
  assert.deepEqual(await remove(termPath, 5), { archived: true })
  assert.equal((await read('/me')).currentSemesterId, null)
  assert.equal((await list('/courses')).length, 0)
  await rejects(select(semesterId), 409, 'STATE_CONFLICT')
  await put(termPath, { archived: false }, 6)
  await select(semesterId)
  assert.equal((await day('2027-03-08')).lessons.length, 3)
  return async () => {
    for (const p of [termPath, path, schedulePath, '/schedules/' + even.id, '/timetable?semesterId=' + semesterId]) {
      await rejects(read(p), 404, 'NOT_FOUND')
    }
    await rejects(select(semesterId), 404, 'NOT_FOUND')
    await rejects(remove(termPath, 8), 404, 'NOT_FOUND')
    await rejects(add({}), 404, 'NOT_FOUND')
    await rejects(read('/courses' + next), 400, 'INVALID_CURSOR')
    await rejects(daily('2027-03-01'), 404, 'NO_CURRENT_SEMESTER')
  }
}
