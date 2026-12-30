const { test } = require('node:test')
const assert = require('node:assert/strict')
const { deadline, localMinute, paperChoices } = require('../dist/api/todo')

test('Shanghai form dates round trip across UTC midnight and leap day', () => {
  assert.equal(deadline('2028-03-01', '00:00'), '2028-02-29T16:00:00.000Z')
  assert.equal(localMinute('2028-02-29T15:59:59Z'), '2028-02-29 23:59')
  assert.equal(localMinute(deadline('2028-03-01', '00:00')), '2028-03-01 00:00')
})

test('paper selector contract uses the active course and stable paper ID, never a draft/version ID', async () => {
  const reader = require('node:module').createRequire(require.resolve('../../scripts/contract/package.json'))
  const api = reader('yaml').parse(require('node:fs').readFileSync(require.resolve('../../docs/openapi.yaml'), 'utf8'))
  const operation = api.paths['/papers'].get
  assert.ok(operation.parameters.find(p => p.name === 'status').schema.enum.includes('ACTIVE'))
  const Ajv = reader('ajv/dist/2020')
  const ajv = new Ajv({ strict: false })
  reader('ajv-formats')(ajv)
  const validate = schema => ajv.compile({ ...schema, components: { schemas: api.components.schemas } })
  const paper = { id: '9007199254740993', courseId: '21', title: '自编卷', currentVersionId: '33',
    draftVersionId: null, status: 'ACTIVE', archivedAt: null, updatedAt: '2027-03-01T12:00:00Z', revision: 1 }
  const page = { items: [paper, { ...paper, id: '2', status: 'DRAFT', currentVersionId: null, draftVersionId: '44' },
    { ...paper, id: '3', courseId: '22' }, { ...paper, id: '4', status: 'ARCHIVED', archivedAt: paper.updatedAt },
    { ...paper, id: '5', currentVersionId: null }], nextCursor: null }
  assert.ok(validate(operation.responses['200'].content['application/json'].schema)(page))
  const choices = await paperChoices('21', async path => {
    assert.equal(path, '/papers?courseId=21&status=ACTIVE')
    return page.items
  })
  assert.deepEqual(choices, [{ courseId: '21', paperId: paper.id, title: '自编卷' }])
  assert.ok(validate(api.components.schemas.TodoInput)(choices[0]))
  assert.deepEqual(await paperChoices('', () => assert.fail('course required')), [])
})

test('double tap sends one save, failed writes keep draft, invalid end date blocks save', async () => {
  global.wx = { getAccountInfoSync: () => ({ miniProgram: { appId: 'test', envVersion: 'develop' } }) }
  const { session } = require('../dist/api/session')
  session.accountCache = () => new Map()
  let form, calls = 0
  global.Page = config => { form = config }
  require('../dist/pages/edit-todo/index')
  form.setData = data => Object.assign(form.data, data)
  session.request = async () => { calls++; throw Error('timeout') }
  form.setData({ ready: true, title: '保留', dated: true, weekly: true, date: '2027-03-02', lastDate: '2027-03-01' })
  await form.save()
  assert.equal(calls, 0)
  form.clearEnd()
  await Promise.all([form.save(), form.save()])
  assert.equal(calls, 1)
  assert.equal(form.data.title, '保留')
  assert.ok(form.data.error)
  assert.equal(form.data.busy, false)
})
