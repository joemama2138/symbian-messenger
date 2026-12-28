# Symbian Messenger
<img src="docs/screenshots/messenger-icon-1024.png" alt="Icon" width="128">
Facebook Messenger client for Symbian s60v3. Utilizing a local gateway server and a J2ME app on the phone.

![The chat list](docs/screenshots/chats.png) ![A chat](docs/screenshots/chat.png)

This is an unofficial hobby project. It is not affiliated with or endorsed by Meta or Nokia.


## What works

* ✅ Chats
    * Starting new chats

* ✅ Group chats
    * Leaving 
    * Creating 
    * Removing members
    * Adding members
    * Renaming

* ✅ Receiving and sending videos and photos

* ✅ Profile pictures and groupchat pictures

* ✅ Reacting and replying to messages (18 reactions)

* ✅ Unsending messages



## What doesnt work

* ❌ Calls

* ❌ Nicknames

* ❌ Sending stickers

* ❌ Playing GIFs (only static image is visible)
## Features

- App color options
- Polish and English T9 dictionary
- Custom media picker


## The server
### If you have already set up the server and want to add external acces visit [docs/REMOTE.md](docs/REMOTE.md) for setting up remote acces over HTTPS!
The server doesn't have to be too powerful. The more efficient the better. (For my setup i used an old laptop with 8Gb ram and a 4-core cpu)

The communication diagram

```
Nokia phone  <--Wi-Fi-->  gateway  <-->  Synapse  <-->  mautrix-meta  <-->  Messenger
                         port 8090     port 8008       port 29319
```
- **Synapse** is a Matrix server. It stores the chats.
- **mautrix-meta** is the bridge to messenger.
- **The gateway** (`gateway/nokiagw.py`) sends the chats and operations to the phone via plain text over http.
## The setup
### 1. Set up the server

Follow **[docs/SERVER.md](docs/SERVER.md)**. At the end you have the server's address, such as `192.168.1.10:8090`,
and a 16-digit key.

## 2. Install the app on the phone
1. Have TLS mod installed as said in [docs/REMOTE.md](docs/REMOTE.md).

* The app is unsigned, so the phone may treat it as not safe. Enable installing all apps in Symbian's app manager. (if it still refuses to install, hack the phone)

* The app is J2ME midlet and on Symbian may display annoying prompts when accesing/reading user data or network, its better to do the java permission hack and allow everytime in the app manager.

To install the app, download the **.jar** file from the [latest release](https://github.com/joemama2138/symbian-messenger/releases/latest) and transfer it to the phone. Then follow the installation process. At the first start, type the gateway address and the 16-digit key, and choose **Save and test**.

If updating install over the previous version and select to keep the app files so you dont have to type the 16-digit key or the gateway ip again.
## Using it

| Key | In a chat |
|---|---|
| Up, down | Move from message to message |
| Centre | Send what you typed. With an empty box: reply or react to the selected message, or open its photo or video |
| Left function key | Menu: send a photo or video, reply, react, unsend, group settings, full screen editor |
| Right function key | Back, or cancel a reply |
| Number keys | T9: press each key once per letter |
| `*` | Next matching word |
| `0` | Space |
| `#` | Capitals. Twice quickly: T9 on or off, for spelling a new word |
| `C` | Delete |

**No sound in videos?** The phone mutes Java apps while **Warning tones** are off in its profile. Turn them on, or set
**Settings > Video player** to RealPlayer.

Other choices, such as colours, text size, alerts, read receipts and the T9 language, are in the **Settings** of the chat list.
**Settings > Speed report** shows what takes long on your phone.
## Privacy

The phone only talks to your own gateway, and your Messenger login stays on the server. The Wi-Fi traffic between phone and
gateway is **not encrypted** beyond your Wi-Fi password, so never open its port to the internet. To use the app away from home,
add HTTPS as in **[docs/REMOTE.md](docs/REMOTE.md)**.
Photos are sent as they are, including any location the camera saved in them.
## Building the app

You need a JDK, ecj 3.16, ProGuard 6 and three API jars. On Debian or Ubuntu:

```
sudo apt install default-jdk-headless libecj-java proguard-cli curl
mkdir -p ~/lib && cd ~/lib
for p in cldcapi11 midpapi20 microemu-jsr-75; do
    curl -fO https://repo1.maven.org/maven2/org/microemu/$p/2.0.4/$p-2.0.4.jar
done
```

Then run `app/build.sh`. The result is in `app/dist`. To have your own address filled in on the phone, use
`GATEWAY=192.168.1.10:8090 app/build.sh`.

| Folder | Contents |
|---|---|
| `app/` | The phone app in Java, its pictures and dictionaries, and the scripts that make them |
| `gateway/` | The gateway, one Python file with no required libraries. The protocol is described at its top. |
| `docs/` | The server guide |
| `install/` | The app, ready to install |
## License

The code is under the [MIT licence](LICENSE). The emoji pictures and the T9 dictionaries come from other projects and keep
their own licences, see [THIRD-PARTY.md](THIRD-PARTY.md).

