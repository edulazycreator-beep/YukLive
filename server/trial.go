package main

import (
	"encoding/json"
	"errors"
	"net/http"
)

// planTrial hanya ada di server: uji coba tidak memakai kode lisensi yang ditandatangani.
const planTrial = 5

// trialCode dikirim aplikasi sebagai pengganti kode lisensi selama uji coba; yang menentukan adalah ID HP-nya.
const trialCode = "TRY1"

// TrialSet adalah aturan uji coba PRO. Kredit dan subtitle memakai biaya penjual, jadi jatahnya kecil dan jumlah HP
// baru per hari dibatasi.
type TrialSet struct {
	On      bool `json:"on"`
	Days    int  `json:"days"`
	Credits int  `json:"credits"`
	Minutes int  `json:"minutes"`
	PerDay  int  `json:"perDay"`
}

// Trial: satu HP hanya sekali, jadi catatannya tidak dihapus setelah habis. Jatahnya tetap seperti saat dimulai.
type Trial struct {
	Start   int    `json:"start"`
	Days    int    `json:"days"`
	Credits int    `json:"credits"`
	Minutes int    `json:"minutes"`
	Use     Device `json:"use"`
}

var (
	errTrialOff  = errors.New("uji coba sedang tidak dibuka")
	errTrialUsed = errors.New("HP ini sudah pernah memakai PRO")
	errTrialFull = errors.New("uji coba untuk hari ini sudah habis")
)

func (c Config) trial() TrialSet {
	if c.Trial != nil {
		return *c.Trial
	}
	return TrialSet{On: true, Days: 7, Credits: 10, Minutes: 10, PerDay: 200}
}

func (t *Trial) license(device string) License {
	return License{Plan: planTrial, Device: device, Start: t.Start, Days: t.Days, ID: "trial"}
}

// hadPro: HP ini pernah memakai lisensi atau kode promo. Dipanggil dengan kunci terpasang.
func (st *Store) hadPro(device string) bool {
	for _, v := range st.s.Vouchers {
		if v.Device == device || v.Prev == device {
			return true
		}
	}
	for _, s := range st.s.Sales {
		if s.Device == device {
			return true
		}
	}
	for _, p := range st.s.Promos {
		if _, ok := p.Claims[device]; ok {
			return true
		}
	}
	return st.s.Devices[device] != nil
}

// tried memeriksa uji coba yang sudah dimulai di HP itu.
func (st *Store) tried(device string) (License, error) {
	st.mu.Lock()
	defer st.mu.Unlock()
	return st.triedNow(device)
}

func (st *Store) triedNow(device string) (License, error) {
	t := st.s.Trials[device]
	if t == nil {
		return License{}, errCode
	}
	if d := st.s.Devices[device]; d != nil && d.Blocked {
		return License{}, errBlocked
	}
	l := t.license(device)
	if l.ended(dayOf(st.now())) {
		return l, errEnded
	}
	return l, nil
}

// try memulai uji coba. Diulang dari HP yang sama hasilnya sama, supaya kembali setelah aplikasi dipasang ulang.
func (st *Store) try(device string) (License, error) {
	st.mu.Lock()
	defer st.mu.Unlock()
	if st.s.Trials[device] != nil {
		l, err := st.triedNow(device)
		if errors.Is(err, errEnded) {
			err = errTrialUsed
		}
		return l, err
	}
	c := st.s.Config.trial()
	today := dayOf(st.now())
	switch {
	case !c.On:
		return License{}, errTrialOff
	case st.hadPro(device):
		return License{}, errTrialUsed
	}
	n := 0
	for _, t := range st.s.Trials {
		if t.Start == today {
			n++
		}
	}
	if n >= c.PerDay {
		return License{}, errTrialFull
	}
	t := &Trial{Start: today, Days: c.Days, Credits: c.Credits, Minutes: c.Minutes}
	st.s.Trials[device] = t
	if err := st.save(); err != nil {
		delete(st.s.Trials, device)
		return License{}, err
	}
	return t.license(device), nil
}

// trials: jumlah HP yang pernah mencoba, dan yang masih berjalan. Dipanggil dengan kunci terpasang.
func (st *Store) trials() (all, active int) {
	today := dayOf(st.now())
	for _, t := range st.s.Trials {
		if t.Start+t.Days > today {
			active++
		}
	}
	return len(st.s.Trials), active
}

// trial: aplikasi memulai uji coba, atau dengan check hanya menanyakan uji coba yang sudah berjalan.
func (s *Server) trial(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Device string `json:"device"`
		Check  bool   `json:"check"`
	}
	if json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<10)).Decode(&in) != nil || in.Device == "" || findDevice(in.Device) != in.Device {
		fail(w, 400, "request", "permintaannya tidak lengkap")
		return
	}
	do := s.st.tried
	from := "coba " + caller(r)
	if !in.Check {
		if s.guessing(from, false) {
			fail(w, 429, "wait", "terlalu banyak permintaan dari alamat ini")
			return
		}
		s.guessing(from, true)
		do = s.st.try
	}
	l, err := do(in.Device)
	switch {
	case errors.Is(err, errTrialOff):
		fail(w, 409, "trialOff", err.Error())
	case errors.Is(err, errTrialUsed):
		fail(w, 409, "trialUsed", err.Error())
	case errors.Is(err, errTrialFull):
		fail(w, 409, "trialFull", err.Error())
	default:
		if s.accepted(w, err) {
			reply(w, 200, map[string]int{"start": l.Start, "days": l.Days})
		}
	}
}
