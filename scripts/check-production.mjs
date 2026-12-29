import { spawnSync } from 'node:child_process';
import { readdirSync } from 'node:fs';
import assert from 'node:assert/strict';

const target = 'zhixu-server/target';
const jars = readdirSync(target).filter(name => name.endsWith('.jar'));
assert.equal(jars.length, 1, 'Expected a single deployable JAR');
const contents = spawnSync('jar', ['tf', target + '/' + jars[0]], { encoding: 'utf8', windowsHide: true });
assert.equal(contents.status, 0, 'Cannot inspect packaged JAR');
assert.match(contents.stdout, /com\/zhixu\/auth\/WechatClient\.class/);
assert.doesNotMatch(contents.stdout, /WechatStub|WechatLoginIT|IsolatedDatabase/);
const env = Object.fromEntries(Object.entries(process.env).filter(([key]) =>
  /^(PATH|JAVA_HOME|SYSTEMROOT|TEMP|TMP|HOME|LANG)$/i.test(key)));

function mustFail(overrides, expected, profile = 'prod') {
  const result = spawnSync('java', ['-jar', target + '/' + jars[0],
    '--spring.profiles.active=' + profile, '--spring.config.location=classpath:/', '--server.port=0'], {
    env: { ...env, ...overrides }, timeout: 30000, encoding: 'utf8', windowsHide: true
  });
  if (result.error) throw result.error;
  assert.ok(result.status > 0, 'Missing configuration must stop the JAR');
  const log = result.stdout + result.stderr;
  assert.ok(log.includes(expected), 'Startup check missing: ' + expected);
  assert.ok(!log.includes('private-marker'), 'Configuration value exposed');
}

mustFail({}, 'Missing configuration: ZHIXU_DB_URL, ZHIXU_DB_USER, ZHIXU_DB_PASSWORD, ZHIXU_WECHAT_APP_ID, ZHIXU_WECHAT_APP_SECRET');
mustFail({ ZHIXU_DB_PASSWORD: 'private-marker', ZHIXU_DB_USER: ' ', ZHIXU_WECHAT_APP_SECRET: 'private-marker' },
  'Missing configuration: ZHIXU_DB_URL, ZHIXU_DB_USER, ZHIXU_WECHAT_APP_ID');
mustFail({ ZHIXU_DB_URL: 'jdbc:mysql://example.invalid/db', ZHIXU_DB_USER: 'user',
  ZHIXU_DB_PASSWORD: 'private-marker', ZHIXU_WECHAT_APP_ID: 'app' }, 'Missing configuration: ZHIXU_WECHAT_APP_SECRET');
mustFail({}, 'Isolated test environment required', 'test');
mustFail({}, 'Select exactly one profile', 'prod,test');
console.log('Packaged JAR rejected missing credentials and test profiles without exposing values.');
