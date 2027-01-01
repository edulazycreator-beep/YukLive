package main

import (
	"crypto/ecdsa"
	"encoding/json"
	"errors"
	"math"
	"os"
	"path/filepath"
	"sync"
	"time"
)

type Quota struct {
	Credits int `json:"credits"`
	Minutes int `json:"minutes"`
}

// PlanSet adalah pembagian kuota yang berlaku mulai From. Yang lama tidak dihapus, supaya pembeli lama tetap
// mendapat kuota yang dijanjikan saat ia membeli.
type PlanSet struct {
	From  time.Time     `json:"from"`
	Plans map[int]Quota `json:"plans"`
}

type Pack struct {
	Credits int     `json:"credits"`
	Minutes int     `json:"minutes"`
	Rupiah  int     `json:"rupiah"`
	Usd     float64 `json:"usd"`
}

// Custom adalah harga isi ulang yang jumlahnya dipilih sendiri oleh pembeli. Rupiah 0 = pilihannya tidak tampil.
type Custom struct {
	CreditRupiah int     `json:"creditRupiah"` // per 100 kredit
	CreditUsd    float64 `json:"creditUsd"`
	HourRupiah   int     `json:"hourRupiah"` // per jam subtitle
	HourUsd      float64 `json:"hourUsd"`
}

// Price hanya mengubah harga yang tampil di aplikasi; kode lisensi tidak memuat harga.
type Price struct {
	Rupiah int     `json:"rupiah"`
	Usd    float64 `json:"usd"`
	Was    int     `json:"was,omitempty"` // harga coret dalam rupiah; 0 = tidak ada promo
}

type Usage struct {
	Plan    int     `json:"plan"`
	Start   int     `json:"start"`
	Days    int     `json:"days"`
	Period  int     `json:"period"`
	Credits int     `json:"credits"`
	Seconds float64 `json:"seconds"`
}

type Device struct {
	Name         string            `json:"name,omitempty"`
	Blocked      bool              `json:"blocked,omitempty"`
	ExtraCredits int               `json:"extraCredits"`
	ExtraSeconds float64           `json:"extraSeconds"`
	AllCredits   int               `json:"allCredits"`
	AllSeconds   float64           `json:"allSeconds"`
	Last         time.Time         `json:"last"`
	Codes        map[string]*Usage `json:"codes"`
}

type Config struct {
	PublicKey   string         `json:"publicKey"`
	AiBase      string         `json:"aiBase"`
	AiModel     string         `json:"aiModel"`
	AiKey       string         `json:"aiKey"`
	ElevenBase  string         `json:"elevenBase"`
	ElevenModel string         `json:"elevenModel"`
	ElevenKey   string         `json:"elevenKey"`
	PlayKey     string         `json:"playKey,omitempty"` // service account Google, untuk memeriksa pembelian Play
	Cost        map[string]int `json:"cost"`
	MaxChars    int            `json:"maxChars"`
	MaxOutput   int            `json:"maxOutput"`
	Packs       []Pack         `json:"packs"`
	Custom      *Custom        `json:"custom"`
	Prices      map[int]Price  `json:"prices"`
	Trial       *TrialSet      `json:"trial,omitempty"` // tidak ada = aturan bawaan
}

// Sale mencatat kode yang dibuat di halaman pengaturan. Kodenya hanya berlaku di HP itu; kunci rahasianya tidak pernah
// sampai ke server.
type Sale struct {
	Code   string    `json:"code"`
	Device string    `json:"device"`
	Plan   int       `json:"plan"`
	Start  int       `json:"start"`
	Days   int       `json:"days"`
	At     time.Time `json:"at"`
}

// Voucher adalah kode tanpa ID HP. Start dan Days diisi saat pertama kali ditukarkan, dan tidak berubah lagi walau
// kodenya dipindah ke HP lain.
type Voucher struct {
	Code   string    `json:"code"`
	Plan   int       `json:"plan"`
	Days   int       `json:"days"`
	At     time.Time `json:"at"`
	Name   string    `json:"name,omitempty"`
	Device string    `json:"device,omitempty"`
	Start  int       `json:"start,omitempty"`
	Prev   string    `json:"prev,omitempty"` // HP yang dilepas; jatahnya ikut pindah
	Void   bool      `json:"void,omitempty"`
	Promo  string    `json:"promo,omitempty"` // dibagikan lewat kode promo ini
}

// App adalah APK yang ditawarkan di website dan tombol Cek pembaruan.
type App struct {
	Code    int       `json:"code"`
	Name    string    `json:"name"`
	Size    int64     `json:"size"`
	Sha     string    `json:"sha"`
	Notes   string    `json:"notes"`
	NotesEn string    `json:"notesEn,omitempty"` // untuk website bahasa Inggris
	Release string    `json:"release,omitempty"` // sebutan di tombol website dan nama filenya; kosong = V3
	Label   string    `json:"label,omitempty"`   // tulisan versi di website; kosong = nama dan nomor build APK-nya
	At      time.Time `json:"at"`
}

type State struct {
	AdminHash string              `json:"adminHash"`
	Domain    string              `json:"domain"`
	Config    Config              `json:"config"`
	Plans     []PlanSet           `json:"plans"`
	Devices   map[string]*Device  `json:"devices"`
	Sales     []Sale              `json:"sales,omitempty"`
	Vouchers  map[string]*Voucher `json:"vouchers,omitempty"`
	Promos    map[string]*Promo   `json:"promos,omitempty"`
	Trials    map[string]*Trial   `json:"trials,omitempty"` // uji coba PRO per ID HP
	App       *App                `json:"app,omitempty"`
	Site      *Site               `json:"site,omitempty"`
	Downloads map[int]int         `json:"downloads,omitempty"` // unduhan APK per nomor versi
	WebPromo  *string             `json:"webPromo,omitempty"`  // kode promo di website; kosong = disembunyikan, tidak ada = belum dipilih
}

type Store struct {
	mu    sync.Mutex
	path  string
	s     State
	key   *ecdsa.PublicKey
	dirty bool
	now   func() time.Time
}

// Hari dihitung dengan jam Brunei dan Indonesia Tengah (UTC+8).
var zone = time.FixedZone("WITA", 8*3600)

func dayOf(t time.Time) int {
	_, off := t.In(zone).Zone()
	return int((t.Unix() + int64(off)) / 86400)
}

func defaults() State {
	return State{
		Config: Config{
			AiBase: "https://api.deepseek.com", AiModel: "deepseek-flash",
			ElevenBase: "https://api.elevenlabs.io", ElevenModel: "scribe_v2_realtime",
			Cost:     map[string]int{"titles": 1, "clips": 1, "chat": 1, "overlay": 1},
			MaxChars: 62_000, MaxOutput: 2_000,
			Packs:  []Pack{{Credits: 100, Rupiah: 20_000, Usd: 1.29}, {Minutes: 600, Rupiah: 60_000, Usd: 3.79}},
			Custom: &Custom{CreditRupiah: 20_000, CreditUsd: 1.29, HourRupiah: 6_000, HourUsd: 0.39},
			Prices: map[int]Price{planMonth: {Rupiah: 29_000, Usd: 1.99}, planYear: {Rupiah: 199_000, Usd: 12.99}, planLifetime: {Rupiah: 399_000, Usd: 24.99}},
		},
		Plans:   []PlanSet{{Plans: map[int]Quota{planMonth: {60, 120}, planYear: {60, 120}, planLifetime: {500, 600}}}},
		Devices: map[string]*Device{}, Vouchers: map[string]*Voucher{}, Promos: map[string]*Promo{}, Trials: map[string]*Trial{},
	}
}

func openStore(path string) (*Store, error) {
	st := &Store{path: path, s: defaults(), now: time.Now}
	raw, err := os.ReadFile(path)
	if errors.Is(err, os.ErrNotExist) {
		return st, nil
	} else if err != nil {
		return nil, err
	}
	// Pustaka JSON mengisi ulang elemen lama, jadi harga bawaan bisa menempel di pilihan milik penjual.
	packs := st.s.Config.Packs
	st.s.Config.Packs = nil
	if err := json.Unmarshal(raw, &st.s); err != nil {
		return nil, err
	}
	if st.s.Config.Packs == nil {
		st.s.Config.Packs = packs
	}
	if st.s.Devices == nil {
		st.s.Devices = map[string]*Device{}
	}
	if st.s.Vouchers == nil {
		st.s.Vouchers = map[string]*Voucher{}
	}
	if st.s.Promos == nil {
		st.s.Promos = map[string]*Promo{}
	}
	if st.s.Trials == nil {
		st.s.Trials = map[string]*Trial{}
	}
	// Data dari versi yang belum mengenal harga dolar AS: dihitung dari rupiahnya, supaya tidak tampil US$0.
	for id, p := range st.s.Config.Prices {
		if p.Usd <= 0 {
			p.Usd = usd(p.Rupiah)
			st.s.Config.Prices[id] = p
		}
	}
	for i := range st.s.Config.Packs {
		if p := &st.s.Config.Packs[i]; p.Usd <= 0 && p.Rupiah > 0 {
			p.Usd = usd(p.Rupiah)
		}
	}
	st.key, _ = parsePublicKey(st.s.Config.PublicKey)
	return st, nil
}

// usd: perkiraan awal saja; penjual bisa menggantinya di halaman pengaturan.
func usd(rupiah int) float64 { return math.Max(0.49, math.Ceil(float64(rupiah)/16_000)-0.01) }

// save menulis ke file sementara dulu, jadi data lama tidak rusak kalau listrik mati di tengah jalan.
func (st *Store) save() error {
	raw, err := json.MarshalIndent(&st.s, "", " ")
	if err != nil {
		return err
	}
	tmp, err := os.CreateTemp(filepath.Dir(st.path), ".data-*") // hanya bisa dibaca pemiliknya (0600)
	if err != nil {
		return err
	}
	defer os.Remove(tmp.Name())
	if _, err = tmp.Write(raw); err == nil {
		err = tmp.Sync()
	}
	if e := tmp.Close(); err == nil {
		err = e
	}
	if err == nil {
		err = os.Rename(tmp.Name(), st.path)
	}
	if err == nil {
		st.dirty = false
	}
	return err
}

func (st *Store) flush() error {
	st.mu.Lock()
	defer st.mu.Unlock()
	if !st.dirty {
		return nil
	}
	return st.save()
}

func (st *Store) config() Config {
	st.mu.Lock()
	defer st.mu.Unlock()
	return st.s.Config
}

// quota: kenaikan langsung berlaku untuk semua, penurunan hanya untuk kode yang dibuat setelahnya.
func (st *Store) quota(l License) Quota {
	if t := st.s.Trials[l.Device]; l.Plan == planTrial && t != nil {
		return Quota{Credits: t.Credits, Minutes: t.Minutes}
	}
	sets := st.s.Plans
	q := sets[len(sets)-1].Plans[l.Plan]
	for i, set := range sets {
		began := i == 0 || dayOf(set.From) <= l.Start
		replaced := i+1 < len(sets) && dayOf(sets[i+1].From) < l.Start
		if began && !replaced {
			p := set.Plans[l.Plan]
			q.Credits, q.Minutes = max(q.Credits, p.Credits), max(q.Minutes, p.Minutes)
		}
	}
	return q
}

// offer: kuota AI yang didapat pembeli baru, untuk ditampilkan di samping harganya.
func (st *Store) offer() map[int]Quota {
	st.mu.Lock()
	defer st.mu.Unlock()
	q := map[int]Quota{}
	for id, v := range st.s.Plans[len(st.s.Plans)-1].Plans {
		q[id] = v
	}
	return q
}

var (
	errEnded   = errors.New("masa berlaku lisensinya sudah habis")
	errBlocked = errors.New("lisensi ini diblokir penjual")
	errCredit  = errors.New("kredit AI habis")
	errMinutes = errors.New("kuota subtitle habis")
	errUsed    = errors.New("kode ini sudah dipakai di HP lain")
	errNew     = errors.New("kode ini belum ditukarkan")
	errForever = errors.New("HP ini sudah punya lisensi Selamanya")
)

// check memeriksa kode untuk HP [device]. ID-nya hanya diperlukan untuk kode tanpa ID HP.
func (st *Store) check(code, device string) (License, error) {
	st.mu.Lock()
	defer st.mu.Unlock()
	l, err := readLicense(code, st.key)
	if err != nil {
		return l, err
	}
	if l.Voucher {
		v := st.s.Vouchers[l.ID]
		if v == nil { // catatannya hilang, mis. VPS dipasang ulang: aplikasi menukarkannya lagi sendiri
			return l, errNew
		}
		if v.Device == "" || v.Device != device {
			return l, errUsed
		}
		if v.Void {
			return l, errBlocked
		}
		l.Device, l.Start, l.Days = v.Device, v.Start, v.Days
	}
	if l.ended(dayOf(st.now())) {
		return l, errEnded
	}
	if d := st.s.Devices[l.Device]; d != nil && d.Blocked {
		return l, errBlocked
	}
	return l, nil
}

// redeem mengunci kode ke HP pertama yang menukarkannya. Dipanggil lagi dari HP yang sama hasilnya tetap sama.
func (st *Store) redeem(code, device string) (License, error) {
	st.mu.Lock()
	defer st.mu.Unlock()
	return st.bind(code, device)
}

func (st *Store) bind(code, device string) (License, error) {
	l, err := readLicense(code, st.key)
	if err != nil || !l.Voucher {
		return l, errCode
	}
	if d := st.s.Devices[device]; d != nil && d.Blocked {
		return l, errBlocked
	}
	today := dayOf(st.now())
	v := st.s.Vouchers[l.ID]
	if v == nil { // tanda tangannya sah, tapi catatannya tidak ada, mis. dibuat saat server tidak terhubung
		v = &Voucher{Code: code, Plan: l.Plan, Days: l.Days, At: st.now()}
	}
	if v.Void {
		return l, errBlocked
	}
	if v.Device != "" && v.Device != device {
		return l, errUsed
	}
	if v.Device == "" {
		start, days := v.Start, v.Days
		if start == 0 {
			rest, forever := st.rest(device, today)
			if forever {
				return l, errForever
			}
			start = today
			if days > 0 {
				days = min(days+rest, 60_000) // sisa lisensi yang masih aktif tidak hangus
			}
		}
		next := *v
		next.Device, next.Start, next.Days, next.Prev = device, start, days, ""
		old := st.s.Vouchers[l.ID]
		st.s.Vouchers[l.ID] = &next
		bound := License{Plan: l.Plan, Device: device, Start: start, Days: days, ID: l.ID}
		if v.Prev != "" && v.Prev != device {
			st.move(l.ID, v.Prev, device)
		}
		d, _ := st.usage(bound)
		if d.Name == "" {
			d.Name = v.Name
		}
		if err := st.save(); err != nil {
			if old == nil {
				delete(st.s.Vouchers, l.ID)
			} else {
				st.s.Vouchers[l.ID] = old
			}
			return l, err
		}
		v = &next
	}
	l.Device, l.Start, l.Days = v.Device, v.Start, v.Days
	if l.ended(today) {
		return l, errEnded
	}
	return l, nil
}

// rest menghitung sisa hari dari lisensi HP ini yang masih aktif.
func (st *Store) rest(device string, today int) (days int, forever bool) {
	see := func(start, length int) {
		if length == 0 {
			forever = true
		}
		days = max(days, start+length-today)
	}
	for _, v := range st.s.Vouchers {
		if v.Device == device && !v.Void {
			see(v.Start, v.Days)
		}
	}
	for _, s := range st.s.Sales {
		if s.Device == device {
			see(s.Start, s.Days)
		}
	}
	return max(days, 0), forever
}

// move memindahkan jatah dan isi ulang ke HP baru milik pembeli yang sama.
func (st *Store) move(id, from, to string) {
	old := st.s.Devices[from]
	if old == nil {
		return
	}
	d := st.device(to)
	if u := old.Codes[id]; u != nil {
		d.Codes[id] = u
		delete(old.Codes, id)
	}
	d.ExtraCredits += old.ExtraCredits
	d.ExtraSeconds += old.ExtraSeconds
	old.ExtraCredits, old.ExtraSeconds = 0, 0
	if d.Name == "" {
		d.Name = old.Name
	}
	if len(old.Codes) == 0 {
		delete(st.s.Devices, from)
	}
}

func (st *Store) device(id string) *Device {
	d := st.s.Devices[id]
	if d == nil {
		d = &Device{}
		st.s.Devices[id] = d
	}
	if d.Codes == nil {
		d.Codes = map[string]*Usage{}
	}
	return d
}

func (st *Store) usage(l License) (*Device, *Usage) {
	var d *Device
	if t := st.s.Trials[l.Device]; l.Plan == planTrial && t != nil { // tidak ikut tampil di daftar pembeli
		if d = &t.Use; d.Codes == nil {
			d.Codes = map[string]*Usage{}
		}
	} else {
		d = st.device(l.Device)
	}
	u := d.Codes[l.ID]
	if u == nil {
		u = &Usage{Plan: l.Plan, Start: l.Start, Days: l.Days}
		d.Codes[l.ID] = u
	}
	if l.Store { // langganan diperpanjang tanpa berganti token
		u.Plan, u.Days = l.Plan, l.Days
	}
	if p := l.period(dayOf(st.now())); p != u.Period {
		u.Period, u.Credits, u.Seconds = p, 0, 0
	}
	return d, u
}

type Left struct {
	Credits      int     `json:"credits"`      // sisa, termasuk isi ulang
	CreditsTotal int     `json:"creditsTotal"` // jatah paket
	Seconds      float64 `json:"seconds"`
	SecondsTotal float64 `json:"secondsTotal"`
	Renews       int     `json:"renews"` // hari sejak 1970; 0 = tidak diisi ulang otomatis
}

func (st *Store) left(l License) Left {
	st.mu.Lock()
	defer st.mu.Unlock()
	q := st.quota(l)
	d, u := st.usage(l)
	r := Left{
		Credits: max(0, q.Credits-u.Credits) + d.ExtraCredits, CreditsTotal: q.Credits,
		Seconds: max(0, float64(q.Minutes*60)-u.Seconds) + d.ExtraSeconds, SecondsTotal: float64(q.Minutes * 60),
	}
	if l.Plan != planLifetime {
		if next := l.Start + (u.Period+1)*30; l.Days == 0 || next < l.Start+l.Days {
			r.Renews = next
		}
	}
	return r
}

// spend memotong jatah paket dulu, baru isi ulang. Hasilnya dipakai untuk mengembalikan kalau permintaannya gagal.
func (st *Store) spend(l License, n int) (refund func(), err error) {
	st.mu.Lock()
	defer st.mu.Unlock()
	q := st.quota(l)
	d, u := st.usage(l)
	plan := min(n, max(0, q.Credits-u.Credits))
	extra := n - plan
	if extra > d.ExtraCredits {
		return nil, errCredit
	}
	u.Credits += plan
	d.ExtraCredits -= extra
	d.AllCredits += n
	d.Last = st.now()
	period := u.Period
	if err := st.save(); err != nil {
		u.Credits -= plan
		d.ExtraCredits += extra
		d.AllCredits -= n
		return nil, err
	}
	return func() {
		st.mu.Lock()
		defer st.mu.Unlock()
		if u.Period == period {
			u.Credits -= plan
		}
		d.ExtraCredits += extra
		d.AllCredits -= n
		st.dirty = true
	}, nil
}

// listen memotong waktu subtitle; false = habis. Disimpan berkala oleh server, bukan tiap potongan suara.
func (st *Store) listen(l License, sec float64) bool {
	st.mu.Lock()
	defer st.mu.Unlock()
	q := st.quota(l)
	d, u := st.usage(l)
	plan := min(sec, max(0, float64(q.Minutes*60)-u.Seconds))
	extra := sec - plan
	if d.Blocked || extra > d.ExtraSeconds {
		return false
	}
	u.Seconds += plan
	d.ExtraSeconds -= extra
	d.AllSeconds += sec
	d.Last = st.now()
	st.dirty = true
	return true
}

func (st *Store) setPlans(p map[int]Quota) {
	last := &st.s.Plans[len(st.s.Plans)-1]
	same := true
	for _, id := range []int{planMonth, planYear, planLifetime} {
		same = same && last.Plans[id] == p[id]
	}
	if same {
		return
	}
	// Selama belum ada yang memakai, tidak ada janji yang perlu dijaga.
	if len(st.s.Devices) == 0 {
		st.s.Plans = []PlanSet{{Plans: p}}
		return
	}
	// Salah ketik yang langsung dibetulkan bukan janji ke pembeli.
	if st.now().Sub(last.From) < time.Hour {
		last.Plans = p
		return
	}
	st.s.Plans = append(st.s.Plans, PlanSet{From: st.now(), Plans: p})
}
