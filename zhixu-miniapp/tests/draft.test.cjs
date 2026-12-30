global.wx = { getAccountInfoSync: () => ({ miniProgram: { appId: 'unit', envVersion: 'develop' } }) }
const assert = require('node:assert/strict')
const { test } = require('node:test')
const { form } = require('../dist/api/paper')
const { openRow, split, merge, serialize } = require('../dist/api/draft')

function review() {
  global.wx = { enableAlertBeforeUnload() {}, showModal: o => o.success({ confirm: true }) }
  let config
  global.Page = page => { config = page }
  const path = require.resolve('../dist/pages/paper-review/index')
  delete require.cache[path]
  require(path)
  config.setData = data => Object.assign(config.data, data)
  config.lines = ['未识别的第一题', '第二题']
  config.rows = [openRow({ key: 'q1', status: 'REVIEW', question: null, issues: ['未识别'],
    source: { firstLine: 1, lastLine: 2, kind: 'TEXT', originalNumber: null, section: null },
    answerSource: null }, config.lines)]
  config.focus(0)
  return config
}

test('unknown fragment is viewable and editable, split, merge, exclude and undo', async () => {
  const p = review()
  assert.equal(p.data.source, p.lines.join('\n'))
  assert.equal(serialize(p.rows[0], 0).question, null)
  p.split({ detail: { value: '0' } })
  assert.deepEqual(p.rows.map(r => r.q.stem), p.lines)
  assert.equal(p.data.pending, 2)
  await p.merge()
  assert.equal(p.data.q.stem, p.lines.join('\n'))
  p.undo()
  assert.equal(p.data.count, 2)
  p.exclude()
  assert.equal(p.data.kept, 1)
  p.undo()
  p.accept()
  assert.equal(p.data.pending, 1)
  p.undo()
  p.undo()
  assert.equal(p.rows[0].fragment, true)
})

test('structural edits invalidate both possible answers and keep the original evidence', () => {
  const row = review().rows[0]
  row.q = { ...form('TRUE_FALSE'), stem: '甲\n乙', judgment: 1 }
  const [a, b] = split(row, 1, 'new')
  assert.notEqual(a.key, b.key)
  assert.equal(a.q.judgment, 0)
  assert.equal(b.status, 'REVIEW')
  const joined = merge(a, b)
  assert.deepEqual(joined.source, row.source)
  assert.equal(joined.q.stem, row.q.stem)
  assert.equal(serialize(joined, 0).question.referenceAnswer, null)
})
