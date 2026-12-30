const assert = require('node:assert/strict')
const { test } = require('node:test')
global.wx = { getAccountInfoSync: () => ({ miniProgram: { appId: 'exam', envVersion: 'develop' } }) }
const { card, calendar, onDay, shiftMonth } = require('../dist/api/exam')
const sample = { id: '7', startsAt: '2027-12-31T15:00:00Z', endsAt: '2027-12-31T16:00:00Z' }

test('Shanghai month grid starts Monday, crosses years and includes leap day', () => {
  assert.equal(shiftMonth('2027-12', 1), '2028-01')
  assert.equal(shiftMonth('2028-01', -1), '2027-12')
  const days = calendar('2028-02', [])
  assert.equal(days[0].number, 0)
  assert.equal(days[1].number, 1)
  assert.equal(days.at(-1).day, '2028-02-29')
  assert.ok(days.every(d => !d.count))
})

test('midnight is exclusive and a one-microsecond spill counts on both days', () => {
  const rows = [card(sample), card({ ...sample, endsAt: '2027-12-31T16:00:00.000001Z' })]
  assert.equal(onDay(rows, '2027-12-31').length, 2)
  assert.deepEqual(onDay(rows, '2028-01-01'), [rows[1]])
  assert.equal(calendar('2028-01', rows).find(d => d.number === 1).count, 1)
})

test('history and cancellations never show a countdown and legacy exams open details', () => {
  const labels = ['UPCOMING', 'IN_PROGRESS', 'ENDED', 'CANCELLED'].map(status =>
    card({ ...sample, status, remainingDays: 0 }).label)
  assert.deepEqual(labels, ['今天待考', '进行中', '已结束', '已取消'])
  const upcoming = card({ ...sample, status: 'UPCOMING', remainingDays: 1 })
  assert.equal(upcoming.label, '还有 1 天')
  assert.equal(upcoming.course, '/pages/exam/index?id=7')
})
