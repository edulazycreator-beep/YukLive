// Urutan dan versi peramban: node susun.js <hostChrome> <tamu dulu? 1/0> <jeda detik>
const puppeteer = require('puppeteer-core'), lama = require('puppeteer20'), http = require('http'), fs = require('fs'), path = require('path');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const [, , hostChrome, guestFirst, gap, port] = process.argv;
const id = Math.random().toString(36).slice(2, 14), guest = 'opl' + id + 'g', me = 'opl' + id + 'h';
const args = ['--no-sandbox', '--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--disable-features=WebRtcHideLocalIpsWithMdns'];
http.createServer((q, s) => { const f = path.join('web', q.url.split('?')[0]); if (!fs.existsSync(f)) { s.writeHead(404); return s.end(); } s.writeHead(200, { 'content-type': f.endsWith('.js') ? 'text/javascript' : 'text/html' }); fs.createReadStream(f).pipe(s); }).listen(+port);
const tag = `[${guestFirst === '1' ? 'tamu dulu' : 'host dulu'} ${path.basename(path.dirname(path.dirname(hostChrome)))}]`;
(async () => {
  const A = await (hostChrome.includes('113') ? lama : puppeteer).launch({ executablePath: hostChrome, args, headless: 'new' }), B = await puppeteer.launch({ executablePath: '/usr/bin/google-chrome', args, headless: true });
  console.log(tag, 'host', await A.version());
  const openGuest = async () => { const p = await B.newPage(); await p.goto(`https://vdo.ninja/?push=${guest}&view=${me}&webcam&quality=1`, { waitUntil: 'domcontentloaded' }); await p.waitForSelector('#gowebcam', { visible: true, timeout: 40000 }); await sleep(2500); await p.evaluate(() => document.getElementById('gowebcam').click()); console.log(tag, 'tamu menekan START'); return p; };
  const openHost = async () => { const p = await A.newPage(); p.on('pageerror', (e) => console.log(tag, 'GALAT', e.message)); p.on('console', (m) => { const t = m.text(); if (/error|fail|not found|unknown|denied|exception/i.test(t)) console.log(tag, 'konsol', t.slice(0, 260)); });
    await p.evaluateOnNewDocument(() => { window.LOG = []; window.N = 0; window.CallHost = { event(t, d) { LOG.push([Math.round(performance.now()), t, d]); }, exchange(b) { if (b) N++; return ''; } }; });
    await p.goto(`http://localhost:${port}/host.html?guest=${guest}&me=${me}&name=Studio`, { waitUntil: 'domcontentloaded' }); return p; };
  let host;
  if (guestFirst === '1') { await openGuest(); await sleep(+gap * 1000); host = await openHost(); } else { host = await openHost(); await sleep(+gap * 1000); await openGuest(); }
  for (let i = 0; i < 9; i++) { await sleep(5000); const s = await host.evaluate(() => ({ status: LOG.filter((x) => x[1] === 'status').map((x) => [x[0], JSON.parse(x[2]).status]), video: LOG.filter((x) => x[1] === 'video').slice(-1), suara: N })); if (i === 8 || s.status.some((x) => x[1] === 'live')) { console.log(tag, JSON.stringify(s)); if (i > 1) break; } }
  process.exit(0);
})().catch((e) => { console.log(tag, 'GAGAL', e.message); process.exit(1); });
