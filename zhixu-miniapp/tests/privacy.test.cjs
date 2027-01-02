const { test } = require('node:test')
const assert = require('node:assert/strict')
const store = new Map()
const requests = []
const proofs = new Map()
const dialogs = []
let loseResponse = false
global.wx = {
  getAccountInfoSync: () => ({ miniProgram: { appId: 'unit', envVersion: 'develop' } }),
  getStorageSync: key => store.get(key),
  getStorageInfoSync: () => ({ keys: [...store.keys()] }),
  setStorageSync: (key, value) => store.set(key, value),
  removeStorageSync: key => store.delete(key),
  getRandomValues: o => o.success({ randomValues: crypto.getRandomValues(new Uint8Array(o.length)).buffer }),
  arrayBufferToBase64: data => Buffer.from(data).toString('base64'),
  showModal: o => o.success({ confirm: dialogs.shift() }),
  reLaunch() {},
  getNetworkType: o => o.success({ networkType: 'wifi' }),
  request(o) {
    requests.push(o)
    const ok = data => o.success({ statusCode: 200, data })
    if (o.url.endsWith('/me')) return ok({ id: '1', currentSemesterId: '2' })
    if (o.url.endsWith('/me/data-summary')) return ok({ paperCount: 1 })
    if (o.url.endsWith('/me/deletion-requests')) {
      const { scope, receiptId: id } = o.data
      assert.equal(o.data.confirm, true)
      assert.match(id, /^[0-9a-f-]{36}$/)
      const secret = o.header['X-Deletion-Receipt']
      assert.match(secret, /^[A-Za-z0-9_-]{43}$/)
      assert.equal(store.get(prefix + ':receipts')[0].secret, secret)
      const receipt = { scope, id, status: 'PENDING', expiresAt: new Date(Date.now() + 60000).toISOString() }
      proofs.set(secret, receipt)
      return loseResponse ? o.fail() : ok(receipt)
    }
    if (o.url.includes('/deletion-receipts/')) {
      assert.ok(!o.header.Authorization)
      return ok(proofs.get(o.header['X-Deletion-Receipt']))
    }
    if (o.url.endsWith('/auth/logout')) return o.success({ statusCode: 204 })
    assert.fail(o.url)
  },
}
require('../dist/api/origins').origins.develop = 'https://unit.invalid'
const { session } = require('../dist/api/session')
const { environment } = require('../dist/api/config')
const { clearDevice, prepare } = require('../dist/api/privacy')
const prefix = environment().storageKey
let page
global.Page = config => { page = config }
require('../dist/pages/privacy/index')
page.setData = data => Object.assign(page.data, data)
const event = scope => ({ currentTarget: { dataset: { scope } } })
const answer = prefix + ':practice:1:3'
const other = prefix + ':practice:2:3'
const restore = async () => {
  store.set(prefix, { id: '1', token: 't'.repeat(43), expiresAt: new Date(Date.now() + 60000).toISOString() })
  await session.restore()
  page.onLoad()
}

test('second cancellation keeps data, a lost response is reconciled without replay and closure leaves only proof', async () => {
  await restore()
  await page.refresh()
  store.set(answer, 'A')
  store.set(other, 'B')
  const handle = session.accountCache()
  dialogs.push(true, false)
  await page.erase(event('ACCOUNT'))
  assert.equal(proofs.size, 0)
  assert.equal(store.get(answer), 'A')
  dialogs.push(true, true)
  loseResponse = true
  await page.erase(event('ACCOUNT'))
  assert.equal(page.data.error, '')
  assert.equal(page.data.owner, '')
  assert.throws(handle.check)
  assert.ok(!store.has(answer) && !store.has(prefix))
  assert.equal(store.get(other), 'B')
  await page.refresh()
  assert.equal(page.data.receipts[0].state, '已受理')
  assert.equal(requests.filter(o => o.method === 'POST').length, 1)
  assert.ok(!JSON.stringify(page.data).includes([...proofs.keys()][0]))
  dialogs.push(true)
  await page.local()
  assert.equal(store.size, 0)
  page.onUnload()
})

test('paper cleanup keeps other attempts and a failed proof write prevents deletion', async () => {
  await restore()
  store.set(answer, 'A')
  store.set(other, 'B')
  store.set(prefix + ':practice:1:4', 'keep')
  clearDevice('1', ['3'])
  assert.equal(store.get(other), 'B')
  assert.equal(store.get(prefix + ':practice:1:4'), 'keep')
  assert.ok(!store.has(answer))
  const before = requests.length
  const original = wx.setStorageSync
  wx.setStorageSync = () => { throw Error('full') }
  await assert.rejects(prepare('ALL_DATA'), { kind: 'storage' })
  wx.setStorageSync = original
  assert.equal(requests.length, before)
  page.onUnload()
})
