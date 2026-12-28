// Mengubah PowerPoint menjadi gambar: satu slide ditampilkan, lalu aplikasi memotret layarnya.
import { PptxViewer, RECOMMENDED_ZIP_LIMITS } from '@aiden0z/pptx-renderer';

const host = window.DeckHost;
const box = document.getElementById('slide');
const mark = document.getElementById('mark');
const F = (n) => `url(fonts/${n}.woff2)`;
// Pengganti yang lebar hurufnya sama, supaya baris teks tidak bergeser dari aslinya.
const faces = [];
function family(names, file) {
  for (const name of names) {
    for (const [suffix, weight, style] of [['Regular', '400', 'normal'], ['Bold', '700', 'normal'], ['Italic', '400', 'italic'], ['BoldItalic', '700', 'italic']]) {
      faces.push({ family: name, source: F(`${file}-${suffix}`), descriptors: { weight, style } });
    }
  }
}
family(['Calibri', 'Calibri Light', 'Aptos', 'Aptos Display'], 'Carlito');
family(['Arial', 'Helvetica'], 'LiberationSans');
family(['Times New Roman', 'Times'], 'LiberationSerif');

let viewer, slides = [], width = 0, height = 0, scale = 1, current;

// Wingdings dan Symbol tidak ada di Android: hurufnya diganti simbol Unicode yang sama.
const WING = {
  0x21: '\u270F\uFE0E', 0x28: '\u260E\uFE0E', 0x2A: '\u2709\uFE0E', 0x45: '\u261C', 0x46: '\u261E', 0x4A: '\u263A\uFE0E', 0x4C: '\u2639\uFE0E',
  0x6C: '\u25CF', 0x6D: '\u274D', 0x6E: '\u25A0', 0x6F: '\u25A1', 0x70: '\u2750', 0x71: '\u2751', 0x72: '\u2752', 0x73: '\u25C6', 0x74: '\u25C6',
  0x75: '\u25C6', 0x76: '\u2756', 0x77: '\u25C6', 0x9E: '\u00B7', 0x9F: '\u2022', 0xA1: '\u25CB', 0xA4: '\u25C9', 0xA7: '\u25AA', 0xA8: '\u25FB', 0xAA: '\u2726',
  0xAB: '\u2605', 0xD8: '\u27A2', 0xDC: '\u27B2', 0xDF: '\u2190', 0xE0: '\u2192', 0xE1: '\u2191', 0xE2: '\u2193', 0xE8: '\u2794', 0xEF: '\u21E6', 0xF0: '\u21E8',
  0xF1: '\u21E7', 0xF2: '\u21E9', 0xFB: '\u2717', 0xFC: '\u2713', 0xFD: '\u2612', 0xFE: '\u2611\uFE0E',
};
const SYM = {
  0xA3: '\u2264', 0xA5: '\u221E', 0xAC: '\u2190', 0xAE: '\u2192', 0xB1: '\u00B1', 0xB3: '\u2265', 0xB4: '\u00D7', 0xB7: '\u2022', 0xB8: '\u00F7',
  0xB9: '\u2260', 0xBB: '\u2248', 0xD6: '\u221A', 0xDE: '\u21D2', 0xE5: '\u2211', 0xF2: '\u222B',
};
const GREEK = '\u03B1\u03B2\u03C7\u03B4\u03B5\u03C6\u03B3\u03B7\u03B9\u03D5\u03BA\u03BB\u03BC\u03BD\u03BF\u03C0\u03B8\u03C1\u03C3\u03C4\u03C5\u03D6\u03C9\u03BE\u03C8\u03B6';
[...GREEK].forEach((c, i) => { SYM[0x61 + i] = c; if (c !== '\u03C6' && c !== '\u03D5' && c !== '\u03D6') SYM[0x41 + i] = c.toUpperCase(); });

function symbols(root) {
  const walk = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
  let t;
  while ((t = walk.nextNode())) {
    let e = t.parentElement;
    while (e && e !== root && !(e.style && e.style.fontFamily)) e = e.parentElement;
    const font = e && e !== root ? e.style.fontFamily : '';
    const map = /wingdings/i.test(font) ? WING : /^["']?symbol["']?(,|$)/i.test(font) ? SYM : null;
    if (!map) continue;
    t.data = [...t.data].map((c) => { const k = c.charCodeAt(0); return map[k >= 0xF000 && k <= 0xF0FF ? k - 0xF000 : k] || c; }).join('');
  }
}

window.openDeck = async (url) => {
  try {
    const data = await (await fetch(url)).arrayBuffer();
    const hidden = document.createElement('div');
    hidden.style.width = '960px';
    viewer = await PptxViewer.open(data, hidden, {
      renderMode: 'slide', lazySlides: true, lazyMedia: true, pdfjs: false, externalMedia: 'block', fontFaces: faces, zipLimits: RECOMMENDED_ZIP_LIMITS,
    });
    // Slide yang disembunyikan di PowerPoint dilewati, sama seperti saat presentasi.
    const all = viewer.presentationData.slides;
    slides = all.filter((s) => !s.hidden).map((s) => s.index);
    if (!slides.length) slides = all.map((s) => s.index);
    const ratio = viewer.slideWidth / viewer.slideHeight;
    width = Math.min(1920, Math.round(1080 * ratio));
    height = Math.min(1080, Math.round(width / ratio));
    scale = width / viewer.slideWidth;
    box.style.width = width + 'px';
    box.style.height = height + 'px';
    host.opened(slides.length, width, height, JSON.stringify(slides.map((i) => all[i].slidePath || '')));
  } catch (e) {
    host.failed(String((e && e.message) || e));
  }
};

const wait = (ms) => new Promise((r) => setTimeout(r, ms));
const frame = () => new Promise((r) => requestAnimationFrame(() => r()));
const limit = (p, ms) => Promise.race([p, wait(ms)]);

window.showSlide = async (n) => {
  try {
    const next = document.createElement('div');
    next.style.cssText = `position:absolute;left:0;top:0;width:${width}px;height:${height}px;overflow:hidden;background:#fff`;
    box.appendChild(next);
    const handle = viewer.renderSlideToContainer(slides[n], next, scale);
    if (handle) await limit(handle.ready, 8000);
    symbols(next);
    await limit(document.fonts.ready, 4000);
    await limit(Promise.all([...next.querySelectorAll('img')].map((i) => i.decode().catch(() => {}))), 8000);
    // Grafik digambar dengan animasi; tunggu sampai diam.
    await wait(next.querySelector('canvas') ? 1200 : 60);
    if (current) { current.handle && current.handle.dispose(); current.el.remove(); }
    current = { handle, el: next };
    await frame();
    await frame();
    // Tanda di bawah gambar: aplikasi memotret hanya kalau warnanya milik slide ini.
    mark.style.background = `rgb(${((n + 1) % 16) * 16},${((n + 1) >> 4) * 16},128)`;
  } catch (e) {
    host.failed(String((e && e.message) || e));
  }
};
host && host.loaded();
window.deckReady = true;
