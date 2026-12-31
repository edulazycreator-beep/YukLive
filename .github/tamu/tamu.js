// Tamu OPLCall sungguhan di Chrome runner, dengan kamera & mikrofon tiruan
const puppeteer = require('puppeteer-core');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const id = process.argv[2], O = process.argv[3];
(async () => {
  const b = await puppeteer.launch({ executablePath: '/usr/bin/google-chrome', headless: true, defaultViewport: { width: 390, height: 780 },
    args: ['--no-sandbox', '--autoplay-policy=no-user-gesture-required', '--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--disable-features=WebRtcHideLocalIpsWithMdns'] });
  const p = await b.newPage();
  await p.evaluateOnNewDocument(() => { window.PCS = []; const R = RTCPeerConnection; window.RTCPeerConnection = function (...a) { const x = new R(...a); PCS.push(x); return x; }; window.RTCPeerConnection.prototype = R.prototype; Object.assign(window.RTCPeerConnection, R); if (R.generateCertificate) window.RTCPeerConnection.generateCertificate = R.generateCertificate.bind(R); });
  await p.goto(`https://vdo.ninja/?push=opl${id}g&view=opl${id}h&webcam&quality=1`, { waitUntil: 'domcontentloaded' });
  await p.waitForSelector('#gowebcam', { visible: true, timeout: 60000 }); await sleep(3000);
  await p.evaluate(() => document.getElementById('gowebcam').click());
  console.log(new Date().toISOString(), 'tamu siap');
  let last = '';
  for (let i = 0; i < 400; i++) {
    await sleep(3000);
    const s = JSON.stringify(await p.evaluate(async () => { const out = []; for (const pc of PCS) { if (pc.connectionState === 'closed') continue; out.push(pc.connectionState); const st = await pc.getStats(); st.forEach((r) => { if (r.type === 'outbound-rtp' || r.type === 'inbound-rtp') out.push([r.type.slice(0, 3), r.kind, r.frameWidth || '', r.framesPerSecond || '', r.audioLevel != null ? +r.audioLevel.toFixed(3) : '', Math.round((r.bytesSent || r.bytesReceived) / 1000) + 'kB']); if (r.type === 'candidate-pair' && r.nominated) out.push('rtt ' + r.currentRoundTripTime); }); } return out; }));
    if (s !== last) console.log(new Date().toISOString().slice(11, 19), s); last = s;
  }
})().catch((e) => { console.log('GAGAL', e.message); process.exit(1); });
