package main

// Pembelian lewat Google Play. Aplikasi mengirim token pembeliannya (GP1.s.… langganan, GP1.i.… Selamanya) dan server
// menanyakannya ke Google, jadi token yang palsu, dikembalikan, atau sudah berakhir tidak bisa memakai AI dan remote.
// Tokennya tidak disimpan; pembelinya dikenali dari sidiknya, sehingga satu pembelian punya satu jatah di semua HP-nya.

import (
	"context"
	"crypto"
	"crypto/rand"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/binary"
	"encoding/hex"
	"encoding/json"
	"encoding/pem"
	"errors"
	"io"
	"log"
	"net/http"
	"net/url"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"
)

const (
	playPackage  = "com.wartamimi.ophonelive"
	playPro      = "ophonelive_pro"
	playForever  = "ophonelive_pro_selamanya"
	playMonth    = "1-bulan"
	playGood     = time.Hour       // jawaban "sah" dipakai lagi selama ini
	playBad      = 2 * time.Minute // jawaban "ditolak"
	playGrace    = 24 * time.Hour  // Google sedang tidak bisa dihubungi: jawaban sah yang lama masih dipakai
	playRemember = 20_000
)

var (
	playToken = regexp.MustCompile(`^[A-Za-z0-9._-]{20,}$`)
	errPlay   = errors.New("server belum bisa memeriksa pembelian Google Play")
)

type playAccount struct {
	Email string `json:"client_email"`
	Key   string `json:"private_key"`
	Kind  string `json:"type"`
}

func parsePlayKey(text string) (playAccount, *rsa.PrivateKey, error) {
	var a playAccount
	if json.Unmarshal([]byte(text), &a) != nil || a.Kind != "service_account" || a.Email == "" {
		return a, nil, errors.New("bukan file kunci service account")
	}
	b, _ := pem.Decode([]byte(a.Key))
	if b == nil {
		return a, nil, errors.New("kunci di dalam filenya tidak terbaca")
	}
	k, err := x509.ParsePKCS8PrivateKey(b.Bytes)
	if err != nil {
		return a, nil, errors.New("kunci di dalam filenya tidak terbaca")
	}
	r, ok := k.(*rsa.PrivateKey)
	if !ok {
		return a, nil, errors.New("jenis kunci di dalam filenya tidak didukung")
	}
	return a, r, nil
}

type playSeen struct {
	l   License
	err error
	at  time.Time
}

type play struct {
	auth, api string // diganti saat diuji

	mu     sync.Mutex
	seen   map[[32]byte]playSeen
	pass   string // tiket masuk ke Google
	passTo time.Time
	passOf string // kunci yang menghasilkan tiketnya
}

func newPlay() *play {
	return &play{auth: "https://oauth2.googleapis.com/token", api: "https://androidpublisher.googleapis.com", seen: map[[32]byte]playSeen{}}
}

// ticket menukar kunci service account dengan tiket yang berlaku satu jam.
func (s *Server) ticket(ctx context.Context, key string) (string, error) {
	p := s.play
	p.mu.Lock()
	if p.passOf == key && time.Now().Before(p.passTo) {
		defer p.mu.Unlock()
		return p.pass, nil
	}
	p.mu.Unlock()
	a, k, err := parsePlayKey(key)
	if err != nil {
		return "", err
	}
	now := time.Now().Unix()
	enc := func(v any) string { raw, _ := json.Marshal(v); return base64.RawURLEncoding.EncodeToString(raw) }
	body := enc(map[string]string{"alg": "RS256", "typ": "JWT"}) + "." + enc(map[string]any{
		"iss": a.Email, "scope": "https://www.googleapis.com/auth/androidpublisher", "aud": "https://oauth2.googleapis.com/token", "iat": now, "exp": now + 3600,
	})
	hash := sha256.Sum256([]byte(body))
	sig, err := rsa.SignPKCS1v15(rand.Reader, k, crypto.SHA256, hash[:])
	if err != nil {
		return "", errors.New("kunci service account tidak bisa dipakai")
	}
	form := url.Values{"grant_type": {"urn:ietf:params:oauth:grant-type:jwt-bearer"}, "assertion": {body + "." + base64.RawURLEncoding.EncodeToString(sig)}}
	q, err := http.NewRequestWithContext(ctx, "POST", p.auth, strings.NewReader(form.Encode()))
	if err != nil {
		return "", err
	}
	q.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	r, err := s.http.Do(q)
	if err != nil {
		return "", errors.New("Google tidak bisa dihubungi")
	}
	defer r.Body.Close()
	var o struct {
		Token string `json:"access_token"`
		For   int    `json:"expires_in"`
	}
	if json.NewDecoder(io.LimitReader(r.Body, 1<<20)).Decode(&o) != nil || r.StatusCode != 200 || o.Token == "" {
		return "", errors.New("Google menolak kunci service account")
	}
	p.mu.Lock()
	defer p.mu.Unlock()
	p.pass, p.passOf, p.passTo = o.Token, key, time.Now().Add(time.Duration(max(60, o.For-120))*time.Second)
	return o.Token, nil
}

// fetch: errCode = Google tidak mengenali tokennya; kesalahan lain = penyebabnya bukan pembeli.
func (s *Server) playFetch(ctx context.Context, path string, to any) error {
	key := s.st.config().PlayKey
	if key == "" {
		return errors.New("kunci service account belum diisi")
	}
	ctx, stop := context.WithTimeout(ctx, 12*time.Second)
	defer stop()
	pass, err := s.ticket(ctx, key)
	if err != nil {
		return err
	}
	q, err := http.NewRequestWithContext(ctx, "GET", s.play.api+"/androidpublisher/v3/applications/"+playPackage+"/purchases/"+path, nil)
	if err != nil {
		return errCode
	}
	q.Header.Set("Authorization", "Bearer "+pass)
	r, err := s.http.Do(q)
	if err != nil {
		return errors.New("Google tidak bisa dihubungi")
	}
	defer r.Body.Close()
	raw, err := io.ReadAll(io.LimitReader(r.Body, 1<<20))
	if err != nil {
		return errors.New("jawaban Google terputus")
	}
	switch r.StatusCode {
	case 200:
		if json.Unmarshal(raw, to) != nil {
			return errors.New("jawaban Google tidak terbaca")
		}
		return nil
	case 400, 404, 410:
		return errCode
	case 401, 403:
		return errors.New("service account belum diberi izin di Play Console, atau Google Play Android Developer API belum dinyalakan")
	}
	return errors.New("Google sedang bermasalah (" + strconv.Itoa(r.StatusCode) + ")")
}

// askGoogle membaca satu pembelian dan menulisnya sebagai lisensi.
func (s *Server) askGoogle(ctx context.Context, forever bool, token string) (License, error) {
	hash := sha256.Sum256([]byte("play|" + token))
	l := License{Store: true, ID: "gp" + hex.EncodeToString(hash[:8]), Device: deviceText(binary.BigEndian.Uint64(hash[8:16]) >> 4)}
	now := s.st.now()
	if forever {
		var o struct {
			State *int   `json:"purchaseState"` // 0 dibayar, 1 dibatalkan atau dikembalikan, 2 menunggu
			At    string `json:"purchaseTimeMillis"`
		}
		if err := s.playFetch(ctx, "products/"+playForever+"/tokens/"+url.PathEscape(token), &o); err != nil {
			return l, err
		}
		ms, err := strconv.ParseInt(o.At, 10, 64)
		if err != nil || ms <= 0 || o.State != nil && *o.State != 0 {
			return l, errEnded
		}
		l.Plan, l.Start = planLifetime, dayOf(time.UnixMilli(ms))
		return l, nil
	}
	var o struct {
		State string    `json:"subscriptionState"`
		Start time.Time `json:"startTime"`
		Items []struct {
			Product string    `json:"productId"`
			Until   time.Time `json:"expiryTime"`
			Offer   struct {
				Base string `json:"basePlanId"`
			} `json:"offerDetails"`
		} `json:"lineItems"`
	}
	if err := s.playFetch(ctx, "subscriptionsv2/tokens/"+url.PathEscape(token), &o); err != nil {
		return l, err
	}
	switch o.State {
	case "SUBSCRIPTION_STATE_ACTIVE", "SUBSCRIPTION_STATE_IN_GRACE_PERIOD", "SUBSCRIPTION_STATE_CANCELED": // dibatalkan: masih aktif sampai habis
	default:
		return l, errEnded
	}
	for _, x := range o.Items {
		if x.Product != playPro || !x.Until.After(now) {
			continue
		}
		// Kuota 3 bulan sama dengan 1 tahun: diisi lagi tiap 30 hari.
		l.Plan, l.Start = planYear, dayOf(o.Start)
		if x.Offer.Base == playMonth {
			l.Plan = planMonth
		}
		l.Days, l.until = max(1, dayOf(x.Until)-l.Start), x.Until
		return l, nil
	}
	return l, errEnded
}

// playLicense: sekali sejam ditanyakan ke Google, selebihnya dari ingatan.
func (s *Server) playLicense(ctx context.Context, code, from string) (License, error) {
	forever := strings.HasPrefix(code, "GP1.i.")
	token := strings.TrimPrefix(strings.TrimPrefix(code, "GP1.i."), "GP1.s.")
	if len(token) > 1500 || !playToken.MatchString(token) || !forever && !strings.HasPrefix(code, "GP1.s.") {
		return License{}, errCode
	}
	p, k, now := s.play, sha256.Sum256([]byte(code)), s.st.now()
	p.mu.Lock()
	old, known := p.seen[k]
	p.mu.Unlock()
	fresh := playGood
	if old.err != nil {
		fresh = playBad
	}
	if !known || now.Sub(old.at) >= fresh || old.err == nil && !forever && !old.l.until.After(now) {
		if !known && s.guessing(from, false) {
			return License{}, errPlay
		}
		l, err := s.askGoogle(ctx, forever, token)
		switch {
		case err == nil, errors.Is(err, errCode), errors.Is(err, errEnded):
			if errors.Is(err, errCode) {
				s.guessing(from, true)
			}
			if err == nil {
				s.problem("play", "")
			}
			old = playSeen{l, err, now}
			p.mu.Lock()
			if len(p.seen) >= playRemember {
				clear(p.seen)
			}
			p.seen[k] = old
			p.mu.Unlock()
		case known && old.err == nil && now.Sub(old.at) < playGrace && (forever || old.l.until.After(now)):
			log.Print("play, memakai jawaban lama: ", err)
		default:
			if ctx.Err() == nil {
				s.problem("play", err.Error())
				log.Print("play: ", err)
			}
			return License{}, errPlay
		}
	}
	if old.err != nil {
		return old.l, old.err
	}
	s.st.mu.Lock()
	defer s.st.mu.Unlock()
	if d := s.st.s.Devices[old.l.Device]; d != nil && d.Blocked {
		return old.l, errBlocked
	}
	return old.l, nil
}

// testPlay: token karangan yang dijawab "tidak dikenal" berarti kunci dan izinnya benar.
func (s *Server) testPlay(ctx context.Context) error {
	var o map[string]any
	err := s.playFetch(ctx, "subscriptionsv2/tokens/tes-sambungan-ophonelive", &o)
	if err == nil || errors.Is(err, errCode) {
		return nil
	}
	return err
}
