'use strict';
process.env.REQ007_REPORT_DIR='/tmp/req007-report';
const old=require('/opt/req005/driver.cjs');
const fs=require('node:fs/promises'),assert=require('node:assert/strict'),{createHash,randomUUID}=require('node:crypto');
async function main(){
  const c=JSON.parse(await fs.readFile('/run/req007/driver.json','utf8'));
  if(c.profile!=='TEST_ONLY_SYNTHETIC_ISSUER')throw Error('TEST_ONLY_DRIVER');
  async function user(variant=''){
    const r=await fetch(c.issuer+'/test-user',{method:'POST',redirect:'error',signal:AbortSignal.timeout(5000),
      body:new URLSearchParams({client_secret:c.userSecret,variant})});assert.equal(r.status,200);
    return 'Bearer '+(await r.json()).access_token;
  }
  let cached,until=0;
  old.setAuthorizationProvider(async()=>{if(Date.now()>until){cached=await user();until=Date.now()+60000;}return cached;});
  const action=process.argv[2];
  if(action==='ready'){const r=await fetch('http://management:9090/api/v1/projects',{headers:{Authorization:await user()},signal:AbortSignal.timeout(1500)});assert.equal(r.status,200);return;}
  if(action==='seed'){console.log(JSON.stringify(await old.seed()));return;}
  await fs.mkdir('/tmp/req007-report',{recursive:true,mode:0o700});
  if(action==='security'){
    let checks=0;
    for(const [base,path] of [['http://management:9090','/api/v1/projects'],['http://evidence:9091','/api/v1/projects/00000000-0000-4000-8000-000000000001/executions/00000000-0000-4000-8000-000000000002/evidences'],['http://execution:9092','/api/v1/projects/00000000-0000-4000-8000-000000000001/executions']]){
      for(const v of ['none','issuer','expired','type','audience','azp','signature']){
        const r=await fetch(base+path,{headers:v==='none'?{}:{Authorization:await user(v)},redirect:'error',signal:AbortSignal.timeout(5000)});
        assert([401,403].includes(r.status),`JWT rejection ${v}: ${r.status}`);await r.body?.cancel();checks++;
      }
    }
    const result={status:'PASS',mode:c.profile,checks,realKeycloak:false};await fs.writeFile('/tmp/req007-report/security.json',JSON.stringify(result));console.log(JSON.stringify(result));return;
  }
  if(action==='run'||action==='fresh'){
    const seed=JSON.parse(await fs.readFile('/run/req007/seed.json','utf8'));
    // Keep the original catalog and executions; a new key scope creates new execution rows only.
    if(action==='fresh')seed.runId=randomUUID();
    const result=await old.run(seed);result.mode=c.profile;result.realKeycloak=false;
    await fs.writeFile('/tmp/req007-report/'+(action==='fresh'?'fresh-'+seed.runId+'.json':'summary.json'),JSON.stringify(result,null,2),{flag:action==='fresh'?'wx':'w'});console.log(JSON.stringify(result));return;
  }
  if(action==='persist'){
    const summary=JSON.parse(await fs.readFile('/tmp/req007-report/summary.json','utf8'));
    for(const file of await fs.readdir('/tmp/req007-report')){
      if(/^fresh-[0-9a-f-]+\.json$/.test(file))summary.results.push(...JSON.parse(await fs.readFile('/tmp/req007-report/'+file,'utf8')).results);
    }
    for(const item of summary.results){
      const root=`http://evidence:9091/api/v1/projects/${summary.projectId}/executions/${item.executionId}/evidences/${item.evidence.id}`;
      const headers={Authorization:await user()};
      const metadata=await fetch(root,{headers,signal:AbortSignal.timeout(5000)});assert.equal(metadata.status,200);
      assert.equal((await metadata.json()).sha256,item.evidence.sha256);
      const r=await fetch(root+'/content',{headers,signal:AbortSignal.timeout(5000)});assert.equal(r.status,200);
      assert.equal(createHash('sha256').update(Buffer.from(await r.arrayBuffer())).digest('hex'),item.evidence.sha256);
      const e=await fetch(`http://execution:9092/api/v1/projects/${summary.projectId}/executions/${item.executionId}`,{headers,signal:AbortSignal.timeout(5000)});assert.equal(e.status,200);assert.equal((await e.json()).status,item.status);
    }
    const result={status:'PASS',references:summary.results.length,mode:c.profile,scope:'same original execution rows and evidence metadata/PNG hashes after stop/resume'};
    await fs.writeFile('/tmp/req007-report/persistence.json',JSON.stringify(result));console.log(JSON.stringify(result));return;
  }
  throw Error('DRIVER_ACTION');
}
main().catch(()=>{console.error('REQ007_TEST_DRIVER_FAILED');process.exitCode=2;});
