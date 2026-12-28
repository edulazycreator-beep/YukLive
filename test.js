const puppeteer = require('puppeteer-core'), http = require('http'), fs = require('fs'), path = require('path');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const id = 'opl' + Math.random().toString(36).slice(2, 12), guest = id + 'g', me = id + 'h';
const args = ['--no-sandbox', '--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--disable-features=WebRtcHideLocalIpsWithMdns'];
http.createServer((q, s) => { const f = path.join('web', q.url.split('?')[0]); if (!fs.existsSync(f)) { s.writeHead(404); return s.end(); } s.writeHead(200, { 'content-type': f.endsWith('.js') ? 'text/javascript' : 'text/html' }); fs.createReadStream(f).pipe(s); }).listen(8080);
(async () => {
  const chrome = '/usr/bin/google-chrome';
  const A = await puppeteer.launch({ executablePath: chrome, args, headless: true, defaultViewport: { width: 1280, height: 720 } });
  const B = await puppeteer.launch({ executablePath: chrome, args, headless: true, defaultViewport: { width: 1280, height: 720 } });
  const host = await A.newPage();
  const DBG=[]; host.on('console',(m)=>{const t=m.text(); if(/Sending|OUT|IN |offer|publish|seed|answer|error|fail/i.test(t)) DBG.push(t.slice(0,700))}); host.on('pageerror', (e) => console.log('HOST ERR', e.message)); host.on('console', (m) => ['error', 'warn'].includes(m.type()) && console.log('HOST', m.type(), m.text().slice(0, 200)));
  await host.evaluateOnNewDocument(() => {
    window.LOG = []; window.IN = { chunks: 0, peak: 0, voiced: 0 }; let phase = 0;
    window.CallHost = {
      event(t, d) { window.LOG.push([Math.round(performance.now()), t, d]); },
      exchange(b64) {
        if (b64) { const s = atob(b64), n = s.length / 2; let p = 0; for (let i = 0; i < n; i++) { let v = s.charCodeAt(2 * i) | (s.charCodeAt(2 * i + 1) << 8); if (v > 32767) v -= 65536; p = Math.max(p, Math.abs(v)); } IN.chunks++; IN.peak = Math.max(IN.peak, p); if (p > 300) IN.voiced++; }
        const n = 960, a = new Int16Array(n); for (let i = 0; i < n; i++) { a[i] = 9000 * Math.sin(phase); phase += 2 * Math.PI * 440 / 48000; }
        return btoa(String.fromCharCode.apply(null, new Uint8Array(a.buffer)));
      },
    };
  });
  const tapped = (page) => page.evaluateOnNewDocument(() => { window.PCS = []; const R = RTCPeerConnection; window.RTCPeerConnection = function (...a) { const p = new R(...a); PCS.push(p); return p; }; window.RTCPeerConnection.prototype = R.prototype; Object.assign(window.RTCPeerConnection, R); if (R.generateCertificate) window.RTCPeerConnection.generateCertificate = R.generateCertificate.bind(R); });
  await tapped(host);
  await host.goto(`http://localhost:8080/host.html?guest=${guest}&me=${me}&name=Studio`, { waitUntil: 'domcontentloaded' });
  await sleep(8000);
  console.log('sebelum tamu', JSON.stringify(await host.evaluate(() => LOG)));
  // Yang dilihat tamu di HP, dengan tautan persis seperti buatan aplikasi
  const page = await B.newPage(); await tapped(page); const GL=[]; page.on('console',(m)=>GL.push(m.type()+' '+m.text().slice(0,220)));
  await page.setViewport({ width: 390, height: 780, isMobile: true, hasTouch: true, deviceScaleFactor: 2 });
  await page.setUserAgent('Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36');
  const url = `https://vdo.ninja/?push=${guest}&view=${me}&webcam&label&quality=1&title=` + encodeURIComponent('Siaran wartamimi');
  console.log(url); await page.goto(url, { waitUntil: 'domcontentloaded' });
  const seen = async (t) => { await page.screenshot({ path: `out/tamu-${t}.png` }); console.log(t, JSON.stringify(await page.evaluate(() => { const vis = (e) => { const r = e.getBoundingClientRect(), c = getComputedStyle(e); return r.width > 4 && r.height > 4 && c.visibility !== 'hidden' && c.display !== 'none' && r.top < innerHeight && r.bottom > 0; }; return { title: document.title, tombol: [...document.querySelectorAll('button,input,select,[role=button]')].filter(vis).map((e) => (e.id || '') + '|' + (e.innerText || e.value || e.placeholder || '').trim().slice(0, 60)), lebar: document.documentElement.scrollWidth }; }))); };
  await sleep(3500); await seen('1-buka');
  // Kotak nama muncul lebih dulu (label kosong)
  const named = await page.evaluate(() => { const i = [...document.querySelectorAll('input')].find((e) => e.getBoundingClientRect().width > 40 && /prompt|name|label/i.test(e.id + e.placeholder + e.className)); if (!i) return null; i.focus(); return i.id || i.className || 'ada'; });
  console.log('kotak nama', named);
  if (named) { await page.keyboard.type('Budi'); await sleep(300); await seen('2-nama'); await page.keyboard.press('Enter'); await sleep(1500); }
  await sleep(2500); await seen('3-kamera');
  const start = await page.evaluate(() => { const b = [...document.querySelectorAll('button')].find((e) => e.getBoundingClientRect().width > 20 && /start|join|share/i.test(e.innerText + e.id)); if (!b) return null; const t = b.id + '|' + b.innerText; b.click(); return t; });
  console.log('tombol mulai', start);
  await sleep(6000); await seen('4-tersambung');
    const stats = async (p) => p.evaluate(async () => { const out = []; for (const pc of window.PCS) { if (pc.connectionState === 'closed') continue; const s = await pc.getStats(); s.forEach((r) => { if (r.type === 'inbound-rtp' || r.type === 'outbound-rtp') out.push([r.type, r.kind, r.frameWidth, r.frameHeight, r.framesPerSecond, r.bytesReceived || r.bytesSent, r.audioLevel, r.totalAudioEnergy, r.decoderImplementation || r.encoderImplementation]); }); } return out; });
  for (let i = 0; i < 3; i++) {
    await sleep(5000);
    console.log(i * 5 + 5, 's host', JSON.stringify(await host.evaluate(() => IN)), JSON.stringify(await stats(host)));
    console.log('    tamu', JSON.stringify(await stats(page)));
    if (i === 2) { await host.screenshot({ path: 'out/host.png' }); await page.screenshot({ path: 'out/tamu.png' }); }
  }
  console.log('PCS tamu', JSON.stringify(await page.evaluate(()=>PCS.map(p=>[p.connectionState,p.signalingState,p.getReceivers().length,p.getSenders().length]))), 'PCS host', JSON.stringify(await host.evaluate(()=>PCS.map(p=>[p.connectionState,p.signalingState,p.getReceivers().length,p.getSenders().length]))));
  console.log('LOG host', JSON.stringify(await host.evaluate(() => LOG)));
  console.log('LOG tamu\n'+GL.slice(0,30).join('\n'));

  process.exit(0);
})().catch((e) => { console.log('GAGAL', e); process.exit(1); });
