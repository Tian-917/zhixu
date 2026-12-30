const assert = require('node:assert/strict')
const path = require('node:path')
const fs = require('node:fs')
const { list } = require('../dist/api/academic')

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
  await page.refresh()
  assert.deepEqual(page.data.current, original)
  await page.remove()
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
  return async () => {
    await assert.rejects(session.request('/files/' + original.file.id), { status: 404 })
    await assert.rejects(session.request('/files/' + late.file.id, 'DELETE'), { status: 404 })
  }
}
