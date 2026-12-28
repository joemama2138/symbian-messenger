# Using Messenger away from home

The phone can reach your server over mobile data or any Wi-Fi, encrypted with HTTPS. Do this after everything in
[SERVER.md](SERVER.md) works at home.

```
Nokia phone  <--HTTPS-->  router  <-->  Caddy  <--HTTP, only inside the server-->  gateway
             internet    port 443      port 443                                   port 8090
```

**Never forward port 8090.** It isn't encrypted. Only port 443 is opened, and it leads to
[Caddy](https://caddyserver.com), which adds the encryption.

## You need

- **The TLS mod on the phone**, from [nnproject.cc/tls](https://nnproject.cc/tls/), installed with its "CA certificates"
  option. Without the certificates the phone can't tell your server from an impostor. The phone's date must be right.
- **A public address.** The WAN (Internet) address on your router's status page must be the same as the one that
  [ifconfig.me](https://ifconfig.me/ip) shows on a PC at home. If they differ, your provider shares one address between
  customers. Ask them for a public IPv4 address, because port forwarding can't work without one.
- Version 1.2.0 or newer of the app, and the gateway from the same version or newer.

## 1. Get a name

Sign in at [duckdns.org](https://www.duckdns.org), add a domain and note its name and your token. Then, on the server,
fill in both. This keeps the name pointing to your home when your address changes.

```bash
NAME=your-name
TOKEN=your-token
```

```bash
sudo apt install -y curl cron
echo "url = \"https://www.duckdns.org/update?domains=$NAME&token=$TOKEN&ip=\"" | sudo install -m 600 /dev/stdin /etc/duckdns.conf
echo '*/5 * * * * root curl -fsS -m 30 -o /dev/null -K /etc/duckdns.conf' | sudo tee /etc/cron.d/duckdns
sudo curl -sS -K /etc/duckdns.conf; echo
```

The last command should print `OK`. `KO` means that the name or the token is wrong.

## 2. Forward one port

In your router, forward **TCP port 443** to port 443 of the server, and nothing else.

## 3. Install Caddy

If the first command prints a line, another program already uses the port and has to go first.

```bash
sudo ss -ltnp | grep ':443 '
sudo apt install -y caddy
```

```bash
sudo tee /etc/caddy/Caddyfile >/dev/null <<EOF
{
	key_type rsa2048
	servers {
		protocols h1
	}
}
$NAME.duckdns.org {
	tls {
		protocols tls1.2 tls1.2
		issuer acme {
			disable_http_challenge
		}
	}
	reverse_proxy 127.0.0.1:8090
}
EOF
sudo systemctl restart caddy
```

Caddy gets a free certificate from Let's Encrypt and renews it by itself. Wait a minute and check:

```bash
sudo journalctl -u caddy --no-pager -o cat | grep -E 'obtained|error' | tail -n 5
```

You should see `certificate obtained successfully`. Then open `https://your-name.duckdns.org/` on another phone **with its
Wi-Fi off**. `ERR key wrong or missing key` is the right answer: the server works and lets nobody in without the key.

## 4. Set up the phone

In the app's settings, change the gateway address to `https://your-name.duckdns.org`. The key stays the same.
The same address should work at home too. If it only works on mobile data, your router can't lead its own network
back in ("NAT loopback" or "hairpin NAT"); look for that setting, or for a way to give the name the server's home
address in the router's DNS.

## Why these settings

- **`protocols tls1.2 tls1.2`**: with TLS 1.3, the phone's TLS mod (its source of late 2026, with Mbed TLS 3.4.1) can send
  a piece of an upload twice when a session ticket arrives in between. TLS 1.2 has no tickets at that point, and is still secure.
- **`key_type rsa2048`**: the phone has to check three signatures for each new connection. That is much less work for RSA
  than for the elliptic curves Caddy would use otherwise.
- The app writes 2 KB at a time, because the mod makes records that are too long out of full 16 KB writes in TLS 1.3.

## Security

- Certificates are listed publicly, so strangers will find the name and try it. All they get is an error, and after 10 wrong keys
  in a minute the gateway ignores an address for up to a minute. Other addresses, such as your phone's, are not affected.
- The key opens all your chats. If the phone is lost, stop the outside access with `sudo systemctl disable --now caddy`,
  then make a new key. `setup` asks for the Matrix login again:
  ```
  sudo sed -i 's/"key": "[0-9]*"/"key": ""/' /etc/nokiagw/config.json
  sudo python3 /opt/nokiagw/nokiagw.py setup && sudo systemctl restart nokiagw
  sudo python3 /opt/nokiagw/nokiagw.py show-key
  ```
- Keep the server updated: `sudo apt update && sudo apt upgrade`.

To close the access from outside, remove the forwarded port in the router and run `sudo systemctl disable --now caddy`.
