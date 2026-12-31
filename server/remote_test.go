package main

import (
	"bytes"
	"context"
	"encoding/binary"
	"encoding/json"
	"io"
	"net/http"
	"os"
	"strings"
	"testing"
	"time"

	"github.com/coder/websocket"
)

const testRoom = "abcdefgh2345"

// fakePhone menjawab seperti aplikasi: setiap perintah dicatat di asked.
func (g *rig) fakePhone(t *testing.T, code, dev, room, pin string) (*websocket.Conn, chan string, chan int) {
	t.Helper()
	ctx := context.Background()
	c, res, err := websocket.Dial(ctx, "ws"+strings.TrimPrefix(g.srv.URL, "http")+"/v1/remote?room="+room,
		&websocket.DialOptions{HTTPHeader: http.Header{"Authorization": {"Bearer " + code}, "X-Opl-Device": {dev}}})
	if err != nil {
		t.Fatal(err, res)
	}
	c.Write(ctx, websocket.MessageText, []byte(`{"pin":"`+pin+`","lang":"id","theme":{"bg":"#112233","card":"red;}</style><script>"}}`))
	if _, raw, err := c.Read(ctx); err != nil || string(raw) != `{"ok":true}` {
		t.Fatal(string(raw), err)
	}
	asked, viewers := make(chan string, 100), make(chan int, 100)
	go func() {
		for {
			_, raw, err := c.Read(ctx)
			if err != nil {
				close(asked)
				return
			}
			var in struct {
				N       uint32
				Do      string
				Q       map[string]string
				Viewers *int
			}
			json.Unmarshal(raw, &in)
			if in.Viewers != nil {
				viewers <- *in.Viewers
				continue
			}
			asked <- in.Do + " " + in.Q["id"]
			if in.Do == "slide" {
				out := binary.BigEndian.AppendUint32(nil, in.N)
				if in.Q["page"] == "0" {
					out = append(out, "WEBP"...)
				}
				c.Write(ctx, websocket.MessageBinary, out)
				continue
			}
			b, _ := json.Marshal(map[string]any{"n": in.N, "body": map[string]any{"scenes": []int{}, "program": in.Q["id"]}})
			c.Write(ctx, websocket.MessageText, b)
		}
	}()
	return c, asked, viewers
}

func (g *rig) remote(room, do, pin string) (int, string) {
	q, _ := http.NewRequest("GET", g.srv.URL+"/r/"+room+"/api/"+do, nil)
	q.Header.Set("X-Pin", pin)
	q.Header.Set("X-Viewer", "abcdefgh1")
	a, err := http.DefaultClient.Do(q)
	if err != nil {
		return 0, err.Error()
	}
	defer a.Body.Close()
	b, _ := io.ReadAll(a.Body)
	return a.StatusCode, string(b)
}

func TestRemoteOnline(t *testing.T) {
	g := newRig(t)
	code := makeCode(1, dayOf(g.now), 30, phone)
	status, _ := g.remote(testRoom, "state", "123456")
	eq(t, "belum ada HP", status, 503)
	c, asked, viewers := g.fakePhone(t, code, phone, testRoom, "123456")

	page, _ := http.Get(g.srv.URL + "/r/" + testRoom)
	html, _ := io.ReadAll(page.Body)
	eq(t, "halaman", page.StatusCode, 200)
	for _, want := range []string{"--bg: #112233", "--card: #808080", "const BASE = '/r/" + testRoom + "'", `maxlength="6"`} {
		if !bytes.Contains(html, []byte(want)) {
			t.Error("tidak ada: ", want)
		}
	}
	if bytes.Contains(html, []byte("{{")) || !strings.Contains(page.Header.Get("Content-Security-Policy"), "default-src 'none'") {
		t.Error("halaman belum terisi atau tanpa CSP")
	}

	status, body := g.remote(testRoom, "scene?id=s2", "123456")
	eq(t, "scene", status, 200)
	if !strings.Contains(body, `"program":"s2"`) {
		t.Error(body)
	}
	eq(t, "sampai ke HP", <-asked, "scene s2")
	// Status yang baru saja diterima dipakai bersama, tidak ditanyakan lagi.
	status, body = g.remote(testRoom, "state", "123456")
	if status != 200 || !strings.Contains(body, "s2") || len(asked) != 0 {
		t.Error("status tidak dipakai bersama", status, body, len(asked))
	}
	time.Sleep(remoteFresh)
	g.remote(testRoom, "state", "123456")
	eq(t, "status baru", <-asked, "state ")

	status, body = g.remote(testRoom, "slide?id=d&page=0", "123456")
	if status != 200 || body != "WEBP" {
		t.Error("slide", status, body)
	}
	status, _ = g.remote(testRoom, "slide?id=d&page=9", "123456")
	eq(t, "slide tidak ada", status, 404)
	status, _ = g.remote(testRoom, "crash", "123456")
	eq(t, "perintah asing", status, 404)
	select {
	case n := <-viewers:
		eq(t, "browser terbuka", n, 1)
	case <-time.After(4 * time.Second):
		t.Error("jumlah remote tidak dikabarkan")
	}

	c.Close(websocket.StatusNormalClosure, "")
	time.Sleep(100 * time.Millisecond)
	status, _ = g.remote(testRoom, "state", "123456")
	eq(t, "HP pergi", status, 503)
}

func TestRemotePinDanRuang(t *testing.T) {
	g := newRig(t)
	code := makeCode(1, dayOf(g.now), 30, phone)
	c, _, _ := g.fakePhone(t, code, phone, testRoom, "123456")
	for i := range remoteWrong {
		status, _ := g.remote(testRoom, "live?on=1", "00000"+string(rune('0'+i)))
		eq(t, "PIN salah", status, 403)
	}
	status, _ := g.remote(testRoom, "state", "123456")
	eq(t, "terkunci walau PIN benar", status, 429)
	// Menyambung ulang tidak membuka kuncinya; mengganti PIN membuka.
	c.CloseNow()
	g.fakePhone(t, code, phone, testRoom, "123456")
	status, _ = g.remote(testRoom, "state", "123456")
	eq(t, "tetap terkunci", status, 429)
	g.fakePhone(t, code, phone, "zzzzzzzz2222", "654321")
	status, _ = g.remote("zzzzzzzz2222", "state", "654321")
	eq(t, "ruang baru", status, 200)
	status, _ = g.remote(testRoom, "state", "123456")
	eq(t, "ruang lama ditutup", status, 503)

	for what, head := range map[string]http.Header{"tanpa lisensi": {}, "kode asal": {"Authorization": {"Bearer OPL1-ABC"}, "X-Opl-Device": {phone}}} {
		_, res, err := websocket.Dial(context.Background(), "ws"+strings.TrimPrefix(g.srv.URL, "http")+"/v1/remote?room="+testRoom, &websocket.DialOptions{HTTPHeader: head})
		if err == nil || res == nil || res.StatusCode != 401 {
			t.Error(what, " tidak ditolak: ", err)
		}
	}
	// HP lain tidak bisa mengambil ruang yang sedang dipakai.
	other := "OPL-7K2M-9XQ4-1PRE"
	x, _, err := websocket.Dial(context.Background(), "ws"+strings.TrimPrefix(g.srv.URL, "http")+"/v1/remote?room=zzzzzzzz2222",
		&websocket.DialOptions{HTTPHeader: http.Header{"Authorization": {"Bearer " + makeCode(1, dayOf(g.now), 30, other)}, "X-Opl-Device": {other}}})
	if err != nil {
		t.Fatal(err)
	}
	x.Write(context.Background(), websocket.MessageText, []byte(`{"pin":"111111"}`))
	if _, _, err := x.Read(context.Background()); websocket.CloseStatus(err) != websocket.StatusTryAgainLater {
		t.Error("ruang orang lain terambil: ", err)
	}
}

// Halaman remote di server harus sama dengan yang ada di aplikasi.
func TestHalamanRemoteSama(t *testing.T) {
	app, err := os.ReadFile("../app/src/main/assets/remote/index.html")
	if err != nil {
		t.Skip("folder aplikasi tidak ada")
	}
	if string(app) != remotePage {
		t.Error("salin lagi: cp app/src/main/assets/remote/index.html server/remote.html")
	}
}
