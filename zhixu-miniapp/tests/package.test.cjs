const assert = require('node:assert/strict')
const { test } = require('node:test')
const fs = require('node:fs')
const project = require('../project.config.json')
const app = require('../dist/app.json')
const root = 'dist/'
let pages = 0
let components = 0
let application
global.App = options => { application = options }
global.getApp = () => application
global.Page = () => pages++
global.Component = () => components++
global.wx = {
  getAccountInfoSync: () => ({ miniProgram: { appId: 'unit', envVersion: 'trial' } }),
  getAppBaseInfo: () => ({ SDKVersion: '3.0.0' }),
  getStorageSync: () => '',
}

test('dist registers the app, all pages and components with consistent navigation', () => {
  assert.equal(project.projectname, '知序')
  assert.equal(project.miniprogramRoot, root)
  assert.equal(app.window.navigationBarTitleText, '知序')
  assert.equal(app.pages[0], 'pages/home/index')
  assert.deepEqual(app.tabBar.list.map(item => item.text), ['首页', '题库', '刷题', '日程', '我的'])
  for (const item of app.tabBar.list) {
    assert.ok(app.pages.includes(item.pagePath))
    for (const icon of [item.iconPath, item.selectedIconPath]) assert.ok(fs.statSync(root + icon).size > 0)
  }
  for (const name of ['home', 'about']) {
    assert.equal(require('../dist/pages/' + name + '/index.json').navigationBarTitleText, '知序')
  }
  assert.match(fs.readFileSync('dist/pages/about/index.wxml', 'utf8'), />知序</)
  require('../dist/app.js')
  application.onLaunch()
  function load(path) {
    const config = require('../dist/' + path + '.json')
    assert.ok(fs.existsSync('dist/' + path + '.wxml'))
    require('../dist/' + path + '.js')
    for (const child of Object.values(config.usingComponents || {})) load(child.slice(1))
  }
  app.pages.forEach(load)
  assert.ok(app.pages.includes('pages/practice-result/index'))
  assert.ok(app.pages.includes('pages/wrongbook/index'))
  assert.ok(app.pages.includes('pages/wrong-item/index'))
  assert.ok(app.pages.includes('pages/statistics/index'))
  assert.ok(app.pages.includes('pages/privacy/index'))
  assert.equal(pages, 23)
  assert.equal(components, 3)
})

test('wrong book routes are reachable from user pages and lead into the existing practice flow', () => {
  const view = name => fs.readFileSync(root + 'pages/' + name + '/index.wxml', 'utf8')
  for (const name of ['practice', 'practice-result', 'exam', 'course']) {
    assert.ok(view(name).includes('/pages/wrongbook/index'))
  }
  for (const name of ['practice-result', 'wrongbook']) {
    assert.ok(view(name).includes('/pages/wrong-item/index?id='))
  }
  assert.ok(view('wrong-item').includes('bindtap="retry"'))
  assert.ok(view('wrong-item').includes('/pages/course/index?id={{entry.courseId}}'))
})

test('no test code, local endpoint or developer login switch in the compiled package', () => {
  for (const file of fs.readdirSync(root, { recursive: true })) {
    assert.doesNotMatch(file, /(?:^|[\\/])(tests?|mock)(?:[\\/]|$)|\.(?:ts|cjs|mjs)$/i)
    if (!/\.(?:js|json|wxml|wxs)$/.test(file)) continue
    assert.doesNotMatch(fs.readFileSync(root + file, 'utf8'),
      /localhost|127\.0\.0\.1|mockLogin|useMock|X-Test-User|appsecret|session_key/i)
  }
})

test('missing trial and release origins do not fall back to develop or use wx.login', async () => {
  const config = require('../dist/api/origins')
  config.origins = { develop: 'https://dev.example.org' }
  const { Session } = require('../dist/api/session')
  for (const envVersion of ['trial', 'release']) {
    wx.getAccountInfoSync = () => ({ miniProgram: { appId: 'unit', envVersion } })
    await assert.rejects(new Session().login(), { kind: 'config' })
  }
})
