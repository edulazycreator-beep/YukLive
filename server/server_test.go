package main

import (
	"bytes"
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/coder/websocket"
	"golang.org/x/crypto/bcrypt"
)

const phone = "OPL-7K2M-9XQ4-1PRD"

var signer, _ = ecdsa.GenerateKey(elliptic.P256(), rand.Reader)

func makeCode(plan, start, days int, dev string) string { return makeAny(1, plan, start, days, dev) }

func makeAny(kind byte, plan, start, days int, dev string) string {
	var v uint64
	for _, c := range strings.ReplaceAll(dev[4:], "-", "") {
		v = v<<5 | uint64(strings.IndexRune(alphabet, c))
	}
	p := make([]byte, 14)
	p[0], p[1] = kind, byte(plan)
	for i := range 8 {
		p[2+i] = byte(v >> (56 - 8*i))
	}
	s := start - epochDay
	p[10], p[11], p[12], p[13] = byte(s>>8), byte(s), byte(days>>8), byte(days)
	h := sha256.Sum256(p)
	r, z, _ := ecdsa.Sign(rand.Reader, signer, h[:])
	all := append(p, r.FillBytes(make([]byte, 32))...)
	all = append(all, z.FillBytes(make([]byte, 32))...)
	var b strings.Builder
	n, bits := uint32(0), 0
	for _, x := range all {
		n = n<<8 | uint32(x)
		for bits += 8; bits >= 5; {
			bits -= 5
			b.WriteByte(alphabet[n>>bits&31])
		}
		n &= 1<<bits - 1
	}
	if bits > 0 {
		b.WriteByte(alphabet[n<<(5-bits)&31])
	}
	return "OPL1-" + b.String()
}

type rig struct {
	t     *testing.T
	st    *Store
	app   *Server
	srv   *httptest.Server
	c     *http.Client
	now   time.Time
	mode  atomic.Value // perilaku provider palsu
	heard atomic.Int64
	seen  atomic.Value
}

func newRig(t *testing.T) *rig {
	g := &rig{t: t, now: time.Date(2027, 1, 10, 20, 0, 0, 0, zone)}
	g.mode.Store("ok")
	up := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		mode := g.mode.Load().(string)
		if strings.HasSuffix(r.URL.Path, "/realtime") {
			if r.Header.Get("Xi-Api-Key") != "el-rahasia" || mode == "down" {
				w.WriteHeader(401)
				return
			}
			g.seen.Store(r.URL.RawQuery)
			c, _ := websocket.Accept(w, r, nil)
			c.Write(r.Context(), 1, []byte(`{"message_type":"session_started","config":{"rahasia":1}}`))
			for {
				_, raw, err := c.Read(r.Context())
				if err != nil {
					return
				}
				var m map[string]any
				json.Unmarshal(raw, &m)
				b, _ := base64.StdEncoding.DecodeString(m["audio_base_64"].(string))
				g.heard.Add(int64(len(b)))
				if mode == "owner" {
					c.Write(r.Context(), 1, []byte(`{"message_type":"quota_exceeded"}`))
					continue
				}
				c.Write(r.Context(), 1, []byte(`{"message_type":"committed_transcript","text":"halo"}`))
			}
		}
		if r.Header.Get("Authorization") != "Bearer sk-rahasia" || mode == "down" {
			w.WriteHeader(402)
			return
		}
		raw, _ := io.ReadAll(r.Body)
		g.seen.Store(string(raw))
		w.Write([]byte(`{"choices":[{"message":{"content":"{\"ok\":1}"},"finish_reason":"stop"}]}`))
	}))
	t.Cleanup(up.Close)
	st, err := openStore(filepath.Join(t.TempDir(), "data.json"))
	if err != nil {
		t.Fatal(err)
	}
	st.now = func() time.Time { return g.now }
	der, _ := x509.MarshalPKIXPublicKey(&signer.PublicKey)
	st.s.Config.PublicKey = base64.StdEncoding.EncodeToString(der)
	st.key, _ = parsePublicKey(st.s.Config.PublicKey)
	st.s.Config.AiBase, st.s.Config.AiKey, st.s.Config.ElevenBase, st.s.Config.ElevenKey = up.URL, "sk-rahasia", up.URL, "el-rahasia"
	hash, _ := bcrypt.GenerateFromPassword([]byte("kata-sandi-uji"), bcrypt.MinCost)
	st.s.AdminHash = string(hash)
	g.st = st
	g.app = newServer(st, false)
	g.srv = httptest.NewServer(g.app.routes())
	t.Cleanup(g.srv.Close)
	g.c = g.srv.Client()
	return g
}

func (g *rig) do(method, path, code string, body any, head ...string) (int, map[string]any, *http.Response) {
	raw, _ := json.Marshal(body)
	r, _ := http.NewRequest(method, g.srv.URL+path, bytes.NewReader(raw))
	r.Header.Set("Authorization", "Bearer "+code)
	for i := 0; i+1 < len(head); i += 2 {
		r.Header.Set(head[i], head[i+1])
	}
	a, err := g.c.Do(r)
	if err != nil {
		g.t.Fatal(err)
	}
	defer a.Body.Close()
	var o map[string]any
	json.NewDecoder(a.Body).Decode(&o)
	return a.StatusCode, o, a
}

func (g *rig) ask(code, task, text string) (int, map[string]any) {
	n, o, _ := g.do("POST", "/v1/chat/completions", code, map[string]any{"model": "mahal", "messages": []message{{"system", "s"}, {"user", text}}}, "X-OPL-Task", task)
	return n, o
}

func (g *rig) credits(code string) int {
	n, o, _ := g.do("GET", "/v1/quota", code, nil)
	if n != 200 {
		g.t.Fatal(n, o)
	}
	return int(o["left"].(map[string]any)["credits"].(float64))
}

func eq(t *testing.T, what string, got, want any) {
	t.Helper()
	if got != want {
		t.Fatalf("%s: dapat %v, seharusnya %v", what, got, want)
	}
}

func TestKodeDariAlatPembuatKode(t *testing.T) {
	// Vektor yang sama dengan LicenseCodeTest di aplikasi.
	key, err := parsePublicKey(vectorKey)
	if err != nil {
		t.Fatal(err)
	}
	l, err := readLicense(vectorMessage, key)
	if err != nil {
		t.Fatal(err)
	}
	eq(t, "isi", l.Device+" "+P(l.Plan, l.Start, l.Days), phone+" "+P(1, 20816, 30))
	if _, err := readLicense(strings.Replace(vectorMessage, "OPL1-0", "OPL1-1", 1), key); err == nil {
		t.Fatal("kode yang diubah diterima")
	}
	if _, err := readLicense(vectorMessage, &signer.PublicKey); err == nil {
		t.Fatal("kode dari kunci lain diterima")
	}
}

func P(v ...int) string { b, _ := json.Marshal(v); return string(b) }

func TestIdDiPesan(t *testing.T) {
	eq(t, "pesan", findDevice("Halo, isi ulang OPhoneLive\nID HP: opl-7k2m-9xq4-1prd\nHP: Honor"), phone)
	eq(t, "salah", findDevice("OPL-1234 oplosan OPL-7K2M-9XQ4-1PRDX"), "")
}

func TestKredit(t *testing.T) {
	g := newRig(t)
	today := dayOf(g.now)
	code := makeCode(1, today, 30, phone)
	eq(t, "awal", g.credits(code), 60)
	n, o := g.ask(code, "titles", "halo")
	eq(t, "judul", n, 200)
	eq(t, "jawaban", o["choices"].([]any)[0].(map[string]any)["message"].(map[string]any)["content"], `{"ok":1}`)
	if s := g.seen.Load().(string); !strings.Contains(s, "deepseek-flash") || strings.Contains(s, "mahal") {
		t.Fatal("model ditentukan pembeli: " + s)
	}
	eq(t, "terpotong", g.credits(code), 59)
	g.mode.Store("down")
	n, o = g.ask(code, "chat", "halo")
	eq(t, "provider mati", n, 503)
	if s, _ := json.Marshal(o); strings.Contains(string(s), "saldo") {
		t.Fatal("masalah penjual bocor ke pembeli")
	}
	eq(t, "dikembalikan", g.credits(code), 59)
	g.mode.Store("ok")
	n, _ = g.ask(code, "chat", strings.Repeat("a", 62_001))
	eq(t, "terlalu panjang", n, 413)
	n, _ = g.ask(code, "lain", "x")
	eq(t, "fitur asing", n, 400)
	for range 59 {
		if n, _ = g.ask(code, "chat", "x"); n != 200 {
			t.Fatal(n)
		}
	}
	n, _ = g.ask(code, "chat", "x")
	eq(t, "habis", n, 402)
	// Kode dibuat ulang untuk isi yang sama tidak memberi kuota baru.
	eq(t, "kode kembar", g.credits(makeCode(1, today, 30, phone)), 0)
	// HP lain tidak terpengaruh.
	eq(t, "HP lain", g.credits(makeCode(1, today, 30, "OPL-ZZZZ-0000-ABCD")), 60)
	// Data tetap ada setelah server dijalankan ulang.
	again, err := openStore(g.st.path)
	if err != nil {
		t.Fatal(err)
	}
	eq(t, "tersimpan", again.s.Devices[phone].AllCredits, 60)
}

func TestMasaBerlaku(t *testing.T) {
	g := newRig(t)
	today := dayOf(g.now)
	year, ever := makeCode(2, today, 365, phone), makeCode(3, today, 0, "OPL-ZZZZ-0000-ABCD")
	g.ask(year, "chat", "x")
	g.ask(ever, "chat", "x")
	eq(t, "tahun", g.credits(year), 59)
	g.now = g.now.AddDate(0, 0, 29)
	eq(t, "hari ke-30", g.credits(year), 59)
	g.now = g.now.AddDate(0, 0, 1)
	eq(t, "bulan baru", g.credits(year), 60)
	eq(t, "selamanya tidak diisi lagi", g.credits(ever), 499)
	n, _ := g.ask(makeCode(1, today-40, 30, phone), "chat", "x")
	eq(t, "kedaluwarsa", n, 401)
	n, _ = g.ask("OPL1-SEMBARANG", "chat", "x")
	eq(t, "palsu", n, 401)
}

func TestSubtitle(t *testing.T) {
	g := newRig(t)
	code := makeCode(1, dayOf(g.now), 30, phone)
	dial := func(code string) (*websocket.Conn, int) {
		c, r, err := websocket.Dial(context.Background(), "ws"+g.srv.URL[4:]+"/v1/speech-to-text/realtime?language_code=id&model_id=mahal",
			&websocket.DialOptions{HTTPHeader: http.Header{"Authorization": {"Bearer " + code}}})
		if err != nil {
			return nil, r.StatusCode
		}
		return c, 101
	}
	read := func(c *websocket.Conn) string {
		ctx, stop := context.WithTimeout(context.Background(), 3*time.Second)
		defer stop()
		_, raw, err := c.Read(ctx)
		if err != nil {
			return "tutup"
		}
		k, _ := kindOf(raw)
		if strings.Contains(string(raw), "rahasia") {
			return "bocor"
		}
		return k
	}
	send := func(c *websocket.Conn, sec float64) {
		raw, _ := json.Marshal(map[string]any{"message_type": "input_audio_chunk", "audio_base_64": base64.StdEncoding.EncodeToString(make([]byte, int(sec*32000)))})
		c.Write(context.Background(), 1, raw)
	}
	c, _ := dial(code)
	eq(t, "mulai", read(c), "session_started")
	if q := g.seen.Load().(string); strings.Contains(q, "mahal") || !strings.Contains(q, "language_code=id") {
		t.Fatal(q)
	}
	for range 10 {
		send(c, 0.1)
		eq(t, "teks", read(c), "committed_transcript")
	}
	eq(t, "suara sampai", g.heard.Load(), int64(32000))
	eq(t, "terhitung", int(g.st.left(License{Plan: 1, Device: phone, Start: dayOf(g.now), Days: 30, ID: only(g.st.s.Devices[phone].Codes)}).Seconds+0.5), 7199)
	// Sambungan kedua menggantikan yang pertama.
	c2, _ := dial(code)
	eq(t, "mulai lagi", read(c2), "session_started")
	eq(t, "yang lama ditutup", read(c), "tutup")
	// Habis di tengah jalan.
	g.st.mu.Lock()
	for _, u := range g.st.s.Devices[phone].Codes {
		u.Seconds = 7199.85
	}
	g.st.mu.Unlock()
	send(c2, 0.1)
	eq(t, "masih cukup", read(c2), "committed_transcript")
	send(c2, 0.1)
	eq(t, "habis", read(c2), "quota_exceeded")
	_, n := dial(code)
	eq(t, "ditolak", n, 402)
	// Akun penjual bermasalah: pembeli hanya diberi tahu layanannya tidak bisa dipakai.
	g.mode.Store("owner")
	other := makeCode(1, dayOf(g.now), 30, "OPL-ZZZZ-0000-ABCD")
	c3, _ := dial(other)
	read(c3)
	send(c3, 0.1)
	eq(t, "akun penjual habis", read(c3), "service_unavailable")
	g.mode.Store("down")
	_, n = dial(other)
	eq(t, "provider mati", n, 503)
}

func only(m map[string]*Usage) string {
	for k := range m {
		return k
	}
	return ""
}

func TestPengaturan(t *testing.T) {
	g := newRig(t)
	jar := ""
	call := func(path string, body any) (int, map[string]any) {
		m := "POST"
		if body == nil {
			m = "GET"
		}
		n, o, a := g.do(m, "/admin/api/"+path, "", body, "X-OPL-Admin", "1", "Cookie", jar)
		if v := a.Header.Get("Set-Cookie"); v != "" {
			jar = strings.Split(v, ";")[0]
		}
		return n, o
	}
	n, _ := call("state", nil)
	eq(t, "belum masuk", n, 401)
	n, _ = call("login", map[string]string{"password": "salah"})
	eq(t, "salah", n, 401)
	n, _ = call("login", map[string]string{"password": "kata-sandi-uji"})
	eq(t, "masuk", n, 200)
	n, _, _ = g.do("GET", "/admin/api/state", "", nil, "Cookie", jar)
	eq(t, "tanpa header khusus", n, 401)

	start := dayOf(g.now)
	old := makeCode(1, start, 30, phone)
	g.ask(old, "chat", "x")
	plans := func(c int) map[string]any {
		return map[string]any{"plans": map[string]Quota{"1": {c, 120}, "2": {c, 120}, "3": {500, 600}}}
	}
	g.now = g.now.AddDate(0, 0, 2)
	n, _ = call("config", plans(100))
	eq(t, "naik", n, 200)
	eq(t, "pembeli lama ikut naik", g.credits(old), 99)
	g.now = g.now.AddDate(0, 0, 2)
	mid := makeCode(1, dayOf(g.now), 30, "OPL-ZZZZ-0000-ABCD")
	g.now = g.now.AddDate(0, 0, 2)
	call("config", plans(40))
	eq(t, "pembeli lama tetap 60", g.credits(old), 59)
	eq(t, "pembeli saat 100 tetap 100", g.credits(mid), 100)
	g.now = g.now.AddDate(0, 0, 1)
	fresh := makeCode(1, dayOf(g.now), 30, "OPL-AAAA-0000-ABCD")
	eq(t, "pembeli baru", g.credits(fresh), 40)
	// Salah ketik yang langsung dibetulkan.
	call("config", plans(4000))
	call("config", plans(40))
	eq(t, "salah ketik tidak menempel", g.credits(fresh), 40)
	call("config", map[string]any{"cost": map[string]int{"titles": 3, "clips": 1, "chat": 1, "overlay": 0}})
	g.ask(fresh, "titles", "x")
	g.ask(fresh, "overlay", "x")
	eq(t, "biaya fitur", g.credits(fresh), 37)

	n, o := call("buyer", map[string]any{"device": "Isi ulang\nID HP: " + phone, "credits": 100, "minutes": 60, "name": "Budi"})
	eq(t, "isi ulang", n, 200)
	eq(t, "sisa isi ulang", int(o["extra"].(float64)), 100)
	eq(t, "setelah isi ulang", g.credits(old), 159)
	g.now = g.now.AddDate(0, 0, 24)
	eq(t, "lisensi habis tetap ditolak", func() int { n, _ := g.ask(old, "chat", "x"); return n }(), 401)
	eq(t, "isi ulang ikut lisensi baru", g.credits(makeCode(1, dayOf(g.now), 30, phone)), 140)
	call("buyer", map[string]any{"device": phone, "blocked": true})
	n, _ = g.ask(makeCode(1, dayOf(g.now), 30, phone), "chat", "x")
	eq(t, "diblokir", n, 403)

	n, o = call("state", nil)
	raw, _ := json.Marshal(o)
	if n != 200 || strings.Contains(string(raw), "rahasia") || !strings.Contains(string(raw), "Budi") {
		t.Fatal("API key bocor atau data kurang: ", string(raw))
	}
	for _, bad := range []map[string]any{{"aiBase": "file:///etc/passwd"}, {"publicKey": "abc"}, {"cost": map[string]int{"titles": -1}}, {"plans": map[string]Quota{"1": {1, 1}}}, {"packs": []Pack{{}}}} {
		n, _ = call("config", bad)
		eq(t, "isian salah", n, 400)
	}
	n, _ = call("sale", map[string]any{"code": "OPL1-SALAH"})
	eq(t, "kode salah tidak dicatat", n, 400)
	n, _ = call("sale", map[string]any{"code": makeCode(2, dayOf(g.now), 365, "OPL-AAAA-0000-ABCD"), "name": "Siti"})
	eq(t, "kode dicatat", n, 200)
	_, o = call("state", nil)
	sold := o["sales"].([]any)[0].(map[string]any)
	eq(t, "isi catatan", sold["device"].(string)+P(int(sold["plan"].(float64)), int(sold["days"].(float64))), "OPL-AAAA-0000-ABCD"+P(2, 365))
	n, _ = call("buyer", map[string]any{"device": "OPL-AAAA-0000-ABCD", "forget": true})
	eq(t, "data dihapus", n, 200)
	raw, _ = json.Marshal(g.st.s)
	if strings.Contains(string(raw), "OPL-AAAA-0000-ABCD") {
		t.Fatal("data pembeli masih tersisa")
	}
	for path, want := range map[string]string{"/": "Kebijakan Privasi", "/privasi": "YouTube API Services"} {
		a, err := g.c.Get(g.srv.URL + path)
		if err != nil {
			t.Fatal(err)
		}
		page, _ := io.ReadAll(a.Body)
		a.Body.Close()
		eq(t, path, a.StatusCode, 200)
		eq(t, "isi "+path, strings.Contains(string(page), want), true)
	}
	a, _ := g.c.Get(g.srv.URL + "/lain")
	eq(t, "alamat lain", a.StatusCode, 404)
	price := func(r, was int) map[string]any {
		return map[string]any{"prices": map[string]Price{"1": {r, 2.5, was}, "2": {199_000, 16, 0}, "3": {399_000, 32, 0}}}
	}
	n, _ = call("config", price(500, 0))
	eq(t, "harga terlalu kecil", n, 400)
	n, _ = call("config", price(25_000, 20_000))
	eq(t, "coret lebih murah", n, 400)
	n, _ = call("config", price(25_000, 29_000))
	eq(t, "harga baru", n, 200)
	_, o, _ = g.do("GET", "/v1/prices", "", nil)
	raw, _ = json.Marshal(o)
	eq(t, "harga terbuka untuk umum", string(raw), `{"prices":{"1":{"rupiah":25000,"usd":2.5,"was":29000},"2":{"rupiah":199000,"usd":16},"3":{"rupiah":399000,"usd":32}},"quota":{"1":{"credits":40,"minutes":120},"2":{"credits":40,"minutes":120},"3":{"credits":500,"minutes":600}},"trial":7}`)
	n, _ = call("test?what=ai", map[string]any{})
	eq(t, "tes AI", n, 200)
	n, _ = call("test?what=subtitle", map[string]any{})
	eq(t, "tes subtitle", n, 200)
	call("config", map[string]any{"aiBase": "https://contoh.com/v1"})
	eq(t, "key lama tidak ikut ke alamat baru", g.st.config().AiKey, "")
	call("logout", map[string]any{})
	n, _ = call("state", nil)
	eq(t, "keluar", n, 401)
	for range 8 {
		call("login", map[string]string{"password": "tebak"})
	}
	n, _ = call("login", map[string]string{"password": "kata-sandi-uji"})
	eq(t, "tebakan dibatasi", n, 429)
}
