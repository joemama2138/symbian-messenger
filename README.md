# Symbian Messenger

Facebook Messenger on a Nokia E66, in 2026. A Java ME app for the phone, and a small gateway that runs on a
computer at home and connects it to Messenger through Matrix.

![The chat list](docs/screenshots/chats.png) ![A chat](docs/screenshots/chat.png)

This is an unofficial hobby project. It is not affiliated with or endorsed by Meta or Nokia.

## What it can do

- One-to-one and group chats, with earlier messages, live updates, profile pictures and read receipts
- Replies, reactions and unsending
- Its own T9 typing in Polish and English, which learns new words. The phone's own editor is one key away.
- Photos: small in the chat, full quality with zoom when opened
- Videos: converted on the server so that the phone can play them, in the app or in RealPlayer
- Starting chats and groups, renaming groups, changing their photo, adding and removing people, leaving
- Full screen, with light and dark colours

It can't make calls or play voice messages, and it can't make anyone a group admin.

## What you need

- **A phone.** It was made for and used on the **Nokia E66** (Symbian S60 3rd Edition FP1, 240x320 screen).
  Other phones with Java MIDP 2.0, CLDC 1.1 and Wi-Fi may work, but nobody has tried them yet.
- **A computer that stays on**, with Debian or Ubuntu.
- **A Messenger account.** Meta doesn't support this kind of access and could lock the account. Please read
  [the note about accounts](docs/SERVER.md#before-you-start) first.

## 1. Set up the server

Follow **[docs/SERVER.md](docs/SERVER.md)**. At the end you have the server's address, such as `192.168.1.10:8090`,
and a 16-digit key.

<a id="install-it-on-the-phone"></a>
## 2. Install it on the phone

1. Download [`install/NokiaMessenger.jar`](install/NokiaMessenger.jar) and send it to the phone by Bluetooth or USB.
2. Open it on the phone and accept the warning that the app is untrusted. It appears because the app isn't signed.
3. In **Menu > Installations > App. mgr.**, highlight Messenger and choose **Options > Settings**. Set the access point to your
   Wi-Fi, and network access and reading user data to "Ask first time". Otherwise the phone may ask again and again.
4. Start Messenger, type the gateway address with its port and the 16-digit key, and choose **Save and test**.
5. When both steps say OK, choose **Open chats**.

To update later, install the new JAR over the old one and keep the app's data.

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
gateway is **not encrypted** beyond your Wi-Fi password, so use it at home only and never open its port to the internet.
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

## Licence

The code is under the [MIT licence](LICENSE). The emoji pictures and the T9 dictionaries come from other projects and keep
their own licences, see [THIRD-PARTY.md](THIRD-PARTY.md).
