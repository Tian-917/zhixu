import { cpSync, readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { dirname, relative, resolve } from 'node:path'
import ts from 'typescript'

cpSync('src', 'dist', {
  recursive: true,
  filter: path => !path.endsWith('.ts'),
})

const origins = {}
for (const env of ['develop', 'trial', 'release']) {
  const origin = process.env['ZHIXU_' + env.toUpperCase() + '_ORIGIN']
  if (!origin) continue
  const url = new URL(origin)
  if (url.origin !== origin || url.protocol !== 'https:' ||
      !/^[a-z0-9.-]+\.[a-z]{2,}$/.test(url.hostname)) {
    throw Error('Expected HTTPS domain without credentials, path or trailing slash for ' + env)
  }
  origins[env] = origin
}
if (origins.develop && (origins.trial || origins.release)) {
  throw Error('Remove ZHIXU_DEVELOP_ORIGIN before building trial or release')
}
writeFileSync('dist/api/origins.js', 'exports.origins = ' + JSON.stringify(origins) + '\n')

// Precompile only the TDesign loading component and its dependencies.
const source = resolve('node_modules/tdesign-miniprogram/miniprogram_dist')
const target = resolve('dist/vendor/tdesign')
for (const item of ['loading/loading.wxml', 'loading/loading.json', 'loading/loading.wxss', 'common/utils.wxs', 'common/style/index.wxss', 'miniprogram_npm/tslib/index.js']) {
  cpSync(resolve(source, item), resolve(target, item), {
    recursive: true,
    filter: path => !path.endsWith('.ts'),
  })
}
const visited = new Set()
function compile(module) {
  if (visited.has(module)) return
  visited.add(module)
  const path = resolve(source, module + '.js')
  const js = readFileSync(path, 'utf8')
  for (const { fileName } of ts.preProcessFile(js).importedFiles) {
    if (fileName === 'tslib') continue
    if (!fileName.startsWith('.')) throw Error('Unknown vendor dependency ' + fileName)
    compile(relative(source, resolve(dirname(path), fileName)))
  }
  const out = resolve(target, module + '.js')
  mkdirSync(dirname(out), { recursive: true })
  const { outputText } = ts.transpileModule(js, {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2018 },
  })
  const tslib = relative(dirname(out), resolve(target, 'miniprogram_npm/tslib/index')).replaceAll('\\', '/')
  writeFileSync(out, outputText.replaceAll('require("tslib")', 'require("' + tslib + '")'))
}
compile('loading/loading')
