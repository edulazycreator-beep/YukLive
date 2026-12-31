// Buka web controller di Chrome runner dan pakai tombolnya
const puppeteer = require('puppeteer-core'), fs = require('fs');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const pin = process.argv[2], O = process.argv[3];
(async () => {
  const b = await puppeteer.launch({ executablePath: '/usr/bin/google-chrome', headless: true, args: ['--no-sandbox'], defaultViewport: { width: 1280, height: 860 } });
  const p = await b.newPage(); p.on('pageerror', (e) => console.log('GALAT', e.message)); p.on('console', (m) => m.type() === 'error' && console.log('KONSOL', m.text()));
  await p.goto('http://127.0.0.1:18080/', { waitUntil: 'load' }); await sleep(800);
  await p.type('#pin', pin); await p.click('#login button'); await sleep(2500);
  const state = async () => (await (await fetch(`http://127.0.0.1:18080/api/state?pin=${pin}`)).json());
  console.log('awal', JSON.stringify(await state()));
  await p.screenshot({ path: O + '/remote-1.png', fullPage: false });
  const names = await p.$$eval('.scene', (l) => l.map((e) => e.firstChild.textContent)); console.log('scene', names);
  const pick = async (sel, i) => { const l = await p.$$(sel); if (l[i]) { await l[i].click(); await sleep(1500); } else console.log('tidak ada', sel, i); };
  const deck = names.indexOf('Presentasi'); if (deck >= 0) { await pick('.scene', deck); await sleep(2500); await pick('.turn .main', 0); await p.screenshot({ path: O + '/remote-2-slide.png' }); console.log('slide', JSON.stringify((await state()).deck)); }
  const media = names.indexOf('Media'); if (media >= 0) { await pick('.scene', media); await sleep(3000); await p.screenshot({ path: O + '/remote-3-media.png' }); console.log('media', JSON.stringify((await state()).media), JSON.stringify((await state()).music)); }
  const ov = names.indexOf('Chroma'); if (ov >= 0) { await pick('.scene', ov); await sleep(1500); const a = (await state()).overlays.map((x) => x.on); await pick('#overlays .row', 0); const c = (await state()).overlays.map((x) => x.on); console.log('overlay', JSON.stringify(a), '->', JSON.stringify(c)); }
  await p.click('#rec'); await sleep(3000); console.log('rekam', (await state()).recording); await p.screenshot({ path: O + '/remote-4-rekam.png' }); await p.click('#rec'); await sleep(1500); console.log('rekam', (await state()).recording);
  await p.setViewport({ width: 390, height: 844, deviceScaleFactor: 2 }); await sleep(800); await p.screenshot({ path: O + '/remote-5-hp.png' });
  const bad = await fetch('http://127.0.0.1:18080/api/state?pin=0000x'); console.log('pin salah', bad.status);
  await b.close(); process.exit(0);
})().catch((e) => { console.log('GAGAL', e.message); process.exit(1); });
