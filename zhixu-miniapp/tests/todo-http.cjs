// Compiled miniapp code, real loopback HTTP and the isolated database from WechatLoginIT.
const assert = require('node:assert/strict')
const { change, Creation, list } = require('../dist/api/academic')
const create = (path, data) => new Creation().submit(path, data)
const put = (path, data, revision) => change(path, 'PUT', data, revision)
const remove = (path, revision) => change(path, 'DELETE', undefined, revision)
const rejects = (promise, status, code) => assert.rejects(promise, { status, code })
const tap = id => ({ currentTarget: { dataset: { id } } })

function page(name) {
  let config
  global.Page = options => { config = options }
  require('../dist/pages/' + name + '/index')
  config.setData = data => Object.assign(config.data, data)
  return config
}

exports.beforeSemester = async session => {
  const form = page('edit-todo')
  const todos = page('todos')
  let back = 0
  wx.navigateBack = () => back++
  await form.load()
  assert.equal(form.data.ready, true)
  form.setData({ title: '独立待办', note: '备注', priority: 2 })
  await form.save()
  assert.equal(back, 1)
  await todos.load()
  assert.equal(todos.data.rows.length, 1)
  const first = todos.data.rows[0]
  assert.equal(first.high, true)
  assert.equal(first.due, '无期限')
  await Promise.all([todos.toggle(tap(first.id)), todos.toggle(tap(first.id))])
  assert.equal(todos.data.rows.length, 0)
  todos.setData({ filter: todos.data.views.findIndex(v => v.key === 'COMPLETED') })
  await todos.load()
  assert.equal(todos.data.rows[0].revision, 2)
  await todos.toggle(tap(first.id))
  form.id = first.id
  await form.load()
  assert.equal(form.data.todo.revision, 3)
  assert.equal(form.data.note, '备注')
  wx.showModal = opts => opts.success({ confirm: false })
  await form.remove()
  assert.equal(back, 1)
  wx.showModal = opts => opts.success({ confirm: true })
  await form.remove()
  assert.equal(back, 2)
  await rejects(session.request('/todos/' + first.id), 404, 'NOT_FOUND')
  return form
}

exports.exercise = async (session, form) => {
  const courseId = (await list('/courses'))[0].id
  const read = path => session.request(path)
  const byCourse = '/todos?courseId=' + courseId
  const all = () => list(byCourse + '&view=ALL')
  const template = { title: '每周任务', courseId }
  await rejects(create('/todos', { ...template, paperId: '99' }), 404, 'NOT_FOUND')
  await rejects(create('/todos', { title: '无课程', wrongItemId: '1' }), 422, 'INVALID_CONTENT')
  await rejects(create('/todos', { ...template, dueAt: '2090-01-01T10:00:00+08:00' }), 400, 'VALIDATION_ERROR')
  await rejects(create('/todo-series', { template, firstDate: '2090-01-01', localTime: '20:00',
    lastDate: '2089-12-31' }), 422, 'INVALID_CONTENT')
  form.id = ''
  await form.load()
  form.setData({ title: template.title, course: 1, dated: true, weekly: true, date: '2090-01-01', time: '20:00' })
  await form.save()
  const [a] = await all()
  assert.equal(a.dueAt, '2090-01-01T12:00:00Z')
  const path = '/todos/' + a.id
  const old = '/todo-series/' + a.seriesId
  const done = { completed: true }
  await put(path, done, 1)
  const [b] = await all()
  await put('/todos/' + b.id, done, 1)
  await put(path, { completed: false }, 2)
  const page = await read(byCourse + '&limit=1')
  assert.equal(page.items[0].id, a.id)
  const cursor = '&cursor=' + page.nextCursor
  assert.equal((await read(byCourse + cursor)).items[0].dueAt, '2090-01-15T12:00:00Z')
  await rejects(read(byCourse + '&view=ALL' + cursor), 400, 'INVALID_CURSOR')
  const boundary = '?fromOccurrenceAt=' + encodeURIComponent(a.occurrenceAt)
  await rejects(put(old + boundary, { lastDate: '2089-01-01' }, 1), 422, 'INVALID_CONTENT')
  assert.equal((await all()).length, 3)
  form.id = a.id
  await form.load()
  form.setData({ following: true, title: '调整', time: '21:00', lastDate: '2090-01-15' })
  await form.save()
  assert.equal(form.data.error, '')
  const [newA, newC, savedB] = await all()
  assert.equal((await all()).length, 3)
  assert.equal(newA.title, '调整')
  assert.notEqual(newA.seriesId, a.seriesId)
  assert.equal(newC.dueAt, '2090-01-15T13:00:00Z')
  assert.equal(savedB.id, b.id)
  assert.ok(savedB.completedAt)
  assert.equal(savedB.title, template.title)
  await rejects(put(old + boundary, { localTime: '09:00' }, 1), 412, 'VERSION_CONFLICT')
  await rejects(read(path), 404, 'NOT_FOUND')
  await put('/todos/' + newC.id, done, 1)
  assert.equal((await all()).length, 3)
  form.id = newA.id
  await form.load()
  form.setData({ following: true })
  await form.remove()
  assert.equal((await all()).length, 2)
  assert.equal((await list(byCourse)).length, 0)
  const series = await create('/todo-series', { template, firstDate: '2091-01-01', localTime: '08:00' })
  const [head] = await list(byCourse)
  const coursePath = '/courses/' + courseId
  const course = await read(coursePath)
  const archived = await put(coursePath, { archived: true }, course.revision)
  await rejects(create('/todos', template), 409, 'STATE_CONFLICT')
  await put('/todos/' + head.id, done, 1)
  assert.equal((await list(byCourse)).length, 0)
  await put(coursePath, { archived: false }, archived.revision)
  const [resumed] = await list(byCourse)
  assert.equal(resumed.dueAt, '2091-01-08T00:00:00Z')
  await remove('/todos/' + resumed.id, 1)
  const [next] = await list(byCourse)
  assert.equal(next.dueAt, '2091-01-15T00:00:00Z')
  return async () => {
    const todo = '/todos/' + next.id
    const group = '/todo-series/' + series.id
    assert.deepEqual(await list('/todos?view=ALL'), [])
    for (const p of [todo, group, byCourse]) await rejects(read(p), 404, 'NOT_FOUND')
    await rejects(put(todo, done, 1), 404, 'NOT_FOUND')
    await rejects(remove(todo, 1), 404, 'NOT_FOUND')
    await rejects(remove(group + boundary, 1), 404, 'NOT_FOUND')
    await rejects(create('/todos', template), 404, 'NOT_FOUND')
  }
}
