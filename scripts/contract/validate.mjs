import {readFileSync} from 'node:fs';
import {resolve} from 'node:path';
import assert from 'node:assert/strict';
import YAML from 'yaml';
import Ajv2020 from 'ajv/dist/2020.js';
import addFormats from 'ajv-formats';

const repo=process.argv[2] || '.';
const read=file=>readFileSync(resolve(repo,file),'utf8');
const specText=read('docs/openapi.yaml');
const specDoc=YAML.parseDocument(specText,{uniqueKeys:true});
assert.deepEqual(specDoc.errors,[]);
const api=specDoc.toJS();
const resolveRef=(value)=>value && value.$ref ? value.$ref.slice(2).split('/').reduce((node,key)=>node[key],api) : value;
assert.equal(api.components.headers.RequestId.schema.format, 'uuid');
assert.deepEqual(api.components.schemas.Error.required.toSorted(), ['code', 'message', 'requestId']);
const { Limit, Cursor } = api.components.parameters;
assert.deepEqual(Limit.schema, { type: 'integer', minimum: 1, maximum: 100, default: 20 });
assert.equal(Cursor.schema.maxLength, 2048);
function checkRefs(node) {
  if (node == null || typeof node !== 'object') return;
  if (node.$ref) {
    assert.ok(node.$ref.startsWith('#/'), 'External reference: '+node.$ref);
    assert.ok(resolveRef(node), 'Broken reference: '+node.$ref);
  }
  Object.values(node).forEach(checkRefs);
}
checkRefs(api);
const ajv=new Ajv2020({strict:false,allErrors:true,multipleOfPrecision:8});
addFormats(ajv);
const ops=new Set();
const examples=new Set();
let count=0;
function checkExample(label,schema,example) {
  const validator=ajv.compile({...schema,components:{schemas:api.components.schemas}});
  assert.ok(validator(example),label+JSON.stringify(validator.errors));
  if (!examples.has(JSON.stringify(example))) {
    examples.add(JSON.stringify(example));
  }
  count++;
}
let operations=0;
for (const [path,methods] of Object.entries(api.paths)) {
  for (const [method,op] of Object.entries(methods)) {
    operations++;
    ops.add(method.toUpperCase()+' '+path);
    const body=resolveRef(op.requestBody);
    const replies=Object.values(op.responses).map(resolveRef);
    for (const response of replies) {
      assert.equal(response.headers?.['X-Request-Id']?.$ref, '#/components/headers/RequestId', method+' '+path);
    }
    for (const content of [body,...replies]) {
      for (const [mime,media] of Object.entries(content?.content||{})) {
        if ('example' in media) checkExample(method+' '+path+' '+mime,media.schema,media.example);
      }
    }
  }
}
for(const [name,schema] of Object.entries(api.components.schemas)) {
  assert.ok(ajv.validateSchema(schema), name+JSON.stringify(ajv.errors));
  ajv.compile({...schema,components:{schemas:api.components.schemas}});
}
const pageOps=new Set();
for (const line of read('docs/pages.md').split('\n').filter(s=>s.startsWith('| 接口 |'))) {
  for(const m of line.matchAll(/`(GET|POST|PUT|PATCH|DELETE) ([^?`]+)[^`]*`/g)) {
    pageOps.add(m[1]+' '+m[2]);
  }
}
for(const route of pageOps) assert.ok(ops.has(route),'missing prototype operation '+route);

const model=read('docs/model.md');
const diagram=model.match(/```mermaid\r?\n([\s\S]+?)\r?\n```/)[1];
const migration=read('zhixu-server/src/main/resources/db/migration/V2__initial_domain.sql')
  + '\n' + read('zhixu-server/src/main/resources/db/migration/V7__privacy.sql');
const tables=[...migration.matchAll(/^CREATE TABLE ([a-z_]+) \(/gm)].map(m=>m[1]);
for(const table of tables){
  assert.ok(model.includes('| `'+table+'` |'),'missing dictionary '+table);
  assert.ok(new RegExp('\\b'+table+'\\b').test(diagram),'missing ER entity '+table);
}
console.log(`${operations} operations across ${Object.keys(api.paths).length} paths, ${pageOps.size} prototype operations covered, ${count} example placements validated (${examples.size} distinct), ${tables.length} ER and dictionary entities`);
