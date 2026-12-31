const assert = require('node:assert/strict')
const { change, Creation, list } = require('../dist/api/academic')
const create = body => new Creation().submit('/exams', body)
const put = (path, body, revision) => change(path, 'PUT', body, revision)
const rejects = (promise, status, code) => assert.rejects(promise, { status, code })

function page(name) {
  let config
  global.Page = options => { config = options }
  const path = require.resolve('../dist/pages/' + name + '/index')
  delete require.cache[path]
  require(path)
  config.setData = data => Object.assign(config.data, data)
  return config
}

exports.exercise = async session => {
  const read = path => session.request(path)
  const next = () => read('/exams/next')
  const empty = { upcomingExam: null, ongoingExams: [] }
  assert.deepEqual(await next(), empty)
  const [math, lab] = await list('/courses')
  const base = { title: '高数期末', courseId: math.id, location: '东楼', seat: 'A08', note: '学生证',
    startsAt: '2090-01-01T01:00:00Z', endsAt: '2090-01-01T03:00:00Z' }
  await rejects(create({ ...base, endsAt: base.startsAt }), 422, 'INVALID_CONTENT')
  await rejects(create({ ...base, reviewPaperId: '99' }), 404, 'NOT_FOUND')
  await rejects(create({ ...base, startsAt: '2090-01-01T09:00:00+08:00' }), 400, 'VALIDATION_ERROR')
  await rejects(read('/exams?month=2090-13'), 400, 'VALIDATION_ERROR')
  const past = await create({ ...base, startsAt: '2000-12-31T15:00:00Z', endsAt: '2000-12-31T16:00:00Z' })
  assert.equal(past.status, 'ENDED')
  assert.deepEqual(await next(), empty)
  assert.equal((await list('/exams?month=2001-01')).length, 0)
  const first = await create(base)
  const path = '/exams/' + first.id
  const edited = await put(path, { seat: 'A09' }, 1)
  assert.equal(edited.overlaps, false)
  assert.equal(edited.note, '学生证')
  await rejects(put(path, { note: null }, 1), 412, 'VERSION_CONFLICT')
  const second = await create({ ...base, title: '实验', courseId: lab.id, startsAt: base.endsAt,
    endsAt: '2090-01-01T04:00:00Z' })
  assert.equal(second.overlaps, false)
  const secondPath = '/exams/' + second.id
  const form = page('exam')
  form.id = second.id
  await form.load()
  form.edit()
  form.setData({ startTime: '10:59' })
  await form.save()
  assert.equal(form.data.conflicts.length, 1)
  assert.ok(form.data.conflicts[0].includes(math.name))
  assert.match(form.data.conflicts[0], /高数期末.*09:00.*11:00/)
  assert.equal((await read(secondPath)).startsAt, base.endsAt)
  assert.equal(form.data.startTime, '10:59')
  await Promise.all([form.confirmOverlap(), form.confirmOverlap()])
  assert.equal(form.data.error, '')
  assert.equal(form.data.exam.revision, 2)
  assert.equal(form.data.exam.overlaps, true)
  assert.equal((await read(path)).overlaps, true)
  assert.equal((await next()).upcomingExam.id, first.id)
  const cancel = { currentTarget: { dataset: { action: 'cancel' } } }
  wx.showModal = opts => opts.success({ confirm: true })
  await form.remove(cancel)
  assert.equal(form.data.exam.status, 'CANCELLED')
  assert.equal((await read(path)).overlaps, false)
  await form.save()
  assert.equal(form.data.conflicts.length, 1)
  await form.confirmOverlap()
  assert.equal(form.data.exam.status, 'UPCOMING')
  const remove = { currentTarget: { dataset: { action: 'delete' } } }
  wx.showModal = opts => opts.success({ confirm: false })
  await form.remove(remove)
  assert.equal((await read(secondPath)).revision, 4)
  wx.showModal = opts => opts.success({ confirm: true })
  await form.remove(remove)
  await rejects(read(secondPath), 404, 'NOT_FOUND')
  assert.equal((await read('/courses/' + lab.id)).id, lab.id)
  const course = await read('/courses/' + math.id)
  await put('/courses/' + math.id, { archived: true }, course.revision)
  assert.deepEqual(await next(), empty)
  assert.equal((await read(path)).courseId, math.id)
  await rejects(create(base), 409, 'STATE_CONFLICT')
  await put('/courses/' + math.id, { archived: false }, course.revision + 1)
  const across = await create({ ...base, title: '跨年', startsAt: '2089-12-31T15:00:00Z', endsAt: '2089-12-31T16:01:00Z' })
  const calendar = page('exams')
  calendar.setData({ monthly: true, day: '2090-01-01', month: '2090-01', courseId: math.id })
  await calendar.load()
  assert.equal(calendar.data.error, '')
  assert.equal(calendar.data.days.find(d => d.number === 1).count, 2)
  assert.deepEqual(calendar.data.rows.map(r => r.id), [across.id, first.id])
  assert.equal(calendar.data.rows[1].course, '/pages/course/index?id=' + math.id + '&examId=' + first.id)
  assert.equal((await list('/exams?month=2089-12'))[0].id, across.id)
  const one = await read('/exams?limit=1')
  const cursor = '?cursor=' + encodeURIComponent(one.nextCursor)
  assert.equal((await read('/exams' + cursor)).items[0].id, across.id)
  await rejects(read('/exams' + cursor + '&status=UPCOMING'), 400, 'INVALID_CURSOR')
  assert.equal((await next()).upcomingExam.id, across.id)
  const home = page('home')
  await home.refreshExams()
  assert.equal(home.data.exams[0].id, across.id)
  assert.equal(home.data.upcoming, true)
  home.onHide()
  const add = form
  add.id = ''
  add.date = '2090-01-01'
  await add.load()
  add.setData({ course: 0, title: '补考', startDay: '2090-01-01', endDay: '2090-01-01',
    startTime: '10:59', endTime: '12:00' })
  await add.save()
  assert.equal(add.data.conflicts.length, 1)
  assert.equal((await list('/exams')).length, 3)
  add.input({ currentTarget: { dataset: { field: 'startTime' } }, detail: { value: '11:00' } })
  assert.deepEqual(add.data.conflicts, [])
  await Promise.all([add.save(), add.save()])
  assert.equal(add.data.exam.overlaps, false)
  assert.equal(add.data.exam.revision, 1)
  assert.equal((await list('/exams')).length, 4)
  return async () => {
    assert.deepEqual(await next(), empty)
    assert.deepEqual(await list('/exams?month=2090-01'), [])
    await rejects(read(path), 404, 'NOT_FOUND')
    await rejects(read('/exams?courseId=' + math.id), 404, 'NOT_FOUND')
    await rejects(read('/exams' + cursor), 400, 'INVALID_CURSOR')
    await rejects(create(base), 404, 'NOT_FOUND')
    await rejects(put(path, { cancelled: true }, 2), 404, 'NOT_FOUND')
    await rejects(change(path, 'DELETE', undefined, 2), 404, 'NOT_FOUND')
  }
}
