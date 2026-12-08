'use strict';
// Dedicated Node upload route only; never the portal's read proxy.
const fs = require('node:fs'), https = require('node:https'), http = require('node:http');
const { setTimeout: sleep } = require('node:timers/promises');
async function main() {
  while (!fs.existsSync('/run/req007/ready')) await sleep(100);
  const uuid='[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}';
  const route=new RegExp(`^/api/v1/projects/${uuid}/executions/${uuid}/evidences$`);
  const server=https.createServer({key:fs.readFileSync('/run/req007/tls.key'),cert:fs.readFileSync('/run/req007/tls.pem'),minVersion:'TLSv1.2'},(req,res)=>{
    if(req.method!=='POST'||!route.test(req.url)||req.headers.host!=='evidence-upload:8443') {res.writeHead(404);res.end();return;}
    let size=0;
    const upstream=http.request({hostname:'evidence',port:9091,path:req.url,method:'POST',timeout:10000,
      headers: {authorization:req.headers.authorization||'', 'content-type':req.headers['content-type']||'',
        'idempotency-key':req.headers['idempotency-key']||''}}, r=>{
      res.writeHead(r.statusCode,{'content-type':r.headers['content-type']||'application/json'});r.pipe(res);
    });
    upstream.on('timeout',()=>upstream.destroy());
    upstream.on('error',()=>{if(!res.headersSent)res.writeHead(502);res.end();});
    req.on('data',b=>{size+=b.length;if(size>5373952){upstream.destroy();req.destroy();}});
    req.on('aborted',()=>upstream.destroy());req.pipe(upstream);
  });
  server.requestTimeout=15000;server.headersTimeout=5000;server.listen(8443,'0.0.0.0');
  process.on('SIGTERM',()=>{server.close();server.closeAllConnections();});
}
if(require.main===module)main().catch(()=>{console.error('TLS_UPLOAD_STARTUP');process.exitCode=2;});
