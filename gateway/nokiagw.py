#!/usr/bin/env python3
"""nokiagw - small plain-text HTTP gateway between a J2ME phone and Matrix.

Standard library only. Commands:
  nokiagw.py setup      ask for the Matrix login and write the config file
  nokiagw.py show-key   print the secret key the phone must send
  nokiagw.py run        run the gateway (systemd does this)

Speaks only to the home network. From outside, the phone comes through a web
server on this computer that adds HTTPS, see docs/REMOTE.md.

PROTOCOL
  Every request needs the header  X-Key: <key>, except GET / at home.
  Every reply is UTF-8 text with a Content-Length. Lines end in \\n and fields
  are separated by a tab. Inside a field, \\\\ \\n \\t stand for backslash,
  newline and tab. The first line is "OK..." or "ERR<tab>code<tab>text".
  Error codes: key, slow, bad, nochat, nophoto, big, wait, login, matrix,
  bridge.
  Times are Unix seconds. Clients should ignore extra fields they don't know.

  GET /chats?n=30
      OK <tab> seq
      chat <tab> unread <tab> time <tab> name <tab> last message
           <tab> group <tab> picture                                (newest first)
      group: g for a chat with several people, otherwise empty
      picture: empty when there is no profile picture, otherwise an id that
      changes with the picture
  GET /msgs?c=chat&n=20[&b=cursor]
      OK <tab> cursor-for-older ("-" when there are none)
      msg <tab> kind <tab> time <tab> sender <tab> text <tab> photo
          <tab> reply-sender <tab> reply-text <tab> reactions       (oldest first)
      kind: i = incoming, o = sent by you, s = notice from the bridge
      photo: p when GET /photo can show the message, v for a video, of which
      GET /photo shows the first picture, otherwise empty
      reply-sender and reply-text: the message this one answers, or empty. The
      sender is "?" when that message can't be found.
      reactions: empty, or lines of tab-separated fields (escaped as usual):
      emoji, 1 if one is yours else 0, then the names of everyone who gave it.
      An emoji is written as its code points in hex, joined by "-", without
      variation selectors and skin tones, for example 2764 or 1f44d.
  GET /photo?c=chat&m=msg[&s=big|full]
      The picture itself, JPEG or PNG with status 200, at most 320x240 or, with
      s=big, 800x600. s=full is the original file if it is a JPEG or PNG of at
      most 4 MB. An error has another status and the usual ERR line.
  GET /photo?c=chat&m=msg&w=240&h=230[&of=1000&x=300&y=200]
      The picture as a JPEG made to measure: shrunk to fit into w x h, or with
      "of" the part at x, y of the picture when it is that many pixels wide. The
      header X-Size (as in 2048x1536) gives the size of the original. When the
      server has no Pillow library, the answer is the nearest size of the ones
      above without X-Size, and with "of" an error.
  GET /video?c=chat&m=msg[&u=176x288]
      OK <tab> size <tab> percent      makes a copy of a video that the phone can
      play: MP4, 320x240. An upright video gets the size u, one of 240x320,
      240x288, 176x288 and 176x240, or without u bars at its sides. Answers within 20 seconds. While size is
      empty it is still being made, so ask again.
  GET /video?c=chat&m=msg[&u=...]&at=0&n=65536
      n bytes (at most 1 MB) of that copy, from byte at on, with status 200.
  GET /link?c=chat&m=msg[&u=...]
      OK <tab> path                    an address on this server, without the key
      in it, where a player on the phone finds that copy during the next hour.
  POST /part?t=unique-id&at=0          body = a piece of a video to send
      OK <tab> size                    the bytes that are here now. A piece with
      at=0 starts again.
  POST /video?c=chat&t=unique-id[&r=msg]   sends the video that came in pieces
      OK <tab> msg <tab> percent       while msg is empty it is still being
      converted, so ask again. It is sent only once. r works as for /send.
  GET /avatar?c=chat&w=40              or p=person instead of c
      The profile picture of the chat or person as a square JPEG with sides of w pixels.
      Without Pillow another size may come. An error is sent like for /photo.
  POST /people                         body = a name to search on Messenger
      OK                               empty: people you have a chat with
      person <tab> name <tab> chat <tab> picture
      chat: your chat with this person, or empty. picture: as for /chats
  POST /new?t=unique-id[&n=name]       body = the persons, one id in each line
      OK <tab> chat <tab> note         note: empty, or what did not work
      One person: the chat with them, a new one if there is none. More: a new
      group, n is its name. t works as for /send.
  GET /group?c=chat                    the people of a group, you first
      OK
      person <tab> name <tab> admin <tab> picture
      person: the Messenger id, or "me". admin: a for an admin of the group,
      otherwise empty. picture: as for /chats, get it with /avatar?p=person
  POST /group?c=chat&do=what           changes the group for everyone in it
      OK <tab> note                    note: empty, or what did not work
      do=name: body = the new name. do=photo: body = a JPEG or PNG file.
      do=add: body = the persons, one id in each line.
      do=remove, do=admin or do=member (no admin any more): body = one person.
      do=leave: you leave the group.
      This needs settings of mautrix-meta that are off by default,
      enable_send_state_requests, message_status_events and, to leave,
      bridge_matrix_leave.
  POST /photo?c=chat&t=unique-id[&r=msg]  body = a JPEG or PNG file, at most 8 MB
      OK <tab> msg                     t works as for /send
  POST /send?c=chat&t=unique-id[&r=msg]   body = message text in UTF-8
      OK <tab> msg
      Repeat with the same t after a network error: it is sent only once.
      r makes it a reply to that message, also for POST /photo.
  POST /react?c=chat&m=msg&e=emoji     your reaction, replaces an earlier one
      OK                               without e your reaction is removed
  POST /unsend?c=chat&m=msg            takes back a message of your own, for all
      OK
  POST /read?c=chat&m=msg              mark read up to msg (contact sees "seen")
      OK
  GET /poll?s=seq&w=25                 waits up to w seconds for a change
      OK <tab> seq, then the changed chats in /chats format
      Reactions and deleted messages count as a change too.
"""
import concurrent.futures
import getpass
import hashlib
import glob
import hmac
import http.client
import io
import ipaddress
import json
import os
import re
import secrets
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

try:
    from PIL import Image, ImageOps
except ImportError:
    # The Synapse packages from matrix.org bring their own copy.
    sys.path += glob.glob("/opt/venvs/matrix-synapse/lib/python%d.%d/site-packages" % sys.version_info[:2])
    try:
        from PIL import Image, ImageOps
    except ImportError:
        Image = None

CONFIG = "/etc/nokiagw/config.json"
if os.environ.get("CREDENTIALS_DIRECTORY"):
    CONFIG = os.environ["CREDENTIALS_DIRECTORY"] + "/config"
CONFIG = os.environ.get("NOKIAGW_CONFIG", CONFIG)

MAX_BODY = 16000      # bytes in one outgoing message
MAX_PHOTO = 8 << 20   # bytes in one outgoing photo
MAX_ORIGINAL = 4 << 20   # bytes in one full quality photo sent to the phone
MAX_SOURCE = 30 << 20    # bytes in one original that is resized here
MAX_PIXELS = 50000000    # in one original that is resized here
MAX_VIDEO = 25000000     # bytes in one outgoing video, Messenger's limit
MAX_VIDEO_SOURCE = 200 << 20   # bytes in one received video
MAX_PIECE = 1 << 20      # bytes of a video in one reply
KEEP_VIDEOS = 1 << 30    # bytes of videos kept on this computer
MAX_TEXT = 4000       # characters in one incoming message
MAX_PREVIEW = 60
MAX_PEOPLE = 50       # in one new group
BRIDGE = "http://127.0.0.1:29319"   # of mautrix-meta, "bridge" in the config overrides it
MSG_TYPES = ["m.room.message", "m.sticker"]
STATUS = "com.beeper.message_send_status"   # what became of an event, from the bridge
VIDEO = "video:"      # in front of the media id of a video
ADMIN = 75            # the bridge gives Messenger admins this power level or more


def log(*args):
    print(*args, file=sys.stderr, flush=True)


# ---------------------------------------------------------------- text

SMILEYS = {
    "\U0001F600": ":D", "\U0001F601": ":D", "\U0001F602": ":'D", "\U0001F603": ":D",
    "\U0001F604": ":D", "\U0001F605": "^^'", "\U0001F606": "xD", "\U0001F609": ";)",
    "\U0001F60A": ":)", "\U0001F60B": ":P", "\U0001F60D": "<3_<3", "\U0001F60E": "B)",
    "\U0001F610": ":|", "\U0001F615": ":/", "\U0001F618": ":*", "\U0001F61B": ":P",
    "\U0001F61C": ";P", "\U0001F61E": ":(", "\U0001F622": ":'(", "\U0001F62D": ":'(",
    "\U0001F62E": ":O", "\U0001F641": ":(", "\U0001F642": ":)", "\U0001F923": "xD",
    "\U0001F44D": "(y)", "\U0001F44E": "(n)", "\u2764": "<3", "\u2639": ":(", "\u263A": ":)",
}


def phone_text(s):
    """Reduce text to characters a 2007 phone font can be expected to draw."""
    out = []
    for ch in unicodedata.normalize("NFC", s.replace("\r\n", "\n").replace("\r", "\n")):
        cp = ord(ch)
        if ch in SMILEYS:
            out.append(SMILEYS[ch])
        elif ch in "\n\t":
            out.append(ch)
        elif 0x1F3FB <= cp <= 0x1F3FF or 0xFE00 <= cp <= 0xFE0F or 0xD800 <= cp <= 0xDFFF:
            continue                                  # skin tones, variation selectors
        elif unicodedata.category(ch) in ("Cc", "Cf"):
            continue                                  # control and zero-width characters
        elif 0x1F1E6 <= cp <= 0x1F1FF:
            out.append(chr(cp - 0x1F1E6 + 65))        # flags become country letters
        elif cp > 0xFFFF:
            plain = unicodedata.normalize("NFKC", ch)  # "fancy font" letters
            if all(ord(c) <= 0xFFFF for c in plain):
                out.append(plain)
            else:
                out.append(":" + unicodedata.name(ch, "?").lower() + ":")
        else:
            out.append(ch)
    return "".join(out)


def field(s):
    return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t")


def cut(s, n):
    return s if len(s) <= n else s[:n - 5] + "[...]"


def message_text(ev):
    c = ev.get("content") or {}
    replaced = (ev.get("unsigned", {}).get("m.relations", {}).get("m.replace") or {})
    if isinstance(replaced.get("content"), dict):
        c = replaced["content"].get("m.new_content") or c
    if ev["type"] == "m.sticker":
        return "[sticker]"
    kind = c.get("msgtype")
    body = c.get("body")
    if not isinstance(kind, str) or not isinstance(body, str):
        return "[deleted]"
    if (c.get("m.relates_to") or {}).get("m.in_reply_to") and body.startswith("> <"):
        body = re.sub(r"\A(?:>.*\n)+\n?", "", body)   # old style quoted reply
    if kind in ("m.image", "m.video", "m.audio", "m.file"):
        name = c.get("filename")
        label = "[" + kind[2:] + "]"
        if kind == "m.file":
            label = "[file: %s]" % (name or body)
        caption = body if isinstance(name, str) and name != body else ""
        body = (label + " " + caption).strip()
    elif kind == "m.location":
        body = "[location] " + body
    return cut(phone_text(body), MAX_TEXT)


def emoji_code(key):
    points = [ord(c) for c in key if not 0xFE00 <= ord(c) <= 0xFE0F
              and not 0x1F3FB <= ord(c) <= 0x1F3FF]
    return "-".join("%x" % p for p in points) if 0 < len(points) <= 10 else "3f"


def reply_target(ev):
    """Event id of the message this one answers, or None."""
    rel = (ev.get("content") or {}).get("m.relates_to")
    if not isinstance(rel, dict) or rel.get("is_falling_back"):
        return None                      # not a relation, or only a place in a thread
    target = rel.get("m.in_reply_to")
    target = target.get("event_id") if isinstance(target, dict) else None
    return target if isinstance(target, str) and target.startswith("$") else None


def photo_id(ev):
    """(server, media id) of the picture in a message, or None."""
    c = ev.get("content") or {}
    if ev["type"] == "m.sticker" or c.get("msgtype") == "m.image":
        return mxc(c.get("url"))
    return None


def video_id(ev):
    """(server, media id) of the video in a message, or None."""
    c = ev.get("content") or {}
    info = c.get("info") if isinstance(c.get("info"), dict) else {}
    video = c.get("msgtype") == "m.video" or (
        c.get("msgtype") == "m.file" and str(info.get("mimetype")).startswith("video/"))
    return mxc(c.get("url")) if video else None


def mxc(url):
    """(server, media id) of a Matrix address, or None."""
    m = re.fullmatch(r"mxc://([A-Za-z0-9.:\[\]-]+)/([A-Za-z0-9_-]+)", str(url))
    return m and m.groups()


def picture_info(data):
    """Type and size of a JPEG or PNG file, or None for anything else."""
    if data[:8] == b"\x89PNG\r\n\x1a\n" and len(data) >= 24:
        return {"mimetype": "image/png", "size": len(data),
                "w": int.from_bytes(data[16:20], "big"), "h": int.from_bytes(data[20:24], "big")}
    if data[:3] != b"\xff\xd8\xff":
        return None
    pos = 2
    while pos + 9 <= len(data) and data[pos] == 0xFF:
        mark = data[pos + 1]
        if mark == 0xFF:                 # padding
            pos += 1
        elif 0xC0 <= mark <= 0xCF and mark not in (0xC4, 0xC8, 0xCC):
            return {"mimetype": "image/jpeg", "size": len(data),
                    "h": int.from_bytes(data[pos + 5:pos + 7], "big"),
                    "w": int.from_bytes(data[pos + 7:pos + 9], "big")}
        else:
            pos += 2 + int.from_bytes(data[pos + 2:pos + 4], "big")
    return None


def is_edit(ev):
    rel = (ev.get("content") or {}).get("m.relates_to")
    return isinstance(rel, dict) and rel.get("rel_type") == "m.replace"


# ---------------------------------------------------------------- videos

class Job(threading.Thread):
    """Work that may take longer than one request. The phone asks again until it is done."""

    def __init__(self, work):
        super().__init__(daemon=True)
        self.work, self.percent, self.result, self.error = work, 0, None, None
        self.start()

    def run(self):
        try:
            self.result = self.work(self)
        except Exception as e:
            self.error = e

    def outcome(self, seconds):
        """The result, or None while it is still running."""
        self.join(seconds)
        if self.error:
            raise self.error
        return self.result


class Videos:
    """Converts videos with ffmpeg, in a folder that is emptied at every start."""
    # What the camera of the phone makes itself: MPEG-4 Simple Profile with 15 pictures a second.
    # The E66 shows nothing of an MPEG-4 video that is 320 high, so upright ones are special.
    MPEG4 = ["-c:v", "mpeg4", "-profile:v", "0", "-level:v", "3", "-b:v", "384k"]
    H264 = ["-c:v", "libx264", "-profile:v", "baseline", "-level:v", "1.3", "-refs", "1", "-b:v", "350k"]
    UPRIGHT = {"240x320": H264, "240x288": MPEG4, "176x288": MPEG4, "176x240": MPEG4}

    def phone(self, source, upright):
        """The options for a copy that the phone can play."""
        w, h, _ = self.about(source)
        size, codec = "320x240", self.MPEG4
        if h > w and upright:
            size, codec = upright, self.UPRIGHT[upright]
        size = size.replace("x", ":")
        return ["-vf", "scale=%s:force_original_aspect_ratio=decrease:force_divisible_by=2,pad=%s:-1:-1,setsar=1"
                % (size, size), "-fpsmax", "15", *codec, "-pix_fmt", "yuv420p",
                "-maxrate", "384k", "-bufsize", "640k", "-g", "30",
                "-c:a", "aac", "-ac", "1", "-ar", "44100", "-b:a", "64k", "-brand", "mp42"]

    # What Messenger plays everywhere.
    MESSENGER = ["-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2", "-c:v", "libx264", "-preset", "veryfast",
                 "-crf", "24", "-maxrate", "2M", "-bufsize", "4M", "-pix_fmt", "yuv420p",
                 "-c:a", "aac", "-ac", "1", "-ar", "44100", "-b:a", "64k"]

    def __init__(self):
        self.folder = tempfile.mkdtemp(prefix="nokiagw-", dir="/var/tmp")
        self.lock = threading.Lock()

    def path(self, key, ending):
        return os.path.join(self.folder, hashlib.sha256(key.encode()).hexdigest()[:20] + ending)

    def tidy(self):
        """Deletes the files that were not used for the longest time."""
        files = []
        for name in os.listdir(self.folder):
            path = os.path.join(self.folder, name)
            try:
                files.append((os.stat(path).st_mtime, os.path.getsize(path), path))
            except OSError:
                pass
        files.sort()
        total, now = sum(f[1] for f in files), time.time()
        for used, size, path in files:
            if total > KEEP_VIDEOS and now - used > 600:
                os.remove(path)
                total -= size

    @staticmethod
    def tool(command, source, *rest):
        """Runs ffmpeg or ffprobe. Only a file can be read, whatever a video refers to."""
        if not shutil.which(command):
            raise Refused(200, "bad", "ffmpeg is not installed on the server")
        return subprocess.Popen([command, "-v", "error", "-protocol_whitelist", "file", "-i", source, *rest],
                                stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.PIPE)

    def about(self, source):
        """Width, height and milliseconds of a video as it is shown."""
        out, _ = self.tool("ffprobe", source, "-of", "json", "-show_entries",
                           "format=duration:stream=codec_type,width,height:stream_side_data=rotation").communicate()
        try:
            info = json.loads(out)
            stream = [s for s in info["streams"] if s.get("codec_type") == "video"][0]
            w, h = int(stream["width"]), int(stream["height"])
            turned = any(abs(int(d.get("rotation", 0))) % 180 == 90 for d in stream.get("side_data_list", []))
            length = float(info.get("format", {}).get("duration", 0))
        except (ValueError, KeyError, IndexError, TypeError):
            raise Refused(200, "bad", "this is not a video the server can read") from None
        return (h, w, int(length * 1000)) if turned else (w, h, int(length * 1000))

    def convert(self, source, target, options, job):
        length = max(1, self.about(source)[2])
        part = target + ".part"
        run = self.tool("ffmpeg", source, "-y", "-map", "0:v:0", "-map", "0:a:0?", "-map_metadata", "-1",
                        *options, "-movflags", "+faststart", "-progress", "pipe:1", "-f", "mp4", part)
        errors = []
        reader = threading.Thread(target=lambda: errors.append(run.stderr.read()), daemon=True)
        reader.start()
        for row in run.stdout:
            m = re.match(rb"out_time_us=([0-9]+)", row)
            if m:
                job.percent = min(99, int(m[1]) // 10 // length)
        reader.join()
        if run.wait() != 0:
            log("ffmpeg failed:", errors[0].decode("utf-8", "replace")[-500:])
            raise Refused(200, "bad", "the server could not convert this video")
        os.replace(part, target)

    def poster(self, source, target):
        """Saves the first picture as a JPEG."""
        with self.lock:
            if not os.path.exists(target):
                _, errors = self.tool("ffmpeg", source, "-y", "-map", "0:v:0", "-frames:v", "1", "-vf",
                                      "scale=640:640:force_original_aspect_ratio=decrease:force_divisible_by=2",
                                      "-f", "image2", "-c:v", "mjpeg", "-pix_fmt", "yuvj420p", target).communicate()
                if not os.path.exists(target):
                    log("ffmpeg made no picture:", errors.decode("utf-8", "replace")[-500:])
                    raise Refused(415, "bad", "this video can't be shown")
        with open(target, "rb") as f:
            return f.read()


# ---------------------------------------------------------------- Matrix

class MatrixError(Exception):
    def __init__(self, status, code, text=""):
        super().__init__("%s %s %s" % (status, code, text))
        self.status, self.code = status, code


# Synapse is on this machine, so never go through a proxy from the environment.
OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))


class Matrix:
    def __init__(self, base, token=None):
        self.base, self.token = base.rstrip("/"), token

    def call(self, method, path, query=None, body=None, timeout=30):
        data = None if body is None else json.dumps(body).encode()
        reply, _ = self.raw(method, "/client/v3" + path, query, data, "application/json", timeout)
        try:
            return json.loads(reply)
        except ValueError as e:
            raise MatrixError(0, "unreachable", str(e)) from None

    def raw(self, method, path, query=None, data=None, ctype="", timeout=30, limit=-1):
        """Returns the body of the reply, at most limit bytes of it, and its content type."""
        url = self.base + "/_matrix" + path
        if query:
            url += "?" + urllib.parse.urlencode(query)
        req = urllib.request.Request(url, data=data, method=method)
        if data is not None:
            req.add_header("Content-Type", ctype)
        if self.token:
            req.add_header("Authorization", "Bearer " + self.token)
        try:
            with OPENER.open(req, timeout=timeout) as r:
                return r.read(limit), r.headers.get_content_type()
        except urllib.error.HTTPError as e:
            try:
                info = json.loads(e.read())
            except ValueError:
                info = {}
            raise MatrixError(e.code, info.get("errcode", "?"), info.get("error", "")) from None
        except (OSError, http.client.HTTPException, ValueError) as e:
            raise MatrixError(0, "unreachable", str(e)) from None


def quote(s):
    return urllib.parse.quote(s, safe="")


class Room:
    def __init__(self, room_id):
        self.id = room_id
        self.short = hashlib.sha256(room_id.encode()).hexdigest()[:10]
        self.state = {}      # (type, state_key) -> content
        self.last = None     # newest message event
        self.created = 0     # stands in for its time in a chat without messages
        self.unread = 0
        self.seq = 0
        self.reactions = {}  # event id -> newest reaction events, filled when asked for
        self.changes = 0     # counts reactions and redactions, to spot outdated answers
        self.targets = {}    # event id -> message that others answer, None if not found


class Gateway:
    def __init__(self, cfg):
        self.mx = Matrix(cfg["homeserver"], cfg["access_token"])
        self.me = cfg["user_id"]
        self.domain = self.me.split(":", 1)[1]
        self.bot = "@facebookbot:" + self.domain
        self.rooms = {}                  # Matrix room id -> Room
        self.seq = 0
        self.boot = secrets.token_hex(3)  # makes an old seq invalid after a restart
        self.ready = False
        self.login_lost = False
        self.cond = threading.Condition()
        self.pictures = []               # newest last: (key, picture), see picture()
        self.picture_lock = threading.Lock()
        self.bridge = Matrix(cfg.get("bridge", BRIDGE), cfg["access_token"])
        self.found = {}                  # Messenger id -> picture address, from searches
        self.made = {}                   # t of a new chat -> its answer
        self.making = threading.Lock()
        self.statuses = {}               # event id -> what the bridge said about it
        self.videos = Videos()
        self.jobs = {}                   # name -> Job
        self.pool = concurrent.futures.ThreadPoolExecutor(6)

    def is_ghost(self, user):
        return user.startswith("@facebook_") and user.endswith(":" + self.domain)

    # ---- sync thread

    def sync_forever(self):
        since, delay = None, 2
        # Presence, typing and account data are not used, so don't receive them.
        nothing = {"types": []}
        filt = json.dumps({"presence": nothing, "account_data": nothing,
                           "room": {"account_data": nothing, "timeline": {"limit": 50}}})
        while True:
            try:
                q = {"filter": filt, "timeout": 30000 if since else 0}
                if since:
                    q["since"] = since
                data = self.mx.call("GET", "/sync", q, timeout=90 if since else 300)
                self.apply(data)
                since = data["next_batch"]
                if not self.ready:
                    log("connected to Matrix, %d chats" % len(self.chats()))
                self.ready, self.login_lost, delay = True, False, 2
            except Exception as e:       # keep running whatever a reply contains
                self.login_lost = isinstance(e, MatrixError) and e.status == 401
                log("sync failed, next try in %ds: %r" % (delay, e))
                time.sleep(delay)
                delay = min(delay * 2, 60)

    def apply(self, data):
        rooms = data.get("rooms", {})
        for room_id, inv in rooms.get("invite", {}).items():
            for ev in inv.get("invite_state", {}).get("events", []):
                if (ev["type"] == "m.room.member" and ev.get("state_key") == self.me
                        and (ev["sender"] == self.bot or self.is_ghost(ev["sender"]))):
                    try:
                        self.mx.call("POST", "/rooms/%s/join" % quote(room_id), body={})
                    except MatrixError as e:
                        log("could not join a new chat:", e)
        for room_id, left in rooms.get("leave", {}).items():
            with self.cond:
                for ev in left.get("timeline", {}).get("events", []):
                    if ev["type"] == STATUS and ev["sender"] == self.bot:
                        self.take_status(ev.get("content") or {})
                self.rooms.pop(room_id, None)
                self.cond.notify_all()
        for room_id, upd in rooms.get("join", {}).items():
            self.apply_room(room_id, upd)

    def apply_room(self, room_id, upd):
        with self.cond:
            room = self.rooms.get(room_id)
            before = self.line(room) if room and self.is_chat(room) else None
            if room is None:
                room = Room(room_id)
            timeline = upd.get("timeline", {}).get("events", [])
            newest, refetch, touched = None, False, False
            if upd.get("timeline", {}).get("limited"):
                room.reactions = {}      # some may have been skipped
                room.changes += 1
            for ev in upd.get("state", {}).get("events", []) + timeline:
                if ev["type"] == "m.room.create":
                    room.created = ev.get("origin_server_ts", 0)
                if "state_key" in ev:
                    room.state[ev["type"], ev["state_key"]] = ev.get("content") or {}
                elif ev["type"] == "m.reaction":
                    rel = (ev.get("content") or {}).get("m.relates_to")
                    room.reactions.pop(rel.get("event_id") if isinstance(rel, dict) else None, None)
                    room.changes += 1
                    touched = True
                elif ev["type"] == "m.room.redaction" or is_edit(ev):
                    refetch = touched = True
                    room.reactions, room.targets = {}, {}
                    room.changes += 1
                elif ev["type"] in MSG_TYPES:
                    newest = ev
                elif ev["type"] == STATUS and ev["sender"] == self.bot:
                    self.take_status(ev.get("content") or {})
            room.last = newest or room.last
            # Without the "or" part a busy chat could keep an outdated last message.
            refetch = refetch or (newest is None and upd.get("timeline", {}).get("limited"))
            counts = upd.get("unread_notifications", {})
            room.unread = counts.get("notification_count", room.unread)
            chat = self.is_chat(room)
        if chat and refetch:
            events, _ = self.history(room, 1)
            room.last = events[-1] if events else None
        with self.cond:
            self.rooms[room_id] = room
            if chat and (newest or touched or self.line(room) != before):
                self.seq += 1
                room.seq = self.seq
            self.cond.notify_all()       # change() waits for other things than poll()

    def take_status(self, status):
        about = status.get("m.relates_to")
        if isinstance(about, dict) and status.get("status") != "PENDING":
            self.statuses[about.get("event_id")] = status
            while len(self.statuses) > 200:
                del self.statuses[next(iter(self.statuses))]
            self.cond.notify_all()

    # ---- views of the state

    def is_chat(self, room):
        if room.state.get(("m.room.create", ""), {}).get("type") == "m.space":
            return False
        return any(t in ("m.bridge", "uk.half-shot.bridge")
                   or (t == "m.room.member" and self.is_ghost(k)) for t, k in room.state)

    def chats(self):
        with self.cond:
            found = [r for r in self.rooms.values() if self.is_chat(r)]
        return sorted(found, key=lambda r: -self.time(r))

    @staticmethod
    def time(room):
        return room.last["origin_server_ts"] if room.last else room.created

    def find(self, short):
        with self.cond:
            for r in self.rooms.values():
                if r.short == short and self.is_chat(r):
                    return r
        return None

    def person(self, room, user):
        name = room.state.get(("m.room.member", user), {}).get("displayname")
        return name if isinstance(name, str) and name else user[1:].split(":")[0]

    def name(self, room):
        name = room.state.get(("m.room.name", ""), {}).get("name")
        if not isinstance(name, str) or not name.strip():
            people = [k for (t, k), c in room.state.items() if t == "m.room.member"
                      and k not in (self.me, self.bot) and c.get("membership") in ("join", "invite")]
            name = ", ".join(sorted(self.person(room, p) for p in people)[:4]) or "(no name)"
        return phone_text(name)

    def people(self, room):
        """The Messenger users in a chat. In some chats your own account is one of them."""
        return sorted(k for (t, k), c in room.state.items() if t == "m.room.member"
                      and self.is_ghost(k) and c.get("membership") in ("join", "invite"))

    def is_group(self, room):
        # The bridge marks only the chats with one person, the older key also some groups.
        return len(self.people(room)) > 1 and not any(
            t == "m.bridge" and c.get("com.beeper.room_type.v2") == "dm" for (t, _), c in room.state.items())

    def partner(self, room):
        """The Matrix user of the other person, for a chat with one person."""
        # Messenger's id of a chat with one person is the id of that person.
        ids = ["@facebook_%s:%s" % (c["channel"].get("id"), self.domain) for (t, _), c in room.state.items()
               if t == "m.bridge" and isinstance(c.get("channel"), dict)]
        people, name = self.people(room), self.name(room)
        people.sort(key=lambda p: (p not in ids, phone_text(self.person(room, p)) != name))
        return people[0] if people and not self.is_group(room) else None

    def avatar_id(self, room):
        """(server, media id) of the profile picture of a chat, or None."""
        found = mxc(room.state.get(("m.room.avatar", ""), {}).get("url"))
        if found:
            return found
        other = self.partner(room)
        return mxc(room.state["m.room.member", other].get("avatar_url")) if other else None

    @staticmethod
    def picture_field(found):
        return hashlib.sha256("/".join(found).encode()).hexdigest()[:10] if found else ""

    def line(self, room):
        ev, avatar = room.last, self.avatar_id(room)
        text = ""
        if ev:
            text = cut(message_text(ev).replace("\n", " "), MAX_PREVIEW)
            if ev["sender"] == self.me:
                text = "> " + text
        return "\t".join([room.short, str(room.unread),
                          str(self.time(room) // 1000),
                          field(self.name(room)), field(text), "g" if self.is_group(room) else "",
                          self.picture_field(avatar)])

    # ---- actions

    def history(self, room, n, cursor=None):
        """Up to n messages, oldest first, and the cursor for older ones or None."""
        found = []
        for _ in range(10):              # edits are skipped, so one page may not be enough
            q = {"dir": "b", "limit": n - len(found),
                 "filter": json.dumps({"types": MSG_TYPES})}
            if cursor:
                q["from"] = cursor
            data = self.mx.call("GET", "/rooms/%s/messages" % quote(room.id), q)
            found += [ev for ev in data.get("chunk", []) if not is_edit(ev)]
            cursor = data.get("end")
            if not cursor or len(found) >= n:
                break
        return found[::-1], cursor

    def reactions_to(self, room, event_id):
        """Newest reaction event of every person, newest first, but all of your own."""
        with self.cond:
            known, changes = room.reactions.get(event_id), room.changes
        if known is not None:
            return known
        try:
            reply, _ = self.mx.raw("GET", "/client/v1/rooms/%s/relations/%s/m.annotation/m.reaction"
                                   % (quote(room.id), quote(event_id)), {"limit": 100})
            found = {}
            for ev in json.loads(reply).get("chunk", []):
                rel = (ev.get("content") or {}).get("m.relates_to")
                if isinstance(rel, dict) and isinstance(rel.get("key"), str):
                    found.setdefault(ev["event_id"] if ev["sender"] == self.me else ev["sender"], ev)
        except (MatrixError, ValueError) as e:
            log("could not load reactions:", e)
            return []
        with self.cond:
            if room.changes == changes:
                room.reactions[event_id] = list(found.values())
        return list(found.values())

    def reaction_field(self, room, event_id):
        groups, newest = {}, {}
        for ev in self.reactions_to(room, event_id):
            newest.setdefault(ev["sender"], ev)
        for ev in reversed(list(newest.values())):
            groups.setdefault(emoji_code(ev["content"]["m.relates_to"]["key"]), []).append(ev["sender"])
        return field("\n".join("\t".join(
            [code, "1" if self.me in people else "0"]
            + ["Me" if p == self.me else field(phone_text(self.person(room, p))) for p in people])
            for code, people in groups.items()))

    def reply_fields(self, room, ev, page):
        target = reply_target(ev)
        if not target:
            return ["", ""]
        found = page.get(target) or room.targets.get(target)
        if not found and target not in room.targets:
            try:
                found = self.mx.call("GET", "/rooms/%s/event/%s" % (quote(room.id), quote(target)))
            except MatrixError as e:
                if e.status not in (403, 404):
                    return ["?", ""]     # ask again next time
            room.targets[target] = found = found if found and found["type"] in MSG_TYPES else None
        if not found:
            return ["?", ""]
        return [field(phone_text(self.person(room, found["sender"]))),
                field(cut(message_text(found).replace("\n", " "), MAX_PREVIEW))]

    def message_lines(self, room, events):
        """Lines of a page. The first look at the reactions of a page takes some requests."""
        page = {ev["event_id"]: ev for ev in events}
        reactions = list(self.pool.map(lambda ev: self.reaction_field(room, ev["event_id"]), events))
        replies = [self.reply_fields(room, ev, page) for ev in events]
        with self.cond:
            return ["\t".join([self.message_line(room, ev)] + reply + [given])
                    for ev, reply, given in zip(events, replies, reactions)]

    def react(self, room, msg, code):
        event_id = "$" + msg
        mine = [ev for ev in self.reactions_to(room, event_id) if ev["sender"] == self.me]
        if code and mine and emoji_code(mine[0]["content"]["m.relates_to"]["key"]) == code:
            return
        if code:                         # the bridge itself takes back an earlier one
            key = "".join(chr(int(p, 16)) for p in code.split("-"))
            key += "\ufe0f" if len(key) == 1 and ord(key) < 0x3000 else ""
            self.mx.call("PUT", "/rooms/%s/send/m.reaction/%s" % (quote(room.id), "nokia-" + secrets.token_hex(8)), body={
                "m.relates_to": {"rel_type": "m.annotation", "event_id": event_id, "key": key}})
        for ev in [] if code else mine:
            self.mx.call("PUT", "/rooms/%s/redact/%s/%s" %
                         (quote(room.id), quote(ev["event_id"]), "nokia-" + secrets.token_hex(8)), body={})
        with self.cond:                  # don't wait for the sync to report it
            room.reactions.pop(event_id, None)
            room.changes += 1

    def message_line(self, room, ev):
        sender = ev["sender"]
        kind = "o" if sender == self.me else "s" if sender == self.bot else "i"
        return "\t".join([ev["event_id"][1:], kind, str(ev["origin_server_ts"] // 1000),
                          field(phone_text(self.person(room, sender))), field(message_text(ev)),
                          "p" if photo_id(ev) else "v" if video_id(ev) else ""])

    def photo_source(self, room, msg):
        ev = self.mx.call("GET", "/rooms/%s/event/%s" % (quote(room.id), quote("$" + msg)))
        found, video = photo_id(ev), video_id(ev)
        if not found and not video:
            raise MatrixError(404, "M_NOT_FOUND", "no picture in this message")
        return ("" if found else VIDEO) + "%s/%s" % tuple(quote(part) for part in found or video)

    def photo(self, room, msg, kind):
        media = self.photo_source(room, msg)
        if media.startswith(VIDEO):
            return self.first_picture(media), "image/jpeg"
        if kind == "full":
            data, _ = self.media("download/" + media, limit=MAX_ORIGINAL + 1)
            info = picture_info(data)
            if len(data) > MAX_ORIGINAL or not info:
                raise Refused(415, "big", "the original is too big or not a JPEG or PNG")
            return data, info["mimetype"]
        # Synapse makes these sizes itself, always as JPEG or PNG.
        size = {"width": 800, "height": 600} if kind == "big" else {"width": 320, "height": 240}
        return self.media("thumbnail/" + media, dict(size, method="scale"))

    def original(self, media):
        """A photo as Pillow image, upright and without transparency."""
        if media.startswith(VIDEO):
            data = self.first_picture(media)
        else:
            data, _ = self.media("download/" + media, limit=MAX_SOURCE + 1)
        try:
            made = Image.open(io.BytesIO(data))
            if len(data) > MAX_SOURCE or made.width * made.height > MAX_PIXELS:
                raise Refused(415, "big", "the photo is too big")
            made = ImageOps.exif_transpose(made).convert("RGBA")
            return Image.alpha_composite(Image.new("RGBA", made.size, "white"), made).convert("RGB")
        except (OSError, ValueError, SyntaxError, Image.DecompressionBombError):
            raise Refused(415, "bad", "this photo can't be shown") from None

    # ---- videos

    def video_source(self, media):
        """The original of a received video as a file."""
        path = self.videos.path(media, ".src")
        with self.videos.lock:
            if not os.path.exists(path):
                self.videos.tidy()
                data, _ = self.media("download/" + media[len(VIDEO):], limit=MAX_VIDEO_SOURCE + 1)
                if len(data) > MAX_VIDEO_SOURCE:
                    raise Refused(200, "big", "the video is over 200 MB")
                with open(path + ".part", "wb") as f:
                    f.write(data)
                os.replace(path + ".part", path)
        os.utime(path)
        return path

    def first_picture(self, media):
        return self.videos.poster(self.video_source(media), self.videos.path(media, ".jpg"))

    def job(self, name, work, seconds):
        """The result of the work with this name, None while it runs, and its percentage."""
        with self.cond:
            job = self.jobs.get(name)
            if not job:
                job = self.jobs[name] = Job(work)
        try:
            return job.outcome(seconds), job.percent
        except Exception:
            self.jobs.pop(name, None)    # the next request tries again
            raise

    def video(self, room, msg, upright, seconds=20):
        """Path of the copy for the phone, or None while it is made, and how far that is."""
        media = self.photo_source(room, msg)
        if not media.startswith(VIDEO):
            raise Refused(200, "bad", "there is no video in this message")
        name = "get %s %s" % (upright, media)
        path = self.videos.path(name, ".mp4")

        def work(job):
            source = self.video_source(media)
            self.videos.convert(source, path, self.videos.phone(source, upright), job)
            return path

        if os.path.exists(path):
            os.utime(path)
            return path, 100
        made = self.job(name, work, seconds)
        if made[0]:
            self.jobs.pop(name, None)   # the file itself says that it is done
        return made

    def video_piece(self, room, msg, upright, at, n):
        try:
            path, _ = self.video(room, msg, upright, 0)
        except Refused as e:             # not 200, that would look like a piece
            raise Refused(409, e.code, e.text) from None
        if not path:
            raise Refused(409, "wait", "the video is still being converted")
        with open(path, "rb") as f:
            f.seek(at)
            return f.read(n), "application/octet-stream"

    def take_piece(self, txn, at, data):
        path = self.videos.path("send " + txn, ".in")
        if at == 0:
            self.videos.tidy()
        size = os.path.getsize(path) if os.path.exists(path) else 0
        if at > size:
            raise Refused(200, "bad", "a piece of the video is missing")
        if at + len(data) > MAX_VIDEO:
            raise Refused(200, "big", "the video is over 25 MB")
        with open(path, "r+b" if size and at else "wb") as f:
            f.seek(at)
            f.write(data)
            f.truncate()
        return at + len(data)

    def send_video(self, room, txn, answers, seconds=20):
        """Id of the message, or None while the video is converted, and how far that is."""
        source = self.videos.path("send " + txn, ".in")

        def work(job):
            if not os.path.exists(source):
                raise Refused(200, "bad", "the video did not arrive")
            ready = self.videos.path("send " + txn, ".mp4")
            self.videos.convert(source, ready, Videos.MESSENGER, job)
            w, h, length = self.videos.about(ready)
            with open(ready, "rb") as f:
                data = f.read()
            if len(data) > MAX_VIDEO:
                raise Refused(200, "big", "the video is over 25 MB")
            info = {"mimetype": "video/mp4", "size": len(data), "w": w, "h": h, "duration": length}
            picture = self.videos.poster(ready, self.videos.path("send " + txn, ".jpg"))
            about = picture_info(picture)
            if about:
                info.update(thumbnail_info=about, thumbnail_url=self.upload(picture, "image/jpeg", "thumbnail.jpg"))
            msg = self.put(room, {"msgtype": "m.video", "body": "video.mp4", "filename": "video.mp4",
                                  "url": self.upload(data, "video/mp4", "video.mp4"), "info": info},
                           "nokia-" + txn, answers)
            for path in (source, ready):
                os.remove(path)
            return msg

        return self.job("send " + txn, work, seconds)

    def avatar(self, found, size):
        """A profile picture as a square. The phone keeps it, so this doesn't."""
        if not found:
            raise Refused(404, "nophoto", "there is no picture")
        media = "%s/%s" % (quote(found[0]), quote(found[1]))
        if not Image:
            return self.media("thumbnail/" + media, {"width": 96, "height": 96, "method": "crop"})
        out = io.BytesIO()
        ImageOps.fit(self.original(media), (size, size), Image.LANCZOS).save(out, "JPEG", quality=85)
        return out.getvalue(), "image/jpeg"

    def picture(self, media, width=None):
        """The original of a photo, upright, or a copy that many pixels wide. Keeps the last few."""
        with self.picture_lock:          # one at a time, they are big
            for i, (key, found) in enumerate(self.pictures):
                if key == (media, width):
                    self.pictures.append(self.pictures.pop(i))
                    return found
        if width:
            whole = self.picture(media)
            made = whole.resize((width, max(1, round(whole.height * width / whole.width))),
                                Image.LANCZOS)
        else:
            made = self.original(media)
        with self.picture_lock:
            self.pictures = self.pictures[-3:] + [((media, width), made)]
        return made

    def fitted(self, room, msg, w, h, of, x, y):
        media = self.photo_source(room, msg)
        whole = self.picture(media)
        if of:
            scaled = whole if of >= whole.width else self.picture(media, of)
            x, y = min(x, scaled.width - 1), min(y, scaled.height - 1)
            part = scaled.crop((x, y, min(x + w, scaled.width), min(y + h, scaled.height)))
        else:
            part = whole.copy()
            part.thumbnail((w, h), Image.LANCZOS)
        out = io.BytesIO()
        part.save(out, "JPEG", quality=82)
        return out.getvalue(), "image/jpeg", [("X-Size", "%dx%d" % whole.size)]

    def unsend(self, room, msg):
        ev = self.mx.call("GET", "/rooms/%s/event/%s" % (quote(room.id), quote("$" + msg)))
        if ev["sender"] != self.me:
            raise Refused(403, "bad", "only your own messages can be unsent")
        self.mx.call("PUT", "/rooms/%s/redact/%s/nokia-%s" % (
            quote(room.id), quote(ev["event_id"]), secrets.token_hex(8)), body={})

    def media(self, path, query=None, limit=-1):
        try:
            return self.mx.raw("GET", "/client/v1/media/" + path, query, timeout=60, limit=limit)
        except MatrixError as e:
            if e.code != "M_UNRECOGNIZED":
                raise
        return self.mx.raw("GET", "/media/v3/" + path, query, timeout=60, limit=limit)   # old Synapse

    def send_photo(self, room, data, info, txn, answers):
        name = "photo.png" if info["mimetype"] == "image/png" else "photo.jpg"
        return self.put(room, {"msgtype": "m.image", "body": name, "filename": name,
                               "url": self.upload(data, info["mimetype"], name), "info": info}, txn, answers)

    def upload(self, data, mimetype, name):
        up, _ = self.mx.raw("POST", "/media/v3/upload", {"filename": name}, data, mimetype, timeout=120)
        return json.loads(up)["content_uri"]

    def send(self, room, text, txn, answers):
        return self.put(room, {"msgtype": "m.text", "body": text}, txn, answers)

    def put(self, room, content, txn, answers):
        if answers:
            content["m.relates_to"] = {"m.in_reply_to": {"event_id": "$" + answers}}
        return self.mx.call("PUT", "/rooms/%s/send/m.room.message/%s" % (quote(room.id), quote(txn)),
                            body=content)["event_id"][1:]

    def read(self, room, msg):
        self.mx.call("POST", "/rooms/%s/receipt/m.read/%s" % (quote(room.id), quote("$" + msg)), body={})

    # ---- new chats, through the provisioning API of the bridge

    def ask_bridge(self, path, body, timeout):
        # Status 200 for its errors: not every phone gives an app the text that comes with others.
        try:
            reply, _ = self.bridge.raw("POST", "/provision/v3/" + path, {"user_id": self.me},
                                       json.dumps(body).encode(), "application/json", timeout)
            return json.loads(reply)
        except ValueError:
            raise Refused(200, "bridge", "the Messenger bridge gave a strange answer") from None
        except MatrixError as e:
            log("the bridge refused a request:", e)
            text = str(e).partition(e.code)[2].strip()
            if e.status == 0:
                text = "the Messenger bridge does not answer"
            raise Refused(200, "bridge", cut(phone_text(text), 200) or "Messenger did not accept it") from None

    def known_people(self):
        """Messenger id -> (chat, name, picture) of everyone you have a chat with."""
        known = {}
        for room in self.chats():
            with self.cond:
                other = self.partner(room)
                if other:
                    known.setdefault(other[len("@facebook_"):].split(":")[0], (
                        room, phone_text(self.person(room, other)), self.avatar_id(room)))
        return known

    def search(self, text):
        known = self.known_people()
        if not text:
            return ["\t".join([i, field(name), room.short, self.picture_field(picture)])
                    for i, (room, name, picture) in known.items()]
        lines = []
        for person in (self.ask_bridge("search_users", {"query": text}, 60).get("results") or [])[:30]:
            i, name = str(person.get("id")), person.get("name")
            if not i.isdigit():
                continue
            picture = mxc(person.get("avatar_url"))
            with self.cond:
                self.found[i] = picture
            lines.append("\t".join([i, field(phone_text(name if isinstance(name, str) and name else i)),
                                    known[i][0].short if i in known else "", self.picture_field(picture)]))
        return lines

    def person_picture(self, person):
        with self.cond:
            if person in self.found:
                return self.found[person]
        known = self.known_people().get(person)
        return known and known[2]

    def new_chat(self, people, name, txn):
        with self.making:                # the phone may repeat a request that is still running
            if txn not in self.made:
                self.made[txn] = self.make_chat(people, name)
            return self.made[txn]

    def make_chat(self, people, name):
        """Short id of the chat, and a note about what did not work."""
        note = ""
        if len(people) == 1:
            known = self.known_people().get(people[0])
            if known:
                return known[0].short, note
            room_id = self.ask_bridge("create_dm/" + people[0], {}, 90).get("dm_room_mxid")
        else:
            room_id = self.ask_bridge("create_group/group", {"participants": people}, 90).get("mxid")
        if not isinstance(room_id, str) or not room_id:
            raise Refused(200, "bridge", "the bridge made no room for the chat")
        short = Room(room_id).short
        with self.cond:                  # it comes with the next sync
            there = self.cond.wait_for(lambda: room_id in self.rooms and self.is_chat(self.rooms[room_id]), 20)
        if not there:
            note = "The chat was made, but it is not in the list yet."
        elif name and len(people) > 1:
            try:
                self.rename(self.rooms[room_id], name)
            except (Refused, MatrixError) as e:
                note = "The group was made, but without the name: %s" % e
        return short, note

    # ---- groups

    def change(self, room, kind, key, content, done):
        """Lets the bridge change the state of a group in Messenger and waits for the outcome.

        A normal state event would need rights in the Matrix room, which the bridge gives
        only to admins, while Messenger lets everyone rename most groups. So Messenger
        decides. After a success the bridge changes the room, done() tells when that is here.
        """
        event = self.mx.call("PUT", "/rooms/%s/send/com.beeper.send_state/nokia-%s" % (
            quote(room.id), secrets.token_hex(8)),
            body={"type": kind, "state_key": key, "content": content})["event_id"]
        with self.cond:
            gone = lambda: kind == "m.room.member" and key == self.me and room.id not in self.rooms
            self.cond.wait_for(lambda: event in self.statuses or gone(), 45)
            if gone() and not self.cond.wait_for(lambda: event in self.statuses, 1):
                raise Unsure()
            if event not in self.statuses:
                raise Refused(200, "bridge", "the bridge did not say if it worked. "
                              "Are its two new settings switched on?")
            status = self.statuses.pop(event)
        if status.get("status") != "SUCCESS":
            log("the bridge could not change a group:", status)
            text = str(status.get("message") or status.get("internal_error") or "Messenger did not accept it")
            reason = str(status.get("internal_error")).partition("server rejected message: ")[2]
            if reason:                   # says more than the message
                text = "Messenger refused it: " + reason
            if "send state requests" in text:
                text = "the new settings of the bridge are not switched on yet"
            raise Refused(200, "bridge", cut(phone_text(text), 200))
        with self.cond:
            self.cond.wait_for(done, 5)

    def rename(self, room, name):
        self.change(room, "m.room.name", "", {"name": name},
                    lambda: room.state.get(("m.room.name", ""), {}).get("name") == name)

    def set_group_photo(self, room, data, info):
        url = self.upload(data, info["mimetype"], "group")
        self.change(room, "m.room.avatar", "", {"url": url},
                    lambda: room.state.get(("m.room.avatar", ""), {}).get("url") == url)

    def leave(self, room):
        try:
            self.change(room, "m.room.member", self.me, {"membership": "leave"},
                        lambda: room.id not in self.rooms)
        except Unsure:
            # If Messenger refuses, the bridge says so and you stay in the room. So being out
            # of it means that it worked, unless bridge_matrix_leave is off.
            log("left a group. If it comes back, switch on bridge_matrix_leave in the bridge")

    def member(self, person):
        return "@facebook_%s:%s" % (person, self.domain)

    def set_member(self, room, person, membership):
        who = self.member(person)
        self.change(room, "m.room.member", who, {"membership": membership},
                    lambda: (who in self.people(room)) == (membership == "invite"))

    def add_members(self, room, people):
        """A note about those who could not be added."""
        def add(person):
            try:
                self.set_member(room, person, "invite")
                return ""
            except (Refused, MatrixError) as e:
                return str(e)
        problems = list(filter(None, self.pool.map(add, people)))
        if len(problems) == len(people):
            raise Refused(200, "bridge", problems[0])
        return "%d of %d could not be added: %s" % (len(problems), len(people), problems[0]) if problems else ""

    def set_admin(self, room, person, admin):
        who = self.member(person)
        levels = self.mx.call("GET", "/rooms/%s/state/m.room.power_levels" % quote(room.id))
        levels["users"] = {**levels.get("users", {}), who: ADMIN if admin else 0}
        self.change(room, "m.room.power_levels", "", levels, lambda: self.is_admin(room, who) == admin)

    def is_admin(self, room, user):
        users = room.state.get(("m.room.power_levels", ""), {}).get("users")
        level = users.get(user) if isinstance(users, dict) else 0
        return isinstance(level, int) and level >= ADMIN

    def members(self, room):
        """(Messenger id or "me", name, is admin, picture) of the people of a group, you first."""
        # Your own Messenger account is there too in some groups, marked as a service.
        hidden = room.state.get(("io.element.functional_members", ""), {}).get("service_members")
        hidden = hidden if isinstance(hidden, list) else []
        found, mine = [], mxc(room.state.get(("m.room.member", self.me), {}).get("avatar_url"))
        for user in self.people(room):
            picture = mxc(room.state["m.room.member", user].get("avatar_url"))
            if user in hidden:
                mine = picture or mine
            else:
                found.append((user[len("@facebook_"):].split(":")[0], phone_text(self.person(room, user)),
                              self.is_admin(room, user), picture))
        found.sort(key=lambda m: (not m[2], m[1].lower()))
        found.insert(0, ("me", "You", self.is_admin(room, self.me), mine))
        self.found.update((m[0], m[3]) for m in found)
        return found

    def poll(self, seq, wait):
        boot, _, num = seq.partition(".")
        old = int(num) if boot == self.boot and num.isdigit() else -1
        with self.cond:
            if old >= 0:
                self.cond.wait_for(lambda: self.seq > old, timeout=wait)
            return self.seq_text(), [r for r in self.chats() if r.seq > old]

    def seq_text(self):
        return "%s.%d" % (self.boot, self.seq)


# ---------------------------------------------------------------- HTTP

class Unsure(Exception):
    pass


class Refused(Exception):
    def __init__(self, status, code, text):
        super().__init__(text)
        self.status, self.code, self.text = status, code, text


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version, sys_version = "nokiagw", ""
    timeout = 60
    gw = key = None
    failures = {}                        # address -> times of recent wrong keys
    failures_lock = threading.Lock()
    links = {}                           # secret name -> (path of a video, when it ends)

    def log_message(self, *args):        # chats and texts stay out of the journal
        pass

    def reply(self, status, data, ctype="text/plain; charset=utf-8", extra=()):
        self.close_connection = True
        self.send_response(status)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "close")
        for k, v in extra:
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        self.handle_any("GET")

    def do_HEAD(self):
        self.handle_any("HEAD")

    def do_POST(self):
        self.handle_any("POST")

    def send_file(self, name, method):
        """A video for a program that can't send the key. The secret name stands in for it."""
        path, until = self.links.get(name, ("", 0))
        if time.monotonic() > until or not os.path.exists(path):
            raise Refused(404, "bad", "this link is over, open the video in Messenger again")
        size = os.path.getsize(path)
        start, end = 0, size - 1
        part = re.fullmatch(r"bytes=([0-9]{1,12})-([0-9]{0,12})", self.headers.get("Range", ""))
        if part and int(part[1]) < size:
            start, end = int(part[1]), min(int(part[2] or end), end)
        if not part or end < start:
            part, start, end = None, 0, size - 1
        self.close_connection = True
        self.send_response(206 if part else 200)
        self.send_header("Content-Type", "video/mp4")
        self.send_header("Content-Length", str(end - start + 1))
        self.send_header("Accept-Ranges", "bytes")
        if part:
            self.send_header("Content-Range", "bytes %d-%d/%d" % (start, end, size))
        self.send_header("Connection", "close")
        self.end_headers()
        if method == "GET":
            with open(path, "rb") as f:
                f.seek(start)
                left = end - start + 1
                while left > 0:
                    data = f.read(min(left, 65536))
                    if not data:
                        break
                    self.wfile.write(data)
                    left -= len(data)

    def handle_any(self, method):
        try:
            url = urllib.parse.urlsplit(self.path)
            self.visitor = self.find_visitor()
            if (method, url.path) == ("GET", "/"):
                if not self.visitor.is_private:
                    self.check_key()              # strangers don't learn what this is
                self.reply(200, PAGE.encode(), "text/html; charset=utf-8", [
                    ("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; "
                     "script-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'")])
                return
            if url.path.startswith("/v/") and method in ("GET", "HEAD"):
                self.send_file(url.path[3:], method)
                return
            q = dict(urllib.parse.parse_qsl(url.query))
            photo = method == "POST" and (url.path in ("/photo", "/part")
                                          or url.path == "/group" and q.get("do") == "photo")
            body = self.read_body() if method == "POST" and not photo else b""
            self.check_key()
            if photo:                             # big, so only with the right key
                body = self.read_body(MAX_PHOTO)
            handler = {("GET", "/chats"): self.chats, ("GET", "/msgs"): self.msgs,
                       ("GET", "/poll"): self.poll, ("POST", "/send"): self.send,
                       ("GET", "/photo"): self.photo, ("POST", "/photo"): self.send_photo,
                       ("POST", "/read"): self.read, ("POST", "/react"): self.react,
                       ("POST", "/people"): self.people, ("POST", "/new"): self.new_chat,
                       ("GET", "/video"): self.video, ("POST", "/video"): self.send_video,
                       ("GET", "/link"): self.link,
                       ("POST", "/part"): self.part, ("GET", "/group"): self.group, ("POST", "/group"): self.change_group,
                       ("GET", "/avatar"): self.avatar, ("POST", "/unsend"): self.unsend}.get((method, url.path))
            if not handler:
                raise Refused(404, "bad", "no such address")
            if self.gw.login_lost:
                raise Refused(503, "login", "Matrix login expired, run setup again")
            if not self.gw.ready:
                raise Refused(503, "wait", "not connected to Matrix yet")
            lines = handler(q, body)
            if isinstance(lines, tuple):          # a picture and its type
                self.reply(200, *lines)  # and sometimes more headers
                return
            self.reply(200, ("\n".join(lines) + "\n").encode("utf-8", "replace"))
        except Refused as e:
            self.fail(e.status, e.code, e.text)
        except MatrixError as e:
            log("Matrix request failed:", e)
            self.fail(502, "matrix", "Matrix error: " + e.code)
        except (ConnectionError, TimeoutError):
            self.close_connection = True          # the phone went away
        except Exception as e:
            log("request failed: %r" % e)
            self.fail(500, "bad", "gateway error, see its log")

    def fail(self, status, code, text):
        try:
            self.reply(status, ("ERR\t%s\t%s\n" % (code, field(text))).encode())
        except OSError:
            self.close_connection = True

    def find_visitor(self):
        """The address a request really comes from. Only the HTTPS server on this computer is
        believed when it names another one, and only through it may that be on the internet."""
        peer = ipaddress.ip_address(self.client_address[0])
        named = self.headers.get_all("X-Forwarded-For")
        if peer.is_loopback and named:
            try:                                  # the last one was added by that server
                return ipaddress.ip_address(named[-1].split(",")[-1].strip())
            except ValueError:
                raise Refused(400, "bad", "X-Forwarded-For is invalid") from None
        if not peer.is_private:
            raise Refused(403, "key", "home network only")
        return peer

    def check_key(self):
        addr, now = self.visitor, time.monotonic()
        if addr.version == 6:                     # one visitor has a whole /64
            addr = ipaddress.ip_network((addr, 64), strict=False)
        with self.failures_lock:
            for old in [a for a, times in self.failures.items() if now - times[-1] >= 60]:
                del self.failures[old]
            recent = [t for t in self.failures.get(addr, []) if now - t < 60]
            if len(recent) >= 10:
                raise Refused(429, "slow", "too many wrong keys, wait a minute")
            given = self.headers.get("X-Key", "").strip()
            if hmac.compare_digest(given.encode("utf-8", "replace"), self.key.encode()):
                self.failures.pop(addr, None)
                return
            self.failures[addr] = recent + [now]
        raise Refused(403, "key", "wrong or missing key")

    def read_body(self, limit=MAX_BODY):
        """Java ME phones may switch to chunked encoding, which http.server can't read."""
        too_big = Refused(413, "big", "message too long")
        if "chunked" not in self.headers.get("Transfer-Encoding", "").lower():
            size = self.headers.get("Content-Length", "0")
            if not size.isdigit():
                raise Refused(400, "bad", "bad Content-Length")
            if int(size) > limit:
                raise too_big
            data = self.rfile.read(int(size))
            if len(data) != int(size):
                raise Refused(400, "bad", "message cut off")
            return data
        data = b""
        while True:
            head = self.rfile.readline(100).split(b";")[0].strip()
            if not re.fullmatch(rb"[0-9a-fA-F]{1,8}", head):
                raise Refused(400, "bad", "message cut off")
            size = int(head, 16)
            if size == 0:
                while self.rfile.readline(1000).strip():
                    pass
                return data
            if len(data) + size > limit:
                raise too_big
            part = self.rfile.read(size)
            if len(part) != size or self.rfile.readline(10).strip():
                raise Refused(400, "bad", "message cut off")
            data += part

    # ---- addresses

    @staticmethod
    def number(q, name, default, top):
        value = q.get(name, "")
        return max(1, min(int(value), top)) if re.fullmatch(r"[0-9]{1,6}", value) else default

    def room(self, q):
        room = self.gw.find(q.get("c", ""))
        if not room:
            raise Refused(404, "nochat", "no such chat")
        return room

    def chats(self, q, body):
        with self.gw.cond:
            return ["OK\t" + self.gw.seq_text()] + [
                self.gw.line(r) for r in self.gw.chats()[:self.number(q, "n", 30, 200)]]

    def msgs(self, q, body):
        room, cursor = self.room(q), q.get("b")
        if cursor and not re.fullmatch(r"[A-Za-z0-9_.~-]{1,300}", cursor):
            raise Refused(400, "bad", "bad cursor")
        events, older = self.gw.history(room, self.number(q, "n", 20, 50), cursor)
        return ["OK\t" + (older or "-")] + self.gw.message_lines(room, events)

    def target(self, q):
        room, txn = self.room(q), q.get("t", "")
        if not re.fullmatch(r"[A-Za-z0-9_.-]{1,64}", txn):
            raise Refused(400, "bad", "t is missing or invalid")
        return room, txn, self.msg_id(q, "r") if q.get("r") else None

    @staticmethod
    def msg_id(q, name="m"):
        msg = q.get(name, "")
        if not re.fullmatch(r"[A-Za-z0-9_.:/+-]{1,255}", msg):
            raise Refused(400, "bad", name + " is missing or invalid")
        return msg

    def photo(self, q, body):
        w = self.number(q, "w", 0, 1000)
        if not w:
            return self.gw.photo(self.room(q), self.msg_id(q), q.get("s"))
        h, of = self.number(q, "h", w, 1000), self.number(q, "of", 0, 10000)
        if Image:
            x, y = (int(q[k]) if re.fullmatch(r"[0-9]{1,5}", q.get(k, "")) else 0 for k in "xy")
            return self.gw.fitted(self.room(q), self.msg_id(q), w, h, of, x, y)
        if of:
            raise Refused(415, "big", "zooming needs Pillow on the server")
        return self.gw.photo(self.room(q), self.msg_id(q), "big" if w > 160 else None)

    def avatar(self, q, body):
        size, person = self.number(q, "w", 40, 200), q.get("p")
        if person:
            return self.gw.avatar(self.gw.person_picture(person), size)
        room = self.room(q)
        with self.gw.cond:
            found = self.gw.avatar_id(room)
        return self.gw.avatar(found, size)

    @staticmethod
    def text(body):
        try:
            return body.decode("utf-8").strip()
        except UnicodeDecodeError:
            raise Refused(400, "bad", "text is not UTF-8") from None

    def people(self, q, body):
        return ["OK"] + self.gw.search(self.text(body)[:100])

    def persons(self, body):
        people = list(dict.fromkeys(self.text(body).split()))
        if not 0 < len(people) <= MAX_PEOPLE or not all(re.fullmatch(r"[0-9]{1,20}", p) for p in people):
            raise Refused(400, "bad", "no valid list of people")
        return people

    def group(self, q, body):
        room = self.room(q)
        with self.gw.cond:
            return ["OK"] + ["\t".join([person, field(name), "a" if admin else "", self.gw.picture_field(picture)])
                             for person, name, admin, picture in self.gw.members(room)]

    def change_group(self, q, body):
        room, what, note = self.room(q), q.get("do"), ""
        if what == "name":
            name = " ".join(self.text(body).split())[:100]
            if not name:
                raise Refused(400, "bad", "the name is empty")
            self.gw.rename(room, name)
        elif what == "photo":
            info = picture_info(body)
            if not info:
                raise Refused(400, "bad", "not a JPEG or PNG picture")
            self.gw.set_group_photo(room, body, info)
        elif what == "leave":
            self.gw.leave(room)
        elif what == "add":
            note = self.gw.add_members(room, self.persons(body))
        elif what in ("remove", "admin", "member"):
            person = self.persons(body)[0]
            if what == "remove":
                self.gw.set_member(room, person, "leave")
            else:
                self.gw.set_admin(room, person, what == "admin")
        else:
            raise Refused(400, "bad", "do is invalid")
        return ["OK\t" + field(note)]

    def new_chat(self, q, body):
        people = self.persons(body)
        if not re.fullmatch(r"[A-Za-z0-9_.-]{1,64}", q.get("t", "")):
            raise Refused(400, "bad", "t is missing or invalid")
        chat, note = self.gw.new_chat(people, q.get("n", "").strip()[:100], q["t"])
        return ["OK\t%s\t%s" % (chat, field(note))]

    def unsend(self, q, body):
        self.gw.unsend(self.room(q), self.msg_id(q))
        return ["OK"]

    def send_photo(self, q, body):
        room, txn, answers = self.target(q)
        info = picture_info(body)
        if not info:
            raise Refused(400, "bad", "not a JPEG or PNG picture")
        return ["OK\t" + self.gw.send_photo(room, body, info, "nokia-" + txn, answers)]

    @staticmethod
    def offset(q):
        value = q.get("at", "0")
        if not re.fullmatch(r"[0-9]{1,9}", value):
            raise Refused(400, "bad", "at is invalid")
        return int(value)

    @staticmethod
    def upright(q):
        size = q.get("u", "")
        if size and size not in Videos.UPRIGHT:
            raise Refused(400, "bad", "u is not a size this gateway knows")
        return size

    def link(self, q, body):
        path, _ = self.gw.video(self.room(q), self.msg_id(q), self.upright(q))
        if not path:
            raise Refused(409, "wait", "the video is still being converted")
        now, name = time.monotonic(), secrets.token_urlsafe(16) + ".mp4"
        with self.failures_lock:
            for old in [k for k, v in self.links.items() if v[1] < now]:
                del self.links[old]
            self.links[name] = (path, now + 3600)
        return ["OK\t/v/" + name]

    def video(self, q, body):
        room, msg, upright = self.room(q), self.msg_id(q), self.upright(q)
        if "at" in q:
            n = int(q["n"]) if re.fullmatch(r"[0-9]{1,8}", q.get("n", "")) else 65536
            return self.gw.video_piece(room, msg, upright, self.offset(q), min(n, MAX_PIECE))
        path, percent = self.gw.video(room, msg, upright)
        return ["OK\t%s\t%d" % (os.path.getsize(path) if path else "", percent)]

    def part(self, q, body):
        if not re.fullmatch(r"[A-Za-z0-9_.-]{1,64}", q.get("t", "")):
            raise Refused(400, "bad", "t is missing or invalid")
        return ["OK\t%d" % self.gw.take_piece(q["t"], self.offset(q), body)]

    def send_video(self, q, body):
        room, txn, answers = self.target(q)
        msg, percent = self.gw.send_video(room, txn, answers)
        return ["OK\t%s\t%d" % (msg or "", percent)]

    def send(self, q, body):
        room, txn, answers = self.target(q)
        text = self.text(body)
        if not text:
            raise Refused(400, "bad", "empty message")
        return ["OK\t" + self.gw.send(room, text, "nokia-" + txn, answers)]

    def read(self, q, body):
        self.gw.read(self.room(q), self.msg_id(q))
        return ["OK"]

    def react(self, q, body):
        room, msg, code = self.room(q), self.msg_id(q), q.get("e", "")
        if not re.fullmatch(r"([0-9a-f]{1,5}(-[0-9a-f]{1,5}){0,9})?", code):
            raise Refused(400, "bad", "e is invalid")
        self.gw.react(room, msg, code)
        return ["OK"]

    def poll(self, q, body):
        with self.gw.cond:
            seq, rooms = self.gw.poll(q.get("s", ""), self.number(q, "w", 25, 50))
            return ["OK\t" + seq] + [self.gw.line(r) for r in rooms]


PAGE = """<!DOCTYPE html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width"><title>Nokia gateway test</title>
<style>body{font:15px sans-serif;max-width:44em;margin:1em auto;padding:0 1em}
#chats button{display:block;width:100%;text-align:left;margin:3px 0;padding:6px}
#msgs p{margin:4px 0;white-space:pre-wrap;overflow-wrap:anywhere}.o{color:#06c}.s{color:#777}
#err{color:#b00}form{margin:.7em 0}#text{width:70%}</style>
<h1>Nokia gateway test</h1>
<form id="login"><input id="key" type="password" placeholder="key" autocomplete="off">
<button>Load chats</button></form><div id="err" role="alert"></div><div id="chats"></div>
<div id="chat" hidden><h2 id="title"></h2><button id="older">Older</button><div id="msgs"></div>
<form id="send"><input id="text" placeholder="message" autocomplete="off"> <button>Send</button></form>
<button id="read">Mark read</button></div>
<script>
const $ = id => document.getElementById(id);
let chat = '', older = '-', newest = '', polling = false, seq = '';
const un = s => s.replace(/\\\\(.)/g, (m, c) => c === 'n' ? '\\n' : c === 't' ? '\\t' : c);
async function call(path, body) {
  const r = await fetch(path, {method: body === undefined ? 'GET' : 'POST', body,
                               headers: {'X-Key': $('key').value.trim()}});
  const rows = (await r.text()).replace(/\\n$/, '').split('\\n').map(l => l.split('\\t').map(un));
  if (rows[0][0] !== 'OK') throw new Error(rows[0].slice(1).join(': '));
  $('err').textContent = '';
  return rows;
}
const guard = f => async e => { if (e) e.preventDefault();
  try { await f(); } catch (x) { $('err').textContent = x.message; } };
async function chats() {
  const rows = await call('/chats'); seq = rows[0][1]; $('chats').replaceChildren();
  for (const [id, unread, t, name, last] of rows.slice(1)) {
    const b = document.createElement('button');
    b.textContent = (unread > 0 ? '(' + unread + ') ' : '') + name + ' - ' + last;
    b.onclick = guard(async () => { chat = id; $('title').textContent = name;
      $('chat').hidden = false; await msgs(); });
    $('chats').append(b);
  }
  if (rows.length === 1) $('err').textContent = 'Connected, but there are no Messenger chats.';
}
async function msgs(cursor) {
  const rows = await call('/msgs?c=' + chat + (cursor ? '&b=' + cursor : '')); older = rows[0][1];
  $('older').hidden = older === '-';
  const ps = rows.slice(1).map(([id, kind, t, who, text]) => {
    const p = document.createElement('p'); p.className = kind;
    p.textContent = new Date(t * 1000).toLocaleString() + '  ' + who + ': ' + text; return p; });
  if (cursor) $('msgs').prepend(...ps);
  else { $('msgs').replaceChildren(...ps); newest = rows.length > 1 ? rows[rows.length - 1][0] : ''; }
}
async function poll() {
  if (polling) return; polling = true;
  try { for (;;) { const rows = await call('/poll?w=25&s=' + seq); seq = rows[0][1];
    if (rows.length > 1) { await chats(); if (rows.some(r => r[0] === chat)) await msgs(); } } }
  catch (x) { $('err').textContent = 'Updates stopped, press Load chats: ' + x.message; }
  polling = false;
}
$('login').onsubmit = guard(async () => { await chats(); poll(); });
$('older').onclick = guard(() => msgs(older));
$('read').onclick = guard(async () => { if (newest) await call('/read?c=' + chat + '&m=' + newest, ''); });
$('send').onsubmit = guard(async () => { if (!$('text').value.trim()) return;
  await call('/send?c=' + chat + '&t=' + Date.now(), $('text').value); $('text').value = ''; await msgs(); });
</script></html>
"""


# ---------------------------------------------------------------- commands

def load_config():
    try:
        with open(CONFIG, encoding="utf-8") as f:
            return json.load(f)
    except FileNotFoundError:
        sys.exit("No config yet. Run: sudo python3 %s setup" % os.path.abspath(__file__))
    except PermissionError:
        sys.exit("Not allowed to read the config. Put sudo in front of the command.")


def setup():
    folder = os.path.dirname(CONFIG)
    try:
        os.makedirs(folder, mode=0o700, exist_ok=True)
        old = load_config() if os.path.exists(CONFIG) else {}
        if not os.access(folder, os.W_OK):
            raise PermissionError
    except PermissionError:
        sys.exit("Put sudo in front of the command.")
    base = old.get("homeserver", os.environ.get("NOKIAGW_HOMESERVER", "http://127.0.0.1:8008"))
    print("Log in with the same Matrix account you use in Element.")
    user = input("Matrix username (without @ and the part after the colon): ").strip()
    password = getpass.getpass("Matrix password (nothing shows while you type): ")
    try:
        r = Matrix(base).call("POST", "/login", body={
            "type": "m.login.password", "identifier": {"type": "m.id.user", "user": user},
            "password": password, "initial_device_display_name": "Nokia gateway"})
    except MatrixError as e:
        if e.status == 403:
            sys.exit("Wrong username or password. Nothing was changed.")
        sys.exit("Login failed: %s. Nothing was changed." % e)
    cfg = {"homeserver": base, "user_id": r["user_id"], "access_token": r["access_token"],
           "key": old.get("key") or "%016d" % secrets.randbelow(10 ** 16),
           "listen": old.get("listen", "0.0.0.0"), "port": old.get("port", 8090)}
    tmp = CONFIG + ".new"
    with os.fdopen(os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w") as f:
        json.dump(cfg, f, indent=1)
    os.replace(tmp, CONFIG)
    if old.get("access_token"):
        try:
            Matrix(base, old["access_token"]).call("POST", "/logout", body={})
        except MatrixError:
            pass                         # it had expired already
    print("Logged in as %s. Config saved." % r["user_id"])


def run():
    cfg = load_config()
    Handler.gw, Handler.key = Gateway(cfg), cfg["key"]
    server = ThreadingHTTPServer((cfg["listen"], cfg["port"]), Handler)
    server.daemon_threads = True
    threading.Thread(target=Handler.gw.sync_forever, daemon=True).start()
    log("listening on port %d, %s" % (cfg["port"], "Pillow resizes the photos" if Image else
                                      "no Pillow, so photos only come in Synapse's sizes"))
    server.serve_forever()


if __name__ == "__main__":
    command = sys.argv[1] if len(sys.argv) == 2 else ""
    if command == "setup":
        setup()
    elif command == "show-key":
        print(load_config()["key"])
    elif command == "run":
        try:
            run()
        except KeyboardInterrupt:
            pass
    else:
        sys.exit("Usage: nokiagw.py setup | show-key | run")
