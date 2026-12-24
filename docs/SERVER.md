# Setting up the server

The server is any computer that stays on at home: an old laptop, a mini PC or a
virtual machine. It runs three programs that pass messages along:

```
Nokia phone  <--Wi-Fi-->  gateway  <-->  Synapse  <-->  mautrix-meta  <-->  Messenger
                         port 8090     port 8008       port 29319
```

- **Synapse** is a Matrix server. It stores the chats.
- **mautrix-meta** is the bridge that logs in to Messenger.
- **The gateway** (`gateway/nokiagw.py`) turns all that into small plain-text replies a 2008 phone can handle.

## Before you start

You need:

- A 64-bit Intel or AMD computer with **Debian 13** or a recent Ubuntu LTS, 2 GB of memory or more, and
  a user who can use `sudo`. When installing Debian, choose only "SSH server" and "standard system utilities".
- A fixed address for it in your network. Set a DHCP reservation in your router.
- A 2.4 GHz Wi-Fi network with WPA2 for the phone. The phone can't join 5 GHz or WPA3-only networks.
- A PC with a browser, for logging in to Messenger once.

**About your Messenger account.** The bridge is unofficial. Meta may ask for a captcha or a password reset, or
lock the account, and a permanent ban is possible. Turn on two-factor authentication first, and consider
testing with a second account you already have. Your login and chats will be stored on this server, so
give it a good password.

Run the steps below on the server, for example over SSH, **in one terminal window from step 1 to step 5**, because
later steps use values set in earlier ones. Go one block at a time and stop if you see an error.

If the server is a laptop that should run with its lid closed:

<!-- lid -->
```bash
sudo mkdir -p /etc/systemd/logind.conf.d
sudo tee /etc/systemd/logind.conf.d/lid.conf >/dev/null <<'EOF'
[Login]
HandleLidSwitch=ignore
HandleLidSwitchExternalPower=ignore
HandleLidSwitchDocked=ignore
EOF
sudo systemctl mask sleep.target suspend.target hibernate.target hybrid-sleep.target
sudo reboot
```

## 1. Choose the names

`DOMAIN` is the name of your Matrix server. It is only used inside your home, so it doesn't have to exist on the
internet, but **it can't be changed later**. `MXUSER` is the Matrix user you will create, in lowercase letters.

```bash
DOMAIN=nokia.home.arpa
MXUSER=me
```

## 2. Install Synapse

<!-- packages -->
```bash
sudo apt update
sudo apt install -y lsb-release wget curl openssl git postgresql ffmpeg python3-pil
sudo wget -O /usr/share/keyrings/matrix-org-archive-keyring.gpg https://packages.matrix.org/debian/matrix-org-archive-keyring.gpg
echo "deb [signed-by=/usr/share/keyrings/matrix-org-archive-keyring.gpg] https://packages.matrix.org/debian/ $(lsb_release -cs) main" | sudo tee /etc/apt/sources.list.d/matrix-org.list
sudo apt update
```

Now install it. When it asks for the server name, enter the same name as `DOMAIN` above.

<!-- packages -->
```bash
sudo apt install matrix-synapse-py3
```

Create its database and settings. The passwords are made up for you.

```bash
DBPASS=$(openssl rand -hex 24)
REGSECRET=$(openssl rand -hex 32)
sudo -u postgres psql -c "CREATE USER synapse_user PASSWORD '$DBPASS'"
sudo -u postgres createdb --encoding=UTF8 --locale=C --template=template0 --owner=synapse_user synapse
sudo tee /etc/matrix-synapse/conf.d/local.yaml >/dev/null <<EOF
database:
  name: psycopg2
  args:
    user: synapse_user
    password: "$DBPASS"
    dbname: synapse
    host: localhost
    cp_min: 5
    cp_max: 10
registration_shared_secret: "$REGSECRET"
enable_registration: false
federation_domain_whitelist: []
EOF
sudo chown root:matrix-synapse /etc/matrix-synapse/conf.d/local.yaml
sudo chmod 640 /etc/matrix-synapse/conf.d/local.yaml
sudo systemctl restart matrix-synapse
```

The empty `federation_domain_whitelist` keeps your server from talking to other Matrix servers.

Wait 15 seconds and check it. You should see `active` and a line of JSON.

```bash
systemctl is-active matrix-synapse; curl http://localhost:8008/_matrix/client/versions; echo
```

Create your Matrix user. Choose a password and remember it. You need it twice later.

<!-- user -->
```bash
sudo register_new_matrix_user -c /etc/matrix-synapse/conf.d/local.yaml -u "$MXUSER" -a http://localhost:8008
```

## 3. Install the Messenger bridge

Create its database and download it:

```bash
BRPASS=$(openssl rand -hex 24)
DPTOKEN=$(openssl rand -hex 32)
sudo -u postgres psql -c "CREATE USER mautrix_meta PASSWORD '$BRPASS'"
sudo -u postgres createdb --encoding=UTF8 --locale=C --template=template0 --owner=mautrix_meta mautrix_meta
sudo adduser --system --home /opt/mautrix-meta mautrix-meta
sudo wget -O /opt/mautrix-meta/mautrix-meta https://github.com/mautrix/meta/releases/latest/download/mautrix-meta-amd64
sudo chmod 755 /opt/mautrix-meta/mautrix-meta
```

Make its config file and fill in your names:

```bash
sudo -u mautrix-meta sh -c 'cd /opt/mautrix-meta && ./mautrix-meta -e'
sudo sed -i -e "s|\"example.com\": user|\"$DOMAIN\": user|" \
    -e "s|@admin:example.com|@$MXUSER:$DOMAIN|" \
    -e "s|postgres://user:password@host/database|postgres://mautrix_meta:$BRPASS@localhost/mautrix_meta|" \
    -e "s|http://example.localhost:8008|http://localhost:8008|" \
    -e "s|domain: example.com|domain: $DOMAIN|" \
    -e "s|example.com: as_token:foobar|$DOMAIN: as_token:$DPTOKEN|" /opt/mautrix-meta/config.yaml
```

Switch on the settings the phone app relies on, which are off by default:

```bash
sudo sed -i -E 's/^( *(enable_send_state_requests|message_status_events|bridge_matrix_leave)): false/\1: true/' /opt/mautrix-meta/config.yaml
sudo sed -i '/^backfill:/,/^[^ ]/ s/^    enabled: false/    enabled: true/' /opt/mautrix-meta/config.yaml
sudo grep -E '^ *(enable_send_state_requests|message_status_events|bridge_matrix_leave):' /opt/mautrix-meta/config.yaml
sudo grep -A 3 '^backfill:' /opt/mautrix-meta/config.yaml
```

The first three lines and the `enabled` line should all say `true`.

| Setting | What it is for |
|---|---|
| `enable_send_state_requests`, `message_status_events` | Naming and changing groups from the phone |
| `bridge_matrix_leave` | Leaving a group from the phone. Leaving a chat's room in any Matrix client then also leaves the Messenger group. |
| `backfill` | Fetches earlier messages, and the ones missed while the server was off |

## 4. Connect the bridge to Synapse

The second file (`doublepuppet.yaml`) makes messages you send from the normal Messenger app show up as yours.

```bash
sudo chown mautrix-meta /opt/mautrix-meta/config.yaml
sudo chmod 600 /opt/mautrix-meta/config.yaml
sudo -u mautrix-meta sh -c 'cd /opt/mautrix-meta && ./mautrix-meta -g'
sudo cp /opt/mautrix-meta/registration.yaml /etc/matrix-synapse/meta-registration.yaml
sudo tee /etc/matrix-synapse/doublepuppet.yaml >/dev/null <<EOF
id: doublepuppet
url:
as_token: $DPTOKEN
hs_token: $(openssl rand -hex 32)
sender_localpart: $(openssl rand -hex 16)
rate_limited: false
namespaces:
  users:
    - regex: '@.*:${DOMAIN//./\\.}'
      exclusive: false
EOF
sudo tee /etc/matrix-synapse/conf.d/bridges.yaml >/dev/null <<'EOF'
app_service_config_files:
  - /etc/matrix-synapse/meta-registration.yaml
  - /etc/matrix-synapse/doublepuppet.yaml
EOF
sudo chown root:matrix-synapse /etc/matrix-synapse/meta-registration.yaml /etc/matrix-synapse/doublepuppet.yaml
sudo chmod 640 /etc/matrix-synapse/meta-registration.yaml /etc/matrix-synapse/doublepuppet.yaml
sudo systemctl restart matrix-synapse
```

Start the bridge, now and at every boot:

```bash
sudo tee /etc/systemd/system/mautrix-meta.service >/dev/null <<'EOF'
[Unit]
Description=mautrix-meta bridge
Wants=network-online.target
After=network-online.target postgresql.service matrix-synapse.service

[Service]
Type=exec
User=mautrix-meta
WorkingDirectory=/opt/mautrix-meta
ExecStart=/opt/mautrix-meta/mautrix-meta
Restart=on-failure
RestartSec=30s
NoNewPrivileges=true

[Install]
WantedBy=multi-user.target
EOF
sudo systemctl daemon-reload
sudo systemctl enable --now mautrix-meta
```

Wait 20 seconds and check. You should see `active` twice and `Bridge started` in the log. A 403 error about
the bot's own profile picture is harmless.

```bash
systemctl is-active matrix-synapse mautrix-meta; sudo journalctl -u mautrix-meta -n 15 --no-pager -o cat
```

## 5. Log in to Messenger

1. **On your PC, open a tunnel to Synapse** and leave the window open. Use your own user name on the server and
   its address. Windows has the `ssh` command too, in PowerShell.
   ```
   ssh -L 8008:localhost:8008 USER@SERVER-ADDRESS
   ```
   In PuTTY it is under Connection > SSH > Tunnels: source port `8008`, destination `localhost:8008`, then Add.
2. **Install [Element Desktop](https://element.io/download)**, choose Sign in, change the homeserver to
   `http://localhost:8008` and use the Matrix user from step 2.
3. **Create a private room with encryption off** and invite `@facebookbot:nokia.home.arpa` (with your own
   `DOMAIN`). The bot should join and say hello. Encryption can't be turned off again later, and the bot can't
   read encrypted rooms in this setup.
4. **Get your cookies.** In a private browser window, log in to facebook.com. Press F12 and open
   Application > Cookies (in Firefox: Storage > Cookies). Copy the values of `datr`, `c_user`, `sb` and `xs`.
5. **Send `login facebook` to the bot**, and when it asks, this line with your values:
   ```
   {"datr":"...","c_user":"...","sb":"...","xs":"..."}
   ```
6. **Close the private window without logging out**, because logging out cancels the cookies.

These cookies give full access to your Facebook account. Never paste them anywhere except to your own bot.
The bridge's own [login guide](https://docs.mau.fi/bridges/go/meta/authentication.html) has other ways to log in.

Your recent chats should now appear in Element. Accept the invites if there are any, and send a test message each way.

## 6. Install the gateway

Get the files from this repository, install the gateway and log it in. It asks for the Matrix user and password from
step 2, not your Facebook ones. They are only used once, and the password isn't saved.

<!-- clone -->
```bash
git clone https://github.com/joemama2138/symbian-messenger.git
cd symbian-messenger
```

```bash
sudo install -D -m 755 gateway/nokiagw.py /opt/nokiagw/nokiagw.py
sudo python3 /opt/nokiagw/nokiagw.py setup
```

```bash
sudo cp gateway/nokiagw.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now nokiagw
```

Wait 5 seconds and check. You should see `active`, `Pillow resizes the photos` and `connected to Matrix, N chats`.

```bash
systemctl is-active nokiagw; sudo journalctl -u nokiagw -n 10 --no-pager
```

Show your 16-digit key. The phone needs it. Treat it like a password, because it opens all your chats.

```bash
sudo python3 /opt/nokiagw/nokiagw.py show-key
```

Test it from your PC: open `http://SERVER-ADDRESS:8090/` in a browser, enter the key and press **Load chats**.
When that works, [install the app on the phone](../README.md#install-it-on-the-phone).

## Security

- The phone can't do modern encryption, so **messages and the key travel unencrypted over your Wi-Fi**. Anyone who can
  capture traffic in your network could read them.
- **Never forward port 8090 on your router.** The gateway refuses addresses from outside private networks, but it isn't
  built to face the internet.
- Don't share `/etc/nokiagw`, `/opt/mautrix-meta/config.yaml` or `/etc/matrix-synapse`. They hold passwords and tokens.

## Updating

Gateway: run `git pull` in the `symbian-messenger` folder, then

```
sudo install -m 755 gateway/nokiagw.py /opt/nokiagw/nokiagw.py && sudo systemctl restart nokiagw
```

Bridge: Messenger changes often, so update it when something stops working.

```
sudo systemctl stop mautrix-meta
sudo wget -O /opt/mautrix-meta/mautrix-meta https://github.com/mautrix/meta/releases/latest/download/mautrix-meta-amd64
sudo systemctl start mautrix-meta
```

Synapse updates together with the rest of the system: `sudo apt update && sudo apt upgrade`.

## When something doesn't work

| Problem | What to try |
|---|---|
| The phone gets no answer | Is it on the same Wi-Fi? Does `http://SERVER-ADDRESS:8090/` open on a PC? Guest networks often block other devices. |
| "The gateway lost its Matrix login" | Run `sudo python3 /opt/nokiagw/nokiagw.py setup` again, then `sudo systemctl restart nokiagw`. The key stays the same. |
| No chats in the list | Do they show in Element? If not, the bridge has the problem: `sudo journalctl -u mautrix-meta -n 50 --no-pager -o cat` |
| Group messages are missing in Element too | Check that `backfill` is on (step 3), then `sudo systemctl restart mautrix-meta`. |
| Groups can't be renamed or left | Check the settings in step 3, then restart the bridge. |
| Videos don't convert | `sudo apt install ffmpeg` |
| Photos load slowly, or don't zoom | `sudo apt install python3-pil && sudo systemctl restart nokiagw` |

Remove names, messages and long tokens from logs before you post them anywhere.
