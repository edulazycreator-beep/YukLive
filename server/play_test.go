package main

import (
	"crypto/rand"
	"crypto/rsa"
	"crypto/x509"
	"encoding/json"
	"encoding/pem"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync/atomic"
	"testing"
	"time"
)

func TestPembelianGooglePlay(t *testing.T) {
	g := newRig(t)
	k, _ := rsa.GenerateKey(rand.Reader, 2048)
	der, _ := x509.MarshalPKCS8PrivateKey(k)
	key, _ := json.Marshal(map[string]string{"type": "service_account", "client_email": "opl@contoh.iam.gserviceaccount.com", "private_key": string(pem.EncodeToMemory(&pem.Block{Type: "PRIVATE KEY", Bytes: der}))})
	var asked atomic.Int32
	down := atomic.Bool{}
	began := g.now.AddDate(0, 0, -5)
	base, state, until := "1-bulan", "SUBSCRIPTION_STATE_ACTIVE", g.now.AddDate(0, 1, 0)
	google := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if down.Load() {
			w.WriteHeader(500)
			return
		}
		if r.URL.Path == "/token" {
			r.ParseForm()
			if strings.Count(r.Form.Get("assertion"), ".") != 2 {
				w.WriteHeader(400)
				return
			}
			w.Write([]byte(`{"access_token":"tiket","expires_in":3600}`))
			return
		}
		eq(t, "tiket", r.Header.Get("Authorization"), "Bearer tiket")
		asked.Add(1)
		switch r.URL.Path {
		case "/androidpublisher/v3/applications/com.wartamimi.ophonelive/purchases/subscriptionsv2/tokens/langganan-yang-sah-123":
			json.NewEncoder(w).Encode(map[string]any{"subscriptionState": state, "startTime": began, "lineItems": []any{
				map[string]any{"productId": "ophonelive_pro", "expiryTime": until, "offerDetails": map[string]string{"basePlanId": base}}}})
		case "/androidpublisher/v3/applications/com.wartamimi.ophonelive/purchases/products/ophonelive_pro_selamanya/tokens/selamanya-yang-sah-123":
			w.Write([]byte(`{"purchaseState":0,"purchaseTimeMillis":"1798000000000"}`))
		case "/androidpublisher/v3/applications/com.wartamimi.ophonelive/purchases/products/ophonelive_pro_selamanya/tokens/selamanya-dikembalikan":
			w.Write([]byte(`{"purchaseState":1,"purchaseTimeMillis":"1798000000000"}`))
		default:
			w.WriteHeader(400)
		}
	}))
	defer google.Close()
	g.app.play.auth, g.app.play.api = google.URL+"/token", google.URL
	sub, forever := "GP1.s.langganan-yang-sah-123", "GP1.i.selamanya-yang-sah-123"
	status := func(code string) int { n, _, _ := g.do("GET", "/v1/quota", code, nil); return n }

	eq(t, "kunci belum diisi", status(sub), 503)
	jar := g.login()
	n, _ := g.admin(jar, "config", map[string]string{"playKey": "{}"})
	eq(t, "bukan file kunci", n, 400)
	n, _ = g.admin(jar, "config", map[string]string{"playKey": string(key)})
	eq(t, "kunci disimpan", n, 200)
	n, _ = g.admin(jar, "test?what=play", map[string]string{})
	eq(t, "tes sambungan", n, 200)

	asked.Store(0)
	eq(t, "langganan", status(sub), 200)
	eq(t, "kuota bulanan", g.credits(sub), 60)
	n, _ = g.ask(sub, "titles", "halo")
	eq(t, "AI", n, 200)
	eq(t, "terpakai", g.credits(sub), 59)
	eq(t, "hanya sekali bertanya", asked.Load(), int32(1))
	eq(t, "Selamanya", g.credits(forever), 500)
	eq(t, "dikembalikan", status("GP1.i.selamanya-dikembalikan"), 401)
	eq(t, "token karangan", status("GP1.s.karangan-karangan-karangan"), 401)
	eq(t, "bentuk salah", status("GP1.s.../../x"), 401)
	eq(t, "jenis tertukar", status("GP1.i.langganan-yang-sah-123"), 401)

	// Google mati: yang sudah pernah sah tetap jalan, yang baru tidak.
	down.Store(true)
	g.now = g.now.Add(2 * time.Hour)
	eq(t, "Google mati", status(sub), 200)
	eq(t, "Google mati, pembeli baru", status("GP1.s.pembeli-baru-123456789"), 503)
	down.Store(false)

	// Diperpanjang: token sama, kuotanya diisi lagi setelah 30 hari.
	g.now = g.now.AddDate(0, 0, 27)
	until = g.now.AddDate(0, 1, 0)
	eq(t, "kuota baru", g.credits(sub), 60)
	state = "SUBSCRIPTION_STATE_ON_HOLD"
	g.now = g.now.Add(2 * time.Hour)
	eq(t, "pembayaran gagal", status(sub), 401)
	state = "SUBSCRIPTION_STATE_CANCELED"
	g.now = g.now.Add(time.Hour)
	eq(t, "dibatalkan tapi belum habis", status(sub), 200)
	g.now = until.Add(time.Minute)
	eq(t, "habis", status(sub), 401)

	// Penjual bisa memblokir, dan kuncinya tidak pernah dikirim balik.
	for id, d := range g.st.s.Devices {
		if d.Codes["x"] == nil && findDevice(id) != id {
			t.Fatal("nomor pelanggan tidak terbaca: ", id)
		}
		d.Blocked = true
	}
	eq(t, "diblokir", status(forever), 403)
	g.do("GET", "/v1/quota", sub, nil)
	jar = g.login()
	_, o := g.admin(jar, "state", nil)
	raw, _ := json.Marshal(o)
	if strings.Contains(string(raw), "PRIVATE KEY") || !strings.Contains(string(raw), "opl@contoh") {
		t.Fatal("kunci Google Play terkirim, atau emailnya tidak tampil")
	}
}
