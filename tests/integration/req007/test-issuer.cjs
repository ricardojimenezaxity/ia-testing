'use strict';
// TEST ONLY. Not Keycloak, not an OIDC browser-login implementation.
const fs=require('node:fs'), https=require('node:https'), crypto=require('node:crypto');
const {setTimeout:sleep}=require('node:timers/promises');
async function main(){
  while(!fs.existsSync('/run/req007/ready'))await sleep(100);
  const c=JSON.parse(fs.readFileSync('/run/req007/issuer.json','utf8'));
  if(c.profile!=='TEST_ONLY_SYNTHETIC_ISSUER'||c.issuer!=='https://test-issuer:8443/realms/req007-test-only')throw Error('TEST_PROFILE_REQUIRED');
  const {privateKey,publicKey}=crypto.generateKeyPairSync('rsa',{modulusLength:2048});
  const jwk={...publicKey.export({format:'jwk'}),kid:crypto.randomUUID(),alg:'RS256',use:'sig'};
  const encode=x=>Buffer.from(JSON.stringify(x)).toString('base64url');
  function token(aud,azp,override={}){
    const now=Math.floor(Date.now()/1000);
    const body={iss:c.issuer,sub:'synthetic-only',aud,azp,typ:'Bearer',iat:now,nbf:now-1,exp:now+120,...override};
    const s=encode({alg:'RS256',typ:'JWT',kid:jwk.kid})+'.'+encode(body);
    return s+'.'+crypto.sign('RSA-SHA256',Buffer.from(s),privateKey).toString('base64url');
  }
  const prefix='/realms/req007-test-only';
  const server=https.createServer({key:fs.readFileSync('/run/req007/tls.key'),cert:fs.readFileSync('/run/req007/tls.pem'),minVersion:'TLSv1.2'},(req,res)=>{
    const send=(status,value)=>{res.writeHead(status,{'content-type':'application/json','cache-control':'no-store'});res.end(JSON.stringify(value));};
    if(req.method==='GET'&&req.url===prefix+'/certs'){send(200,{keys:[jwk]});return;}
    if(req.method!=='POST'||![prefix+'/token',prefix+'/test-user'].includes(req.url)){send(404,{});return;}
    let raw='';req.on('data',b=>{raw+=b;if(raw.length>8192)req.destroy();});
    req.on('end',()=>{
      try{
        const p=new URLSearchParams(raw),id=p.get('client_id');
        if(req.url.endsWith('/test-user')){
          if(p.get('client_secret')!==c.userSecret){send(401,{});return;}
          const variant=p.get('variant');
          const override=variant==='issuer'?{iss:'https://untrusted.invalid'}:variant==='expired'?{exp:1}:variant==='type'?{typ:'ID'}:{};
          let access=token(variant==='audience'?['wrong-audience']:[c.userAudience],variant==='azp'?'wrong-client':c.userClientId,override);
          if(variant==='signature')access=access.slice(0,-8)+'AAAAAAAA';
          send(200,{access_token:access,token_type:'Bearer',expires_in:120});return;
        }
        if(p.get('grant_type')!=='client_credentials'){send(400,{});return;}
        const expected=id===c.nodeClientId?c.nodeSecret:id===c.executionClientId?c.executionSecret:null;
        const audiences=id===c.nodeClientId?[c.evidenceAudience]:[c.managementAudience,c.evidenceAudience];
        const audience=p.get('audience')||c.evidenceAudience;
        if(!expected||p.get('client_secret')!==expected||!audiences.includes(audience)){send(401,{});return;}
        send(200,{access_token:token([audience],id),token_type:'Bearer',expires_in:120});
      }catch{send(400,{});}
    });
  });
  server.requestTimeout=5000;server.headersTimeout=3000;server.listen(8443,'0.0.0.0');
  process.on('SIGTERM',()=>{server.close();server.closeAllConnections();});
}
if(require.main===module)main().catch(()=>{console.error('TEST_ISSUER_STARTUP');process.exitCode=2;});
