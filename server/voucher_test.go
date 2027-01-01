package main

import (
	"archive/zip"
	"bytes"
	"encoding/binary"
	"encoding/json"
	"io"
	"net/http"
	"os"
	"strings"
	"testing"
	"unicode/utf16"
)

const second = "OPL-ZZZZ-0000-ABCD"

func (g *rig) login() string {
	_, _, a := g.do("POST", "/admin/api/login", "", map[string]string{"password": "kata-sandi-uji"})
	return a.Header.Get("Set-Cookie")
}

func (g *rig) admin(jar, path string, body any) (int, map[string]any) {
	m := "POST"
	if body == nil {
		m = "GET"
	}
	n, o, _ := g.do(m, "/admin/api/"+path, "", body, "X-OPL-Admin", "1", "Cookie", jar)
	return n, o
}

func (g *rig) redeem(code, dev string, check bool) (int, string, map[string]any) {
	n, o, _ := g.do("POST", "/v1/redeem", "", map[string]any{"code": code, "device": dev, "check": check})
	kind := ""
	if e, ok := o["error"].(map[string]any); ok {
		kind = e["code"].(string)
	}
	return n, kind, o
}

func TestKodeTanpaIdHp(t *testing.T) {
	g := newRig(t)
	jar := g.login()
	today := dayOf(g.now)
	code := makeAny(2, planMonth, today, 30, "OPL-0000-0000-0001")
	if n, _ := g.admin(jar, "voucher", map[string]any{"codes": []string{code}, "name": "Budi"}); n != 200 {
		t.Fatal(n)
	}
	if n, _ := g.admin(jar, "voucher", map[string]any{"codes": []string{code}}); n != 400 {
		t.Fatal("kode yang sama tercatat dua kali")
	}
	if n, _ := g.admin(jar, "voucher", map[string]any{"codes": []string{makeCode(planMonth, today, 30, phone)}}); n != 400 {
		t.Fatal("kode lama diterima sebagai kode tanpa ID HP")
	}
	quota := func(dev string) int {
		n, _, _ := g.do("GET", "/v1/quota", code, nil, "X-OPL-Device", dev)
		return n
	}
	if n, k, _ := g.redeem(code, phone, true); n != 409 || k != "used" || quota(phone) != 409 {
		t.Fatal("kode yang belum ditukarkan sudah bisa dipakai", n, k)
	}
	g.now = g.now.AddDate(0, 0, 10) // masa berlaku mulai saat ditukarkan, bukan saat dibuat
	today += 10
	n, _, o := g.redeem(code, phone, false)
	if n != 200 || int(o["start"].(float64)) != today || o["days"].(float64) != 30 {
		t.Fatal(n, o)
	}
	if n, k, _ := g.redeem(code, second, false); n != 409 || k != "used" || quota(second) != 409 || quota(phone) != 200 || quota("") != 409 {
		t.Fatal("HP kedua diterima", n, k)
	}
	g.now = g.now.AddDate(0, 0, 5)
	if n, _, o := g.redeem(code, phone, false); n != 200 || int(o["start"].(float64)) != today {
		t.Fatal("menukarkan ulang memperpanjang masa berlaku", n, o)
	}
	// Isi ulang dan pemakaian ikut pindah ke HP baru; masa berlakunya tidak mulai lagi.
	g.admin(jar, "buyer", map[string]any{"device": phone, "credits": 40})
	g.do("POST", "/v1/chat/completions", code, map[string]any{"messages": []message{{"system", "a"}, {"user", "b"}}}, "X-OPL-Task", "titles", "X-OPL-Device", phone)
	l, _ := readLicense(code, g.st.key)
	if n, _ := g.admin(jar, "voucher", map[string]any{"id": l.ID, "do": "release"}); n != 200 {
		t.Fatal(n)
	}
	if n, k, _ := g.redeem(code, phone, true); n != 409 || k != "used" {
		t.Fatal("HP lama masih aktif", n, k)
	}
	if n, _, o := g.redeem(code, second, false); n != 200 || int(o["start"].(float64)) != today {
		t.Fatal(n, o)
	}
	_, o, _ = g.do("GET", "/v1/quota", code, nil, "X-OPL-Device", second)
	if c := o["left"].(map[string]any)["credits"].(float64); c != 60+40-1 {
		t.Fatal("jatahnya tidak ikut pindah", c)
	}
	if g.st.s.Devices[phone] != nil || g.st.s.Devices[second].Name != "Budi" {
		t.Fatal("HP lama masih tercatat")
	}
	// Perpanjangan: sisa hari ditambahkan.
	next := makeAny(2, planYear, today, 365, "OPL-0000-0000-0002")
	if n, _, o := g.redeem(next, second, false); n != 200 || o["days"].(float64) != 365+25 {
		t.Fatal("sisa hari hangus", n, o)
	}
	ever := makeAny(2, planLifetime, today, 0, "OPL-0000-0000-0003")
	if n, _, _ := g.redeem(ever, second, false); n != 200 {
		t.Fatal(n)
	}
	if n, k, _ := g.redeem(makeAny(2, planMonth, today, 30, "OPL-0000-0000-0004"), second, false); n != 409 || k != "forever" {
		t.Fatal("Selamanya tertimpa paket bulanan", n, k)
	}
	if n, k, _ := g.redeem(makeAny(2, planMonth, today, 30, "OPL-0000-0000-0009"), phone, true); n != 409 || k != "new" {
		t.Fatal(n, k)
	}
	// Dimatikan, diblokir, habis, palsu.
	le, _ := readLicense(ever, g.st.key)
	g.admin(jar, "voucher", map[string]any{"id": le.ID, "do": "void"})
	if n, k, _ := g.redeem(ever, second, true); n != 403 || k != "blocked" {
		t.Fatal(n, k)
	}
	g.admin(jar, "voucher", map[string]any{"id": le.ID, "do": "restore"})
	g.admin(jar, "buyer", map[string]any{"device": second, "blocked": true})
	if n, _, _ := g.redeem(ever, second, true); n != 403 {
		t.Fatal(n)
	}
	g.admin(jar, "buyer", map[string]any{"device": second, "blocked": false})
	g.now = g.now.AddDate(0, 0, 40)
	if n, k, _ := g.redeem(code, second, true); n != 401 || k != "ended" {
		t.Fatal(n, k)
	}
	for _, bad := range []string{"", "OPL1-AAAA", makeCode(planMonth, today, 30, phone), next[:len(next)-9] + "ABCDEFGHJ"} {
		if n, _, _ := g.redeem(bad, phone, false); n != 401 {
			t.Fatal(bad, n)
		}
	}
	if n, _, _ := g.redeem(code, "HP saya "+phone, false); n != 400 {
		t.Fatal(n)
	}
	// Data dihapus: kodenya tidak bisa dipakai siapa pun lagi, dan ID HP-nya hilang dari berkas.
	g.admin(jar, "buyer", map[string]any{"device": second, "forget": true})
	if n, _, _ := g.redeem(ever, phone, false); n != 403 {
		t.Fatal(n)
	}
	raw, _ := os.ReadFile(g.st.path)
	if strings.Contains(string(raw), second) || strings.Contains(string(raw), phone) {
		t.Fatal("ID HP masih tersimpan")
	}
	again, err := openStore(g.st.path)
	if err != nil || len(again.s.Vouchers) != 3 {
		t.Fatal(err, len(again.s.Vouchers))
	}
}

func TestHargaDataLama(t *testing.T) {
	p := t.TempDir() + "/data.json"
	os.WriteFile(p, []byte(`{"adminHash":"x","config":{"prices":{"1":{"rupiah":29000,"bnd":2.5},"2":{"rupiah":199000,"bnd":16},"3":{"rupiah":399000,"bnd":32}},"packs":[{"credits":100,"minutes":0,"rupiah":20000}]},"plans":[{"from":"0001-01-01T00:00:00Z","plans":{"1":{"credits":75,"minutes":180}}}]}`), 0o600)
	st, err := openStore(p)
	if err != nil {
		t.Fatal(err)
	}
	c := st.s.Config
	if c.Prices[1].Usd != 1.99 || c.Prices[2].Usd != 12.99 || c.Prices[3].Usd != 24.99 || c.Packs[0].Usd != 1.99 || c.Custom == nil || c.Custom.HourRupiah != 6000 || st.s.Plans[0].Plans[1].Credits != 75 {
		t.Fatalf("%+v %+v", c, c.Custom)
	}
}

// fakeApk membuat APK kecil dengan AndroidManifest.xml biner, dengan teks UTF-16 atau UTF-8.
func fakeApk(pkg string, code int, name string, utf8 bool) []byte {
	le := binary.LittleEndian
	text := []string{"versionCode", "versionName", "package", "manifest", name, pkg}
	var offs, data []byte
	for _, s := range text {
		offs = le.AppendUint32(offs, uint32(len(data)))
		if utf8 {
			data = append(append(append(data, byte(len(s)), byte(len(s))), s...), 0)
			continue
		}
		u := utf16.Encode([]rune(s))
		data = le.AppendUint16(data, uint16(len(u)))
		for _, c := range append(u, 0) {
			data = le.AppendUint16(data, c)
		}
	}
	for len(data)%4 != 0 {
		data = append(data, 0)
	}
	chunk := func(kind, head uint16, body []byte) []byte {
		b := le.AppendUint16(nil, kind)
		b = le.AppendUint16(b, head)
		return append(le.AppendUint32(b, uint32(8+len(body))), body...)
	}
	flags := uint32(0)
	if utf8 {
		flags = 256
	}
	var head []byte
	for _, v := range []uint32{uint32(len(text)), 0, flags, uint32(28 + len(offs)), 0} {
		head = le.AppendUint32(head, v)
	}
	var ids []byte
	for _, v := range []uint32{0x0101021b, 0x0101021c} {
		ids = le.AppendUint32(ids, v)
	}
	el := []byte{0, 0, 0, 0, 255, 255, 255, 255, 255, 255, 255, 255, 3, 0, 0, 0}
	for _, v := range []uint16{20, 20, 3, 0, 0, 0} {
		el = le.AppendUint16(el, v)
	}
	for _, a := range [][2]uint32{{0, uint32(code)}, {1, 4}, {2, 5}} {
		for _, v := range []uint32{0, a[0], 0, 8, a[1]} {
			el = le.AppendUint32(el, v)
		}
	}
	all := append(chunk(1, 28, append(append(head, offs...), data...)), chunk(0x180, 8, ids)...)
	all = append(all, chunk(0x102, 16, el)...)
	var out bytes.Buffer
	z := zip.NewWriter(&out)
	w, _ := z.Create("AndroidManifest.xml")
	w.Write(chunk(3, 8, all))
	z.Close()
	return out.Bytes()
}

func TestPembaruanAplikasi(t *testing.T) {
	g := newRig(t)
	jar := g.login()
	up := func(b []byte, cookie string) (int, string) {
		r, _ := http.NewRequest("POST", g.srv.URL+"/admin/api/apk", bytes.NewReader(b))
		r.Header.Set("X-OPL-Admin", "1")
		r.Header.Set("Cookie", cookie)
		a, err := g.c.Do(r)
		if err != nil {
			t.Fatal(err)
		}
		defer a.Body.Close()
		raw, _ := io.ReadAll(a.Body)
		return a.StatusCode, string(raw)
	}
	get := func(path string, head ...string) (int, string) {
		r, _ := http.NewRequest("GET", g.srv.URL+path, nil)
		if len(head) > 0 {
			r.Header.Set(head[0], head[1])
		}
		a, err := g.c.Do(r)
		if err != nil {
			t.Fatal(err)
		}
		defer a.Body.Close()
		raw, _ := io.ReadAll(a.Body)
		return a.StatusCode, string(raw)
	}
	if n, _ := get("/v1/app"); n != 404 {
		t.Fatal(n)
	}
	if n, s := get("/unduh"); n != 200 || !strings.Contains(s, "Belum ada versi") {
		t.Fatal(n, s)
	}
	first := fakeApk(appPackage, 90, "0.2.0", false)
	if n, _ := up(first, ""); n != 401 {
		t.Fatal("unggah tanpa masuk diterima", n)
	}
	for _, bad := range [][]byte{nil, []byte("bukan zip"), fakeApk("com.lain", 91, "1", true), fakeApk(appPackage+".debug", 91, "1", true), first[:len(first)/2]} {
		if n, s := up(bad, jar); n != 400 {
			t.Fatal(n, s)
		}
	}
	if n, s := up(first, jar); n != 200 {
		t.Fatal(n, s)
	}
	if n, _ := g.admin(jar, "apk/notes", map[string]string{"notes": "Baris <b>satu</b>\nBaris dua"}); n != 200 {
		t.Fatal(n)
	}
	if n, s := get("/unduh"); n != 200 || !strings.Contains(s, "0.2.0 (90)") || !strings.Contains(s, "&lt;b&gt;satu") || strings.Contains(s, "Belum ada") {
		t.Fatal(n, s)
	}
	if n, s := get("/unduh/OPhoneLive.apk"); n != 200 || s != string(first) {
		t.Fatal(n, len(s))
	}
	if a, err := http.Get(g.srv.URL + "/unduh/OPhoneLive.apk"); err != nil || a.Header.Get("Content-Disposition") != `attachment; filename="OPhoneLive-V3.apk"` {
		t.Fatal(err, a)
	}
	if n, s := get("/unduh/OPhoneLive.apk", "Range", "bytes=10-"); n != 206 || s != string(first[10:]) {
		t.Fatal(n, len(s))
	}
	if n, s := up(fakeApk(appPackage, 89, "0.1.0", true), jar); n != 400 || !strings.Contains(s, "lebih lama") {
		t.Fatal(n, s)
	}
	if n, s := up(fakeApk(appPackage, 101, "0.3.0", true), jar); n != 200 {
		t.Fatal(n, s)
	}
	_, s := get("/v1/app")
	var o map[string]any
	json.Unmarshal([]byte(s), &o)
	if o["code"].(float64) != 101 || o["name"] != "0.3.0" || o["notes"] != "" {
		t.Fatal(s)
	}
	files, _ := os.ReadDir(strings.TrimSuffix(g.st.apkPath(0), "/OPhoneLive-0.apk"))
	if len(files) != 1 {
		t.Fatal("berkas lama atau sementara tertinggal", files)
	}
}
