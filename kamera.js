// Tamu mematikan dan menyalakan kameranya, lalu menutup dan membuka lagi tautannya
const puppeteer = require('puppeteer-core'), http = require('http'), fs = require('fs'), path = require('path');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const id = Math.random().toString(36).slice(2, 14), guest = 'opl' + id + 'g', me = 'opl' + id + 'h';
const args = ['--no-sandbox', '--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--disable-features=WebRtcHideLocalIpsWithMdns'];
http.createServer((q, s) => { const f = path.join('web', q.url.split('?')[0]); if (!fs.existsSync(f)) { s.writeHead(404); return s.end(); } s.writeHead(200, { 'content-type': f.endsWith('.js') ? 'text/javascript' : 'text/html' }); fs.createReadStream(f).pipe(s); }).listen(8085);
(async () => {
  const o = { executablePath: '/usr/bin/google-chrome', args, headless: true };
  const A = await puppeteer.launch(o), B = await puppeteer.launch(o);
  const host = await A.newPage(); host.on('pageerror', (e) => console.log('GALAT', e.message));
  await host.evaluateOnNewDocument(() => { window.LOG = []; window.PEAK = 0; window.CallHost = { event(t, d) { if (t !== 'latency') LOG.push([Math.round(performance.now() / 100) / 10, t, d]); }, exchange(b) { if (b) { const s = atob(b); for (let i = 1; i < s.length; i += 2) { let v = s.charCodeAt(i); if (v > 127) v = 256 - v; PEAK = Math.max(PEAK, v / 128); } } return ''; } }; });
  await host.goto(`http://localhost:8085/host.html?guest=${guest}&me=${me}&name=Studio`, { waitUntil: 'domcontentloaded' });
  await sleep(5000);
  const join = async () => { const p = await B.newPage(); await p.goto(`https://vdo.ninja/?push=${guest}&view=${me}&webcam&quality=1`, { waitUntil: 'domcontentloaded' }); await p.waitForSelector('#gowebcam', { visible: true, timeout: 40000 }); await sleep(2500); await p.evaluate(() => document.getElementById('gowebcam').click()); return p; };
  const tell = async (t) => console.log(t, JSON.stringify(await host.evaluate(() => { const l = LOG.splice(0), p = PEAK; PEAK = 0; return { puncak: +p.toFixed(2), log: l }; })));
  let g = await join(); await sleep(15000); await tell('tersambung');
  console.log('tombol kamera', await g.evaluate(() => { const b = document.getElementById('mutevideobutton'); if (b) b.click(); return !!b; }));
  await sleep(9000); await tell('kamera dimatikan'); await host.screenshot({ path: 'mati.png' });
  await g.evaluate(() => document.getElementById('mutevideobutton').click());
  await sleep(6000); await tell('kamera dinyalakan');
  await g.close(); await sleep(16000); await tell('tamu menutup halaman');
  g = await join(); await sleep(35000); await tell('tamu membuka lagi');
  process.exit(0);
})().catch((e) => { console.log('GAGAL', e.message); process.exit(1); });
