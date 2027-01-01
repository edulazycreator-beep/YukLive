package main

import (
	"bytes"
	"context"
	"crypto/rand"
	"encoding/base64"
	"encoding/json"
	"errors"
	"io"
	"log"
	"net/http"
	"net/url"
	"regexp"
	"strings"
	"sync"
	"time"
	"unicode/utf8"

	"github.com/coder/websocket"
)

type Server struct {
	st     *Store
	http   *http.Client
	secure bool
	remote *hub
	play   *play

	mu       sync.Mutex
	asking   map[string]int       // permintaan AI yang sedang berjalan per HP
	talking  map[string]*talk     // satu subtitle per HP; yang baru menggantikan yang lama
	sessions map[string]time.Time // masuk ke halaman pengaturan
	fails    []time.Time
	guesses  map[string][]time.Time // kode promo yang salah, per alamat
	lastErr  map[string]string      // kesalahan terakhir dari provider, untuk ditampilkan di pengaturan
	liveRaw  []byte                 // angka untuk website, dipakai bersama sebentar
	liveAt   time.Time
	salt     []byte // berganti tiap server dinyalakan
	recent   map[[32]byte]time.Time
}

type talk struct{ stop context.CancelFunc }

func newServer(st *Store, secure bool) *Server {
	salt := make([]byte, 32)
	rand.Read(salt)
	return &Server{
		st: st, secure: secure, remote: newHub(), play: newPlay(), salt: salt, recent: map[[32]byte]time.Time{},
		http: &http.Client{Timeout: 110 * time.Second, CheckRedirect: func(*http.Request, []*http.Request) error {
			return http.ErrUseLastResponse // jangan bawa API key ke alamat lain
		}},
		asking: map[string]int{}, talking: map[string]*talk{}, sessions: map[string]time.Time{}, guesses: map[string][]time.Time{}, lastErr: map[string]string{},
	}
}

func reply(w http.ResponseWriter, code int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(code)
	json.NewEncoder(w).Encode(v)
}

func fail(w http.ResponseWriter, code int, kind, message string) {
	reply(w, code, map[string]any{"error": map[string]string{"code": kind, "message": message}})
}

// license memeriksa kode di header Authorization dan menjawab sendiri kalau tidak sah.
func (s *Server) license(w http.ResponseWriter, r *http.Request) (License, bool) {
	code := strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer ")
	if strings.HasPrefix(code, "GP1.") {
		l, err := s.playLicense(r.Context(), code, caller(r))
		return l, s.accepted(w, err)
	}
	if code == trialCode {
		l, err := s.st.tried(r.Header.Get("X-OPL-Device"))
		return l, s.accepted(w, err)
	}
	l, err := s.st.check(code, r.Header.Get("X-OPL-Device"))
	return l, s.accepted(w, err)
}

// accepted menjawab sendiri kalau kodenya ditolak.
func (s *Server) accepted(w http.ResponseWriter, err error) bool {
	switch {
	case err == nil:
		return true
	case errors.Is(err, errEnded):
		fail(w, 401, "ended", err.Error())
	case errors.Is(err, errBlocked):
		fail(w, 403, "blocked", err.Error())
	case errors.Is(err, errUsed):
		fail(w, 409, "used", err.Error())
	case errors.Is(err, errNew):
		fail(w, 409, "new", err.Error())
	case errors.Is(err, errForever):
		fail(w, 409, "forever", err.Error())
	case errors.Is(err, errCode):
		fail(w, 401, "license", err.Error())
	case errors.Is(err, errPlay):
		fail(w, 503, "play", err.Error())
	default:
		log.Print("simpan: ", err)
		fail(w, 500, "server", "server tidak bisa menyimpan data")
	}
	return false
}

func (s *Server) problem(what, message string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if message == "" {
		delete(s.lastErr, what)
		return
	}
	s.lastErr[what] = time.Now().In(zone).Format("2 Jan 15.04") + ": " + message
}

func (s *Server) quota(w http.ResponseWriter, r *http.Request) {
	l, ok := s.license(w, r)
	if !ok {
		return
	}
	c := s.st.config()
	left := s.st.left(l)
	reply(w, 200, map[string]any{
		"left": left, "cost": c.Cost, "packs": c.Packs, "custom": c.Custom, "ai": c.AiKey != "", "subtitle": c.ElevenKey != "",
	})
}

// redeem: aplikasi menukarkan kode tanpa ID HP. Dengan check, hanya memastikan kodenya masih milik HP itu.
func (s *Server) redeem(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Code   string `json:"code"`
		Device string `json:"device"`
		Check  bool   `json:"check"`
	}
	if json.NewDecoder(http.MaxBytesReader(w, r.Body, 8<<10)).Decode(&in) != nil || in.Device == "" || findDevice(in.Device) != in.Device {
		fail(w, 400, "request", "permintaannya tidak lengkap")
		return
	}
	do := s.st.redeem
	if in.Check {
		do = s.st.check
	}
	l, err := do(in.Code, in.Device)
	if s.accepted(w, err) {
		reply(w, 200, map[string]int{"start": l.Start, "days": l.Days})
	}
}

// prices terbuka untuk siapa saja: sama dengan yang tampil di layar Lisensi.
func (s *Server) prices(w http.ResponseWriter, _ *http.Request) {
	c := s.st.config()
	trial := 0 // lama uji coba PRO dalam hari; 0 = tidak ditawarkan
	if t := c.trial(); t.On {
		trial = t.Days
	}
	reply(w, 200, map[string]any{"prices": c.Prices, "trial": trial, "quota": s.st.offer()})
}

// ---------------------------------------------------------------- AI teks

type message struct {
	Role    string `json:"role"`
	Content string `json:"content"`
}

func (s *Server) ask(w http.ResponseWriter, r *http.Request) {
	l, ok := s.license(w, r)
	if !ok {
		return
	}
	c := s.st.config()
	if c.AiKey == "" {
		fail(w, 503, "off", "AI belum diaktifkan di server")
		return
	}
	cost, known := c.Cost[r.Header.Get("X-OPL-Task")]
	if !known {
		fail(w, 400, "task", "fitur AI tidak dikenal")
		return
	}
	var in struct {
		Messages []message `json:"messages"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 512<<10)).Decode(&in); err != nil || len(in.Messages) != 2 ||
		in.Messages[0].Role != "system" || in.Messages[1].Role != "user" {
		fail(w, 400, "request", "permintaannya tidak lengkap")
		return
	}
	if utf8.RuneCountInString(in.Messages[0].Content) > 6_000 || utf8.RuneCountInString(in.Messages[1].Content) > c.MaxChars {
		fail(w, 413, "long", "teksnya terlalu panjang")
		return
	}
	s.mu.Lock()
	full := s.asking[l.Device] >= 2
	if !full {
		s.asking[l.Device]++
	}
	s.mu.Unlock()
	if full {
		fail(w, 429, "busy", "permintaan sebelumnya belum selesai")
		return
	}
	defer func() {
		s.mu.Lock()
		defer s.mu.Unlock()
		if s.asking[l.Device]--; s.asking[l.Device] <= 0 {
			delete(s.asking, l.Device)
		}
	}()

	refund, err := s.st.spend(l, cost)
	if errors.Is(err, errCredit) {
		fail(w, 402, "credit", err.Error())
		return
	} else if err != nil {
		log.Print("simpan: ", err)
		fail(w, 500, "server", "server tidak bisa menyimpan data")
		return
	}
	answer, stop, err := s.complete(r.Context(), c, in.Messages)
	if err != nil {
		refund()
		s.problem("ai", err.Error())
		log.Print("ai: ", err)
		// Penyebabnya (mis. saldo penjual habis) bukan urusan pembeli.
		fail(w, 503, "provider", "layanan AI sedang tidak bisa dipakai")
		return
	}
	s.problem("ai", "")
	reply(w, 200, map[string]any{
		"choices": []any{map[string]any{"message": message{"assistant", answer}, "finish_reason": stop}},
		"left":    s.st.left(l),
	})
}

func (s *Server) complete(ctx context.Context, c Config, m []message) (text, stop string, err error) {
	body := map[string]any{"model": c.AiModel, "messages": m, "max_tokens": c.MaxOutput}
	if strings.Contains(c.AiBase, "deepseek.com") {
		body["thinking"] = map[string]string{"type": "disabled"}
	}
	raw, _ := json.Marshal(body)
	q, err := http.NewRequestWithContext(ctx, "POST", strings.TrimRight(c.AiBase, "/")+"/chat/completions", bytes.NewReader(raw))
	if err != nil {
		return "", "", errors.New("alamat provider tidak benar")
	}
	q.Header.Set("Content-Type", "application/json")
	q.Header.Set("Authorization", "Bearer "+c.AiKey)
	a, err := s.http.Do(q)
	if err != nil {
		return "", "", errors.New("provider AI tidak bisa dihubungi")
	}
	defer a.Body.Close()
	raw, err = io.ReadAll(io.LimitReader(a.Body, 2<<20))
	if err != nil {
		return "", "", errors.New("jawaban provider terputus")
	}
	if a.StatusCode != 200 {
		return "", "", errors.New(explain(a.StatusCode))
	}
	var o struct {
		Choices []struct {
			Message struct {
				Content string `json:"content"`
			} `json:"message"`
			Finish string `json:"finish_reason"`
		} `json:"choices"`
	}
	if json.Unmarshal(raw, &o) != nil || len(o.Choices) == 0 || strings.TrimSpace(o.Choices[0].Message.Content) == "" {
		return "", "", errors.New("provider memberi jawaban kosong")
	}
	return o.Choices[0].Message.Content, o.Choices[0].Finish, nil
}

func explain(code int) string {
	switch code {
	case 401, 403:
		return "provider menolak API key"
	case 402:
		return "saldo di provider habis"
	case 404:
		return "alamat atau model tidak ditemukan"
	case 400, 422:
		return "provider menolak permintaan; periksa nama modelnya"
	case 429:
		return "provider sedang membatasi permintaan"
	}
	return "provider sedang bermasalah (" + http.StatusText(code) + ")"
}

// ---------------------------------------------------------------- Subtitle

const bytesPerSecond = 32_000 // PCM 16-bit mono 16 kHz

var language = regexp.MustCompile(`^[a-z]{2,3}$`)

func (c Config) elevenURL(lang string) string {
	q := url.Values{"model_id": {c.ElevenModel}, "audio_format": {"pcm_16000"}, "commit_strategy": {"vad"}, "vad_silence_threshold_secs": {"0.8"}}
	if language.MatchString(lang) {
		q.Set("language_code", lang)
	}
	return strings.TrimRight(c.ElevenBase, "/") + "/v1/speech-to-text/realtime?" + q.Encode()
}

func (s *Server) dialEleven(ctx context.Context, c Config, lang string) (*websocket.Conn, error) {
	ctx, stop := context.WithTimeout(ctx, 10*time.Second)
	defer stop()
	up, res, err := websocket.Dial(ctx, c.elevenURL(lang), &websocket.DialOptions{HTTPClient: &http.Client{CheckRedirect: s.http.CheckRedirect},
		HTTPHeader: http.Header{"Xi-Api-Key": {c.ElevenKey}}})
	if err != nil {
		if res != nil && res.StatusCode != 101 {
			return nil, errors.New(explain(res.StatusCode))
		}
		return nil, errors.New("ElevenLabs tidak bisa dihubungi")
	}
	up.SetReadLimit(1 << 20)
	return up, nil
}

// kindOf membaca jenis pesan ElevenLabs. Kesalahan akun penjual tidak diteruskan apa adanya ke pembeli.
func kindOf(raw []byte) (kind string, owner bool) {
	var o struct {
		Type string `json:"message_type"`
	}
	json.Unmarshal(raw, &o)
	switch o.Type {
	case "auth_error", "quota_exceeded", "unaccepted_terms":
		return o.Type, true
	}
	return o.Type, false
}

func (s *Server) subtitle(w http.ResponseWriter, r *http.Request) {
	l, ok := s.license(w, r)
	if !ok {
		return
	}
	c := s.st.config()
	if c.ElevenKey == "" {
		fail(w, 503, "off", "subtitle belum diaktifkan di server")
		return
	}
	if s.st.left(l).Seconds < 1 {
		fail(w, 402, "minutes", errMinutes.Error())
		return
	}
	ctx, stop := context.WithCancel(r.Context())
	defer stop()
	up, err := s.dialEleven(ctx, c, r.URL.Query().Get("language_code"))
	if err != nil {
		s.problem("subtitle", err.Error())
		log.Print("subtitle: ", err)
		fail(w, 503, "provider", "layanan subtitle sedang tidak bisa dipakai")
		return
	}
	defer up.CloseNow()
	down, err := websocket.Accept(w, r, nil)
	if err != nil {
		return
	}
	defer down.CloseNow()
	down.SetReadLimit(256 << 10)

	s.mu.Lock()
	if old := s.talking[l.Device]; old != nil {
		old.stop()
	}
	me := &talk{stop}
	s.talking[l.Device] = me
	s.mu.Unlock()
	defer func() {
		s.mu.Lock()
		defer s.mu.Unlock()
		if s.talking[l.Device] == me {
			delete(s.talking, l.Device)
		}
	}()

	say := func(kind string) {
		t, done := context.WithTimeout(context.Background(), 3*time.Second)
		defer done()
		raw, _ := json.Marshal(map[string]string{"message_type": kind})
		down.Write(t, websocket.MessageText, raw)
	}
	go func() { // ElevenLabs ke HP
		defer stop()
		for {
			_, raw, err := up.Read(ctx)
			if err != nil {
				return
			}
			kind, owner := kindOf(raw)
			if owner {
				s.problem("subtitle", "ElevenLabs menolak: "+kind)
				log.Print("subtitle: ", kind)
				say("service_unavailable")
				return
			}
			if kind == "session_started" {
				s.problem("subtitle", "")
				raw = []byte(`{"message_type":"session_started"}`)
			}
			if down.Write(ctx, websocket.MessageText, raw) != nil {
				return
			}
		}
	}()
	for { // HP ke ElevenLabs; hanya potongan suara yang diteruskan
		_, raw, err := down.Read(ctx)
		if err != nil {
			break
		}
		var in struct {
			Type  string `json:"message_type"`
			Audio string `json:"audio_base_64"`
		}
		if json.Unmarshal(raw, &in) != nil || in.Type != "input_audio_chunk" {
			continue
		}
		n := base64.StdEncoding.DecodedLen(len(in.Audio))
		if n == 0 {
			continue
		}
		if !s.st.listen(l, float64(n)/bytesPerSecond) {
			say("quota_exceeded")
			break
		}
		out, _ := json.Marshal(map[string]any{"message_type": in.Type, "audio_base_64": in.Audio, "commit": false, "sample_rate": 16000})
		if up.Write(ctx, websocket.MessageText, out) != nil {
			break
		}
	}
	up.Close(websocket.StatusNormalClosure, "")
	down.Close(websocket.StatusNormalClosure, "")
}
