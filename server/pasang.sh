#!/bin/bash
# Pemasang server AI OPhoneLive untuk Ubuntu/Debian. Jalankan sebagai root: bash pasang.sh
# Dijalankan lagi = memperbarui program; data, kuota, dan API key tidak hilang.
set -e
cd "$(dirname "$0")"
[ "$(id -u)" = 0 ] || { echo "Jalankan sebagai root: sudo bash pasang.sh"; exit 1; }
command -v systemctl >/dev/null || { echo "Server ini tidak memakai systemd, jadi pemasang ini tidak bisa dipakai."; exit 1; }
case "$(uname -m)" in x86_64) B=ophonelive-ai-amd64 ;; aarch64) B=ophonelive-ai-arm64 ;; *) echo "Jenis prosesor $(uname -m) belum didukung."; exit 1 ;; esac
[ -f "$B" ] || { echo "File $B tidak ada di folder ini."; exit 1; }
D=/var/lib/ophonelive

if [ ! -f $D/data.json ]; then
  # Port 80 dan 443 dipakai untuk HTTPS dan sertifikatnya.
  USED=$(ss -Hltnp '( sport = :80 or sport = :443 )' 2>/dev/null || true)
  if [ -n "$USED" ]; then
    echo "Port 80 atau 443 sudah dipakai program lain:"; echo "$USED"
    echo "Pemasangan dihentikan, tidak ada yang diubah. Kirim tulisan di atas ke Claude."; exit 1
  fi
  read -rp "Domain untuk server ini (contoh: ai.namadomain.com): " DOMAIN
  DOMAIN=$(printf %s "$DOMAIN" | tr -d '[:space:]' | sed 's#^https\?://##; s#/.*##')
  IP=$(getent ahostsv4 "$DOMAIN" | awk 'NR==1{print $1}' || true)
  if [ -z "$IP" ]; then echo "Domain $DOMAIN belum mengarah ke mana pun. Isi dulu DNS-nya (A record), tunggu beberapa menit, lalu ulangi."; exit 1; fi
  if ! hostname -I | tr ' ' '\n' | grep -qxF "$IP"; then
    echo "Domain $DOMAIN mengarah ke $IP, tapi IP server ini: $(hostname -I)"
    read -rp "Tetap lanjut? (y/n) " A; [ "$A" = y ] || exit 1
  fi
  while :; do
    read -rsp "Buat kata sandi untuk halaman pengaturan (minimal 10 huruf atau angka, tidak terlihat saat diketik): " P1; echo
    read -rsp "Ulangi kata sandinya: " P2; echo
    [ "$P1" = "$P2" ] || { echo "Tidak sama. Coba lagi."; continue; }
    [ ${#P1} -ge 10 ] || { echo "Terlalu pendek. Coba lagi."; continue; }
    break
  done
fi

id ophonelive >/dev/null 2>&1 || useradd --system --home-dir $D --shell /usr/sbin/nologin ophonelive
install -m 755 "$B" /usr/local/bin/ophonelive-ai.baru && mv /usr/local/bin/ophonelive-ai.baru /usr/local/bin/ophonelive-ai
install -d -m 700 -o ophonelive -g ophonelive $D
if [ -n "$DOMAIN" ]; then
  printf '%s\n%s\n' "$DOMAIN" "$P1" | runuser -u ophonelive -- /usr/local/bin/ophonelive-ai -data $D/data.json setup
  unset P1 P2
fi
cat > /etc/systemd/system/ophonelive-ai.service <<'U'
[Unit]
Description=Server AI OPhoneLive
After=network-online.target
Wants=network-online.target

[Service]
User=ophonelive
ExecStart=/usr/local/bin/ophonelive-ai -data /var/lib/ophonelive/data.json
Restart=always
RestartSec=3
AmbientCapabilities=CAP_NET_BIND_SERVICE
CapabilityBoundingSet=CAP_NET_BIND_SERVICE
NoNewPrivileges=yes
ProtectSystem=strict
ProtectHome=yes
PrivateTmp=yes
PrivateDevices=yes
ReadWritePaths=/var/lib/ophonelive
MemoryMax=300M

[Install]
WantedBy=multi-user.target
U
if command -v ufw >/dev/null && ufw status | grep -q "Status: active"; then ufw allow 80/tcp >/dev/null; ufw allow 443/tcp >/dev/null; echo "Port 80 dan 443 dibuka di firewall."; fi
systemctl daemon-reload && systemctl enable -q ophonelive-ai && systemctl restart ophonelive-ai
sleep 2
if systemctl is-active -q ophonelive-ai; then
  H=$(grep -o '"domain": *"[^"]*"' $D/data.json | head -1 | cut -d'"' -f4)
  echo; echo "Selesai. Buka di browser: https://$H/admin"
  echo "Pembukaan pertama bisa makan waktu sampai satu menit, karena sertifikat HTTPS-nya dibuat dulu."
else
  echo "Server belum mau berjalan. Kirim tulisan ini ke Claude:"; journalctl -u ophonelive-ai -n 15 --no-pager; exit 1
fi
