package main

import (
	"crypto/ecdsa"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/hex"
	"errors"
	"math/big"
	"strings"
	"time"
	"unicode"
)

// Bentuk kode lisensi harus sama persis dengan LicenseCode.kt di aplikasi:
// Isi versi 1 memuat ID HP; versi 2 (tanpa ID HP) memuat nomor acak, lalu terkunci ke HP pertama yang menukarkannya.
// OPL1- lalu 14 byte isi dan 64 byte tanda tangan ECDSA P-256 (r dan s), dalam Base32 Crockford.

const (
	alphabet   = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
	epochDay   = 20454 // 1 Januari 2026, dihitung dari 1 Januari 1970
	payloadLen = 14
	codeChars  = 125
)

const (
	planMonth    = 1
	planYear     = 2
	planLifetime = 3
)

type License struct {
	Plan    int
	Voucher bool   // tanpa ID HP: Device, Start, dan Days yang berlaku diisi dari catatan server
	Device  string // OPL-XXXX-XXXX-XXXX
	Start   int    // hari sejak 1970
	Days    int    // 0 = selamanya
	ID      string // sama untuk kode yang isinya sama, walau dibuat dua kali
	Store   bool   // dibeli lewat Google Play
	until   time.Time
}

var errCode = errors.New("kode lisensi tidak dikenali")

func plain(c rune) rune {
	switch c {
	case 'O':
		return '0'
	case 'I', 'L':
		return '1'
	}
	return c
}

func parsePublicKey(text string) (*ecdsa.PublicKey, error) {
	raw, err := base64.StdEncoding.DecodeString(strings.Join(strings.Fields(text), ""))
	if err != nil {
		return nil, errors.New("kunci publik bukan base64")
	}
	k, err := x509.ParsePKIXPublicKey(raw)
	if err != nil {
		return nil, errors.New("kunci publik tidak terbaca")
	}
	ec, ok := k.(*ecdsa.PublicKey)
	if !ok || ec.Curve.Params().BitSize != 256 {
		return nil, errors.New("kunci publik bukan ECDSA P-256")
	}
	return ec, nil
}

func readLicense(message string, key *ecdsa.PublicKey) (License, error) {
	if key == nil || len(message) > 4000 {
		return License{}, errCode
	}
	text := strings.ToUpper(message)
	at := strings.Index(text, "OPL1-")
	if at < 0 {
		return License{}, errCode
	}
	out := make([]byte, 0, 78)
	var buffer uint32
	bits, n := 0, 0
	for _, c := range text[at+4:] {
		if !unicode.IsLetter(c) && !unicode.IsDigit(c) {
			continue
		}
		i := strings.IndexRune(alphabet, plain(c))
		if i < 0 {
			return License{}, errCode
		}
		buffer = buffer<<5 | uint32(i)
		bits += 5
		if bits >= 8 && len(out) < 78 {
			bits -= 8
			out = append(out, byte(buffer>>bits))
			buffer &= 1<<bits - 1
		}
		if n++; n == codeChars {
			break
		}
	}
	if n != codeChars || len(out) != 78 {
		return License{}, errCode
	}
	p := out[:payloadLen]
	hash := sha256.Sum256(p)
	r, s := new(big.Int).SetBytes(out[14:46]), new(big.Int).SetBytes(out[46:78])
	if !ecdsa.Verify(key, hash[:], r, s) || p[0] < 1 || p[0] > 2 || p[1] < planMonth || p[1] > planLifetime {
		return License{}, errCode
	}
	var device uint64
	for _, b := range p[2:10] {
		device = device<<8 | uint64(b)
	}
	dev := deviceText(device)
	if p[0] == 2 {
		dev = ""
	}
	return License{
		Plan: int(p[1]), Voucher: p[0] == 2, Device: dev,
		Start: epochDay + int(p[10])<<8 + int(p[11]), Days: int(p[12])<<8 + int(p[13]),
		ID: hex.EncodeToString(hash[:8]),
	}, nil
}

func deviceText(v uint64) string {
	var b [12]byte
	for i := range b {
		b[i] = alphabet[v>>(5*(11-i))&31]
	}
	return "OPL-" + string(b[:4]) + "-" + string(b[4:8]) + "-" + string(b[8:])
}

// findDevice mencari ID HP di dalam teks apa pun, misalnya pesan WhatsApp pembeli.
func findDevice(text string) string {
	up := strings.ToUpper(text)
	for from := 0; ; {
		i := strings.Index(up[from:], "OPL")
		if i < 0 {
			return ""
		}
		at := from + i + 3
		var b []rune
		for _, c := range up[at:] {
			if c == '-' || c == ' ' {
				continue
			}
			if strings.IndexRune(alphabet, plain(c)) < 0 || len(b) == 13 {
				break
			}
			b = append(b, plain(c))
		}
		if len(b) == 12 {
			s := string(b)
			return "OPL-" + s[:4] + "-" + s[4:8] + "-" + s[8:]
		}
		from = at
	}
}

// ended: masih diberi kelonggaran satu hari karena zona waktu HP dan server bisa berbeda.
func (l License) ended(today int) bool { return l.Days != 0 && l.Start+l.Days < today }

// period: paket 1 Bulan dan 1 Tahun mendapat kuota baru tiap 30 hari; Selamanya hanya sekali.
func (l License) period(today int) int {
	if l.Plan == planLifetime || today < l.Start {
		return 0
	}
	return (today - l.Start) / 30
}
