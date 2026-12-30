global.wx = { getAccountInfoSync: () => ({ miniProgram: { appId: 'unit', envVersion: 'develop' } }) }
const assert = require('node:assert/strict')
const { test } = require('node:test')
const { form, question, move, preview, validate, toggle, option, types } = require('../dist/api/paper')

test('option identity survives reorder, save, reload and deletion', () => {
  const q = form('MULTIPLE')
  q.options.push(option(q.options))
  const keys = q.options.map(o => o.key)
  q.options = toggle(q.type, q.options, keys[1])
  q.options = toggle(q.type, q.options, keys[2])
  q.options = move(q.options, 2, 0)
  const saved = question(q, 0)
  assert.deepEqual(saved.referenceAnswer.optionKeys, [keys[2], keys[1]])
  assert.equal(preview(saved).answer, 'A、C')
  const again = form(q.type, saved)
  again.options.shift()
  assert.deepEqual(question(again, 0).referenceAnswer.optionKeys, [keys[1]])
  assert.equal(preview(question(again, 0)).answer, 'B')
})

test('all seven types can omit the answer, false and fill rules are explicit', () => {
  for (const type of types) {
    const q = form(type)
    q.stem = '测试'
    q.options.forEach((o, i) => { o.body = String(i) })
    assert.equal(validate(q), '')
    assert.equal(question(q, 0).referenceAnswer, null)
    assert.equal(preview(question(q, 0)).selfReview, true)
  }
  const judgment = { ...form('TRUE_FALSE'), judgment: 2 }
  assert.deepEqual(question(judgment, 0).referenceAnswer, { value: false })
  const fill = { ...form('FILL'), text: '一\n二' }
  assert.equal(question(fill, 0).autoRule, null)
  assert.equal(question({ ...fill, exact: true }, 0).autoRule, 'EXACT')
  assert.deepEqual(question(fill, 0).referenceAnswer, { blanks: ['一', '二'] })
})

test('manual form reports invalid fields before creating a paper', () => {
  const q = form('SINGLE')
  assert.match(validate(q), /题干/)
  q.stem = '问题'
  for (const score of ['', '-1', '0', '1.001', '1e3', '100000']) assert.match(validate({ ...q, score }), /分值/)
  assert.match(validate(q), /选项 A/)
  q.options[1].key = q.options[0].key
  assert.match(validate(q), /重复/)
})

test('preview paging keeps absolute positions and avoids duplicating private input fields', () => {
  const { previewPages } = require('../dist/api/paper')
  const pages = previewPages(Array.from({ length: 21 }, (_, i) => question(form('SHORT'), i)))
  assert.deepEqual(pages.map(p => p.length), [10, 10, 1])
  assert.equal(pages[2][0].position, 21)
  assert.ok(!('source' in pages[0][0]))
})
