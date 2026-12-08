'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {validate,egress}=require('../../../infrastructure/req007-config.cjs');
const c=require('../../../infrastructure/req007.test.config.json');
test('synthetic issuer explicitly separated from real identity',()=>{assert.equal(validate(c).profile,'TEST_ONLY_SYNTHETIC_ISSUER');assert.throws(()=>validate({...c,project:'req007'}));});
for(const k of ['executionClientId','nodeClientId','managementAudience','evidenceAudience','executionAudience']){
  test('missing technical field fails closed: '+k,()=>assert.throws(()=>validate({...c,[k]:'REQUIRED'}),new RegExp(k)));
}
test('user SPA cannot become a technical client',()=>assert.throws(()=>validate({...c,nodeClientId:c.userClientId})));
test('user audience cannot become technical',()=>assert.throws(()=>validate({...c,evidenceAudience:c.userAudience})));
test('real example is intentionally not runnable',()=>assert.throws(()=>validate(require('../../../infrastructure/req007.config.example.json')),/MISSING_PUBLIC_CONFIG/));
test('egress denies private real destination and allows only exact CONNECT pin',()=>{
  assert.throws(()=>egress(['127.0.0.1']));const r=egress(['8.8.8.8']);
  assert(r.config.includes('^appdev\\.fuller\\.com\\.mx:443$'));assert(r.config.includes('http_access deny all'));
  assert(r.config.includes('acl pinned dst 8.8.8.8'));assert(!r.config.includes('ssl_bump'));
});
