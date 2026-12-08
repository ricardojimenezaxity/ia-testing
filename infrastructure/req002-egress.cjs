'use strict';
const net = require('node:net');
function publicV4(ip) {
  if (net.isIP(ip) !== 4) return false;
  const [a,b,c] = ip.split('.').map(Number);
  return !(a === 0 || a === 10 || a === 127 || a >= 224 || a === 169 && b === 254 || a === 172 && b >= 16 && b <= 31 || a === 192 && (b === 168 || b === 0 || b === 2 || b === 88 && c === 99) || a === 100 && b >= 64 && b <= 127 || a === 198 && (b === 18 || b === 19 || b === 51 && c === 100) || a === 203 && b === 0 && c === 113);
}
function configuration(baseUrl, addresses, profile) {
  const url = new URL(baseUrl), host = url.hostname, port = url.port || '443';
  if (url.protocol !== 'https:' || url.username || url.password || url.hash || url.search || !/^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z][a-z0-9-]*$/i.test(host) || !/^\d{1,5}$/.test(port) || +port > 65535) throw Error('Explicit TLS LiteLLM hostname required');
  if (profile !== 'real' || !Array.isArray(addresses) || !addresses.length || addresses.length > 8 || addresses.some(ip => !publicV4(ip))) {
    throw Error('Approved IPv4 trust list required; public addresses only in real profile');
  }
  return render(host, port, addresses);
}
function render(host, port, ips) {
  const escaped = host.replace(/\./g, '\\.');
  return { hosts: ips.map(ip => `${ip} ${host}`).join('\n') + '\n', config: `http_port 3128\npid_filename /tmp/squid.pid\ncache_effective_user nobody\ncache_effective_group nogroup\ncache_log /dev/null\naccess_log none\ncache_store_log none\ncache deny all\nforwarded_for delete\nvia off\nhttpd_suppress_version_string on\nhosts_file /run/req002/hosts\ndns_nameservers 127.0.0.1\nacl connect method CONNECT\nacl endpoint url_regex -i ^${escaped}:${port}$\nacl port port ${port}\nacl pinned dst ${ips.join(' ')}\nhttp_access allow connect endpoint port pinned\nhttp_access deny all\nshutdown_lifetime 1 seconds\n` };
}
function mockConfiguration(ip) {
  if (net.isIP(ip) !== 4) throw Error('Mock IPv4 required');
  return render('mock-litellm', '8443', [ip]);
}
module.exports = { configuration, mockConfiguration, publicV4 };
if (require.main === module) {
  try {
    let input = ''; process.stdin.on('data', b => { input += b; if(input.length > 32000) process.exit(2); });
    process.stdin.on('end', () => { try { const c = JSON.parse(input); console.log(JSON.stringify(c.profile === 'mock' ? mockConfiguration(c.ip) : configuration(c.baseUrl, c.addresses, c.profile))); } catch { console.error('Invalid REQ002 egress trust configuration'); process.exitCode = 2; } });
  } catch { console.error('Invalid REQ002 egress trust configuration'); process.exitCode = 2; }
}
