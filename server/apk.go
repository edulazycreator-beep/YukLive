package main

import (
	"archive/zip"
	"crypto/sha256"
	_ "embed"
	"encoding/binary"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"html/template"
	"io"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"unicode/utf16"
)

const (
	appPackage = "com.yuklive.app"
	maxApk     = 400 << 20
)

func (st *Store) apkPath(code int) string {
	return filepath.Join(filepath.Dir(st.path), "apk", fmt.Sprintf("OPhoneLive-%d.apk", code))
}

// readApk membaca nomor dan nama versi dari APK, sekaligus memastikan isinya memang OPhoneLive versi rilis.
func readApk(path string) (code int, name string, err error) {
	bad := errors.New("File ini bukan APK yang utuh.")
	z, err := zip.OpenReader(path)
	if err != nil {
		return 0, "", bad
	}
	defer z.Close()
	f, err := z.Open("AndroidManifest.xml")
	if err != nil {
		return 0, "", bad
	}
	defer f.Close()
	raw, err := io.ReadAll(io.LimitReader(f, 8<<20))
	if err != nil {
		return 0, "", bad
	}
	pkg, code, name := manifest(raw)
	switch {
	case pkg == appPackage+".debug":
		return 0, "", errors.New("Ini versi debug. Pakai APK dari OPhoneLive-release.")
	case pkg != appPackage:
		return 0, "", errors.New("File ini bukan APK OPhoneLive.")
	case code <= 0:
		return 0, "", bad
	}
	return code, name, nil
}

// manifest membaca elemen pertama dari AndroidManifest.xml dalam bentuk biner. Data yang rusak menghasilkan nilai kosong.
func manifest(b []byte) (pkg string, code int, name string) {
	defer func() { recover() }() // panjang yang salah di file rusak
	u16 := func(at int) int { return int(binary.LittleEndian.Uint16(b[at:])) }
	u32 := func(at int) int { return int(binary.LittleEndian.Uint32(b[at:])) }
	var text func(int) string
	ids := map[int]int{}
	for at := 8; at+8 <= len(b); {
		size := u32(at + 4)
		if size < 8 {
			return
		}
		switch u16(at) {
		case 0x0001: // daftar teks
			pool, utf8 := at, u32(at+16)&(1<<8) != 0
			text = func(i int) string {
				if i < 0 || i >= u32(pool+8) {
					return ""
				}
				p := pool + u32(pool+20) + u32(pool+28+4*i)
				if utf8 { // panjang dalam huruf, lalu dalam byte; masing-masing satu atau dua byte
					if b[p]&0x80 != 0 {
						p++
					}
					p++
					n := int(b[p])
					if n&0x80 != 0 {
						p++
						n = n&0x7f<<8 | int(b[p])
					}
					return string(b[p+1 : p+1+n])
				}
				n := u16(p)
				p += 2
				if n&0x8000 != 0 {
					n = n&0x7fff<<16 | u16(p)
					p += 2
				}
				w := make([]uint16, n)
				for k := range w {
					w[k] = uint16(u16(p + 2*k))
				}
				return string(utf16.Decode(w))
			}
		case 0x0180: // nomor atribut android
			for i := 0; 8+4*i < size; i++ {
				ids[i] = u32(at + 8 + 4*i)
			}
		case 0x0102: // elemen pertama = <manifest>
			body := at + 16
			first, step, count := u16(body+8), u16(body+10), u16(body+12)
			for i := range count {
				a := body + first + i*step
				key, data := u32(a+4), u32(a+16)
				switch {
				case ids[key] == 0x0101021b:
					code = data
				case ids[key] == 0x0101021c:
					name = text(data)
				case text(key) == "package":
					pkg = text(data)
				}
			}
			return
		}
		at += size
	}
	return
}

// upload menerima isi APK apa adanya. Filenya baru dipakai setelah lengkap dan lolos pemeriksaan.
func (s *Server) upload(w http.ResponseWriter, r *http.Request) {
	server := func(err error) {
		log.Print("apk: ", err)
		fail(w, 500, "server", "Server tidak bisa menyimpan APK-nya. Periksa ruang disk VPS.")
	}
	dir := filepath.Dir(s.st.apkPath(0))
	if err := os.MkdirAll(dir, 0o700); err != nil {
		server(err)
		return
	}
	tmp, err := os.CreateTemp(dir, ".unggah-*")
	if err != nil {
		server(err)
		return
	}
	defer os.Remove(tmp.Name())
	defer tmp.Close()
	hash := sha256.New()
	size, err := io.Copy(io.MultiWriter(tmp, hash), http.MaxBytesReader(w, r.Body, maxApk))
	if err != nil {
		var big *http.MaxBytesError
		if errors.As(err, &big) {
			fail(w, 413, "long", "File-nya terlalu besar.")
		} else if r.Context().Err() == nil {
			server(err)
		}
		return
	}
	if err := tmp.Sync(); err != nil {
		server(err)
		return
	}
	code, name, err := readApk(tmp.Name())
	if err != nil {
		fail(w, 400, "apk", err.Error())
		return
	}
	s.st.mu.Lock()
	defer s.st.mu.Unlock()
	old := s.st.s.App
	if old != nil && code < old.Code {
		fail(w, 400, "apk", fmt.Sprintf("Versi ini (%d) lebih lama dari yang sudah ada (%d).", code, old.Code))
		return
	}
	if err := os.Rename(tmp.Name(), s.st.apkPath(code)); err != nil {
		server(err)
		return
	}
	next := &App{Code: code, Name: name, Size: size, Sha: hex.EncodeToString(hash.Sum(nil)), At: s.st.now()}
	if old != nil && old.Code == code {
		next.Notes, next.NotesEn = old.Notes, old.NotesEn
	}
	if old != nil {
		next.Release, next.Label = old.Release, old.Label
	}
	s.st.s.App = next
	if err := s.st.save(); err != nil {
		s.st.s.App = old
		server(err)
		return
	}
	if old != nil && old.Code != code {
		os.Remove(s.st.apkPath(old.Code)) // unduhan yang sedang berjalan tetap selesai
	}
	reply(w, 200, next)
}

func (s *Server) notes(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Notes   string  `json:"notes"`
		NotesEn *string `json:"notesEn"`
		Release *string `json:"release"`
		Label   *string `json:"label"`
	}
	if json.NewDecoder(http.MaxBytesReader(w, r.Body, 16<<10)).Decode(&in) != nil {
		fail(w, 400, "request", "Isiannya tidak terbaca.")
		return
	}
	s.st.mu.Lock()
	defer s.st.mu.Unlock()
	if s.st.s.App == nil {
		fail(w, 400, "apk", "Unggah APK-nya dulu.")
		return
	}
	trim := func(text string) string {
		n := []rune(strings.TrimSpace(text))
		return string(n[:min(len(n), 2000)])
	}
	next := *s.st.s.App
	next.Notes = trim(in.Notes)
	if in.NotesEn != nil {
		next.NotesEn = trim(*in.NotesEn)
	}
	if in.Release != nil {
		if next.Release = strings.TrimSpace(*in.Release); next.Release != "" && !releaseName.MatchString(next.Release) {
			fail(w, 400, "value", "Sebutan versi hanya boleh huruf, angka, titik, dan garis, tanpa spasi. Contoh: V3")
			return
		}
	}
	if in.Label != nil {
		if next.Label = strings.Join(strings.Fields(*in.Label), " "); len([]rune(next.Label)) > 60 {
			fail(w, 400, "value", "Tulisan versinya paling panjang 60 huruf.")
			return
		}
	}
	s.st.s.App = &next
	if err := s.st.save(); err != nil {
		fail(w, 500, "server", "Server tidak bisa menyimpan data.")
		return
	}
	reply(w, 200, map[string]bool{"ok": true})
}

func (st *Store) app() *App {
	st.mu.Lock()
	defer st.mu.Unlock()
	return st.s.App
}

// app dibaca tombol Cek pembaruan di aplikasi.
func (s *Server) app(w http.ResponseWriter, _ *http.Request) {
	a := s.st.app()
	if a == nil {
		fail(w, 404, "none", "belum ada versi untuk diunduh")
		return
	}
	reply(w, 200, map[string]any{"code": a.Code, "name": a.Name, "size": a.Size, "notes": a.Notes})
}

const firstRelease = "V3"

// Sebutannya masuk ke nama file, jadi hanya huruf, angka, titik, dan garis.
var releaseName = regexp.MustCompile(`^[A-Za-z0-9][A-Za-z0-9._-]{0,19}$`)

func (a *App) release() string {
	if a.Release == "" {
		return firstRelease
	}
	return a.Release
}

func (s *Server) apk(w http.ResponseWriter, r *http.Request) {
	a := s.st.app()
	if a == nil {
		http.NotFound(w, r)
		return
	}
	f, err := os.Open(s.st.apkPath(a.Code))
	if err != nil {
		log.Print("apk: ", err)
		http.NotFound(w, r)
		return
	}
	defer f.Close()
	h := w.Header()
	h.Set("Content-Type", "application/vnd.android.package-archive")
	h.Set("Content-Disposition", `attachment; filename="OPhoneLive-`+a.release()+`.apk"`)
	h.Set("Cache-Control", "no-cache")
	h.Set("ETag", `"`+a.Sha[:16]+`"`) // unduhan yang terputus bisa dilanjutkan
	h.Set("X-Content-Type-Options", "nosniff")
	c := &counted{ResponseWriter: w}
	http.ServeContent(c, r, "", a.At, f)
	if r.Method == http.MethodGet && c.finished(a.Size) {
		s.downloaded(r, a.Code)
	}
}

//go:embed unduh.html
var downloadPage string

var months = []string{"Januari", "Februari", "Maret", "April", "Mei", "Juni", "Juli", "Agustus", "September", "Oktober", "November", "Desember"}

var downloadView = template.Must(template.New("unduh").Parse(downloadPage))

func (s *Server) downloads(w http.ResponseWriter, r *http.Request) {
	a := s.st.app()
	// Kalau websitenya sudah terpasang, unduhannya ada di sana. Alamat lama ini tetap dibuka oleh tombol Cek pembaruan.
	if site := s.st.site(); a != nil && site.Domain != "" && site.Dir != "" {
		w.Header().Set("Cache-Control", "no-store")
		http.Redirect(w, r, "https://"+site.Domain+"/#unduh", 302)
		return
	}
	view := map[string]any{}
	if a != nil {
		t := a.At.In(zone)
		view["App"] = a
		view["Size"] = fmt.Sprintf("%d MB", (a.Size+1<<19)>>20)
		view["Date"] = fmt.Sprintf("%d %s %d", t.Day(), months[t.Month()-1], t.Year())
	}
	pageHead(w)
	w.Header().Set("Cache-Control", "no-cache")
	if err := downloadView.Execute(w, view); err != nil {
		log.Print("unduh: ", err)
	}
}
