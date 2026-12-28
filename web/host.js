// Sisi aplikasi dari OPLCall: menampilkan tamu, meneruskan suaranya ke mixer, dan mengirim suara siaran
// kembali ke tamu tanpa suaranya sendiri. Sambungan memakai VDO.Ninja SDK (MPL-2.0).
(function () {
  const host = window.CallHost;
  const q = new URLSearchParams(location.search);
  const guest = q.get('guest'), me = q.get('me'), name = q.get('name') || 'OPhoneLive';
  const video = document.getElementById('video'), still = document.getElementById('still');
  const RATE = 48000, CHUNK = 960;
  const say = (type, data) => host.event(type, JSON.stringify(data || {}));

  // ------------------------------------------------------------------ Suara dua arah
  const WORKLET = `
    class Duplex extends AudioWorkletProcessor {
      constructor() {
        super();
        this.heard = new Float32Array(${CHUNK}); this.n = 0;
        this.queue = []; this.at = 0;
        this.port.onmessage = (e) => { this.queue.push(e.data); while (this.queue.length > 8) { this.queue.shift(); this.at = 0; } };
      }
      process(inputs, outputs) {
        const a = inputs[0][0], b = inputs[0][1] || a, out = outputs[0][0];
        for (let i = 0; i < out.length; i++) {
          this.heard[this.n++] = a ? (a[i] + b[i]) / 2 : 0;
          if (this.n === ${CHUNK}) { this.port.postMessage(this.heard.slice(0)); this.n = 0; }
          const q = this.queue[0];
          out[i] = q ? q[this.at++] : 0;
          if (q && this.at >= q.length) { this.queue.shift(); this.at = 0; }
        }
        for (let c = 1; c < outputs[0].length; c++) outputs[0][c].set(out);
        return true;
      }
    }
    registerProcessor('duplex', Duplex);`;

  function toBase64(f) {
    const pcm = new Int16Array(f.length);
    for (let i = 0; i < f.length; i++) pcm[i] = Math.max(-1, Math.min(1, f[i])) * 32767;
    return btoa(String.fromCharCode.apply(null, new Uint8Array(pcm.buffer)));
  }
  function toFloat(b64) {
    const s = atob(b64), bytes = new Uint8Array(s.length);
    for (let i = 0; i < s.length; i++) bytes[i] = s.charCodeAt(i);
    const pcm = new Int16Array(bytes.buffer), f = new Float32Array(pcm.length);
    for (let i = 0; i < f.length; i++) f[i] = pcm[i] / 32768;
    return f;
  }

  let ac, duplex, back, source, audioTrack;
  async function audio() {
    ac = new AudioContext({ sampleRate: RATE, latencyHint: 'interactive' });
    await ac.audioWorklet.addModule(URL.createObjectURL(new Blob([WORKLET], { type: 'text/javascript' })));
    duplex = new AudioWorkletNode(ac, 'duplex', { numberOfInputs: 1, numberOfOutputs: 1, outputChannelCount: [1] });
    back = ac.createMediaStreamDestination();
    duplex.connect(back);
    duplex.port.onmessage = (e) => {
      // Satu panggilan untuk dua arah: suara tamu masuk, suara siaran keluar.
      const out = host.exchange(audioTrack ? toBase64(e.data) : '');
      if (out) duplex.port.postMessage(toFloat(out));
    };
    if (ac.state !== 'running') ac.resume().catch(() => {});
  }

  // ------------------------------------------------------------------ Gambar & suara tamu
  const stream = new MediaStream();

  function look() {
    const t = stream.getVideoTracks()[0];
    const seen = !!t && t.readyState === 'live' && !t.muted;
    still.style.display = connected && !seen ? 'flex' : 'none';
    video.style.visibility = seen ? 'visible' : 'hidden';
    say('video', { on: seen, width: seen ? video.videoWidth : 0, height: seen ? video.videoHeight : 0 });
  }
  function attach(track) {
    stream.getTracks().filter((t) => t.kind === track.kind && t !== track).forEach((t) => stream.removeTrack(t));
    if (!stream.getTracks().includes(track)) stream.addTrack(track);
    // Baru dipasang saat ada isinya: elemen video yang kosong menahan halaman tetap berstatus memuat.
    if (video.srcObject !== stream) video.srcObject = stream;
    if (track.kind === 'audio') {
      audioTrack = track;
      if (source) source.disconnect();
      source = ac.createMediaStreamSource(new MediaStream([track]));
      source.connect(duplex);
      track.onended = () => { if (audioTrack === track) audioTrack = null; };
    } else {
      track.onmute = track.onunmute = track.onended = look;
    }
    video.play().catch(() => {});
    look();
  }
  video.addEventListener('resize', look);
  video.addEventListener('playing', look);

  // ------------------------------------------------------------------ Sambungan
  let sdk, connected = false, lastSeen = 0;
  function status(s, extra) { say('status', Object.assign({ status: s }, extra)); }

  async function start() {
    status('opening');
    await audio();
    sdk = new VDONinjaSDK({ label: name, debug: true });
    const on = (n, f) => sdk.addEventListener(n, (e) => f(e.detail || {}));
    on('track', (d) => { if (!d.streamID || d.streamID === guest) attach(d.track); });
    on('peerInfo', (d) => { if (d.info && d.info.label) say('name', { name: String(d.info.label) }); });
    on('dataChannelOpen', (d) => { if (d.type === 'viewer') { lastSeen = Date.now(); if (!connected) { connected = true; status('live'); look(); } } });
    on('peerConnected', () => { lastSeen = Date.now(); });
    on('connectionRecovering', () => { if (connected) status('recovering'); });
    on('connectionRecovered', () => { if (connected) status('live'); });
    on('disconnected', (d) => { if (!d.intentional) status('offline'); });
    on('reconnected', () => status(connected ? 'live' : 'waiting'));
    on('peerLatency', (d) => say('latency', { ms: Math.round(d.latency || 0) }));
    await connectForever();
  }

  async function connectForever() {
    for (let wait = 2000; ; wait = Math.min(wait * 2, 30000)) {
      try {
        await sdk.connect();
        await sdk.publish(back.stream, { streamID: me, label: name });
        status('waiting');
        watch();
        return;
      } catch (e) {
        status('offline', { reason: String((e && e.message) || e) });
        await new Promise((r) => setTimeout(r, wait));
      }
    }
  }

  function guestLink() {
    for (const [, c] of sdk.connections || []) if (c.viewer && c.viewer.streamID === guest) return c.viewer;
    return null;
  }

  /** Tamu bisa datang kapan saja, keluar, lalu masuk lagi lewat tautan yang sama. */
  async function watch() {
    let asked = 0;
    for (;;) {
      const link = guestLink(), pc = link && link.pc;
      const alive = !!pc && ['connected', 'connecting', 'new'].includes(pc.connectionState);
      if (alive && pc.connectionState === 'connected') lastSeen = Date.now();
      if (connected && !alive && Date.now() - lastSeen > 6000) {
        connected = false;
        stream.getTracks().forEach((t) => stream.removeTrack(t));
        audioTrack = null;
        look();
        status('left');
      }
      if (!alive && Date.now() - asked > 20000 && sdk.state && sdk.state.connected) {
        asked = Date.now();
        try { sdk.stopViewing(guest); } catch (e) {}
        sdk.view(guest, { audio: true, video: true }).catch(() => {});
      }
      await new Promise((r) => setTimeout(r, 1500));
    }
  }

  window.callHangUp = () => { try { sdk && sdk.disconnect(); } catch (e) {} };
  start().catch((e) => status('failed', { reason: String((e && e.message) || e) }));
})();
