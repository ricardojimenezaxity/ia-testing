'use strict';
const http = require('node:http');
const fs = require('node:fs');
const html = fs.readFileSync('/fixture/index.html');
http.createServer((req, res) => {
  res.setHeader('Content-Security-Policy', "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self' http://test-fixture:8081; img-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'");
  res.setHeader('Cache-Control', 'no-store');
  if (req.url === '/health') { res.end('ok'); return; }
  if (req.url === '/redirect-denied') {
    // Controlled denied destination; never a third-party endpoint.
    res.writeHead(302, { location: 'http://test-fixture:8081/canary' }); res.end(); return;
  }
  if (req.url === '/restrictions') {
    res.setHeader('Content-Type', 'text/html; charset=utf-8');
    res.end('<!doctype html><p role="status">Pending</p><script>fetch("http://test-fixture:8081/canary").then(()=>document.querySelector("p").textContent="Unexpected access").catch(()=>document.querySelector("p").textContent="Subresource denied");</script>'); return;
  }
  if (!['/', '/state', '/slow'].includes(req.url)) { res.writeHead(404); res.end(); return; }
  if (req.url === '/slow') { const timer = setTimeout(() => { res.writeHead(504); res.end(); }, 15000); req.on('close', () => clearTimeout(timer)); return; }
  res.setHeader('Content-Type', 'text/html; charset=utf-8'); res.end(html);
}).listen(8080, '0.0.0.0');
