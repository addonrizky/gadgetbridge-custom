// Minimal receiver for watch data. Run: API_TOKEN=secret node server.js
const http = require('http'), fs = require('fs');
const TOKEN = process.env.API_TOKEN || 'dev-token';
http.createServer((req, res) => {
  if (req.method === 'POST' && req.url === '/api/samples') {
    if (req.headers.authorization !== `Bearer ${TOKEN}`) { res.writeHead(401); return res.end(); }
    let body = '';
    req.on('data', c => (body += c));
    req.on('end', () => {
      try {
        const { deviceId, samples } = JSON.parse(body); // samples: [{ts, type, value}]
        fs.appendFileSync('samples.jsonl', samples.map(s => JSON.stringify({ deviceId, ...s })).join('\n') + '\n');
        res.writeHead(200, {'Content-Type':'application/json'}); res.end(JSON.stringify({ ok: true, count: samples.length }));
      } catch { res.writeHead(400); res.end(); }
    });
  } else { res.writeHead(404); res.end(); }
}).listen(process.env.PORT || 3000);
