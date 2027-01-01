package main

import (
	"context"
	"crypto/rand"
	"crypto/sha256"
	_ "embed"
	"encoding/hex"
	"encoding/json"
	"net/http"
	"net/url"
	"slices"
	"sort"
	"strings"
	"time"

	"golang.org/x/crypto/bcrypt"
)

//go:embed admin.html
var adminPage []byte

const cookie = "opl_admin"

func secret(v string) string { h := sha256.Sum256([]byte(v)); return hex.EncodeToString(h[:]) }

func (s *Server) login(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Password string `json:"password"`
	}
	if json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<10)).Decode(&in) != nil {
		fail(w, 400, "request", "permintaannya tidak lengkap")
		return
	}
	now := time.Now()
	s.mu.Lock()
	keep := s.fails[:0]
	for _, t := range s.fails {
		if now.Sub(t) < 15*time.Minute {
			keep = append(keep, t)
		}
	}
	s.fails = keep
	many := len(keep) >= 8
	if !many {
		s.fails = append(s.fails, now) // dihapus lagi kalau berhasil; mencegah tebakan serentak
	}
	s.mu.Unlock()
	if many {
		fail(w, 429, "wait", "Terlalu banyak percobaan. Tunggu 15 menit.")
		return
	}
	s.st.mu.Lock()
	hash := s.st.s.AdminHash
	s.st.mu.Unlock()
	if hash == "" || bcrypt.CompareHashAndPassword([]byte(hash), []byte(in.Password)) != nil {
		fail(w, 401, "password", "Kata sandinya salah.")
		return
	}
	raw := make([]byte, 32)
	rand.Read(raw)
	token := hex.EncodeToString(raw)
	s.mu.Lock()
	s.fails = nil
	for k, t := range s.sessions {
		if now.After(t) {
			delete(s.sessions, k)
		}
	}
	s.sessions[secret(token)] = now.Add(12 * time.Hour)
	s.mu.Unlock()
	http.SetCookie(w, &http.Cookie{Name: cookie, Value: token, Path: "/admin", HttpOnly: true, Secure: s.secure, SameSite: http.SameSiteStrictMode, MaxAge: 12 * 3600})
	reply(w, 200, map[string]bool{"ok": true})
}

// admin: hanya untuk yang sudah masuk. Header khusus mencegah halaman lain mengirim perintah atas nama penjual.
func (s *Server) admin(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		c, err := r.Cookie(cookie)
		s.mu.Lock()
		in := err == nil && time.Now().Before(s.sessions[secret(c.Value)])
		s.mu.Unlock()
		if !in || r.Header.Get("X-OPL-Admin") != "1" {
			fail(w, 401, "login", "Masuk dulu.")
			return
		}
		next(w, r)
	}
}

func (s *Server) logout(w http.ResponseWriter, r *http.Request) {
	if c, err := r.Cookie(cookie); err == nil {
		s.mu.Lock()
		delete(s.sessions, secret(c.Value))
		s.mu.Unlock()
	}
	http.SetCookie(w, &http.Cookie{Name: cookie, Path: "/admin", MaxAge: -1, HttpOnly: true, Secure: s.secure, SameSite: http.SameSiteStrictMode})
	reply(w, 200, map[string]bool{"ok": true})
}

type buyer struct {
	ID      string  `json:"id"`
	Name    string  `json:"name"`
	Blocked bool    `json:"blocked"`
	Plan    int     `json:"plan"`
	Until   int     `json:"until"` // hari terakhir berlaku; 0 = selamanya
	Used    int     `json:"used"`
	Total   int     `json:"total"`
	UsedSec float64 `json:"usedSec"`
	AllSec  float64 `json:"totalSec"`
	Extra   int     `json:"extra"`
	ExtSec  float64 `json:"extraSec"`
	EverC   int     `json:"everCredits"`
	EverS   float64 `json:"everSec"`
	Last    int64   `json:"last"`
}

func (s *Server) state(w http.ResponseWriter, _ *http.Request) {
	s.st.mu.Lock()
	c := s.st.s.Config
	last := s.st.s.Plans[len(s.st.s.Plans)-1].Plans
	today := dayOf(s.st.now())
	list := make([]buyer, 0, len(s.st.s.Devices))
	sales := append([]Sale{}, s.st.s.Sales...)
	type voucher struct {
		ID string `json:"id"`
		Voucher
	}
	vouchers := make([]voucher, 0, len(s.st.s.Vouchers))
	for id, v := range s.st.s.Vouchers {
		if v.Promo != "" && v.free() {
			continue // cadangan kode promo, belum dipakai siapa pun
		}
		vouchers = append(vouchers, voucher{id, *v})
	}
	promos := make([]promoRow, 0, len(s.st.s.Promos))
	for _, p := range s.st.s.Promos {
		x := promoRow{Name: p.Name, Max: len(p.IDs), Until: p.Until, At: p.At, Void: p.Void, Web: s.st.s.WebPromo != nil && *s.st.s.WebPromo == promoKey(p.Name), Plan: p.Plan, Days: p.Days}
		for _, id := range p.IDs {
			if !s.st.s.Vouchers[id].free() {
				x.Used++
			}
		}
		promos = append(promos, x)
	}
	sort.Slice(promos, func(i, j int) bool { return promos[i].At.After(promos[j].At) })
	app := s.st.s.App
	site := s.st.s.Site
	downloads, now, pro := s.st.downloads(), 0, s.st.everPro()
	tried, trying := s.st.trials()
	trial := c.trial()
	if app != nil {
		now = s.st.s.Downloads[app.Code]
	}
	for id, d := range s.st.s.Devices {
		b := buyer{ID: id, Name: d.Name, Blocked: d.Blocked, Extra: d.ExtraCredits, ExtSec: d.ExtraSeconds, EverC: d.AllCredits, EverS: d.AllSeconds}
		if !d.Last.IsZero() {
			b.Last = d.Last.Unix()
		}
		var u *Usage // lisensi yang paling baru dibuat
		for _, x := range d.Codes {
			if u == nil || x.Start > u.Start {
				u = x
			}
		}
		if u != nil {
			l := License{Plan: u.Plan, Start: u.Start, Days: u.Days}
			q := s.st.quota(l)
			b.Plan, b.Total, b.AllSec = u.Plan, q.Credits, float64(q.Minutes*60)
			if u.Days > 0 {
				b.Until = u.Start + u.Days - 1
			}
			if u.Period == l.period(today) {
				b.Used, b.UsedSec = u.Credits, u.Seconds
			}
		}
		list = append(list, b)
	}
	s.st.mu.Unlock()
	sort.Slice(list, func(i, j int) bool {
		return list[i].Last > list[j].Last || (list[i].Last == list[j].Last && list[i].ID < list[j].ID)
	})
	sort.Slice(vouchers, func(i, j int) bool {
		a, b := vouchers[i], vouchers[j]
		return a.At.After(b.At) || (a.At.Equal(b.At) && a.ID < b.ID)
	})
	hasAi, hasEleven := c.AiKey != "", c.ElevenKey != ""
	playMail := ""
	if a, _, err := parsePlayKey(c.PlayKey); err == nil {
		playMail = a.Email
	}
	c.AiKey, c.ElevenKey, c.PlayKey = "", "", "" // API key tidak pernah dikirim kembali
	s.mu.Lock()
	problems := map[string]string{}
	for k, v := range s.lastErr {
		problems[k] = v
	}
	live := len(s.talking)
	s.mu.Unlock()
	reply(w, 200, map[string]any{"config": c, "plans": last, "hasAiKey": hasAi, "hasElevenKey": hasEleven, "playMail": playMail, "buyers": list, "problems": problems, "live": live, "today": today, "sales": sales, "vouchers": vouchers, "promos": promos, "app": app, "site": site, "downloads": downloads, "downloadsNow": now, "pro": pro, "trial": trial, "tried": tried, "trying": trying})
}

func goodURL(v string, secure bool) bool {
	u, err := url.Parse(v)
	return err == nil && u.Host != "" && u.User == nil && (u.Scheme == "https" || !secure && u.Scheme == "http")
}

func (s *Server) change(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Plans       map[int]Quota  `json:"plans"`
		Cost        map[string]int `json:"cost"`
		Packs       *[]Pack        `json:"packs"`
		Prices      map[int]Price  `json:"prices"`
		Custom      *Custom        `json:"custom"`
		Trial       *TrialSet      `json:"trial"`
		PublicKey   *string        `json:"publicKey"`
		AiBase      *string        `json:"aiBase"`
		AiModel     *string        `json:"aiModel"`
		AiKey       *string        `json:"aiKey"`
		ElevenModel *string        `json:"elevenModel"`
		ElevenKey   *string        `json:"elevenKey"`
		PlayKey     *string        `json:"playKey"`
	}
	if json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10)).Decode(&in) != nil {
		fail(w, 400, "request", "Isiannya tidak terbaca.")
		return
	}
	bad := func(m string) { fail(w, 400, "value", m) }
	for _, id := range []int{planMonth, planYear, planLifetime} {
		if q, ok := in.Plans[id]; in.Plans != nil && (!ok || q.Credits < 0 || q.Credits > 100_000 || q.Minutes < 0 || q.Minutes > 100_000) {
			bad("Kuota paket harus angka 0 sampai 100.000.")
			return
		}
	}
	for _, k := range []string{"titles", "clips", "chat", "overlay"} {
		if n, ok := in.Cost[k]; in.Cost != nil && (!ok || n < 0 || n > 1000) {
			bad("Kredit per fitur harus angka 0 sampai 1.000.")
			return
		}
	}
	for _, id := range []int{planMonth, planYear, planLifetime} {
		// Batasnya sama dengan di aplikasi, yang mengabaikan harga di luar ini.
		if p, ok := in.Prices[id]; in.Prices != nil && (!ok || p.Rupiah < 1_000 || p.Rupiah > 10_000_000 || p.Usd < 0.1 || p.Usd > 10_000) {
			bad("Harga harus Rp1.000 sampai Rp10.000.000 dan US$0,10 sampai US$10.000.")
			return
		} else if ok && p.Was != 0 && (p.Was <= p.Rupiah || p.Was > 100_000_000) {
			bad("Harga coret harus lebih tinggi dari harga jualnya.")
			return
		}
	}
	if in.Packs != nil {
		for _, p := range *in.Packs {
			if len(*in.Packs) > 8 || p.Credits < 0 || p.Minutes < 0 || p.Rupiah < 0 || p.Usd < 0 || p.Usd > 100_000 || p.Credits+p.Minutes == 0 || p.Credits > 1_000_000 || p.Minutes > 1_000_000 {
				bad("Isi ulang harus berisi kredit atau jam subtitle.")
				return
			}
		}
	}
	if c := in.Custom; c != nil && (c.CreditRupiah < 0 || c.CreditRupiah > 10_000_000 || c.HourRupiah < 0 || c.HourRupiah > 10_000_000 ||
		c.CreditUsd < 0 || c.CreditUsd > 10_000 || c.HourUsd < 0 || c.HourUsd > 10_000) {
		bad("Harga jumlah bebas harus Rp0 sampai Rp10.000.000 dan US$0 sampai US$10.000.")
		return
	}
	if t := in.Trial; t != nil && (t.Days < 1 || t.Days > 30 || t.Credits < 0 || t.Credits > 1_000 || t.Minutes < 0 || t.Minutes > 600 || t.PerDay < 1 || t.PerDay > 10_000) {
		bad("Uji coba: 1 sampai 30 hari, kredit sampai 1.000, subtitle sampai 600 menit, dan 1 sampai 10.000 HP per hari.")
		return
	}
	if in.AiBase != nil && !goodURL(strings.TrimSpace(*in.AiBase), s.secure) {
		bad("Alamat provider harus diawali https://")
		return
	}
	if in.PlayKey != nil {
		if _, _, err := parsePlayKey(*in.PlayKey); err != nil {
			bad("File kunci Google Play tidak bisa dipakai: " + err.Error() + ".")
			return
		}
	}
	s.st.mu.Lock()
	defer s.st.mu.Unlock()
	next := s.st.s.Config
	key := s.st.key
	if in.PublicKey != nil {
		k, err := parsePublicKey(*in.PublicKey)
		if err != nil {
			bad("Kunci publiknya tidak benar: " + err.Error() + ".")
			return
		}
		key, next.PublicKey = k, strings.TrimSpace(*in.PublicKey)
	}
	set := func(to *string, v *string) {
		if v != nil && strings.TrimSpace(*v) != "" {
			*to = strings.TrimSpace(*v)
		}
	}
	// Key milik provider lama jangan terkirim ke alamat yang baru.
	if in.AiBase != nil && strings.TrimSpace(*in.AiBase) != next.AiBase && (in.AiKey == nil || strings.TrimSpace(*in.AiKey) == "") {
		next.AiKey = ""
	}
	set(&next.AiBase, in.AiBase)
	set(&next.AiModel, in.AiModel)
	set(&next.AiKey, in.AiKey)
	set(&next.ElevenModel, in.ElevenModel)
	set(&next.ElevenKey, in.ElevenKey)
	set(&next.PlayKey, in.PlayKey)
	if in.Cost != nil {
		next.Cost = in.Cost
	}
	if in.Prices != nil {
		next.Prices = in.Prices
	}
	if in.Packs != nil {
		next.Packs = *in.Packs
	}
	if in.Custom != nil {
		next.Custom = in.Custom
	}
	if in.Trial != nil {
		next.Trial = in.Trial
	}
	s.st.s.Config, s.st.key = next, key
	if in.Plans != nil {
		s.st.setPlans(in.Plans)
	}
	if err := s.st.save(); err != nil {
		fail(w, 500, "server", "Server tidak bisa menyimpan data.")
		return
	}
	reply(w, 200, map[string]bool{"ok": true})
}

func (s *Server) buyer(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Device  string  `json:"device"` // ID HP atau seluruh pesan pembeli
		Credits int     `json:"credits"`
		Minutes int     `json:"minutes"`
		Name    *string `json:"name"`
		Blocked *bool   `json:"blocked"`
		Forget  bool    `json:"forget"` // atas permintaan pembeli, sesuai kebijakan privasi
	}
	if json.NewDecoder(http.MaxBytesReader(w, r.Body, 16<<10)).Decode(&in) != nil {
		fail(w, 400, "request", "Isiannya tidak terbaca.")
		return
	}
	id := findDevice(in.Device)
	if id == "" {
		fail(w, 400, "device", "ID HP tidak ditemukan. Bentuknya OPL-XXXX-XXXX-XXXX.")
		return
	}
	if in.Credits < -1_000_000 || in.Credits > 1_000_000 || in.Minutes < -1_000_000 || in.Minutes > 1_000_000 {
		fail(w, 400, "value", "Angkanya terlalu besar.")
		return
	}
	s.st.mu.Lock()
	if in.Forget {
		delete(s.st.s.Devices, id)
		s.st.s.Sales = slices.DeleteFunc(s.st.s.Sales, func(x Sale) bool { return x.Device == id })
		for _, v := range s.st.s.Vouchers { // kodenya dimatikan, bukan dilupakan, supaya tidak bisa ditukarkan lagi
			if v.Device == id || v.Prev == id {
				v.Device, v.Prev, v.Name, v.Void = "", "", "", true
			}
		}
		for _, p := range s.st.s.Promos {
			delete(p.Claims, id)
		}
		err := s.st.save()
		s.st.mu.Unlock()
		if err != nil {
			fail(w, 500, "server", "Server tidak bisa menyimpan data.")
			return
		}
		reply(w, 200, map[string]any{"id": id, "extra": 0, "extraSec": 0})
		return
	}
	d := s.st.device(id)
	d.ExtraCredits = max(0, d.ExtraCredits+in.Credits)
	d.ExtraSeconds = max(0, d.ExtraSeconds+float64(in.Minutes*60))
	if in.Name != nil {
		n := []rune(strings.TrimSpace(*in.Name))
		d.Name = string(n[:min(len(n), 60)])
	}
	if in.Blocked != nil {
		d.Blocked = *in.Blocked
	}
	res := map[string]any{"id": id, "extra": d.ExtraCredits, "extraSec": d.ExtraSeconds}
	err := s.st.save()
	s.st.mu.Unlock()
	if err != nil {
		fail(w, 500, "server", "Server tidak bisa menyimpan data.")
		return
	}
	reply(w, 200, res)
}

// sale mencatat kode yang baru dibuat di browser penjual. Isinya dibaca dari kodenya sendiri, jadi kode yang salah
// ketahuan sebelum dikirim ke pembeli.
func (s *Server) sale(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Code string `json:"code"`
		Name string `json:"name"`
	}
	if json.NewDecoder(http.MaxBytesReader(w, r.Body, 16<<10)).Decode(&in) != nil {
		fail(w, 400, "request", "Isiannya tidak terbaca.")
		return
	}
	s.st.mu.Lock()
	defer s.st.mu.Unlock()
	l, err := readLicense(in.Code, s.st.key)
	if err != nil {
		fail(w, 400, "code", "Kodenya tidak cocok dengan kunci publik di halaman ini.")
		return
	}
	if l.Voucher {
		fail(w, 400, "code", "Kode ini tidak memuat ID HP.")
		return
	}
	d := s.st.device(l.Device)
	if n := []rune(strings.TrimSpace(in.Name)); len(n) > 0 {
		d.Name = string(n[:min(len(n), 60)])
	}
	s.st.s.Sales = append(s.st.s.Sales, Sale{Code: in.Code, Device: l.Device, Plan: l.Plan, Start: l.Start, Days: l.Days, At: s.st.now()})
	if err := s.st.save(); err != nil {
		fail(w, 500, "server", "Server tidak bisa menyimpan data.")
		return
	}
	reply(w, 200, map[string]bool{"ok": true})
}

// voucher mencatat kode tanpa ID HP yang baru dibuat, atau mengubah satu kode: lepas dari HP-nya, matikan, atau pakai lagi.
func (s *Server) voucher(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Codes []string `json:"codes"`
		Name  string   `json:"name"`
		ID    string   `json:"id"`
		Do    string   `json:"do"` // release, void, restore
	}
	if json.NewDecoder(http.MaxBytesReader(w, r.Body, 128<<10)).Decode(&in) != nil || len(in.Codes) > 200 || (len(in.Codes) == 0) == (in.ID == "") {
		fail(w, 400, "request", "Isiannya tidak terbaca.")
		return
	}
	name := []rune(strings.TrimSpace(in.Name))
	s.st.mu.Lock()
	defer s.st.mu.Unlock()
	if in.ID != "" {
		v := s.st.s.Vouchers[in.ID]
		switch {
		case v == nil:
			fail(w, 404, "code", "Kodenya tidak ditemukan.")
			return
		case in.Do == "release" && v.Device != "":
			v.Prev, v.Device = v.Device, ""
		case in.Do == "void":
			v.Void = true
		case in.Do == "restore":
			v.Void = false
		default:
			fail(w, 400, "request", "Kode ini belum dipakai di HP mana pun.")
			return
		}
	}
	read := make([]License, len(in.Codes))
	for i, c := range in.Codes { // semuanya diperiksa dulu, supaya tidak tersimpan separuh
		l, err := readLicense(c, s.st.key)
		if err != nil || !l.Voucher || s.st.s.Vouchers[l.ID] != nil {
			fail(w, 400, "code", "Kodenya tidak cocok dengan kunci publik di halaman ini.")
			return
		}
		read[i] = l
	}
	for i, l := range read {
		s.st.s.Vouchers[l.ID] = &Voucher{Code: in.Codes[i], Plan: l.Plan, Days: l.Days, At: s.st.now(), Name: string(name[:min(len(name), 60)])}
	}
	if err := s.st.save(); err != nil {
		for _, l := range read {
			delete(s.st.s.Vouchers, l.ID)
		}
		fail(w, 500, "server", "Server tidak bisa menyimpan data.")
		return
	}
	reply(w, 200, map[string]bool{"ok": true})
}

func (s *Server) test(w http.ResponseWriter, r *http.Request) {
	c := s.st.config()
	what := r.URL.Query().Get("what")
	var err error
	switch {
	case what == "ai" && c.AiKey != "":
		_, _, err = s.complete(r.Context(), c, []message{{"system", "Reply with the single word OK."}, {"user", "Test"}})
	case what == "subtitle" && c.ElevenKey != "":
		err = s.testEleven(r.Context(), c)
	case what == "play" && c.PlayKey != "":
		err = s.testPlay(r.Context())
	default:
		fail(w, 400, "key", "Isi dan simpan kuncinya dulu.")
		return
	}
	if err != nil {
		s.problem(what, err.Error())
		fail(w, 502, "provider", err.Error())
		return
	}
	s.problem(what, "")
	reply(w, 200, map[string]bool{"ok": true})
}

func (s *Server) testEleven(ctx context.Context, c Config) error {
	ctx, stop := context.WithTimeout(ctx, 12*time.Second)
	defer stop()
	up, err := s.dialEleven(ctx, c, "id")
	if err != nil {
		return err
	}
	defer up.CloseNow()
	_, raw, err := up.Read(ctx)
	if err != nil {
		return errText("ElevenLabs tidak menjawab")
	}
	if kind, _ := kindOf(raw); kind != "session_started" {
		return errText("ElevenLabs menolak: " + kind)
	}
	return nil
}

type errText string

func (e errText) Error() string { return string(e) }
