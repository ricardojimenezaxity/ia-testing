'use strict';
// Executed by the host verifier, before any browser starts. Only a controlled canary IP is probed.
const fs = require('node:fs');
const net = require('node:net');
const [address, mode] = process.argv.slice(2);
const routes = fs.readFileSync('/proc/net/route', 'utf8');
if (mode === 'denied' && routes.split('\n').slice(1).some(line => line.trim() && line.trim().split(/\s+/)[1] === '00000000')) throw Error('Default IPv4 route exists');
const ipv6 = fs.readFileSync('/proc/net/ipv6_route', 'utf8');
if (mode === 'denied' && ipv6.split('\n').some(line => /^0{32} 00 /.test(line) && !line.endsWith('lo'))) throw Error('IPv6 default route exists');
const socket = net.connect({ host: address, port: 18080 });
socket.setTimeout(1500);
let done = false;
function finish(reachable) {
  if (done) return; done = true; socket.destroy();
  console.log(JSON.stringify({ address, reachable, mode, routes, ipv6 }));
  process.exitCode = reachable === (mode === 'allowed') ? 0 : 1;
}
socket.on('connect', () => finish(true)); socket.on('error', () => finish(false)); socket.on('timeout', () => finish(false));
