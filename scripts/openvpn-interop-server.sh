#!/usr/bin/env bash
# Starts reference OpenVPN 2.6 servers for the client interoperability test.
#
# Usage: sudo scripts/openvpn-interop-server.sh <work-dir>
#
# Three servers cover the supported feature matrix:
#   A  UDP 11194  tls-crypt   client certificate (RSA PKCS#1)  AES-256-GCM  subnet
#   B  TCP 11195  tls-auth    certificate (EC SEC1) + password  ChaCha20     reneg 20 s
#   C  UDP 11196  no wrapper  password only                     AES-128-GCM  net30 + compress stub-v2
# Client profiles are written to <work-dir>/clients/*.ovpn and the expected
# gateway of each one to <work-dir>/clients/*.gateway.
# The test certificates and keys are generated here, used only by this test and never shipped.
set -euo pipefail

WORK="${1:?work directory required}"
mkdir -p "$WORK/clients"
cd "$WORK"

openssl req -x509 -newkey rsa:2048 -nodes -days 7 -subj "/CN=Nexora Interop CA" \
  -addext "basicConstraints=critical,CA:TRUE" -addext "keyUsage=critical,keyCertSign,cRLSign" \
  -keyout ca.key -out ca.crt 2>/dev/null

issue() { # name subject eku keyfile
  openssl req -new -key "$4" -subj "/CN=$2" -out "$1.csr" 2>/dev/null
  printf 'basicConstraints=CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nextendedKeyUsage=%s\n' "$3" > "$1.ext"
  openssl x509 -req -in "$1.csr" -CA ca.crt -CAkey ca.key -CAcreateserial -days 7 -extfile "$1.ext" -out "$1.crt" 2>/dev/null
}

openssl genrsa -out server.key 2048 2>/dev/null
issue server "nexora-server" serverAuth server.key
openssl genrsa -traditional -out client-rsa.key 2048 2>/dev/null
issue client-rsa "client-rsa" clientAuth client-rsa.key
openssl ecparam -name prime256v1 -genkey -noout -out client-ec.key 2>/dev/null
issue client-ec "client-ec" clientAuth client-ec.key

openvpn --genkey secret tls-crypt.key
openvpn --genkey secret tls-auth.key

cat > checkpw.sh <<'EOF'
#!/bin/sh
user=$(sed -n 1p "$1")
pass=$(sed -n 2p "$1")
[ "$user" = "nexora" ] && [ "$pass" = "tunnel-test" ] && exit 0
exit 1
EOF
chmod 755 checkpw.sh

common() {
  cat <<EOF
dev tun
ca $WORK/ca.crt
cert $WORK/server.crt
key $WORK/server.key
dh none
keepalive 5 30
verb 3
EOF
}

{ common; cat <<EOF
port 11194
proto udp
server 10.81.0.0 255.255.255.0
topology subnet
tls-crypt $WORK/tls-crypt.key
data-ciphers AES-256-GCM:AES-128-GCM
EOF
} > server-a.conf

{ common; cat <<EOF
port 11195
proto tcp
server 10.82.0.0 255.255.255.0
topology subnet
tls-auth $WORK/tls-auth.key 0
auth SHA256
data-ciphers CHACHA20-POLY1305
reneg-sec 20
script-security 2
auth-user-pass-verify $WORK/checkpw.sh via-file
EOF
} > server-b.conf

{ common; cat <<EOF
port 11196
proto udp
server 10.83.0.0 255.255.255.0
topology net30
data-ciphers AES-128-GCM
allow-compression yes
compress stub-v2
push "compress stub-v2"
verify-client-cert none
username-as-common-name
script-security 2
auth-user-pass-verify $WORK/checkpw.sh via-file
EOF
} > server-c.conf

for name in a b c; do
  openvpn --config "server-$name.conf" --daemon "ovpn-$name" --log "$WORK/server-$name.log" \
    --writepid "$WORK/server-$name.pid"
done

block() { printf '<%s>\n%s\n</%s>\n' "$1" "$(cat "$2")" "$1"; }

{ cat <<EOF
client
dev tun
proto udp
remote 127.0.0.1 11194
nobind
remote-cert-tls server
verify-x509-name nexora-server name
data-ciphers AES-256-GCM
EOF
  block ca ca.crt; block cert client-rsa.crt; block key client-rsa.key; block tls-crypt tls-crypt.key
} > clients/a-udp-tls-crypt.ovpn
echo 10.81.0.1 > clients/a-udp-tls-crypt.gateway

{ cat <<EOF
client
dev tun
remote 127.0.0.1 11195 tcp
auth SHA256
key-direction 1
remote-cert-tls server
auth-user-pass
EOF
  block ca ca.crt; block cert client-ec.crt; block key client-ec.key; block tls-auth tls-auth.key
} > clients/b-tcp-tls-auth.ovpn
echo 10.82.0.1 > clients/b-tcp-tls-auth.gateway

{ cat <<EOF
client
dev tun
proto udp
remote 127.0.0.1 11196
compress
data-ciphers AES-128-GCM
auth-user-pass
EOF
  block ca ca.crt
} > clients/c-udp-password.ovpn
echo 10.83.0.1 > clients/c-udp-password.gateway

sleep 3
for name in a b c; do
  if ! kill -0 "$(cat "server-$name.pid")" 2>/dev/null; then
    echo "server $name failed to start" >&2
    cat "server-$name.log" >&2
    exit 1
  fi
done
echo "OpenVPN interop servers ready in $WORK"
