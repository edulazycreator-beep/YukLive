package main

import (
	"archive/zip"
	"bytes"
	"compress/gzip"
	"context"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"testing"
)

func zipOf(t *testing.T, files map[string]string) []byte {
	var b bytes.Buffer
	z := zip.NewWriter(&b)
	for n, c := range files {
		w, err := z.Create(n)
		if err != nil {
			t.Fatal(err)
		}
		io.WriteString(w, c)
	}
	z.Close()
	return b.Bytes()
}

func TestWebsite(t *testing.T) {
	g := newRig(t)
	jar := g.login()
	h := g.srv.Config.Handler
	ask := func(host, at string, head ...string) *http.Response {
		r := httptest.NewRequest("GET", "http://"+host+at, nil)
		for i := 0; i < len(head); i += 2 {
			r.Header.Set(head[i], head[i+1])
		}
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		return w.Result()
	}
	text := func(r *http.Response) string { b, _ := io.ReadAll(r.Body); return string(b) }
	send := func(body []byte, cookie bool) (int, string) {
		r := httptest.NewRequest("POST", "http://uji/admin/api/site/zip", bytes.NewReader(body))
		if cookie {
			r.Header.Set("Cookie", jar)
			r.Header.Set("X-OPL-Admin", "1")
		}
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		return w.Code, w.Body.String()
	}
	site := map[string]string{
		"ophonelive-web/index.html":       `<html><img src="logo.png"><a href="privasi.html">p</a><a href="/hilang.html">x</a><a href="#unduh">u</a><a href="https://wa.me/1">w</a>` + strings.Repeat("isi ", 500),
		"ophonelive-web/privasi.html":     "privasi",
		"ophonelive-web/logo.png":         "png",
		"ophonelive-web/en/index.html":    `<img src="../logo.png">english`,
		"ophonelive-web/.env":             "rahasia",
		"__MACOSX/ophonelive-web/._x":     "x",
		"ophonelive-web/.git/config":      "rahasia",
		"ophonelive-web/font/huruf.woff2": "w",
	}
	if n, _ := send(zipOf(t, site), false); n != 401 {
		t.Fatal("website bisa diunggah tanpa masuk", n)
	}
	for name, bad := range map[string][]byte{
		"bukan zip": []byte("halo"), "tanpa index": zipOf(t, map[string]string{"a.html": "x"}), "php": zipOf(t, map[string]string{"index.html": "x", "kirim.php": "x"}),
		"keluar folder": zipOf(t, map[string]string{"index.html": "x", "../../data.json": "x"}), "alamat mutlak": zipOf(t, map[string]string{"index.html": "x", "/etc/x": "x"}),
		"windows": zipOf(t, map[string]string{"index.html": "x", `..\..\data.json`: "x"}),
	} {
		if n, o := send(bad, true); n != 400 {
			t.Fatal(name, n, o)
		}
	}
	if left, _ := os.ReadDir(g.st.siteDir("")); len(left) != 0 {
		t.Fatal("sisa unggahan yang gagal", left)
	}
	n, o := send(zipOf(t, site), true)
	if n != 200 || !strings.Contains(o, `"files":5`) || !strings.Contains(o, `"missing":["hilang.html"]`) {
		t.Fatal(n, o)
	}
	for _, d := range []string{"salah", "a b.com", "-x.com"} {
		if n, _ := g.admin(jar, "site", map[string]any{"domain": d}); n != 400 {
			t.Fatal(d, "diterima")
		}
	}
	g.st.s.Domain = "ai.contoh.id"
	if n, _ := g.admin(jar, "site", map[string]any{"domain": "ai.contoh.id"}); n != 400 {
		t.Fatal("domain pengaturan bisa diambil alih website")
	}
	if n, _ := g.admin(jar, "site", map[string]any{"domain": " https://WWW.Contoh.id/ "}); n != 200 || g.st.site().Domain != "contoh.id" {
		t.Fatal(n, g.st.site())
	}
	for at, want := range map[string]string{"/": "isi ", "/index.html": "isi ", "/privasi.html": "privasi", "/privasi": "privasi", "/logo.png": "png", "/en/": "english"} {
		if r := ask("contoh.id", at); r.StatusCode != 200 || !strings.Contains(text(r), want) {
			t.Fatal(at, r.StatusCode)
		}
	}
	if r := ask("contoh.id", "/en"); r.StatusCode != 301 || r.Header.Get("Location") != "/en/" {
		t.Fatal(r.StatusCode, r.Header.Get("Location"))
	}
	if r := ask("www.contoh.id:443", "/privasi.html?a=1"); r.StatusCode != 301 || r.Header.Get("Location") != "https://contoh.id/privasi.html?a=1" {
		t.Fatal(r.StatusCode, r.Header.Get("Location"))
	}
	// Halaman pengaturan dan berkas server tidak terlihat dari domain website.
	for _, at := range []string{"/admin", "/admin/api/state", "/v1/prices", "/.env", "/.git/config", "/%2e%2e/%2e%2e/data.json", "/../../data.json", "/web", "/gz"} {
		if r := ask("contoh.id", at); r.StatusCode != 404 {
			t.Fatal(at, r.StatusCode, text(r))
		}
	}
	r := ask("contoh.id", "/", "Accept-Encoding", "gzip")
	z, err := gzip.NewReader(r.Body)
	if err != nil || r.Header.Get("Content-Encoding") != "gzip" || r.Header.Get("Content-Type") != "text/html; charset=utf-8" {
		t.Fatal(err, r.Header)
	}
	if b, _ := io.ReadAll(z); !strings.Contains(string(b), "privasi.html") {
		t.Fatal("isi gzip salah")
	}
	if r := ask("ai.contoh.id", "/health"); r.StatusCode != 200 {
		t.Fatal("server utama terganggu", r.StatusCode)
	}
	if r := ask("ai.contoh.id", "/pratinjau/privasi.html"); r.StatusCode != 200 || !strings.HasPrefix(r.Header.Get("Content-Security-Policy"), "sandbox") || strings.Contains(r.Header.Get("Content-Security-Policy"), "same-origin") {
		t.Fatal(r.StatusCode, r.Header)
	}
	// Halaman unduh yang lama mengarah ke website; APK-nya sendiri tetap diberikan langsung.
	if r := ask("ai.contoh.id", "/unduh"); r.StatusCode != 200 {
		t.Fatal("belum ada APK, tetapi sudah dialihkan", r.StatusCode)
	}
	g.st.s.App = &App{Code: 111, Name: "0.2.0", Size: 5, Notes: "- satu", NotesEn: "- one"}
	if r := ask("ai.contoh.id", "/unduh"); r.StatusCode != 302 || r.Header.Get("Location") != "https://contoh.id/#unduh" {
		t.Fatal(r.StatusCode, r.Header)
	}
	if r := ask("contoh.id", "/unduh"); r.StatusCode != 302 || r.Header.Get("Location") != "/#unduh" {
		t.Fatal(r.StatusCode, r.Header)
	}
	if s := text(ask("ai.contoh.id", "/v1/live")); !strings.Contains(s, `"notes":"- satu","notesEn":"- one","release":"V3"`) {
		t.Fatal(s)
	}
	for bad, n := range map[string]int{"V 4": 400, `V4"`: 400, "../V4": 400, "V4": 200} {
		if got, _ := g.admin(jar, "apk/notes", map[string]any{"notes": "- satu", "release": bad, "label": " 4.0  (build 111) "}); got != n {
			t.Fatal(bad, got)
		}
	}
	if a := g.st.live().App; a.Release != "V4" || a.Label != "4.0 (build 111)" || a.NotesEn != "- one" {
		t.Fatal(a)
	}
	for host, ok := range map[string]bool{"ai.contoh.id": true, "contoh.id": true, "www.contoh.id": true, "jahat.id": false, "x.contoh.id": false, "": false} {
		if (g.st.allowed(context.Background(), host) == nil) != ok {
			t.Fatal("sertifikat", host)
		}
	}
	// Unggahan berikutnya menggantikan yang lama dan tidak menyisakan berkasnya.
	if n, o := send(zipOf(t, map[string]string{"index.html": "baru", "404.html": "tidak ada"}), true); n != 200 {
		t.Fatal(n, o)
	}
	if left, _ := os.ReadDir(g.st.siteDir("")); len(left) != 1 {
		t.Fatal(left)
	}
	if r := ask("contoh.id", "/privasi.html"); r.StatusCode != 404 || text(r) != "tidak ada" {
		t.Fatal(r.StatusCode)
	}
	again, err := openStore(g.st.path)
	if err != nil || again.site().Domain != "contoh.id" || again.site().Files != 2 {
		t.Fatal(err, again.site())
	}
}

func TestArahDomain(t *testing.T) {
	g := newRig(t)
	jar := g.login()
	old := lookup
	defer func() { lookup = old }()
	list := map[string][]string{"ip4 ai.contoh.id": {"10.0.0.1"}, "ip4 contoh.id": {"10.9.9.9"}, "ip6 contoh.id": {"2001::1"}}
	lookup = func(_ context.Context, kind, host string) []string { return list[kind+" "+host] }
	g.st.s.Domain = "ai.contoh.id"
	g.admin(jar, "site", map[string]any{"domain": "contoh.id"})
	_, o := g.admin(jar, "site/check", nil)
	if o["ok"] != false || o["www"] != false || len(o["six"].([]any)) != 1 {
		t.Fatal(o)
	}
	list["ip4 contoh.id"], list["ip4 www.contoh.id"], list["ip6 contoh.id"] = []string{"10.0.0.1"}, []string{"10.0.0.1"}, nil
	if _, o := g.admin(jar, "site/check", nil); o["ok"] != true || o["www"] != true || len(o["six"].([]any)) != 0 {
		t.Fatal(o)
	}
}
