#!/usr/bin/env bash
set -euo pipefail
ADB="${ADB:-/opt/homebrew/bin/adb}"
WATCH_MAC="7e:cb:70:1b:10:3b"

# 1. Check if already connected
if "$ADB" devices | awk 'NR>1 && $2=="device"{found=1} END{exit !found}'; then
  "$ADB" devices -l
  exit 0
fi

# 2. Try mDNS TLS auto-connect first
MDNS_ADDR=$("$ADB" mdns services 2>/dev/null | awk '/_adb-tls-connect/{print $3; exit}')
if [ -n "${MDNS_ADDR:-}" ]; then
  echo "Connecting via mDNS: $MDNS_ADDR"
  "$ADB" connect "$MDNS_ADDR" && exit 0
fi

# 3. Fallback: discover current watch IP by MAC address and connect to fixed port 5555
WATCH_IP=$(arp -a | awk -v mac="$WATCH_MAC" 'tolower($0) ~ mac {gsub(/[()]/,"",$2); print $2; exit}')
if [ -n "${WATCH_IP:-}" ]; then
  echo "Connecting via MAC ($WATCH_MAC) -> $WATCH_IP:5555"
  "$ADB" connect "${WATCH_IP}:5555"
  "$ADB" devices -l
else
  echo "Watch ($WATCH_MAC) not found in ARP or mDNS. Wake watch screen or check Wi-Fi/VPN."
  exit 1
fi
