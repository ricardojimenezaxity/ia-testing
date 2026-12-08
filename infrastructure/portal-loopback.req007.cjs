'use strict';
// Host-only fallback for Docker Desktop internal-network port publishing.
// No socket mount, credentials in argv, arbitrary destination, shell, or outbound proxy.
const http=require('node:http'),{spawn,spawnSync}=require('node:child_process');
const project=process.argv[2];
if(!/^req007(?:-[a-z0-9-]{1,40})?$/.test(project||''))throw Error('OWNED_PROJECT_REQUIRED');
const name=project+'-driver-1';
const probe=spawnSync('docker',['inspect',name],{encoding:'utf8',timeout:10000,maxBuffer:2000000});
if(probe.status!==0)throw Error('OWNED_DRIVER_REQUIRED');
const c=JSON.parse(probe.stdout)[0];
if(!c.State.Running||c.Config.Labels['qa.hub.scope']!=='req007'||c.Config.Labels['com.docker.compose.project']!==project||c.Config.Labels['com.docker.compose.service']!=='driver')throw Error('DRIVER_OWNERSHIP');
const relay=`let s='';process.stdin.on('data',b=>{s+=b;if(s.length>9000000)process.exit(2)});process.stdin.on('end',async()=>{try{const q=JSON.parse(s);const r=await fetch('http://portal:8080'+q.path,{method:q.method,headers:q.headers,body:['GET','HEAD'].includes(q.method)?undefined:Buffer.from(q.body,'base64'),redirect:'manual',signal:AbortSignal.timeout(15000)});const data=Buffer.from(await r.arrayBuffer());if(data.length>12000000)throw Error();console.log(JSON.stringify({status:r.status,headers:Object.fromEntries([...r.headers].filter(([k])=>!['connection','transfer-encoding','content-length','content-encoding'].includes(k))),body:data.toString('base64')}))}catch{process.exitCode=2}});`;
let active=0;
const server=http.createServer(async(req,res)=>{
  if(active>=8){res.writeHead(503);res.end();return;}
  if(!req.url?.startsWith('/')||req.url.startsWith('//')||req.url.length>4096||!['GET','HEAD','POST','PUT','DELETE','PATCH'].includes(req.method)){res.writeHead(400);res.end();return;}
  active++;let child;
  try{
    const parts=[];let size=0;
    for await(const b of req){size+=b.length;if(size>6291456)throw Error();parts.push(b);}
    const headers={};for(const k of ['authorization','content-type','idempotency-key','if-match','accept'])if(typeof req.headers[k]==='string')headers[k]=req.headers[k];
    child=spawn('docker',['exec','-i',name,'node','-e',relay],{stdio:['pipe','pipe','ignore'],windowsHide:true});
    const timer=setTimeout(()=>child.kill(),20000);let output='';
    child.stdout.on('data',b=>{output+=b;if(output.length>17000000)child.kill();});
    child.on('error',()=>{if(!res.headersSent)res.writeHead(502);res.end();});
    child.stdin.on('error',()=>undefined);
    child.stdin.end(JSON.stringify({path:req.url,method:req.method,headers,body:Buffer.concat(parts).toString('base64')}));
    const code=await new Promise(resolve=>child.once('close',resolve));clearTimeout(timer);
    if(code!==0)throw Error();const r=JSON.parse(output);res.writeHead(r.status,r.headers);res.end(Buffer.from(r.body,'base64'));
  }catch{if(!res.headersSent)res.writeHead(502);res.end();}finally{active--;}
});
server.requestTimeout=25000;server.headersTimeout=5000;
server.listen(8080,'127.0.0.1',()=>console.log('READY host-only loopback relay 127.0.0.1:8080; fixed owned portal destination'));
server.on('error',()=>{console.error('HOST_LOOPBACK_BIND_FAILED');process.exitCode=2;});
for(const signal of ['SIGTERM','SIGINT'])process.once(signal,()=>{server.close();server.closeAllConnections();});
