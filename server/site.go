package main

import (
	"archive/zip"
	"compress/gzip"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"mime"
	"net"
	"net/http"
	"net/url"
	"os"
	"path"
	"path/filepath"
	"regexp"
	"slices"
	"sort"
	"strings"
	"time"
)

// Site adalah website statis milik penjual yang disajikan dari server yang sama, dengan domainnya sendiri. Port 80 dan
// 443 hanya bisa dipegang satu program, jadi program ini yang memilih menurut nama domainnya.
type Site struct {
	Domain string    `json:"domain"` // tanpa www; kosong = belum diatur
	Dir    string    `json:"dir"`    // folder di /var/lib/ophonelive/situs; kosong = belum diunggah
	Files  int       `json:"files"`
	Size   int64     `json:"size"`
	At     time.Time `json:"at"`
}

const (
	maxSiteZip   = 100 << 20
	maxSiteSize  = 250 << 20
	maxSiteFiles = 3000
)

var siteTypes = map[string]string{
	".html": "text/html; charset=utf-8", ".htm": "text/html; charset=utf-8", ".css": "text/css; charset=utf-8", ".js": "text/javascript; charset=utf-8",
	".mjs": "text/javascript; charset=utf-8", ".json": "application/json", ".webmanifest": "application/manifest+json", ".xml": "application/xml",
	".txt": "text/plain; charset=utf-8", ".svg": "image/svg+xml", ".ico": "image/x-icon", ".webp": "image/webp", ".avif": "image/avif",
	".woff": "font/woff", ".woff2": "font/woff2", ".ttf": "font/ttf", ".otf": "font/otf", ".mp4": "video/mp4", ".webm": "video/webm",
	".apk": "application/vnd.android.package-archive",
}

func (st *Store) site() Site {
	st.mu.Lock()
	defer st.mu.Unlock()
	if st.s.Site == nil {
		return Site{}
	}
	return *st.s.Site
}

func (st *Store) siteDir(name string) string {
	return filepath.Join(filepath.Dir(st.path), "situs", name)
}

// allowed: hanya domain ini yang boleh dibuatkan sertifikat HTTPS.
func (st *Store) allowed(_ context.Context, host string) error {
	st.mu.Lock()
	main := st.s.Domain
	st.mu.Unlock()
	d := st.site().Domain
	if host == main || d != "" && (host == d || host == "www."+d) {
		return nil
	}
	return errors.New("domain ini tidak dilayani: " + host)
}

// find mencari berkas untuk sebuah alamat: berkasnya sendiri, alamat tanpa .html, atau index.html di foldernya.
func find(dir, at string) (string, os.FileInfo) {
	at = strings.TrimPrefix(path.Clean("/"+at), "/")
	for _, name := range []string{at, at + ".html", path.Join(at, "index.html")} {
		if name == "" || name == ".html" {
			continue
		}
		f, err := os.OpenInRoot(filepath.Join(dir, "web"), filepath.FromSlash(name))
		if err != nil {
			continue
		}
		info, err := f.Stat()
		f.Close()
		if err == nil && info.Mode().IsRegular() {
			return name, info
		}
	}
	return "", nil
}

func (s *Server) website(w http.ResponseWriter, r *http.Request, at string) {
	h := w.Header()
	h.Set("X-Content-Type-Options", "nosniff")
	h.Set("Referrer-Policy", "strict-origin-when-cross-origin")
	if r.Method != http.MethodGet && r.Method != http.MethodHead {
		h.Set("Allow", "GET, HEAD")
		http.Error(w, "Halaman ini hanya bisa dibaca.", 405)
		return
	}
	site := s.st.site()
	if site.Dir == "" {
		h.Set("Cache-Control", "no-store")
		http.Error(w, "Website ini sedang disiapkan.", 503)
		return
	}
	dir, status := s.st.siteDir(site.Dir), 200
	name, _ := find(dir, at)
	if name == "" {
		if name, _ = find(dir, "404.html"); name == "" {
			h.Set("Cache-Control", "no-cache")
			http.Error(w, "Halaman tidak ditemukan.", 404)
			return
		}
		status = 404
	}
	// Alamat folder tanpa garis miring membuat gambar dan tautan di dalamnya salah arah.
	if status == 200 && strings.HasSuffix(name, "/index.html") && !strings.HasSuffix(at, "/") && path.Base(at) != "index.html" {
		http.Redirect(w, r, path.Base(at)+"/", 301)
		return
	}
	ext := strings.ToLower(path.Ext(name))
	kind := siteTypes[ext]
	if kind == "" {
		kind = mime.TypeByExtension(ext)
	}
	if kind == "" {
		kind = "application/octet-stream"
	}
	h.Set("Content-Type", kind)
	h.Set("Cache-Control", "public, max-age=3600")
	if strings.HasPrefix(kind, "text/html") {
		h.Set("Cache-Control", "no-cache") // unggahan baru langsung terlihat
	}
	f, err := (*os.File)(nil), error(nil)
	if packed(ext) {
		h.Set("Vary", "Accept-Encoding")
		if strings.Contains(r.Header.Get("Accept-Encoding"), "gzip") && r.Header.Get("Range") == "" {
			if f, err = os.OpenInRoot(filepath.Join(dir, "gz"), filepath.FromSlash(name)); err == nil {
				h.Set("Content-Encoding", "gzip")
			} else {
				f = nil
			}
		}
	}
	if f == nil {
		if f, err = os.OpenInRoot(filepath.Join(dir, "web"), filepath.FromSlash(name)); err != nil {
			log.Print("situs: ", err)
			http.Error(w, "Halaman tidak ditemukan.", 404)
			return
		}
	}
	defer f.Close()
	if status != 200 {
		h.Set("Cache-Control", "no-cache")
		w.WriteHeader(status)
		if r.Method == http.MethodGet {
			io.Copy(w, f)
		}
		return
	}
	http.ServeContent(w, r, "", site.At, f)
}

func packed(ext string) bool {
	switch ext {
	case ".html", ".htm", ".css", ".js", ".mjs", ".json", ".webmanifest", ".xml", ".txt", ".svg", ".ttf", ".otf":
		return true
	}
	return false
}

// hosts memilih isi menurut domain: website penjual, atau server OPhoneLive.
func (s *Server) hosts(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		host := strings.ToLower(r.Host)
		if name, _, err := net.SplitHostPort(host); err == nil {
			host = name
		}
		if d := s.st.site().Domain; d != "" {
			switch host {
			case d:
				if p := strings.TrimSuffix(r.URL.Path, "/"); p == "/unduh" {
					http.Redirect(w, r, "/#unduh", 302)
					return
				}
				s.website(w, r, r.URL.Path)
				return
			case "www." + d:
				http.Redirect(w, r, "https://"+d+r.URL.RequestURI(), 301)
				return
			}
		}
		next.ServeHTTP(w, r)
	})
}

// preview menampilkan websitenya sebelum domainnya dipindah. Dikurung (sandbox), supaya skripnya tidak bisa menyentuh
// halaman pengaturan yang domainnya sama.
func (s *Server) preview(w http.ResponseWriter, r *http.Request) {
	h := w.Header()
	h.Set("Content-Security-Policy", "sandbox allow-scripts allow-downloads allow-popups allow-popups-to-escape-sandbox allow-forms")
	h.Set("Access-Control-Allow-Origin", "*") // huruf dan modul diminta tanpa asal
	h.Set("X-Robots-Tag", "noindex")
	s.website(w, r, strings.TrimPrefix(r.URL.Path, "/pratinjau"))
}

var siteDomain = regexp.MustCompile(`^([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,24}$`)

func cleanDomain(text string) string {
	text = strings.ToLower(strings.TrimSpace(text))
	text = strings.TrimPrefix(strings.TrimPrefix(text, "https://"), "http://")
	text, _, _ = strings.Cut(text, "/")
	return strings.TrimPrefix(text, "www.")
}

// siteName mengatur domain websitenya. Kosong = website berhenti disajikan; berkasnya tidak dihapus.
func (s *Server) siteName(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Domain string `json:"domain"`
	}
	if json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<10)).Decode(&in) != nil {
		fail(w, 400, "request", "Isiannya tidak terbaca.")
		return
	}
	d := cleanDomain(in.Domain)
	s.st.mu.Lock()
	defer s.st.mu.Unlock()
	if d != "" && !siteDomain.MatchString(d) {
		fail(w, 400, "value", "Domainnya tidak benar, contoh: ophonelive.web.id")
		return
	}
	if d != "" && (d == s.st.s.Domain || "www."+d == s.st.s.Domain) {
		fail(w, 400, "value", "Domain itu sudah dipakai halaman pengaturan ini. Pakai domain lain untuk website.")
		return
	}
	old := s.st.s.Site
	next := Site{}
	if old != nil {
		next = *old
	}
	next.Domain = d
	s.st.s.Site = &next
	if err := s.st.save(); err != nil {
		s.st.s.Site = old
		fail(w, 500, "server", "Server tidak bisa menyimpan data.")
		return
	}
	reply(w, 200, map[string]bool{"ok": true})
}

// siteZip menerima website dalam satu file ZIP. Yang lama baru diganti setelah semua isinya selesai diperiksa.
func (s *Server) siteZip(w http.ResponseWriter, r *http.Request) {
	server := func(err error) {
		log.Print("situs: ", err)
		fail(w, 500, "server", "Server tidak bisa menyimpan websitenya. Periksa ruang disk VPS.")
	}
	if err := os.MkdirAll(s.st.siteDir(""), 0o700); err != nil {
		server(err)
		return
	}
	tmp, err := os.CreateTemp(s.st.siteDir(""), ".unggah-*")
	if err != nil {
		server(err)
		return
	}
	defer os.Remove(tmp.Name())
	defer tmp.Close()
	if _, err := io.Copy(tmp, http.MaxBytesReader(w, r.Body, maxSiteZip)); err != nil {
		var big *http.MaxBytesError
		if errors.As(err, &big) {
			fail(w, 413, "long", "File ZIP-nya lebih dari 100 MB.")
		} else if r.Context().Err() == nil {
			server(err)
		}
		return
	}
	dir, err := os.MkdirTemp(s.st.siteDir(""), "web-")
	if err != nil {
		server(err)
		return
	}
	files, size, err := unpack(tmp.Name(), dir)
	if err != nil {
		os.RemoveAll(dir)
		var bad badSite
		if errors.As(err, &bad) {
			fail(w, 400, "zip", bad.Error())
		} else {
			server(err)
		}
		return
	}
	missing := missingFiles(dir)
	s.st.mu.Lock()
	defer s.st.mu.Unlock()
	old := s.st.s.Site
	next := Site{}
	if old != nil {
		next = *old
	}
	next.Dir, next.Files, next.Size, next.At = filepath.Base(dir), files, size, s.st.now()
	s.st.s.Site = &next
	if err := s.st.save(); err != nil {
		s.st.s.Site = old
		os.RemoveAll(dir)
		server(err)
		return
	}
	if old != nil && old.Dir != "" {
		os.RemoveAll(s.st.siteDir(old.Dir))
	}
	reply(w, 200, map[string]any{"files": files, "size": size, "missing": missing})
}

type badSite string

func (e badSite) Error() string { return string(e) }

// unpack mengeluarkan isi ZIP ke dir/web, dan versi gzip berkas teksnya ke dir/gz. Folder pembungkus dilepas.
func unpack(file, dir string) (files int, size int64, err error) {
	z, err := zip.OpenReader(file)
	if err != nil {
		return 0, 0, badSite("File ini bukan ZIP yang utuh.")
	}
	defer z.Close()
	type entry struct {
		name string
		f    *zip.File
	}
	list, root := []entry{}, ""
	found := false
	for _, f := range z.File {
		name := strings.ReplaceAll(f.Name, `\`, "/")
		if strings.HasSuffix(name, "/") || !f.Mode().IsRegular() {
			continue
		}
		skip := false
		for i, p := range strings.Split(name, "/") {
			if p == ".." || i == 0 && p == "" || strings.ContainsAny(p, ":\x00") {
				return 0, 0, badSite("Isi ZIP-nya memuat nama berkas yang tidak aman.")
			}
			// Berkas tersembunyi (.git, .env, .DS_Store) tidak untuk umum.
			skip = skip || p == "__MACOSX" || strings.HasPrefix(p, ".") && p != ".well-known"
		}
		if skip {
			continue
		}
		name = path.Clean(name)
		if strings.EqualFold(path.Ext(name), ".php") {
			return 0, 0, badSite("Website ini memakai PHP (" + name + "). Server ini hanya untuk halaman statis: HTML, CSS, JavaScript, dan gambar.")
		}
		list = append(list, entry{name, f})
		if path.Base(name) == "index.html" {
			if d := path.Dir(name); !found || depth(d) < depth(root) {
				root, found = d, true
			}
		}
	}
	if !found {
		return 0, 0, badSite("Tidak ada index.html di dalam ZIP-nya.")
	}
	if len(list) > maxSiteFiles {
		return 0, 0, badSite(fmt.Sprintf("Berkasnya terlalu banyak (%d). Paling banyak %d.", len(list), maxSiteFiles))
	}
	for _, e := range list {
		name := e.name
		if root != "." {
			if !strings.HasPrefix(name, root+"/") {
				continue
			}
			name = strings.TrimPrefix(name, root+"/")
		}
		n, err := extract(e.f, dir, name, maxSiteSize-size)
		if err != nil {
			return 0, 0, err
		}
		size += n
		files++
	}
	return files, size, nil
}

func depth(dir string) int {
	if dir == "." {
		return 0
	}
	return strings.Count(dir, "/") + 1
}

func extract(f *zip.File, dir, name string, left int64) (int64, error) {
	in, err := f.Open()
	if err != nil {
		return 0, badSite("File ZIP-nya rusak di " + name + ".")
	}
	defer in.Close()
	create := func(kind string) (*os.File, error) {
		to := filepath.Join(dir, kind, filepath.FromSlash(name))
		if err := os.MkdirAll(filepath.Dir(to), 0o700); err != nil {
			return nil, err
		}
		return os.OpenFile(to, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o600)
	}
	out, err := create("web")
	if err != nil {
		return 0, err
	}
	defer out.Close()
	to := io.Writer(out)
	if packed(strings.ToLower(path.Ext(name))) {
		g, err := create("gz")
		if err != nil {
			return 0, err
		}
		defer g.Close()
		zw, _ := gzip.NewWriterLevel(g, gzip.BestCompression)
		defer zw.Close()
		to = io.MultiWriter(out, zw)
	}
	n, err := io.Copy(to, io.LimitReader(in, left+1))
	if n > left {
		return 0, badSite("Isi websitenya lebih dari 250 MB.")
	}
	if errors.Is(err, zip.ErrChecksum) || errors.Is(err, zip.ErrFormat) || errors.Is(err, io.ErrUnexpectedEOF) {
		return 0, badSite("File ZIP-nya rusak di " + name + ".")
	}
	return n, err
}

var refs = regexp.MustCompile(`(?i)\s(?:src|href|poster)\s*=\s*["']([^"'<>{}$]+)["']`)

// missingFiles mencari berkas yang disebut di halaman tapi tidak ada di ZIP, supaya gambar yang hilang ketahuan sekarang.
func missingFiles(dir string) []string {
	miss := map[string]bool{}
	web := filepath.Join(dir, "web")
	filepath.WalkDir(web, func(p string, d os.DirEntry, err error) error {
		if err != nil || d.IsDir() || !strings.HasSuffix(strings.ToLower(p), ".html") {
			return nil
		}
		b, err := os.ReadFile(p)
		if err != nil {
			return nil
		}
		rel, _ := filepath.Rel(web, p)
		base := &url.URL{Path: "/" + filepath.ToSlash(rel)}
		for _, m := range refs.FindAllStringSubmatch(string(b), -1) {
			u, err := url.Parse(strings.TrimSpace(m[1]))
			if err != nil || u.Scheme != "" || u.Host != "" || u.Path == "" {
				continue
			}
			to := base.ResolveReference(u).Path
			if name, _ := find(dir, to); name == "" {
				miss[strings.TrimPrefix(to, "/")] = true
			}
		}
		return nil
	})
	list := make([]string, 0, len(miss))
	for m := range miss {
		list = append(list, m)
	}
	sort.Strings(list)
	return list[:min(len(list), 8)]
}

// lookup dipisah supaya bisa diganti di tes.
var lookup = func(ctx context.Context, network, host string) []string {
	ips, _ := net.DefaultResolver.LookupIP(ctx, network, host)
	list := []string{}
	for _, ip := range ips {
		list = append(list, ip.String())
	}
	sort.Strings(list)
	return list
}

// siteCheck: apakah domain websitenya sudah mengarah ke server ini. Patokannya domain server ini sendiri.
func (s *Server) siteCheck(w http.ResponseWriter, r *http.Request) {
	ctx, stop := context.WithTimeout(r.Context(), 6*time.Second)
	defer stop()
	s.st.mu.Lock()
	main := s.st.s.Domain
	s.st.mu.Unlock()
	d := s.st.site().Domain
	if d == "" {
		fail(w, 400, "value", "Isi dan simpan domainnya dulu.")
		return
	}
	mine := lookup(ctx, "ip4", main)
	same := func(host string) (bool, []string) {
		ips := lookup(ctx, "ip4", host)
		for _, ip := range ips {
			for _, m := range mine {
				if ip == m {
					return len(ips) == 1, ips
				}
			}
		}
		return false, ips
	}
	ok, now := same(d)
	www, wwwNow := same("www." + d)
	// Alamat IPv6 yang tertinggal membuat sebagian pengunjung, dan pembuat sertifikatnya, tetap ke hosting lama.
	six := []string{}
	have := lookup(ctx, "ip6", main)
	for _, ip := range lookup(ctx, "ip6", d) {
		if !slices.Contains(have, ip) {
			six = append(six, ip)
		}
	}
	reply(w, 200, map[string]any{"server": mine, "ok": ok, "now": now, "www": www, "wwwNow": wwwNow, "six": six})
}
