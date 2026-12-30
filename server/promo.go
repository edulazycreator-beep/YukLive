package main

import (
	"encoding/json"
	"errors"
	"net"
	"net/http"
	"regexp"
	"strings"
	"time"
)

// Promo adalah kode singkat yang bisa dibagikan, mis. 2027_baru. Di baliknya ada kode lisensi yang sudah ditandatangani
// di browser penjual, satu untuk tiap HP, jadi server tidak pernah memerlukan kunci rahasianya dan jumlahnya pasti.
type Promo struct {
	Name  string    `json:"name"` // seperti yang ditulis penjual; huruf besar dan kecil dianggap sama
	Plan  int       `json:"plan"`
	Days  int       `json:"days"`            // 0 = selamanya
	IDs   []string  `json:"ids"`             // kode lisensinya, lihat State.Vouchers
	Until int       `json:"until,omitempty"` // hari terakhir bisa ditukarkan; 0 = tanpa batas
	At    time.Time `json:"at"`
	Void  bool      `json:"void,omitempty"`
	// HP yang sudah menukarkannya. Satu HP hanya sekali, walau kodenya dilepas atau masa berlakunya habis.
	Claims map[string]string `json:"claims,omitempty"`
}

const promoMax = 500

var (
	promoName = regexp.MustCompile(`^[A-Z0-9][A-Z0-9_-]{2,23}$`)

	errPromo     = errors.New("kode promonya tidak dikenali")
	errPromoOver = errors.New("kode promonya sudah berakhir")
	errPromoFull = errors.New("kode promonya sudah habis dipakai")
	errPromoUsed = errors.New("kode promo ini sudah pernah dipakai di HP ini")
)

func promoKey(text string) string { return strings.ToUpper(strings.Join(strings.Fields(text), "")) }

// free: belum pernah dipakai siapa pun. Kode yang dilepas dari HP lama tetap milik pemakai pertamanya.
func (v *Voucher) free() bool { return v != nil && v.Device == "" && v.Start == 0 && !v.Void }

// claim menukarkan kode promo di HP [device]. Diulang dari HP yang sama hasilnya tetap sama, supaya lisensinya kembali
// setelah aplikasi dipasang ulang.
func (st *Store) claim(text, device string) (string, License, error) {
	st.mu.Lock()
	defer st.mu.Unlock()
	p := st.s.Promos[promoKey(text)]
	if p == nil {
		return "", License{}, errPromo
	}
	today := dayOf(st.now())
	if id, ok := p.Claims[device]; ok {
		v := st.s.Vouchers[id]
		if v == nil || v.Void || v.Device != device {
			return "", License{}, errPromoUsed
		}
		l, err := st.bind(v.Code, device)
		if errors.Is(err, errEnded) {
			err = errPromoUsed
		}
		return v.Code, l, err
	}
	if p.Void || p.Until != 0 && today > p.Until {
		return "", License{}, errPromoOver
	}
	for _, id := range p.IDs {
		v := st.s.Vouchers[id]
		if !v.free() {
			continue
		}
		if p.Claims == nil {
			p.Claims = map[string]string{}
		}
		p.Claims[device] = id // disimpan bersama lisensinya
		l, err := st.bind(v.Code, device)
		if err != nil {
			delete(p.Claims, device)
		}
		return v.Code, l, err
	}
	return "", License{}, errPromoFull
}

// promo: aplikasi menukarkan kode promo. Jawabannya memuat kode lisensi yang lalu diperiksa aplikasi seperti biasa.
func (s *Server) promo(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Promo  string `json:"promo"`
		Device string `json:"device"`
	}
	if json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<10)).Decode(&in) != nil || in.Device == "" || findDevice(in.Device) != in.Device {
		fail(w, 400, "request", "permintaannya tidak lengkap")
		return
	}
	from := caller(r)
	if s.guessing(from, false) {
		fail(w, 429, "wait", "terlalu banyak kode yang salah")
		return
	}
	code, l, err := s.st.claim(in.Promo, in.Device)
	switch {
	case errors.Is(err, errPromo):
		s.guessing(from, true)
		fail(w, 404, "promo", err.Error())
	case errors.Is(err, errPromoOver):
		fail(w, 409, "promoOver", err.Error())
	case errors.Is(err, errPromoFull):
		fail(w, 409, "promoFull", err.Error())
	case errors.Is(err, errPromoUsed):
		fail(w, 409, "promoUsed", err.Error())
	default:
		if s.accepted(w, err) {
			reply(w, 200, map[string]any{"code": code, "start": l.Start, "days": l.Days})
		}
	}
}

const (
	guessMax  = 30 // longgar, karena banyak pelanggan seluler berbagi satu alamat
	guessSpan = 15 * time.Minute
)

// guessing: kode promo itu singkat, jadi tebakan yang salah dibatasi per alamat. [wrong] = catat satu tebakan salah.
func (s *Server) guessing(from string, wrong bool) bool {
	now := time.Now()
	s.mu.Lock()
	defer s.mu.Unlock()
	for k, list := range s.guesses {
		if now.Sub(list[len(list)-1]) >= guessSpan {
			delete(s.guesses, k)
		}
	}
	keep := []time.Time{}
	for _, t := range s.guesses[from] {
		if now.Sub(t) < guessSpan {
			keep = append(keep, t)
		}
	}
	if wrong && len(keep) < guessMax {
		keep = append(keep, now)
	}
	if len(keep) > 0 {
		s.guesses[from] = keep
	}
	return len(keep) >= guessMax
}

// caller: alamat pengirim. Header dari luar hanya dipercaya kalau servernya di belakang server web lain di mesin yang sama.
func caller(r *http.Request) string {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		host = r.RemoteAddr
	}
	if ip := net.ParseIP(host); ip != nil && ip.IsLoopback() {
		if list := strings.Split(r.Header.Get("X-Forwarded-For"), ","); strings.TrimSpace(list[len(list)-1]) != "" {
			return strings.TrimSpace(list[len(list)-1])
		}
	}
	return host
}

// promos: buat kode promo, tambah kuotanya, atau matikan.
func (s *Server) promos(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Name  string   `json:"name"`
		Codes []string `json:"codes"`
		Until int      `json:"until"`
		Do    string   `json:"do"` // create, add, void, restore, delete, show, hide
	}
	if json.NewDecoder(http.MaxBytesReader(w, r.Body, 256<<10)).Decode(&in) != nil {
		fail(w, 400, "request", "Isiannya tidak terbaca.")
		return
	}
	bad := func(m string) { fail(w, 400, "value", m) }
	st := s.st
	key := promoKey(in.Name)
	st.mu.Lock()
	defer st.mu.Unlock()
	p := st.s.Promos[key]
	if in.Do != "create" && p == nil {
		fail(w, 404, "promo", "Kode promonya tidak ditemukan.")
		return
	}
	read := make([]License, len(in.Codes))
	if in.Do == "create" || in.Do == "add" {
		have := 0
		if p != nil {
			have = len(p.IDs)
		}
		switch {
		case !promoName.MatchString(key):
			bad("Kode promonya 3 sampai 24 huruf atau angka, boleh memakai _ dan -.")
			return
		case in.Do == "create" && p != nil:
			bad("Kode promo ini sudah ada. Pakai nama lain.")
			return
		case len(in.Codes) == 0 || have+len(in.Codes) > promoMax:
			bad("Satu kode promo untuk 1 sampai 500 HP.")
			return
		case in.Until != 0 && in.Until < dayOf(st.now()):
			bad("Tanggal terakhirnya sudah lewat.")
			return
		}
		seen := map[string]bool{}
		for i, c := range in.Codes { // semuanya diperiksa dulu, supaya tidak tersimpan separuh
			l, err := readLicense(c, st.key)
			if err != nil || !l.Voucher || seen[l.ID] || st.s.Vouchers[l.ID] != nil || l.Plan != read[0].Plan && i > 0 || l.Days != read[0].Days && i > 0 {
				fail(w, 400, "code", "Kodenya tidak cocok dengan kunci publik di halaman ini.")
				return
			}
			if p != nil && (p.Plan != l.Plan || p.Days != l.Days) {
				bad("Lama PRO-nya harus sama dengan kode promo ini.")
				return
			}
			seen[l.ID], read[i] = true, l
		}
	}
	switch in.Do {
	case "create":
		p = &Promo{Name: strings.Join(strings.Fields(in.Name), ""), Plan: read[0].Plan, Days: read[0].Days, Until: in.Until, At: st.now()}
		st.s.Promos[key] = p
	case "add":
	case "void":
		p.Void = true
	case "restore":
		p.Void = false
	case "show": // tampil di website; hanya satu
		st.s.WebPromo = &key
	case "hide":
		none := ""
		st.s.WebPromo = &none
	case "delete":
		if len(p.Claims) > 0 {
			bad("Sudah ada HP yang memakainya. Matikan saja.")
			return
		}
		for _, id := range p.IDs {
			if st.s.Vouchers[id].free() {
				delete(st.s.Vouchers, id)
			}
		}
		delete(st.s.Promos, key)
	default:
		fail(w, 400, "request", "Isiannya tidak terbaca.")
		return
	}
	for i, l := range read {
		st.s.Vouchers[l.ID] = &Voucher{Code: in.Codes[i], Plan: l.Plan, Days: l.Days, At: st.now(), Promo: p.Name}
		p.IDs = append(p.IDs, l.ID)
	}
	if err := st.save(); err != nil {
		for _, l := range read {
			delete(st.s.Vouchers, l.ID)
		}
		p.IDs = p.IDs[:len(p.IDs)-len(read)]
		if in.Do == "create" {
			delete(st.s.Promos, key)
		}
		fail(w, 500, "server", "Server tidak bisa menyimpan data.")
		return
	}
	reply(w, 200, map[string]bool{"ok": true})
}

type promoRow struct {
	Name  string    `json:"name"`
	Plan  int       `json:"plan"`
	Days  int       `json:"days"`
	Max   int       `json:"max"`
	Used  int       `json:"used"`
	Until int       `json:"until"`
	At    time.Time `json:"at"`
	Void  bool      `json:"void"`
	Web   bool      `json:"web"` // tampil di website
}
