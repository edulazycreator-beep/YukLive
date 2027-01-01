package main

import (
	"fmt"
	"testing"
	"time"
)

func (g *rig) try(dev string, check bool) (int, string, map[string]any) {
	n, o, _ := g.do("POST", "/v1/trial", "", map[string]any{"device": dev, "check": check})
	kind := ""
	if e, ok := o["error"].(map[string]any); ok {
		kind = e["code"].(string)
	}
	return n, kind, o
}

func TestUjiCoba(t *testing.T) {
	g := newRig(t)
	jar := g.login()
	today := dayOf(g.now)
	if _, o, _ := g.do("GET", "/v1/prices", "", nil); o["trial"].(float64) != 7 {
		t.Fatal("lama uji coba tidak disebut", o)
	}
	quota := func(dev string) (int, map[string]any) {
		n, o, _ := g.do("GET", "/v1/quota", trialCode, nil, "X-OPL-Device", dev)
		return n, o
	}
	if n, _ := quota(phone); n != 401 {
		t.Fatal("PRO terbuka tanpa memulai uji coba", n)
	}
	if n, k, _ := g.try(phone, true); n != 401 || k != "license" {
		t.Fatal("check memulai uji coba", n, k)
	}
	n, _, o := g.try(phone, false)
	if n != 200 || int(o["start"].(float64)) != today || o["days"].(float64) != 7 {
		t.Fatal(n, o)
	}
	if n, o := quota(phone); n != 200 || o["left"].(map[string]any)["credits"].(float64) != 10 {
		t.Fatal(n, o)
	}
	// Dipasang ulang tiga hari kemudian: sisanya kembali, bukan mulai lagi.
	g.now = g.now.Add(72 * time.Hour)
	if n, _, o := g.try(phone, false); n != 200 || int(o["start"].(float64)) != today {
		t.Fatal(n, o)
	}
	if _, o := g.admin(jar, "state", nil); o["tried"].(float64) != 1 || o["trying"].(float64) != 1 || len(o["buyers"].([]any)) != 0 {
		t.Fatal("daftar pembeli ikut berisi uji coba")
	}
	g.now = g.now.Add(6 * 24 * time.Hour)
	if n, k, _ := g.try(phone, false); n != 409 || k != "trialUsed" {
		t.Fatal("uji coba kedua diterima", n, k)
	}
	if n, _ := quota(phone); n != 401 {
		t.Fatal("uji coba yang habis masih membuka AI", n)
	}
	// Setelah uji coba, lisensi yang dibeli tetap bisa ditukarkan.
	if n, k, _ := g.redeem(makeAny(2, planMonth, dayOf(g.now), 30, "OPL-0000-0000-0009"), phone, false); n != 200 {
		t.Fatal(n, k)
	}
	// Yang sudah pernah memakai lisensi tidak bisa mencoba.
	if n, _, _ := g.redeem(makeAny(2, planMonth, dayOf(g.now), 30, "OPL-0000-0000-0008"), second, false); n != 200 {
		t.Fatal(n)
	}
	if n, k, _ := g.try(second, false); n != 409 || k != "trialUsed" {
		t.Fatal("pembeli bisa mencoba", n, k)
	}
	if n, k, _ := g.try("OPL-123", false); n != 400 || k != "request" {
		t.Fatal(n, k)
	}
}

func TestUjiCobaDiatur(t *testing.T) {
	g := newRig(t)
	jar := g.login()
	set := func(on bool, days, perDay int) int {
		n, _ := g.admin(jar, "config", map[string]any{"trial": TrialSet{on, days, 5, 0, perDay}})
		return n
	}
	if set(true, 0, 10) != 400 || set(true, 3, 0) != 400 || set(true, 3, 2) != 200 {
		t.Fatal("batas aturannya salah")
	}
	dev := func(i int) string { return fmt.Sprintf("OPL-0000-0000-000%d", i) }
	for i, want := range []int{200, 200, 409} {
		if n, k, o := g.try(dev(i+1), false); n != want || n == 200 && o["days"].(float64) != 3 || n == 409 && k != "trialFull" {
			t.Fatal(i, n, k, o)
		}
	}
	if set(false, 3, 2) != 200 {
		t.Fatal()
	}
	g.now = g.now.Add(24 * time.Hour)
	if n, k, _ := g.try(dev(5), false); n != 409 || k != "trialOff" {
		t.Fatal(n, k)
	}
	if n, _, _ := g.try(dev(1), false); n != 200 {
		t.Fatal("uji coba yang sudah berjalan ikut dimatikan")
	}
	if _, o, _ := g.do("GET", "/v1/prices", "", nil); o["trial"].(float64) != 0 {
		t.Fatal("masih ditawarkan")
	}
	// Tersimpan dan terbaca lagi setelah server dinyalakan ulang.
	again, err := openStore(g.st.path)
	if err != nil || len(again.s.Trials) != 2 || again.s.Config.Trial.Days != 3 {
		t.Fatal(err, again)
	}
}
