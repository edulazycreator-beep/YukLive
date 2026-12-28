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
  const page = await B.newPage(); await tapped(page); const GL=[]; page.on('console',(m)=>GL.push(m.type()+' '+m.text().slice(0,220)));
  const url = process.env.GUEST || `https://vdo.ninja/?push=${guest}&view=${me}&webcam&autostart&label=Budi&quality=1`;
  console.log(url); await page.goto(url, { waitUntil: 'domcontentloaded' });
  const stats = async (p) => p.evaluate(async () => { const out = []; for (const pc of window.PCS) { if (pc.connectionState === 'closed') continue; const s = await pc.getStats(); s.forEach((r) => { if (r.type === 'inbound-rtp' || r.type === 'outbound-rtp') out.push([r.type, r.kind, r.frameWidth, r.frameHeight, r.framesPerSecond, r.bytesReceived || r.bytesSent, r.audioLevel, r.totalAudioEnergy, r.decoderImplementation || r.encoderImplementation]); }); } return out; });
  for (let i = 0; i < 4; i++) {
    await sleep(5000);
    console.log(i * 5 + 5, 's host', JSON.stringify(await host.evaluate(() => IN)), JSON.stringify(await stats(host)));
    console.log('    tamu', JSON.stringify(await stats(page)));
    if (i === 3) { await host.screenshot({ path: 'out/host.png' }); await page.screenshot({ path: 'out/tamu.png' }); }
  }
  console.log('PCS tamu', JSON.stringify(await page.evaluate(()=>PCS.map(p=>[p.connectionState,p.signalingState,p.getReceivers().length,p.getSenders().length]))), 'PCS host', JSON.stringify(await host.evaluate(()=>PCS.map(p=>[p.connectionState,p.signalingState,p.getReceivers().length,p.getSenders().length]))));
  console.log('DBG host\n'+DBG.slice(28,150).join('\n')); console.log('LOG tamu\n'+GL.slice(0,90).join('\n'));
  process.exit(0);

  await page.close(); await sleep(12000);
  console.log('setelah keluar', JSON.stringify(await host.evaluate(() => LOG.slice(-6))));
  const again = await B.newPage(); await tapped(again); await again.goto(url, { waitUntil: 'domcontentloaded' }); await sleep(20000);
  console.log('masuk lagi', JSON.stringify(await host.evaluate(() => LOG.slice(-8))), JSON.stringify(await stats(host)));
  await host.screenshot({ path: 'out/host2.png' });
  console.log('semua', JSON.stringify(await host.evaluate(() => LOG)));
  process.exit(0);
})().catch((e) => { console.log('GAGAL', e); process.exit(1); });
