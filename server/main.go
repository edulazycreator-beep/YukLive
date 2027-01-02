// Server AI OPhoneLive: memeriksa kode lisensi, menghitung kuota, lalu meneruskan ke provider AI.
// API key hanya ada di sini. Isi teks dan suara pengguna tidak disimpan dan tidak ditulis ke log.
package main

import (
	"bufio"
	"context"
	_ "embed"
	"errors"
	"flag"
	"fmt"
	"log"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"strings"
	"syscall"
	"time"

	"golang.org/x/crypto/acme/autocert"
	"golang.org/x/crypto/bcrypt"
)

func (s *Server) routes() http.Handler {
	m := http.NewServeMux()
	m.HandleFunc("GET /v1/quota", s.quota)
	m.HandleFunc("GET /v1/prices", s.prices)
	m.HandleFunc("POST /v1/redeem", s.redeem)
	m.HandleFunc("POST /v1/promo", s.promo)
	m.HandleFunc("POST /v1/trial", s.trial)
	m.HandleFunc("GET /v1/app", s.app)
	m.HandleFunc("GET /v1/live", s.live)
	m.HandleFunc("GET /unduh", s.downloads)
	m.HandleFunc("GET /unduh/OPhoneLive.apk", s.apk)
	m.HandleFunc("POST /v1/chat/completions", s.ask)
	m.HandleFunc("GET /v1/speech-to-text/realtime", s.subtitle)
	m.HandleFunc("GET /v1/remote", s.remotePhone)
	m.HandleFunc("GET /r/font.ttf", s.remoteFontFile)
	m.HandleFunc("GET /r/{room}", s.remoteOpen)
	m.HandleFunc("GET /r/{room}/api/{do}", s.remoteApi)
	m.HandleFunc("GET /health", func(w http.ResponseWriter, _ *http.Request) { reply(w, 200, map[string]bool{"ok": true}) })
	m.HandleFunc("GET /{$}", public(homePage))
	m.HandleFunc("GET /privasi", public(privacyPage))
	m.HandleFunc("GET /admin", func(w http.ResponseWriter, _ *http.Request) {
		h := w.Header()
		h.Set("Content-Type", "text/html; charset=utf-8")
		h.Set("Cache-Control", "no-store")
		h.Set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; img-src data:; font-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'")
		h.Set("X-Content-Type-Options", "nosniff")
		h.Set("Referrer-Policy", "no-referrer")
		w.Write(adminPage)
	})
	m.HandleFunc("POST /admin/api/login", s.login)
	m.HandleFunc("POST /admin/api/logout", s.logout)
	m.HandleFunc("GET /admin/api/state", s.admin(s.state))
	m.HandleFunc("POST /admin/api/config", s.admin(s.change))
	m.HandleFunc("POST /admin/api/buyer", s.admin(s.buyer))
	m.HandleFunc("POST /admin/api/test", s.admin(s.test))
	m.HandleFunc("POST /admin/api/sale", s.admin(s.sale))
	m.HandleFunc("POST /admin/api/voucher", s.admin(s.voucher))
	m.HandleFunc("POST /admin/api/promo", s.admin(s.promos))
	m.HandleFunc("POST /admin/api/apk", s.admin(s.upload))
	m.HandleFunc("POST /admin/api/apk/notes", s.admin(s.notes))
	m.HandleFunc("GET /pratinjau/", s.preview)
	m.HandleFunc("POST /admin/api/site", s.admin(s.siteName))
	m.HandleFunc("POST /admin/api/site/zip", s.admin(s.siteZip))
	m.HandleFunc("GET /admin/api/site/check", s.admin(s.siteCheck))
	return s.hosts(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if s.secure {
			w.Header().Set("Strict-Transport-Security", "max-age=31536000")
		}
		m.ServeHTTP(w, r)
	}))
}

//go:embed beranda.html
var homePage []byte

//go:embed privasi.html
var privacyPage []byte

// public: halaman untuk siapa saja, tanpa skrip.
func public(page []byte) http.HandlerFunc {
	return func(w http.ResponseWriter, _ *http.Request) {
		pageHead(w)
		w.Write(page)
	}
}

func pageHead(w http.ResponseWriter) {
	h := w.Header()
	h.Set("Content-Type", "text/html; charset=utf-8")
	h.Set("Cache-Control", "public, max-age=300")
	h.Set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'")
	h.Set("X-Content-Type-Options", "nosniff")
}

func main() {
	log.SetFlags(0)
	data := flag.String("data", "/var/lib/ophonelive/data.json", "berkas data")
	plainAt := flag.String("plain", "", "alamat tanpa HTTPS, mis. 127.0.0.1:8088, untuk di belakang server web lain")
	flag.Parse()
	if flag.Arg(0) == "apk" { // periksa satu file APK tanpa menyimpannya
		code, name, err := readApk(flag.Arg(1))
		if err != nil {
			log.Fatal(err)
		}
		fmt.Println(code, name)
		return
	}
	if err := os.MkdirAll(filepath.Dir(*data), 0o700); err != nil {
		log.Fatal(err)
	}
	st, err := openStore(*data)
	if err != nil {
		log.Fatal("data tidak terbaca: ", err)
	}
	switch flag.Arg(0) {
	case "":
	case "setup": // baris pertama domain, baris kedua kata sandi, supaya kata sandi tidak terlihat di daftar proses
		if err := setup(st, bufio.NewReader(os.Stdin)); err != nil {
			log.Fatal(err)
		}
		fmt.Println("Tersimpan.")
		return
	default:
		log.Fatal("perintah tidak dikenal")
	}
	if st.s.AdminHash == "" {
		log.Fatal("jalankan pemasangnya dulu: kata sandi belum dibuat")
	}

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	// Di belakang server web lain sambungan luarnya tetap HTTPS.
	h := newServer(st, true).routes()
	servers := []*http.Server{}
	run := func(v *http.Server, tls bool) {
		v.ReadHeaderTimeout, v.IdleTimeout, v.MaxHeaderBytes = 10*time.Second, 2*time.Minute, 16<<10
		servers = append(servers, v)
		go func() {
			var err error
			if tls {
				err = v.ListenAndServeTLS("", "")
			} else {
				err = v.ListenAndServe()
			}
			if !errors.Is(err, http.ErrServerClosed) {
				log.Print(err)
				stop()
			}
		}()
	}
	if *plainAt != "" {
		run(&http.Server{Addr: *plainAt, Handler: h}, false)
		log.Print("berjalan di ", *plainAt)
	} else {
		cert := autocert.Manager{Prompt: autocert.AcceptTOS, HostPolicy: st.allowed, Cache: autocert.DirCache(filepath.Join(filepath.Dir(*data), "cert"))}
		run(&http.Server{Addr: ":443", Handler: h, TLSConfig: cert.TLSConfig()}, true)
		run(&http.Server{Addr: ":80", Handler: cert.HTTPHandler(nil)}, false)
		log.Print("berjalan di https://", st.s.Domain)
	}
	tick := time.NewTicker(5 * time.Second)
	defer tick.Stop()
	for {
		select {
		case <-tick.C:
			if err := st.flush(); err != nil {
				log.Print("simpan: ", err)
			}
			continue
		case <-ctx.Done():
		}
		break
	}
	end, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	for _, v := range servers {
		v.Shutdown(end)
	}
	if err := st.flush(); err != nil {
		log.Print("simpan: ", err)
	}
}

func setup(st *Store, in *bufio.Reader) error {
	domain, _ := in.ReadString('\n')
	password, _ := in.ReadString('\n')
	domain, password = strings.ToLower(strings.TrimSpace(domain)), strings.TrimRight(password, "\r\n")
	if domain == "" || strings.ContainsAny(domain, "/: ") || !strings.Contains(domain, ".") {
		return errors.New("domainnya tidak benar, contoh: ai.namadomain.com")
	}
	if len(password) < 10 || len(password) > 72 {
		return errors.New("kata sandinya harus 10 sampai 72 huruf atau angka")
	}
	hash, err := bcrypt.GenerateFromPassword([]byte(password), bcrypt.DefaultCost)
	if err != nil {
		return err
	}
	st.s.Domain, st.s.AdminHash = domain, string(hash)
	return st.save()
}
