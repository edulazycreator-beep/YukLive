package main

// Remote online: HP penjual siaran menyambung ke sini lewat WebSocket, browser membuka /r/{ruang}, dan server hanya
// meneruskan perintah serta status di antaranya. Tidak ada yang disimpan; ruangnya hilang begitu HP-nya pergi.
// Halamannya milik server sendiri, bukan kiriman HP, karena satu domain dengan /admin.

import (
	"context"
	_ "embed"
	"encoding/binary"
	"encoding/json"
	"net/http"
	"regexp"
	"strings"
	"sync"
	"time"

	"crypto/subtle"

	"github.com/coder/websocket"
)

//go:embed remote.html
var remotePage string

//go:embed HostGrotesk-Variable.ttf
var remoteFont []byte

const (
	remoteRooms   = 500             // ruang yang menyala bersamaan
	remoteWait    = 6 * time.Second // menunggu jawaban HP
	remoteFresh   = 700 * time.Millisecond
	remoteGone    = 6 * time.Second // browser yang diam selama ini dianggap sudah ditutup
	remoteWrong   = 5               // PIN salah per alamat sebelum dikunci
	remoteFlood   = 40              // PIN salah per ruang dari semua alamat
	remoteLock    = 5 * time.Minute
	remotePending = 40
)

var (
	roomName  = regexp.MustCompile(`^[a-z2-9]{12}$`)
	roomPin   = regexp.MustCompile(`^[0-9]{6}$`)
	hexColor  = regexp.MustCompile(`^#[0-9A-Fa-f]{6}$`)
	viewerTag = regexp.MustCompile(`^[a-z0-9]{8,24}$`)
	themeKeys = []string{"bg", "card", "line", "line2", "text", "dim", "accent", "onAccent", "live", "ok", "warn"}
	// Yang boleh diminta browser. Nama lain tidak pernah sampai ke HP.
	remoteDo = map[string]bool{"state": true, "scene": true, "overlay": true, "live": true, "rec": true, "mute": true, "channel": true, "marker": true,
		"replay": true, "score": true, "deck": true, "media": true, "slideshow": true, "music": true, "zoom": true, "slide": true}
)

type room struct {
	device string
	pin    string
	theme  map[string]string
	lang   string
	conn   *websocket.Conn
	stop   context.CancelFunc
	ctx    context.Context

	mu      sync.Mutex
	next    uint32
	wait    map[uint32]chan []byte
	state   []byte // status terakhir, dipakai bersama semua browser
	stateAt time.Time
	seen    map[string]time.Time // browser yang terbuka
	told    int
	asking  sync.Mutex // hanya satu permintaan status ke HP pada satu waktu
}

type hub struct {
	mu    sync.Mutex
	rooms map[string]*room
	// PIN salah: per ruang+alamat, dan per ruang. Tetap diingat walau HP-nya menyambung ulang.
	fails map[string][]time.Time
	known map[string]time.Time // alamat yang pernah memasukkan PIN benar
}

func newHub() *hub {
	return &hub{rooms: map[string]*room{}, fails: map[string][]time.Time{}, known: map[string]time.Time{}}
}

func (h *hub) find(name string) *room {
	h.mu.Lock()
	defer h.mu.Unlock()
	return h.rooms[name]
}

// recentFails menghitung PIN salah yang masih berlaku. h.mu harus dipegang.
func (h *hub) recentFails(key string, now time.Time) int {
	keep := h.fails[key][:0]
	for _, t := range h.fails[key] {
		if now.Sub(t) < remoteLock {
			keep = append(keep, t)
		}
	}
	if len(keep) == 0 {
		delete(h.fails, key)
	} else {
		h.fails[key] = keep
	}
	return len(keep)
}

// enter: 200 = PIN benar, 403 = salah, 429 = terlalu banyak salah.
func (h *hub) enter(name string, r *room, from, pin string) int {
	now := time.Now()
	h.mu.Lock()
	defer h.mu.Unlock()
	mine := name + "|" + r.pin + "|" + from
	if h.recentFails(mine, now) >= remoteWrong {
		return 429
	}
	if _, ok := h.known[mine]; !ok && h.recentFails(name, now) >= remoteFlood {
		return 429
	}
	if subtle.ConstantTimeCompare([]byte(pin), []byte(r.pin)) != 1 {
		if pin != "" {
			h.fails[mine] = append(h.fails[mine], now)
			h.fails[name] = append(h.fails[name], now)
		}
		return 403
	}
	h.known[mine] = now
	return 200
}

// tidy membuang catatan lama. h.mu harus dipegang.
func (h *hub) tidy() {
	now := time.Now()
	for k := range h.fails {
		h.recentFails(k, now)
	}
	for k, t := range h.known {
		if now.Sub(t) > 24*time.Hour {
			delete(h.known, k)
		}
	}
}

// remotePhone: sambungan dari HP. Memerlukan lisensi PRO, satu ruang per HP.
func (s *Server) remotePhone(w http.ResponseWriter, r *http.Request) {
	l, ok := s.license(w, r)
	if !ok {
		return
	}
	name := r.URL.Query().Get("room")
	if !roomName.MatchString(name) {
		fail(w, 400, "request", "permintaannya tidak lengkap")
		return
	}
	c, err := websocket.Accept(w, r, nil)
	if err != nil {
		return
	}
	defer c.CloseNow()
	c.SetReadLimit(3 << 20) // satu gambar slide
	ctx, stop := context.WithCancel(r.Context())
	defer stop()

	var hello struct {
		Pin   string            `json:"pin"`
		Lang  string            `json:"lang"`
		Theme map[string]string `json:"theme"`
	}
	first, done := context.WithTimeout(ctx, 10*time.Second)
	_, raw, err := c.Read(first)
	done()
	if err != nil || json.Unmarshal(raw, &hello) != nil || !roomPin.MatchString(hello.Pin) {
		c.Close(websocket.StatusPolicyViolation, "hello")
		return
	}
	me := &room{device: l.Device, pin: hello.Pin, lang: "en", theme: map[string]string{}, conn: c, ctx: ctx, stop: stop,
		wait: map[uint32]chan []byte{}, seen: map[string]time.Time{}}
	if hello.Lang == "id" {
		me.lang = "id"
	}
	for _, k := range themeKeys {
		if me.theme[k] = "#808080"; hexColor.MatchString(hello.Theme[k]) {
			me.theme[k] = hello.Theme[k]
		}
	}

	h := s.remote
	h.mu.Lock()
	h.tidy()
	if old := h.rooms[name]; old != nil && old.device != l.Device || len(h.rooms) >= remoteRooms {
		h.mu.Unlock()
		c.Close(websocket.StatusTryAgainLater, "full")
		return
	}
	for k, v := range h.rooms { // HP yang sama: sambungan barunya menggantikan yang lama
		if v.device == l.Device {
			v.stop()
			delete(h.rooms, k)
		}
	}
	h.rooms[name] = me
	h.mu.Unlock()
	defer func() {
		h.mu.Lock()
		if h.rooms[name] == me {
			delete(h.rooms, name)
		}
		h.mu.Unlock()
	}()
	if me.send([]byte(`{"ok":true}`)) != nil {
		return
	}
	go me.watch()
	for {
		kind, raw, err := c.Read(ctx)
		if err != nil {
			return
		}
		var n uint32
		var body []byte
		if kind == websocket.MessageBinary { // gambar slide: nomor permintaan lalu isinya
			if len(raw) < 4 {
				continue
			}
			n, body = binary.BigEndian.Uint32(raw), raw[4:]
		} else {
			var in struct {
				N    uint32          `json:"n"`
				Body json.RawMessage `json:"body"`
			}
			if json.Unmarshal(raw, &in) != nil {
				continue
			}
			n, body = in.N, in.Body
		}
		me.mu.Lock()
		if ch := me.wait[n]; ch != nil {
			delete(me.wait, n)
			ch <- body
		}
		me.mu.Unlock()
	}
}

func (m *room) send(raw []byte) error {
	t, done := context.WithTimeout(m.ctx, remoteWait)
	defer done()
	return m.conn.Write(t, websocket.MessageText, raw)
}

// watch memberi tahu HP berapa browser yang terbuka, dan memutus HP yang diam-diam hilang.
func (m *room) watch() {
	defer m.stop()
	tick := time.NewTicker(2 * time.Second)
	defer tick.Stop()
	for i := 1; ; i++ {
		select {
		case <-m.ctx.Done():
			return
		case now := <-tick.C:
			m.mu.Lock()
			for k, t := range m.seen {
				if now.Sub(t) > remoteGone {
					delete(m.seen, k)
				}
			}
			n, changed := len(m.seen), len(m.seen) != m.told
			m.told = n
			m.mu.Unlock()
			if changed {
				raw, _ := json.Marshal(map[string]int{"viewers": n})
				if m.send(raw) != nil {
					return
				}
			}
			if i%10 == 0 {
				t, done := context.WithTimeout(m.ctx, 10*time.Second)
				err := m.conn.Ping(t)
				done()
				if err != nil {
					return
				}
			}
		}
	}
}

// ask meneruskan satu permintaan ke HP. nil = tidak dijawab.
func (m *room) ask(ctx context.Context, do string, args map[string]string) []byte {
	ch := make(chan []byte, 1)
	m.mu.Lock()
	if len(m.wait) >= remotePending {
		m.mu.Unlock()
		return nil
	}
	m.next++
	n := m.next
	m.wait[n] = ch
	m.mu.Unlock()
	defer func() {
		m.mu.Lock()
		delete(m.wait, n)
		m.mu.Unlock()
	}()
	raw, _ := json.Marshal(map[string]any{"n": n, "do": do, "q": args})
	if m.send(raw) != nil {
		return nil
	}
	late := time.NewTimer(remoteWait)
	defer late.Stop()
	select {
	case body := <-ch:
		return body
	case <-late.C:
	case <-ctx.Done():
	case <-m.ctx.Done():
	}
	return nil
}

func (m *room) cached() []byte {
	m.mu.Lock()
	defer m.mu.Unlock()
	if time.Since(m.stateAt) < remoteFresh {
		return m.state
	}
	return nil
}

func (m *room) keep(body []byte) {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.state, m.stateAt = body, time.Now()
}

// status: beberapa browser yang bertanya bersamaan hanya menjadi satu pertanyaan ke HP.
func (m *room) status(ctx context.Context) []byte {
	if b := m.cached(); b != nil {
		return b
	}
	m.asking.Lock()
	defer m.asking.Unlock()
	if b := m.cached(); b != nil {
		return b
	}
	b := m.ask(ctx, "state", nil)
	if b != nil {
		m.keep(b)
	}
	return b
}

func remoteHead(w http.ResponseWriter) {
	h := w.Header()
	h.Set("Content-Type", "text/html; charset=utf-8")
	h.Set("Cache-Control", "no-store")
	h.Set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; font-src 'self'; img-src blob: data:; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
	h.Set("X-Content-Type-Options", "nosniff")
	h.Set("X-Robots-Tag", "noindex")
	h.Set("Referrer-Policy", "no-referrer")
}

const remoteMissing = `<!doctype html><html lang="id"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><meta http-equiv="refresh" content="5"><title>OPhoneLive Remote</title>
<style>body{background:#14080E;color:#fff;font:16px/1.5 system-ui,sans-serif;max-width:420px;margin:18vh auto 0;padding:0 20px}p{color:#B0A3A9}</style>
<h1>Remote belum tersambung</h1><p>Nyalakan Remote online di aplikasi OPhoneLive: Studio › Kontrol. Halaman ini mencoba lagi sendiri. Kalau tautannya sudah diganti, minta tautan yang baru.</p>
<p lang="en">Turn on Online remote in OPhoneLive: Studio › Controls. This page retries by itself. If the link was changed, ask for the new one.</p></html>`

func (s *Server) remoteOpen(w http.ResponseWriter, r *http.Request) {
	name := r.PathValue("room")
	m := s.remote.find(name)
	remoteHead(w)
	if m == nil {
		w.WriteHeader(404)
		w.Write([]byte(remoteMissing))
		return
	}
	pairs := []string{"{{lang}}", m.lang, "{{base}}", "/r/" + name, "{{digits}}", "6", "{{font}}", "/r/font.ttf"}
	for k, v := range m.theme {
		pairs = append(pairs, "{{"+k+"}}", v)
	}
	strings.NewReplacer(pairs...).WriteString(w, remotePage)
}

func (s *Server) remoteFontFile(w http.ResponseWriter, _ *http.Request) {
	w.Header().Set("Content-Type", "font/ttf")
	w.Header().Set("Cache-Control", "public, max-age=604800")
	w.Write(remoteFont)
}

// remoteApi: PIN dan tanda browser dikirim di header, jadi halaman dari situs lain tidak bisa memicunya.
func (s *Server) remoteApi(w http.ResponseWriter, r *http.Request) {
	name, do := r.PathValue("room"), r.PathValue("do")
	m := s.remote.find(name)
	if m == nil {
		fail(w, 503, "gone", "HP-nya tidak tersambung")
		return
	}
	if !remoteDo[do] || len(r.URL.RawQuery) > 1024 {
		fail(w, 404, "request", "tidak dikenal")
		return
	}
	switch s.remote.enter(name, m, caller(r), r.Header.Get("X-Pin")) {
	case 403:
		fail(w, 403, "pin", "PIN salah")
		return
	case 429:
		fail(w, 429, "wait", "terlalu banyak PIN salah")
		return
	}
	if tag := r.Header.Get("X-Viewer"); viewerTag.MatchString(tag) {
		m.mu.Lock()
		if len(m.seen) < 100 {
			m.seen[tag] = time.Now()
		}
		m.mu.Unlock()
	}
	var body []byte
	if do == "state" {
		body = m.status(r.Context())
	} else {
		args := map[string]string{}
		for k, v := range r.URL.Query() {
			args[k] = v[0]
		}
		if body = m.ask(r.Context(), do, args); body != nil && do != "slide" {
			m.keep(body)
		}
	}
	if body == nil {
		fail(w, 503, "gone", "HP-nya tidak menjawab")
		return
	}
	w.Header().Set("X-Content-Type-Options", "nosniff")
	if do == "slide" {
		if len(body) == 0 {
			fail(w, 404, "slide", "tidak ada")
			return
		}
		w.Header().Set("Content-Type", "image/webp")
		w.Header().Set("Cache-Control", "private, max-age=3600")
	} else {
		w.Header().Set("Content-Type", "application/json")
		w.Header().Set("Cache-Control", "no-store")
	}
	w.Write(body)
}
