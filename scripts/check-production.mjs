import { spawnSync } from 'node:child_process';
import { readdirSync } from 'node:fs';
import assert from 'node:assert/strict';

const target = 'zhixu-server/target';
const jars = readdirSync(target).filter(name => name.endsWith('.jar'));
assert.equal(jars.length, 1, 'Expected a single deployable JAR');
const env = Object.fromEntries(Object.entries(process.env).filter(([key]) =>
  /^(PATH|JAVA_HOME|SYSTEMROOT|TEMP|TMP|HOME|LANG)$/i.test(key)));

function mustFail(overrides, expected) {
  const result = spawnSync('java', ['-jar', target + '/' + jars[0],
    '--spring.profiles.active=prod', '--spring.config.location=classpath:/', '--server.port=0'], {
    env: { ...env, ...overrides }, timeout: 30000, encoding: 'utf8', windowsHide: true
  });
  if (result.error) throw result.error;
  assert.ok(result.status > 0, 'Missing configuration must stop the JAR');
  const log = result.stdout + result.stderr;
  assert.ok(log.includes('Missing configuration: ' + expected), 'Missing configuration names not reported');
  assert.ok(!log.includes('private-marker'), 'Configuration value exposed');
}

mustFail({}, 'ZHIXU_DB_URL, ZHIXU_DB_USER, ZHIXU_DB_PASSWORD');
mustFail({ ZHIXU_DB_PASSWORD: 'private-marker', ZHIXU_DB_USER: ' ' }, 'ZHIXU_DB_URL, ZHIXU_DB_USER');
console.log('Production JAR rejected empty and incomplete configuration without exposing values.');
