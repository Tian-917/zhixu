const assert = require('node:assert/strict')
const path = require('node:path')
const fs = require('node:fs')
const { list, change } = require('../dist/api/academic')

exports.exercise = async session => {
  const filePath = path.join(__dirname, '../../experiments/exam-parser/samples/standard.docx')
  const courseId = (await list('/courses'))[0].id
  let page
  global.Page = config => { page = config }
  require('../dist/pages/files/index')
  page.setData = data => Object.assign(page.data, data)
  const selected = { name: '自编试卷.docx', path: filePath, size: fs.statSync(filePath).size }
  Object.assign(wx, {
    requirePrivacyAuthorize: o => o.success(),
    chooseMessageFile: o => o.success({ tempFiles: [selected] }),
    uploadFile(o) {
      const form = new FormData()
      for (const [name, value] of Object.entries(o.formData)) form.append(name, value)
      form.append(o.name, new Blob([fs.readFileSync(o.filePath)]), 'wx-temp')
      const controller = new AbortController()
      fetch(o.url, { method: 'POST', headers: o.header, body: form, signal: controller.signal })
        .then(async res => o.success({ statusCode: res.status, data: await res.text() })).catch(o.fail)
      return { abort: () => controller.abort(), onProgressUpdate: fn => fn({ progress: 100 }) }
    },
    showModal: o => o.success({ confirm: true }),
  })
  page.onLoad({ courseId })
  await page.onShow()
  await page.choose()
  assert.equal(page.data.error, '')
  const original = page.data.current
  assert.equal(original.job.courseId, courseId)
  assert.equal(original.file.originalName, selected.name)
  assert.equal(original.job.status, 'QUEUED')
  page.onUnload()
  delete require.cache[require.resolve('../dist/pages/files/index')]
  require('../dist/pages/files/index')
  page.setData = data => Object.assign(page.data, data)
  page.onLoad({})
  await page.onShow()
  assert.equal(page.data.current.job.id, original.job.id)
  for (let i = 0; i < 160 && page.data.current.job.status !== 'REVIEW'; i++)
    await new Promise(resolve => setTimeout(resolve, 100))
  page.onHide()
  const job = page.data.current.job
  assert.equal(job.status, 'REVIEW')
  const draft = '/drafts/' + job.draftId
  const preview = await session.request(draft)
  assert.equal(preview.parseJobId, job.id)
  assert.equal(preview.candidates[0].source.firstParagraph, 2)
  assert.deepEqual(preview.candidates[0].question.referenceAnswer.optionKeys, ['B'])
  const saved = await change(draft, 'PUT', { candidates: preview.candidates }, preview.revision)
  const before = (await list('/papers')).length
  const receipts = await Promise.all(Array.from({ length: 4 }, () =>
    change(draft + '/confirm', 'POST', undefined, saved.revision)))
  assert.ok(receipts.every(r => r.paperId === receipts[0].paperId))
  assert.equal((await list('/papers')).length, before + 1)
  assert.equal((await session.request('/parse-jobs/' + job.id)).status, 'CONFIRMED')
  await assert.rejects(session.request('/parse-jobs/' + job.id + '/cancel', 'POST'), { status: 409 })
  await page.refresh()
  assert.equal(page.data.current, null)
  await assert.rejects(session.request('/files/' + original.file.id), { status: 410 })

  const key = 'cancel-before-upload'
  const cancel = key => session.request('/files/upload', 'DELETE', undefined, { 'Idempotency-Key': key })
  const upload = key => session.upload({ courseId, key, filePath, originalName: selected.name })
  await cancel(key)
  await assert.rejects(upload(key), { status: 410 })
  const late = await upload(key + '-late')
  await cancel(key + '-late')
  await cancel(key + '-late')
  await assert.rejects(session.request('/files/' + late.file.id), { status: 410 })
  // Delete the published import through the compiled page. The unrelated second upload must stay untouched.
  delete require.cache[require.resolve('../dist/pages/paper/index')]
  require('../dist/pages/paper/index')
  page.setData = data => Object.assign(page.data, data)
  const id = receipts[0].paperId
  page.onLoad({ id })
  await page.onShow()
  wx.showModal = options => options.success({ confirm: false })
  await page.remove()
  assert.equal((await session.request('/papers/' + id)).id, id)
  wx.showModal = options => options.success({ confirm: true })
  let destination
  wx.reLaunch = options => { destination = options.url }
  wx.getStorageInfoSync = () => ({ keys: [] })
  await page.remove()
  assert.equal(page.data.error, '')
  assert.equal(destination, '/pages/bank/index')
  await assert.rejects(session.request('/papers/' + id), { status: 404 })
  await assert.rejects(session.request(draft), { status: 410 })
  await assert.rejects(session.request('/parse-jobs/' + job.id), { status: 404 })
  await assert.rejects(session.request('/files/' + late.file.id), { status: 410 })
  return async () => {
    await assert.rejects(session.request('/parse-jobs/' + job.id), { status: 404 })
    await assert.rejects(session.request(draft), { status: 404 })
    await assert.rejects(session.request('/files/' + original.file.id), { status: 404 })
    await assert.rejects(session.request('/files/' + late.file.id, 'DELETE'), { status: 404 })
  }
}
