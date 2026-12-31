// Provider tiruan untuk uji emulator: DeepSeek dan ElevenLabs. /mode?x=down mematikan keduanya.
package main

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"

	"github.com/coder/websocket"
)

var mode = ""

func main() {
	http.HandleFunc("/mode", func(w http.ResponseWriter, r *http.Request) { mode = r.URL.Query().Get("x"); fmt.Println("MODE", mode) })
	http.HandleFunc("/chat/completions", func(w http.ResponseWriter, r *http.Request) {
		raw, _ := io.ReadAll(r.Body)
		fmt.Println("AI", r.Header.Get("Authorization"), len(raw))
		if mode == "down" { w.WriteHeader(402); return }
		c := `{"titles":["Judul dari server","Judul kedua"],"description":"Keterangan.","hashtags":["#uji"]}`
		json.NewEncoder(w).Encode(map[string]any{"choices": []any{map[string]any{"message": map[string]string{"content": c}, "finish_reason": "stop"}}})
	})
	http.HandleFunc("/v1/speech-to-text/realtime", func(w http.ResponseWriter, r *http.Request) {
		fmt.Println("EL", r.Header.Get("Xi-Api-Key"), r.URL.RawQuery)
		if mode == "down" { w.WriteHeader(401); return }
		c, err := websocket.Accept(w, r, nil)
		if err != nil { return }
		c.Write(r.Context(), 1, []byte(`{"message_type":"session_started"}`))
		for n := 1; ; n++ {
			_, raw, err := c.Read(r.Context())
			if err != nil { fmt.Println("EL tutup setelah", n-1); return }
			if n == 1 { fmt.Println("EL pertama", strings.TrimSpace(string(raw[:min(len(raw), 120)]))) }
			if n%50 == 26 { c.Write(r.Context(), 1, []byte(`{"message_type":"committed_transcript","text":"Teks dari server AI bawaan"}`)) }
		}
	})
	fmt.Println(http.ListenAndServe("127.0.0.1:8199", nil))
}
