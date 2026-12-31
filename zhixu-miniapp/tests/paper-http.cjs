const assert = require('node:assert/strict')
const { change, Creation, list } = require('../dist/api/academic')

function page(name) {
  let config
  global.Page = options => { config = options }
  const path = require.resolve('../dist/pages/' + name + '/index')
  delete require.cache[path]
  require(path)
  config.setData = data => Object.assign(config.data, data)
  return config
}
const event = (dataset, value) => ({ currentTarget: { dataset }, detail: { value } })
const rejects = (promise, status, code) => assert.rejects(promise, { status, code })
const create = (path, data) => new Creation().submit(path, data)
const put = (path, data, revision) => change(path, 'PUT', data, revision)

exports.exercise = async session => {
  let url
  const navigate = options => { url = options.url }
  Object.assign(wx, { navigateTo: navigate, redirectTo: navigate, navigateBack() {}, pageScrollTo() {},
    enableAlertBeforeUnload() {}, disableAlertBeforeUnload() {}, showModal: o => o.success({ confirm: true }) })
  global.getCurrentPages = () => [{}, {}]
  const read = path => session.request(path)
  const bank = page('bank')
  await bank.load()
  assert.deepEqual(bank.data.rows, [])
  const courseId = bank.data.targets[0].id
  bank.create(event({}, '0'))
  assert.equal(url, '/pages/paper-edit/index?courseId=' + courseId)
  const editor = page('paper-edit')
  await editor.onLoad({ courseId })
  const input = (field, value, index) => editor.input(event({ field, index }, value))
  const choice = (action, index) => editor.choice(event({ action, index }))
  input('title', '高数自测')
  input('instructions', '每题一分')
  await editor.chooseType(event({}, 0))
  await editor.save()
  assert.match(editor.data.error, /题干/)
  assert.deepEqual(await list('/papers'), [])
  input('stem', '2 的平方是多少？')
  input('body', '2', 0)
  input('body', '4', 1)
  choice('answer', 1)
  const key = editor.data.q.options[1].key
  choice('up', 1)
  input('explanation', '2 × 2')
  await editor.chooseType(event({}, 1))
  input('stem', '哪些是偶函数？')
  choice('add')
  for (const [i, text] of ['x²', 'x', 'cos(x)'].entries()) input('body', text, i)
  choice('answer', 0)
  choice('answer', 2)
  await editor.chooseType(event({}, 4))
  input('stem', '解释导数的几何意义。')
  editor.shift(event({ step: -1 }))
  editor.preview()
  assert.equal(editor.data.total, '3')
  assert.deepEqual(editor.data.rows.map(r => r.answer), ['A', '未提供答案', 'A、C'])
  assert.equal(editor.data.rows[1].selfReview, true)
  await Promise.all([editor.save(), editor.save()])
  assert.equal(editor.data.error, '')
  const id = editor.id
  assert.equal(url, '/pages/paper/index?id=' + id)
  const path = '/papers/' + id
  const draft = path + '/draft'
  const data = await read(draft)
  assert.equal(data.questions[0].options[0].body, '4')
  assert.deepEqual(data.questions[0].referenceAnswer.optionKeys, [key])
  assert.equal(data.questions[1].autoRule, null)
  assert.equal(data.questions[2].autoRule, 'SET_EQUAL')
  const body = { title: '另一份草稿', questions: data.questions.map(({ id, ...q }) => q) }
  const start = () => create('/practices', { paperId: id, mode: 'ORDERED' })
  await rejects(start(), 409, 'STATE_CONFLICT')
  await rejects(put(draft, body), 428, 'VERSION_REQUIRED')
  const [a, b] = body.questions[0].options
  for (const patch of [{ stem: '  ' }, { options: [a, a] }, { options: [a, b], referenceAnswer: { optionKeys: ['lost'] } },
    { referenceAnswer: { optionKeys: [a.key, b.key] } }, { maxScore: -1 }, { maxScore: 0 }, { maxScore: 1.005 },
    { position: 2 }, { position: 0 }, { position: 1.2 }, { type: 'TRUE_FALSE' }, { autoRule: 'SET_EQUAL' }]) {
    await assert.rejects(put(draft, { ...body, questions: [{ ...body.questions[0], ...patch }] }, 2),
      err => [400, 422].includes(err.status))
  }
  await rejects(put(draft, { ...body, questions: [body.questions[0], body.questions[0]] }, 2), 422, 'INVALID_CONTENT')
  assert.deepEqual(await read(draft), data)
  await bank.pick(event({ field: 'filter' }, 1))
  assert.deepEqual(bank.data.rows.map(r => r.id), [id])
  const detail = page('paper')
  detail.onLoad({ id })
  await detail.onShow()
  assert.equal(detail.data.self, 1)
  assert.equal(detail.data.summary, '单选 1　多选 1　简答 1')
  await Promise.all([detail.publish(), detail.publish()])
  assert.equal(detail.data.error, '')
  assert.equal(detail.data.reveal, false)
  const v1 = detail.data.paper.currentVersionId
  const first = path + '/versions/' + v1
  const original = await read(first)
  assert.equal(original.version.versionNo, 1)
  await detail.start()
  assert.match(url, /^\/pages\/practice-session\/index\?id=\d+$/)
  const run = page('practice-session')
  await run.onLoad({ id: url.split('=')[1] })
  assert.equal(run.data.count, 3)
  assert.equal(run.data.item.options[0].key, key)
  assert.doesNotMatch(JSON.stringify(await read(run.path)), /referenceAnswer|explanation|autoRule|source|2 × 2/)
  run.input(event({ key }))
  await run.save()
  assert.equal(run.data.item.answerRevision, 1)
  const answerPath = run.path + '/answers/' + run.data.item.id
  const replay = await put(answerPath, { expectedRevision: 0, answer: { optionKeys: [key] } })
  assert.equal(replay.answerRevision, 1)
  await rejects(put(answerPath, { expectedRevision: 0, answer: null }), 409, 'ANSWER_VERSION_CONFLICT')
  await rejects(put(answerPath, { expectedRevision: 1, answer: { optionKeys: ['lost'] } }), 422, 'INVALID_CONTENT')
  await run.step(event({ step: 1 }))
  assert.equal(run.data.item.selfReview, true)
  run.input(event({}, '切线斜率'))
  await run.save()
  const record = await read(run.path)
  assert.equal(record.practice.answeredCount, 2)
  assert.deepEqual(record.items[1].answer, { text: '切线斜率' })

  run.onUnload()
  detail.chooseMode(event({}, 1))
  await detail.start()
  const randomId = url.split('=')[1]
  const randomPath = '/practices/' + randomId
  const random = await read(randomPath)
  assert.equal(random.practice.mode, 'RANDOM')
  assert.deepEqual(random.items.map(i => i.position), [1, 2, 3])
  assert.deepEqual(random.items.map(i => i.stem).sort(), record.items.map(i => i.stem).sort())
  assert.doesNotMatch(JSON.stringify(random), /referenceAnswer|explanation|autoRule|source|2 × 2/)
  const position = randomPath + '/position'
  await rejects(put(position, { position: 2 }), 428, 'VERSION_REQUIRED')
  await rejects(put(position, { position: 4 }, 1), 422, 'INVALID_CONTENT')
  const practice = page('practice-session')
  await practice.onLoad({ id: randomId })
  practice.toggleCard()
  practice.pick(event({ index: 2 }))
  await practice.save()
  assert.equal(practice.data.index, 2)
  assert.equal(practice.data.moving, false)
  await rejects(put(position, { position: 1 }, 1), 412, 'VERSION_CONFLICT')
  practice.onUnload()
  const home = page('home')
  await home.refreshPractice()
  assert.equal(home.data.resume.id, randomId)
  const tab = page('practice')
  await tab.load()
  assert.equal(tab.data.rows[0].position, 3)
  const resume = page('practice-session')
  await resume.onLoad({ id: tab.data.rows[0].id })
  assert.equal(resume.data.item.id, random.items[2].id)
  assert.deepEqual((await read(randomPath)).items, random.items)
  await resume.checkSubmit()
  assert.match(resume.data.review, /未答 3 题/)
  // Use the compiled page and the live server for both sides of a lost connection.
  const short = random.items.findIndex(item => item.type === 'SHORT')
  resume.pick(event({ index: short }))
  await resume.save()
  resume.input(event({}, '已确认'))
  await resume.save()
  const request = wx.request
  const network = wx.getNetworkType
  try {
    wx.getNetworkType = o => o.success({ networkType: 'none' })
    wx.request = o => o.fail()
    resume.input(event({}, '离线修改'))
    resume.onHide()
    await resume.checkSubmit()
    assert.equal(resume.data.pending, 1)
    assert.match(resume.data.review, /待同步/)
    resume.onUnload()
  } finally {
    wx.request = request
    wx.getNetworkType = network
  }
  const cloud = await read(randomPath)
  assert.equal(cloud.items[short].answer.text, '已确认')
  await put(randomPath + '/answers/' + cloud.items[short].id,
    { answer: { text: '第二台设备' }, expectedRevision: 1 })
  const recovered = page('practice-session')
  await recovered.onLoad({ id: randomId })
  assert.equal(recovered.data.index, short)
  assert.equal(recovered.data.form.text, '离线修改')
  assert.equal(recovered.data.remote, '第二台设备')
  await recovered.resolve(event({ use: 'local' }))
  assert.equal(recovered.data.pending, 0)
  const updated = await read(randomPath)
  assert.equal(updated.items[short].answer.text, '离线修改')
  assert.equal(updated.items[short].answerRevision, 3)
  assert.deepEqual(updated.items.map(i => i.id), random.items.map(i => i.id))
  recovered.onUnload()
  detail.chooseMode(event({}, detail.data.modes.indexOf('只练简答题')))
  await detail.start()
  const typed = await read('/practices/' + url.split('=')[1])
  assert.equal(typed.practice.mode, 'BY_TYPE')
  assert.deepEqual(typed.items.map(i => [i.type, i.position]), [['SHORT', 1]])
  await rejects(create('/practices', { paperId: id, mode: 'BY_TYPE', type: 'ESSAY' }), 422, 'INVALID_CONTENT')
  const startKey = 'random-practice-step18'
  const retry = mode => change('/practices', 'POST', { paperId: id, mode }, undefined, startKey)
  const again = await retry('RANDOM')
  assert.deepEqual(await retry('RANDOM'), again)
  await assert.rejects(retry('ORDERED'), { status: 409 })

  const newer = page('paper-edit'), stale = page('paper-edit')
  await Promise.all([newer.onLoad({ id }), stale.onLoad({ id })])
  newer.input(event({ field: 'title' }, '高数修订'))
  newer.input(event({ field: 'stem' }, '2 × 2 等于几？'))
  newer.choice(event({ action: 'down', index: 0 }))
  newer.preview()
  assert.equal(newer.data.rows[0].answer, 'B')
  await newer.save()
  assert.equal(newer.data.error, '')
  stale.input(event({ field: 'title' }, '保留我的输入'))
  await stale.save()
  assert.match(stale.data.error, /更新/)
  assert.equal(stale.data.title, '保留我的输入')
  assert.equal((await read(path)).currentVersionId, v1)
  assert.equal((await read(draft)).version.title, '高数修订')
  await detail.onShow()
  assert.equal(detail.data.selected.versionNo, 2)
  assert.equal(detail.data.history.find(p => p.id === record.practice.id).answeredCount, 2)
  await detail.publish()
  assert.equal(detail.data.error, '')
  const v2 = detail.data.paper.currentVersionId
  assert.notEqual(v1, v2)
  assert.deepEqual(await read(first), original)
  assert.deepEqual(await read(run.path), record)
  const second = await start()
  assert.equal(second.practice.paperVersionId, v2)
  assert.equal(second.items[0].options[1].key, key)
  const versions = await read(path + '/versions?limit=1')
  assert.equal((await read(path + '/versions?cursor=' + versions.nextCursor)).items[0].id, v1)
  await detail.select(event({ id: v1 }))
  await detail.copy()
  assert.equal(detail.data.error, '')
  const copy = '/papers/' + url.split('=')[1]
  assert.notEqual(copy, path)
  assert.equal((await read(copy + '/draft')).questions[0].stem, original.questions[0].stem)
  const more = [
    ['TRUE_FALSE', { value: false }, 'EXACT'], ['FILL', { blanks: ['1', '2'] }, 'EXACT'],
    ['CALCULATION', { text: '计算过程' }, null], ['ESSAY', { text: '论述要点' }, null],
    ['SINGLE', null, null],
  ].map(([type, referenceAnswer, autoRule], i) => ({ type, stem: '例题' + i, referenceAnswer, autoRule,
    maxScore: 1.25, options: type === 'SINGLE' ? [a, b] : [], position: i + 1 }))
  const write = () => put(copy + '/draft', { title: '其余题型', questions: more }, 1)
  const race = await Promise.allSettled([write(), write()])
  assert.equal(race.filter(r => r.status === 'fulfilled').length, 1)
  assert.equal(race.find(r => r.status === 'rejected').reason.status, 412)
  const publish = () => change(copy + '/publish', 'POST', {}, 2, 'test-publish-paper-14')
  const [one, two] = await Promise.all([publish(), publish()])
  assert.deepEqual(one, two)
  assert.equal((await list(copy + '/versions')).length, 1)
  const extra = await create('/practices', { paperId: one.paperId, mode: 'ORDERED' })
  assert.deepEqual(extra.items.map(i => i.selfReview), [false, false, true, true, true])
  const noKey = extra.items[4]
  const saved = await put('/practices/' + extra.practice.id + '/answers/' + noKey.id, {
    expectedRevision: 0, answer: { optionKeys: [noKey.options[0].key] },
  })
  assert.equal(saved.answerRevision, 1)
  await detail.archive()
  assert.equal(detail.data.paper.status, 'ARCHIVED')
  await rejects(start(), 409, 'STATE_CONFLICT')
  assert.deepEqual(await read(run.path), record)
  await detail.archive()
  assert.equal(detail.data.paper.status, 'ACTIVE')
  const firstPage = await read('/papers?limit=1')
  const cursor = '?cursor=' + firstPage.nextCursor
  assert.equal((await read('/papers' + cursor)).items.length, 1)
  await rejects(read('/papers' + cursor + '&status=ACTIVE'), 400, 'INVALID_CURSOR')
  return async () => {
    assert.deepEqual(await list('/papers'), [])
    assert.deepEqual(await list('/practices'), [])
    for (const url of [path, draft, first, path + '/versions', run.path, '/papers?courseId=' + courseId])
      await rejects(read(url), 404, 'NOT_FOUND')
    await rejects(put(path, { archived: true }, 1), 404, 'NOT_FOUND')
    await rejects(put(draft, body, 2), 404, 'NOT_FOUND')
    await rejects(create(path + '/copy', { versionId: v1, title: '副本' }), 404, 'NOT_FOUND')
    await rejects(new Creation().submit(path + '/publish', {}, 2), 404, 'NOT_FOUND')
    await rejects(start(), 404, 'NOT_FOUND')
    await rejects(put(position, { position: 2 }, 2), 404, 'NOT_FOUND')
    await rejects(put(answerPath, { expectedRevision: 1, answer: null }), 404, 'NOT_FOUND')
    await rejects(read('/papers' + cursor), 400, 'INVALID_CURSOR')
  }
}
