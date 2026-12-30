const assert = require('node:assert/strict')
const { change, Creation, list } = require('../dist/api/academic')
const { sample } = require('../dist/api/draft')
const rejects = (promise, status, code) => assert.rejects(promise, { status, code })
const confirm = (path, rev) => change(path + '/confirm', 'POST', undefined, rev)
const edit = (path, body, rev) => change(path, 'PUT', body, rev)
const tap = (dataset, value) => ({ currentTarget: { dataset }, detail: { value } })

function page(name) {
  let config
  global.Page = value => { config = value }
  const path = require.resolve('../dist/pages/' + name + '/index')
  delete require.cache[path]
  require(path)
  config.setData = data => Object.assign(config.data, data)
  return config
}

exports.exercise = async session => {
  const read = path => session.request(path)
  const courseId = (await list('/courses'))[0].id
  const title = '导入校对样卷'
  const create = text => new Creation().submit('/drafts/text', { courseId, title, text })
  const count = (await list('/papers')).length
  let url, copied
  Object.assign(wx, { navigateTo: o => { url = o.url }, redirectTo: o => { url = o.url },
    showToast() {}, setClipboardData: o => { copied = o.data }, showModal: o => o.success({ confirm: true }) })
  const start = page('paper-import')
  start.onLoad({ courseId })
  await start.onShow()
  start.copy()
  assert.equal(copied, sample)
  start.input(tap({ field: 'title' }, title))
  start.input(tap({ field: 'text' }, copied))
  await Promise.all([start.parse(), start.parse()])
  const [draft] = await list('/drafts?status=REVIEW')
  assert.equal(url, '/pages/paper-review/index?id=' + draft.id)
  const review = page('paper-review')
  await review.onLoad({ id: draft.id })
  const path = review.path
  assert.equal(review.data.count, 3)
  assert.equal(review.data.pending, 0)
  assert.match(review.data.answer, /1．B/)
  review.choice(tap({ action: 'up', index: 1 }))
  assert.equal(review.data.pending, 1)
  assert.equal(review.data.q.options[0].selected, true)
  review.accept()
  review.preview()
  assert.deepEqual(review.data.visible.map(r => r.answer), ['A', 'A、C', '正确'])
  review.preview()
  await review.save()
  assert.equal(review.data.error, '')
  assert.equal(review.revision, 2)
  const { candidates } = await read(path)
  const row = candidates[0]
  for (const invalid of [[row, row], [{ ...row, source: { ...row.source, firstLine: 50 } }],
    [{ ...row, answerSource: candidates[1].answerSource }], [{ ...row, issues: ['仍待校对'] }]]) {
    await rejects(edit(path, { candidates: invalid }, 2), 422, 'INVALID_CONTENT')
  }
  await rejects(edit(path, { title }, 1), 412, 'VERSION_CONFLICT')
  await rejects(confirm(path, 1), 412, 'VERSION_CONFLICT')
  await rejects(confirm(path), 428, 'VERSION_REQUIRED')
  assert.equal((await list('/papers')).length, count)
  const receipts = await Promise.all(Array.from({ length: 6 }, () => confirm(path, 2)))
  const receipt = receipts[0]
  for (const result of receipts) assert.deepEqual(result, receipt)
  await review.confirm()
  const paper = '/papers/' + receipt.paperId
  assert.equal(url, '/pages/paper/index?id=' + receipt.paperId)
  assert.equal((await list('/papers')).length, count + 1)
  assert.equal((await list(paper + '/versions')).length, 1)
  const detail = await read(paper + '/versions/' + receipt.paperVersionId)
  assert.equal(detail.questions.length, 3)
  assert.equal(detail.questions[0].source.firstAnswerLine, 10)
  assert.equal(detail.questions[0].options[0].key, detail.questions[0].referenceAnswer.optionKeys[0])
  assert.deepEqual(detail.questions[1].referenceAnswer.optionKeys, ['A', 'C'])
  assert.deepEqual(detail.questions[2].referenceAnswer, { value: true })
  assert.equal((await read(path)).sourceExcerpt, null)
  assert.deepEqual((await read(path)).candidates, [])
  await rejects(change(path, 'DELETE', undefined, 3), 409, 'DRAFT_CONFIRMED')
  const meta = await read(paper)
  await edit(paper + '/draft', { title, questions: detail.questions.map(({ id, ...q }) => q) }, meta.revision)
  await new Creation().submit(paper + '/publish', {}, meta.revision + 1)
  assert.deepEqual(await confirm(path, 2), receipt)

  const bad = await create(sample.replace('2、A、C\n', ''))
  assert.ok(bad.candidates.every(c => !c.question.referenceAnswer && c.status === 'REVIEW'))
  const fix = page('paper-review')
  await fix.onLoad({ id: bad.id })
  await rejects(confirm(fix.path, 1), 422, 'INVALID_CONTENT')
  fix.original()
  assert.equal(fix.data.source, bad.sourceExcerpt)
  fix.choice(tap({ action: 'answer', index: 1 }))
  fix.accept()
  fix.turn(tap({ step: 1 }))
  fix.exclude()
  fix.turn(tap({ step: 1 }))
  fix.clear()
  fix.accept()
  await fix.confirm()
  assert.equal(fix.data.error, '')
  const fixed = await confirm(fix.path, 2)
  const result = await read('/papers/' + fixed.paperId + '/versions/' + fixed.paperVersionId)
  assert.deepEqual(result.questions.map(q => q.referenceAnswer), [{ optionKeys: ['B'] }, null])
  assert.deepEqual(result.questions.map(q => q.position), [1, 2])
  const raw = '这段原文没有题号\n另一行'
  const request = () => change('/drafts/text', 'POST', { title, courseId, text: raw }, undefined, 'text-preview-replay')
  const fragment = await request()
  assert.deepEqual(await request(), fragment)
  const unknown = page('paper-review')
  await unknown.onLoad({ id: fragment.id })
  assert.equal(unknown.data.source, raw)
  unknown.exclude()
  await unknown.save()
  await rejects(confirm(unknown.path, 2), 422, 'INVALID_CONTENT')
  await unknown.remove()
  await rejects(read(unknown.path), 410, 'RESOURCE_GONE')
  await rejects(confirm(unknown.path, 2), 410, 'RESOURCE_GONE')
  await rejects(request(), 410, 'RESOURCE_GONE')
  assert.equal((await list('/papers')).length, count + 2)
  const mine = '/drafts/' + (await create(sample)).id
  const first = await read('/drafts?limit=1')
  assert.equal((await read('/drafts?cursor=' + first.nextCursor)).items.length, 2)
  return async () => {
    assert.deepEqual(await list('/drafts'), [])
    await rejects(read(mine), 404, 'NOT_FOUND')
    await rejects(edit(mine, { title }, 1), 404, 'NOT_FOUND')
    await rejects(change(mine, 'DELETE', undefined, 1), 404, 'NOT_FOUND')
    await rejects(confirm(mine, 1), 404, 'NOT_FOUND')
    await rejects(confirm(path, 2), 404, 'NOT_FOUND')
    await rejects(create(sample), 404, 'NOT_FOUND')
  }
}
