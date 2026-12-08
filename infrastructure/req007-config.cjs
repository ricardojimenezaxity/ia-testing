'use strict';
const { isIP } = require('node:net');
const { publicV4 } = require('./req002-egress.cjs');
const REAL = 'https://appdev.fuller.com.mx/dev/auth/realms/omnicanal';
function validate(c) {
  if (!c || !['real','TEST_ONLY_SYNTHETIC_ISSUER'].includes(c.profile)) throw Error('CONFIG_PROFILE_REQUIRED');
  const test = c.profile === 'TEST_ONLY_SYNTHETIC_ISSUER';
  if (!/^req007(?:-[a-z0-9-]{1,40})?$/.test(c.project)) throw Error('CONFIG_PROJECT');
  if (test && !c.project.startsWith('req007-test')) throw Error('TEST_NAMESPACE_REQUIRED');
  for (const k of ['executionClientId','nodeClientId','managementAudience','evidenceAudience','executionAudience','userAudience','userClientId']) {
    if (typeof c[k] !== 'string' || !/^[a-zA-Z0-9._-]{1,128}$/.test(c[k]) || /REQUIRED|REPLACE|PLACEHOLDER/i.test(c[k])) throw Error('MISSING_PUBLIC_CONFIG_' + k);
  }
  if (new Set([c.userClientId,c.nodeClientId,c.executionClientId]).size !== 3) throw Error('DISTINCT_CLIENT_IDS_REQUIRED');
  if ([c.managementAudience,c.evidenceAudience,c.executionAudience].includes(c.userAudience)) throw Error('DISTINCT_TECHNICAL_AUDIENCE_REQUIRED');
  const base = test ? 'https://test-issuer:8443/realms/req007-test-only' : REAL;
  if (c.issuer !== base || c.jwksUri !== base + (test ? '/certs' : '/protocol/openid-connect/certs') || c.tokenEndpoint !== base + (test ? '/token' : '/protocol/openid-connect/token')) throw Error('IDENTITY_ENDPOINT_NOT_AUTHORIZED');
  if (!test && (c.userAudience !== 'account' || c.userClientId !== 'omnicanal-web')) throw Error('USER_IDENTITY_NOT_AUTHORIZED');
  if (!Array.isArray(c.identityIpv4) || c.identityIpv4.length > 8 || (!test && !c.identityIpv4.length) || c.identityIpv4.some(ip => !publicV4(ip))) throw Error('PINNED_PUBLIC_IPV4_REQUIRED');
  if (c.environmentId !== null && !/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(c.environmentId)) throw Error('EXISTING_ENVIRONMENT_UUID_REQUIRED');
  if (!test && !c.environmentId) throw Error('EXISTING_ENVIRONMENT_UUID_REQUIRED');
  return c;
}
function egress(addresses, test = false) {
  if (!Array.isArray(addresses) || !addresses.length || addresses.some(ip => test ? isIP(ip) !== 4 : !publicV4(ip))) throw Error('EGRESS_PINS_REQUIRED');
  const host = test ? 'test-issuer' : 'appdev.fuller.com.mx', port = test ? 8443 : 443;
  return { hosts: addresses.map(ip => `${ip} ${host}`).join('\n')+'\n', config: `http_port 3128\npid_filename /tmp/squid.pid\ncache_effective_user nobody\ncache_effective_group nogroup\ncache_log /dev/null\naccess_log none\ncache_store_log none\ncache deny all\nforwarded_for delete\nvia off\nhosts_file /run/req002/hosts\ndns_nameservers 127.0.0.1\nacl connect method CONNECT\nacl endpoint url_regex -i ^${host.replace(/\./g,'\\.')}:${port}$\nacl port port ${port}\nacl pinned dst ${addresses.join(' ')}\nhttp_access allow connect endpoint port pinned\nhttp_access deny all\nshutdown_lifetime 1 seconds\n` };
}
module.exports = { validate, egress };
if (require.main === module) {
  try { const c = validate(JSON.parse(require('fs').readFileSync(process.argv[2], 'utf8'))); console.log(JSON.stringify(c)); }
  catch (e) { console.error(e.message); process.exitCode=2; }
}
