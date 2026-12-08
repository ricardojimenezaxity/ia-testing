'use strict';
const assert = require('node:assert/strict');
const { configuration, mockConfiguration, publicV4 } = require('./req002-egress.cjs');
let count = 0;
for (const ip of ['0.0.0.0','10.0.0.1','127.0.0.1','169.254.169.254','172.16.0.1','192.168.0.1','100.64.0.1','198.18.0.1','198.51.100.1','203.0.113.1','224.0.0.1','::1']) {
  assert.equal(publicV4(ip), false);
  assert.throws(() => configuration('https://litellm.example/v1', [ip], 'real')); count++;
}
for (const url of ['http://litellm.example/v1','https://user:pass@litellm.example/v1','https://127.0.0.1/v1','https://litellm.example/v1?key=x']) {
  assert.throws(() => configuration(url, ['8.8.8.8'], 'real')); count++;
}
// Pure config construction only: this IP is never contacted and is NOT a supplied model endpoint.
const real = configuration('https://litellm.example/v1', ['8.8.8.8'], 'real');
assert.ok(real.config.includes('http_access deny all'));
assert.ok(real.config.includes('^litellm\\.example:443$'));
assert.ok(real.config.includes('acl pinned dst 8.8.8.8'));
assert.ok(real.config.includes('dns_nameservers 127.0.0.1'));
assert.ok(!real.config.includes('ssl_bump'));
assert.equal(real.hosts, '8.8.8.8 litellm.example\n'); count++;
const mock = mockConfiguration('172.25.0.2');
assert.ok(mock.config.includes('^mock-litellm:8443$'));
assert.throws(() => mockConfiguration('172.25.0.2\nallow all')); count++;
console.log(JSON.stringify({ status:'PASS', tests:count, scope:'Pure egress configuration tests; no network or model inference' }));
