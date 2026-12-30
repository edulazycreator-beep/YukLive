package main

import (
	"bytes"
	"io"
	"net/http"
	"strings"
	"testing"
	"time"
)

func TestAngkaUntukWebsite(t *testing.T) {
	g := newRig(t)
	jar := g.login()
	today := dayOf(g.now)
	live := func() map[string]any {
		g.app.mu.Lock()
		g.app.liveRaw = nil
		g.app.mu.Unlock()
		n, o, r := g.do("GET", "/v1/live", "", nil)
		if n != 200 || r.Header.Get("Access-Control-Allow-Origin") != "*" {
			t.Fatal(n, r.Header)
		}
		return o
	}
	num := func(o map[string]any, k string) int { return int(o[k].(float64)) }
	promo := func(do, name string, codes []string) {
		t.Helper()
		if n, o := g.admin(jar, "promo", map[string]any{"do": do, "name": name, "codes": codes}); n != 200 {
			t.Fatal(do, n, o)
		}
	}
	o := live()
	if o["promo"] != nil || o["hidePromo"] != nil || num(o, "downloads") != 0 || num(o, "pro") != 0 {
		t.Fatal(o)
	}
	promo("create", "50pertama", pool(1, 3, 1, today, 30))
	promo("create", "rahasia", pool(10, 2, 1, today, 30))
	if live()["promo"] != nil {
		t.Fatal("kode promo tampil sebelum dipilih")
	}
	promo("show", "50pertama", nil)
	if n, k, _ := g.promo("50pertama", phone); n != 200 {
		t.Fatal(n, k)
	}
	o = live()
	p := o["promo"].(map[string]any)
	if p["code"] != "50pertama" || num(p, "left") != 2 || num(p, "total") != 3 || num(p, "days") != 30 || p["open"] != true || num(o, "pro") != 1 {
		t.Fatal(o)
	}
	g.app.mu.Lock()
	raw := string(g.app.liveRaw)
	g.app.mu.Unlock()
	if strings.Contains(raw, "OPL") || strings.Contains(raw, "rahasia") {
		t.Fatal("data pembeli atau kode lain bocor: ", raw)
	}
	// Menukarkan lagi di HP yang sama tidak menambah hitungan.
	g.promo("50pertama", phone)
	if o = live(); num(o, "pro") != 1 {
		t.Fatal(o)
	}
	promo("void", "50pertama", nil)
	if p = live()["promo"].(map[string]any); p["open"] != false || num(p, "left") != 0 {
		t.Fatal(p)
	}
	promo("restore", "50pertama", nil)
	promo("hide", "50pertama", nil)
	if o = live(); o["promo"] != nil || o["hidePromo"] != true {
		t.Fatal(o)
	}
	if n, _ := g.admin(jar, "buyer", map[string]any{"device": phone, "blocked": true}); n != 200 {
		t.Fatal(n)
	}
	if o = live(); num(o, "pro") != 0 {
		t.Fatal("HP yang diblokir masih dihitung")
	}

	first := fakeApk(appPackage, 93, "0.2.0", false)
	r, _ := http.NewRequest("POST", g.srv.URL+"/admin/api/apk", bytes.NewReader(first))
	r.Header.Set("X-OPL-Admin", "1")
	r.Header.Set("Cookie", jar)
	if a, err := g.c.Do(r); err != nil || a.StatusCode != 200 {
		t.Fatal(a, err)
	}
	get := func(method, agent, span string, want int) {
		t.Helper()
		r, _ := http.NewRequest(method, g.srv.URL+"/unduh/OPhoneLive.apk", nil)
		r.Header.Set("User-Agent", agent)
		if span != "" {
			r.Header.Set("Range", span)
		}
		a, err := g.c.Do(r)
		if err != nil {
			t.Fatal(err)
		}
		io.Copy(io.Discard, a.Body)
		a.Body.Close()
		for i := 0; i < 50 && g.st.live().Downloads != want; i++ {
			time.Sleep(10 * time.Millisecond)
		}
		if n := g.st.live().Downloads; n != want {
			t.Fatal(method, agent, span, n, want)
		}
	}
	get("GET", "HP A", "", 1)
	get("GET", "HP A", "", 1)          // diulang
	get("HEAD", "HP B", "", 1)         // hanya memeriksa
	get("GET", "HP B", "bytes=0-9", 1) // baru sepotong
	get("GET", "HP B", "bytes=10-", 2) // potongan terakhir
	get("GET", "HP B", "bytes=0-", 2)  // diulang
	get("GET", "Googlebot/2.1", "", 2) // mesin pencari
	get("GET", "HP C", "bytes=0-", 3)  // peramban yang selalu meminta potongan
	if o = live(); num(o, "downloads") != 3 || num(o["app"].(map[string]any), "code") != 93 {
		t.Fatal(o)
	}
	if _, o = g.admin(jar, "state", nil); num(o, "downloads") != 3 || num(o, "downloadsNow") != 3 {
		t.Fatal(o["downloads"])
	}
}
