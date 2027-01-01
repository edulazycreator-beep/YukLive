package main

import (
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"net/http"
	"regexp"
	"strings"
	"time"
)

// Angka yang tampil langsung di website penjual: harga, sisa kode promo, unduhan, dan HP yang sudah memakai PRO.
// Isinya hanya jumlah; kode lisensi, ID HP, dan nama pembeli tidak pernah ikut.

type livePromo struct {
	Code  string `json:"code"`
	Days  int    `json:"days"` // 0 = selamanya
	Total int    `json:"total"`
	Left  int    `json:"left"`
	Until int    `json:"until,omitempty"`
	Open  bool   `json:"open"`
}

type liveApp struct {
	Code    int    `json:"code"`
	Name    string `json:"name"`
	Size    int64  `json:"size"`
	At      int64  `json:"at"`
	Notes   string `json:"notes,omitempty"`
	NotesEn string `json:"notesEn,omitempty"`
	Release string `json:"release"`
	Label   string `json:"label,omitempty"`
}

type liveData struct {
	Prices    map[int]Price `json:"prices"`
	Promo     *livePromo    `json:"promo,omitempty"`
	HidePromo bool          `json:"hidePromo,omitempty"` // penjual sengaja menyembunyikannya
	Downloads int           `json:"downloads"`
	Pro       int           `json:"pro"`
	App       *liveApp      `json:"app,omitempty"`
}

func (st *Store) live() liveData {
	st.mu.Lock()
	defer st.mu.Unlock()
	d := liveData{Prices: map[int]Price{}, Pro: st.everPro(), Downloads: st.downloads()}
	for id, p := range st.s.Config.Prices {
		d.Prices[id] = p
	}
	if a := st.s.App; a != nil {
		d.App = &liveApp{a.Code, a.Name, a.Size, a.At.Unix(), a.Notes, a.NotesEn, a.release(), a.Label}
	}
	if st.s.WebPromo == nil {
		return d
	}
	p := st.s.Promos[*st.s.WebPromo]
	if p == nil {
		d.HidePromo = true
		return d
	}
	// Hanya kode yang dipilih penjual untuk website; kode promo lain tidak disebut.
	v := &livePromo{Code: p.Name, Days: p.Days, Total: len(p.IDs), Until: p.Until}
	if !p.Void && (p.Until == 0 || dayOf(st.now()) <= p.Until) {
		for _, id := range p.IDs {
			if st.s.Vouchers[id].free() {
				v.Left++
			}
		}
	}
	v.Open = v.Left > 0
	d.Promo = v
	return d
}

// everPro: jumlah HP yang pernah memakai PRO, termasuk dari kode promo. Yang dimatikan penjual tidak dihitung.
func (st *Store) everPro() int {
	seen := map[string]bool{}
	for _, v := range st.s.Vouchers {
		if v.Void || v.Start == 0 {
			continue
		}
		if v.Device != "" {
			seen[v.Device] = true
		} else if v.Prev != "" { // sedang dipindah ke HP baru
			seen[v.Prev] = true
		}
	}
	for _, s := range st.s.Sales {
		seen[s.Device] = true
	}
	for id := range seen {
		if d := st.s.Devices[id]; d != nil && d.Blocked {
			delete(seen, id)
		}
	}
	return len(seen)
}

func (st *Store) downloads() (n int) {
	for _, x := range st.s.Downloads {
		n += x
	}
	return n
}

const liveSpan = 2 * time.Second

// live dibaca website tiap beberapa detik. Hasilnya dipakai bersama, supaya pengunjung yang ramai tidak membebani server.
func (s *Server) live(w http.ResponseWriter, _ *http.Request) {
	s.mu.Lock()
	raw, old := s.liveRaw, time.Since(s.liveAt) >= liveSpan
	if raw == nil || old {
		s.liveAt = time.Now() // permintaan lain sementara memakai yang lama
	}
	s.mu.Unlock()
	if raw == nil || old {
		raw, _ = json.Marshal(s.st.live())
		s.mu.Lock()
		s.liveRaw = raw
		s.mu.Unlock()
	}
	h := w.Header()
	h.Set("Content-Type", "application/json")
	h.Set("Cache-Control", "no-store")
	h.Set("Access-Control-Allow-Origin", "*") // hanya angka yang memang untuk umum
	h.Set("X-Content-Type-Options", "nosniff")
	w.Write(raw)
}

// counted mencatat berapa byte yang benar-benar terkirim.
type counted struct {
	http.ResponseWriter
	status int
	n      int64
}

func (c *counted) WriteHeader(code int) {
	c.status = code
	c.ResponseWriter.WriteHeader(code)
}

func (c *counted) Write(b []byte) (int, error) {
	if c.status == 0 {
		c.status = 200
	}
	n, err := c.ResponseWriter.Write(b)
	c.n += int64(n)
	return n, err
}

// finished: byte terakhir berkasnya sudah terkirim. Unduhan yang dilanjutkan atau dipecah beberapa bagian hanya punya
// satu bagian terakhir, jadi tetap terhitung sekali.
func (c *counted) finished(size int64) bool {
	if c.status == 200 {
		return size > 0 && c.n == size
	}
	var from, to, all int64
	if c.status != 206 {
		return false
	}
	if k, _ := fmt.Sscanf(c.Header().Get("Content-Range"), "bytes %d-%d/%d", &from, &to, &all); k != 3 {
		return false
	}
	return to == size-1 && c.n == to-from+1
}

var robots = regexp.MustCompile(`(?i)bot\b|crawl|spider|slurp|preview|monitor|facebookexternalhit|^curl|^wget|python|^go-http|^$`)

const (
	againSpan = 24 * time.Hour
	againMax  = 50_000
)

// downloaded menambah hitungan. HP yang mengunduh versi yang sama lagi dalam sehari tidak dihitung dua kali; untuk itu
// hanya sidik acak yang diingat, di memori saja, dan alamat IP-nya tidak disimpan.
func (s *Server) downloaded(r *http.Request, code int) {
	agent := r.UserAgent()
	if robots.MatchString(strings.TrimSpace(agent)) {
		return
	}
	key := sha256.Sum256(fmt.Appendf(nil, "%x\n%s\n%s\n%d", s.salt, caller(r), agent, code))
	now := time.Now()
	s.mu.Lock()
	if at, ok := s.recent[key]; ok && now.Sub(at) < againSpan {
		s.mu.Unlock()
		return
	}
	if len(s.recent) >= againMax {
		for k, at := range s.recent {
			if now.Sub(at) >= againSpan {
				delete(s.recent, k)
			}
		}
		if len(s.recent) >= againMax {
			clear(s.recent)
		}
	}
	s.recent[key] = now
	s.mu.Unlock()
	s.st.mu.Lock()
	if s.st.s.Downloads == nil {
		s.st.s.Downloads = map[int]int{}
	}
	s.st.s.Downloads[code]++
	s.st.dirty = true
	s.st.mu.Unlock()
}
