package main

import (
	"fmt"
	"testing"
)

func (g *rig) promo(name, dev string) (int, string, map[string]any) {
	n, o, _ := g.do("POST", "/v1/promo", "", map[string]any{"promo": name, "device": dev})
	kind := ""
	if e, ok := o["error"].(map[string]any); ok {
		kind = e["code"].(string)
	}
	return n, kind, o
}

func pool(from, n, plan, day, days int) []string {
	out := make([]string, n)
	for i := range out {
		out[i] = makeAny(2, plan, day, days, fmt.Sprintf("OPL-0000-0000-%04d", from+i))
	}
	return out
}

func TestKodePromo(t *testing.T) {
	g := newRig(t)
	jar := g.login()
	today := dayOf(g.now)
	add := func(do, name string, codes []string, until int) int {
		n, _ := g.admin(jar, "promo", map[string]any{"do": do, "name": name, "codes": codes, "until": until})
		return n
	}
	if n, _, _ := g.do("POST", "/admin/api/promo", "", map[string]any{"do": "create", "name": "2027_baru", "codes": pool(1, 1, 1, today, 7)}); n != 401 {
		t.Fatal("kode promo bisa dibuat tanpa masuk", n)
	}
	for _, c := range []struct {
		name  string
		codes []string
		until int
	}{
		{"ab", pool(1, 1, 1, today, 7), 0}, {"ada spasi!", pool(1, 1, 1, today, 7), 0}, {"KOSONG", nil, 0}, {"LEWAT", pool(1, 1, 1, today, 7), today - 1},
		{"CAMPUR", append(pool(1, 1, 1, today, 7), pool(2, 1, 1, today, 30)...), 0}, {"KEMBAR", append(pool(1, 1, 1, today, 7), pool(1, 1, 1, today, 7)...), 0},
		{"LAMA", []string{makeCode(planMonth, today, 30, phone)}, 0},
	} {
		if n := add("create", c.name, c.codes, c.until); n != 400 {
			t.Fatal(c.name, "diterima", n)
		}
	}
	if n := add("create", "2027_baru", pool(1, 2, 1, today, 7), today+30); n != 200 {
		t.Fatal(n)
	}
	if n := add("create", "2027_BARU", pool(9, 1, 1, today, 7), 0); n != 400 {
		t.Fatal("nama yang sama diterima dua kali")
	}
	if n, k, _ := g.promo("2028_baru", phone); n != 404 || k != "promo" {
		t.Fatal(n, k)
	}
	// Huruf besar dan spasi tidak berpengaruh; kodenya bisa langsung dipakai seperti lisensi biasa.
	n, _, o := g.promo(" 2027_BARU ", phone)
	if n != 200 || int(o["days"].(float64)) != 7 || int(o["start"].(float64)) != today {
		t.Fatal(n, o)
	}
	code := o["code"].(string)
	if n, _, _ := g.do("GET", "/v1/quota", code, nil, "X-OPL-Device", phone); n != 200 {
		t.Fatal("lisensi dari kode promo ditolak", n)
	}
	// Diulang dari HP yang sama: lisensi yang sama, tidak bertambah lama, dan tidak menghabiskan kuota.
	g.now = g.now.AddDate(0, 0, 3)
	if n, _, o := g.promo("2027_baru", phone); n != 200 || o["code"] != code || int(o["start"].(float64)) != today || int(o["days"].(float64)) != 7 {
		t.Fatal(n, o)
	}
	if n, k, _ := g.redeem(code, second, false); n != 409 || k != "used" {
		t.Fatal("kodenya bisa dipakai di HP lain", n, k)
	}
	if n, _, o := g.promo("2027_baru", second); n != 200 || o["code"] == code {
		t.Fatal(n, o)
	}
	third := "OPL-ZZZZ-0000-ABCE"
	if n, k, _ := g.promo("2027_baru", third); n != 409 || k != "promoFull" {
		t.Fatal(n, k)
	}
	_, st := g.admin(jar, "state", nil)
	row := st["promos"].([]any)[0].(map[string]any)
	if row["used"].(float64) != 2 || row["max"].(float64) != 2 || row["days"].(float64) != 7 || row["name"] != "2027_baru" {
		t.Fatal(row)
	}
	if n := add("add", "2027_baru", pool(20, 1, 1, today, 30), 0); n != 400 {
		t.Fatal("kuota tambahan dengan lama yang berbeda diterima")
	}
	if n := add("add", "2027_baru", pool(20, 2, 1, today, 7), 0); n != 200 {
		t.Fatal(n)
	}
	// Setelah habis, HP yang sama tidak bisa memakainya lagi walau kuotanya masih ada.
	g.now = g.now.AddDate(0, 0, 10)
	if n, k, _ := g.promo("2027_baru", phone); n != 409 || k != "promoUsed" {
		t.Fatal(n, k)
	}
	l, _ := readLicense(code, g.st.key)
	g.admin(jar, "voucher", map[string]any{"id": l.ID, "do": "release"})
	if n, k, _ := g.promo("2027_baru", phone); n != 409 || k != "promoUsed" {
		t.Fatal("melepas HP membuka kode promonya lagi", n, k)
	}
	if add("void", "2027_baru", nil, 0) != 200 {
		t.Fatal("tidak bisa dimatikan")
	}
	if n, k, _ := g.promo("2027_baru", third); n != 409 || k != "promoOver" {
		t.Fatal(n, k)
	}
	if n := add("delete", "2027_baru", nil, 0); n != 400 {
		t.Fatal("kode promo yang sudah dipakai bisa dihapus")
	}
	add("restore", "2027_baru", nil, 0)
	// Isinya tetap ada setelah server dijalankan ulang.
	again, err := openStore(g.st.path)
	if err != nil || len(again.s.Promos["2027_BARU"].IDs) != 4 || len(again.s.Promos["2027_BARU"].Claims) != 2 {
		t.Fatal(err)
	}
	// Tanggal terakhirnya lewat.
	g.now = g.now.AddDate(0, 0, 30)
	if n, k, _ := g.promo("2027_baru", third); n != 409 || k != "promoOver" {
		t.Fatal(n, k)
	}
}

func TestKodePromoHapusDanSelamanya(t *testing.T) {
	g := newRig(t)
	jar := g.login()
	today := dayOf(g.now)
	g.admin(jar, "promo", map[string]any{"do": "create", "name": "SALAH", "codes": pool(1, 3, 1, today, 7)})
	if n, _ := g.admin(jar, "promo", map[string]any{"do": "delete", "name": "salah"}); n != 200 || len(g.st.s.Vouchers) != 0 || len(g.st.s.Promos) != 0 {
		t.Fatal(n, len(g.st.s.Vouchers))
	}
	g.admin(jar, "promo", map[string]any{"do": "create", "name": "HADIAH", "codes": pool(1, 1, planLifetime, today, 0)})
	g.admin(jar, "promo", map[string]any{"do": "create", "name": "COBA", "codes": pool(5, 1, 1, today, 7)})
	if n, _, o := g.promo("hadiah", phone); n != 200 || o["days"].(float64) != 0 {
		t.Fatal(n, o)
	}
	if n, k, _ := g.promo("coba", phone); n != 409 || k != "forever" {
		t.Fatal(n, k)
	}
	if n, _, _ := g.promo("coba", second); n != 200 {
		t.Fatal("kuotanya terpakai oleh HP yang ditolak", n)
	}
	// Data pembeli dihapus: lisensinya mati, dan jejak HP-nya hilang dari kode promo.
	g.admin(jar, "buyer", map[string]any{"device": second, "forget": true})
	if len(g.st.s.Promos["COBA"].Claims) != 0 {
		t.Fatal("ID HP masih tersimpan")
	}
	if n, k, _ := g.promo("coba", second); n != 409 || k != "promoFull" {
		t.Fatal(n, k)
	}
}

func TestTebakanKodePromo(t *testing.T) {
	g := newRig(t)
	jar := g.login()
	g.admin(jar, "promo", map[string]any{"do": "create", "name": "RAHASIA", "codes": pool(1, 1, 1, dayOf(g.now), 7)})
	for i := range guessMax {
		if n, _, _ := g.promo(fmt.Sprint("TEBAK", i), phone); n != 404 {
			t.Fatal(i, n)
		}
	}
	if n, k, _ := g.promo("RAHASIA", phone); n != 429 || k != "wait" {
		t.Fatal("tebakan tidak dibatasi", n, k)
	}
}
