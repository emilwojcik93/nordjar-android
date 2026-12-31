#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""A pretend car that is a display, for a phone on the desk (docs/PROTOCOL.md). Python standard library only.

    python3 tests/car.py HOST PORT SECONDS FOLDER [--token TEXT] [--slow MS] [--channels N] [--sizes LIST]
                         [--touch] [--cannot] [--no-probe] [--variants N] [--gap-below MS]
                         [--play FILE] [--video-delay MS] [--audio-delay MS]

It answers each READY that has a size with START, sends an ACK 26 ms after each picture (the delay of the decoder of
the car), CAPS once a connection and REPORT each second. After SETTINGS log=1 it sends lines of a log. It prints
STATE, SETTINGS, OVERLAY, METRICS and one line a second, and writes FOLDER/video.h264 and FOLDER/sound.wav. As the
car, it connects again 2 s after a connection ends, until SECONDS are over.

--token: 16 characters or 32 hexadecimal digits; without it, a token is made once and kept in FOLDER/token.
--slow: from 5 s on, each 10 s it reads nothing for MS ms. --channels, --sizes: what it says in CAPS.
--touch: a finger moves across the picture each 5 s. --cannot: it refuses the first size.
On the first connection, allow the car on the phone.

The delay measurement (docs/PROTOCOL.md): CAPS says probe=1, unless --no-probe is given, and probe_present=N of
--variants. With probe_link=udp the car takes FRAME and AUDIO as datagrams. --gap-below: sound buffers of together
less than MS ms have a gap each second. --play: what a camera and a microphone at this car would get, as numbers in
FILE, one "kind time" a line, the time in ns of the monotonic clock of this computer: "V t 1" or "V t 0" when the
screen turns white or dark, --video-delay ms after the picture came; "A t" when a click begins to sound, --audio-delay
ms after its samples came. A picture is white if it begins with the bytes FLSH 1: that is what the test on a PC sends
(tests/DelayRunTest.java). A real H.264 picture is not decoded, so a stream of the app gives only "A" lines.
"""
import argparse
import collections
import os
import secrets
import select
import socket
import struct
import time
import wave

SIZES = "896x1024,896x960,1280x720,1280x640,960x540,736x416"
CAPS = "app=pretend\nplace=748x856\nsizes=%s\nexact=good\nshown=896x1024:31,748x856:44\nsound_channels=%d\nsound_ac3=0\n"
DECODER = 0.026


def token_of(text, folder):
    """16 bytes: from the argument, else from FOLDER/token, which is made the first time."""
    if not text:
        path = os.path.join(folder, "token")
        if not os.path.exists(path):
            with open(os.open(path, os.O_WRONLY | os.O_CREAT, 0o600), "w") as f:
                f.write(secrets.token_hex(16))
        with open(path) as f:
            text = f.read().strip()
    token = bytes.fromhex(text) if len(text) == 32 else text.encode()
    if len(token) != 16:
        raise SystemExit("the token must have 16 characters or 32 hexadecimal digits")
    return token


class Car:
    def __init__(self, args):
        os.makedirs(args.folder, exist_ok=True)
        self.address = (args.host, args.port)
        self.token = token_of(args.token, args.folder)
        self.caps = CAPS % (args.sizes, args.channels)
        self.slow = args.slow / 1000
        self.video = open(os.path.join(args.folder, "video.h264"), "wb")
        self.folder = args.folder
        self.wav = None
        self.channels = 0
        self.touch = args.touch
        self.cannot = args.cannot
        self.probe = args.probe
        if self.probe:
            self.caps += "probe=1\nprobe_present=%d\n" % args.variants
        self.gap_below = args.gap_below
        self.play = open(args.play, "a", buffering=1) if args.play else None
        self.video_delay = args.video_delay / 1000
        self.audio_delay = args.audio_delay / 1000
        self.white = False
        self.loud = False
        self.settings = {}
        self.udp = None
        self.parts = {}
        self.count = collections.Counter()
        self.total = collections.Counter()
        self.socket = None

    def connect(self):
        self.socket = socket.socket()
        if self.slow:
            # Small, so that the phone soon feels that the car does not read.
            self.socket.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 65536)
        self.socket.settimeout(5)
        self.socket.connect(self.address)
        self.socket.settimeout(10)
        self.data = b""
        self.ready = (0, 0)
        self.acks = collections.deque()
        self.told = False
        self.log = False
        self.state = "-"
        self.settings = {}
        self.parts = {}
        self.send(1, b"IHUC" + struct.pack(">HHHBB16s", 1, 748, 856, 60, 1 | 4 | 64, self.token) + b"Pretend car")

    def send(self, kind, payload=b""):
        self.socket.sendall(struct.pack(">BBHI", kind, 0, 0, len(payload)) + payload)

    def message(self, kind, flags, p):
        if kind == 16:
            fps, width, height = p[1], *struct.unpack(">HH", p[2:6])
            self.ready = (width, height)
            print("READY %dx%d at %d" % (width, height, fps))
            if not self.told:
                self.told = True
                self.send(32, self.caps.encode())
            if width and self.cannot:
                self.cannot = False
                self.send(35, struct.pack(">HH", width, height) + b"pretend: the decoder refuses this size")
                print("CANNOT %dx%d" % (width, height))
            elif width:
                self.send(7)
        elif kind == 17:
            self.count["config"] += 1
        elif kind == 18:
            number = struct.unpack(">I", p[:4])[0]
            self.video.write(p[8:])
            if self.play and p[8:12] == b"FLSH":
                white = p[12:13] == b"1"
                if white != self.white:
                    self.white = white
                    self.note("V", time.monotonic_ns(), self.video_delay, " %d" % white)
            self.count["pictures"] += 1
            self.count["key"] += flags & 1
            self.count["bytes"] += len(p) - 8
            self.acks.append((time.monotonic() + DECODER, number))
        elif kind == 42:
            channels, frames = p[4], struct.unpack(">H", p[6:8])[0]
            if channels != self.channels:
                self.channels = channels
                if self.wav:
                    self.wav.close()
                name = "sound.wav" if not self.total["wav"] else "sound%d.wav" % self.total["wav"]
                self.total["wav"] += 1
                self.wav = wave.open(os.path.join(self.folder, name), "wb")
                self.wav.setparams((channels, 2, 48000, 0, "NONE", ""))
            self.wav.writeframes(p[8:])
            if self.play:
                first = next((i for i in range(frames) if abs(struct.unpack_from("<h", p, 8 + 2 * channels * i)[0]) > 1000),
                             None)
                if first is not None and not self.loud:
                    self.note("A", time.monotonic_ns() + first * 1000000000 // 48000, self.audio_delay)
                self.loud = first is not None
            self.count["sound"] += frames
        elif kind == 43:
            self.state = "%d %s" % (p[0], p[1:].decode("utf-8", "replace"))
            print("STATE", self.state)
        elif kind == 40:
            text = p.decode()
            print("SETTINGS", " ".join(text.split()))
            self.settings.update(line.split("=", 1) for line in text.split() if "=" in line)
            self.log = self.settings.get("log") == "1"
            if not (self.probe and self.settings.get("probe_link") == "udp") and self.udp:
                self.udp.close()
                self.udp = None
        elif kind == 41:
            print("OVERLAY", p.decode("utf-8", "replace"))
        elif kind == 44:
            print("METRICS", " ".join(p.decode("utf-8", "replace").split()))
        elif kind == 20:
            print("WAIT:", p.decode())
            self.socket.settimeout(120)
        elif kind == 22:
            raise ConnectionError("REFUSED: " + p.decode())

    def note(self, kind, ns, delay, more=""):
        self.play.write("%s %d%s\n" % (kind, ns + int(delay * 1e9), more))

    def hello_udp(self):
        """Once a second while the phone asks for UDP: IHUP and the number, to the port of the phone."""
        if not self.probe or self.settings.get("probe_link") != "udp":
            return
        if not self.udp:
            self.udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            self.udp.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 1 << 20)
            self.udp.connect((self.address[0], self.address[1]))
            self.parts = {}
        self.udp.send(b"IHUP" + struct.pack(">I", int(self.settings["probe_udp_key"])))

    def datagram(self, d):
        """u32 key, u32 message number, u16 part, u16 parts, body. No part is sent again."""
        if len(d) < 12:
            return
        key, number, part, parts = struct.unpack(">IIHH", d[:12])
        if key != int(self.settings.get("probe_udp_key", -1)):
            return
        got = self.parts.setdefault(number, {})
        got[part] = d[12:]
        if len(got) == parts:
            whole = b"".join(got[i] for i in range(parts))
            del self.parts[number]
            kind, flags, _, length = struct.unpack(">BBHI", whole[:8])
            self.count["udp"] += 1
            self.message(kind, flags, whole[8:8 + length])
        for old in [n for n in self.parts if n < number - 4]:
            del self.parts[old]
            self.count["lost"] += 1
            self.send(4)

    def finger(self, phase, x, y):
        self.send(34, struct.pack(">BBHH", 0, phase, x, y))

    def run(self, seconds):
        start = time.monotonic()
        end = start + seconds
        self.tick = 0
        try:
            while time.monotonic() < end:
                try:
                    self.connect()
                    print("connected")
                    self.serve(start, end)
                except OSError as e:
                    print(e)
                finally:
                    self.socket.close()
                time.sleep(min(2, max(0, end - time.monotonic())))
        finally:
            self.video.close()
            if self.wav:
                self.wav.close()
        self.total.update(self.count)
        print("total: %d pictures, %d sound frames" % (self.total["pictures"], self.total["sound"]))

    def probe_report(self, c):
        if not self.probe:
            return ""
        together = int(self.settings.get("probe_audio_ms", 10)) * int(self.settings.get("probe_audio_buffers", 4))
        return ("sound_gaps=%d\ndecoder_median=25\ndecoder_p90=31\nrenderer=4\nlost=%d\n"
                % (together < self.gap_below and c["sound"] > 0, c["lost"]))

    def serve(self, start, end):
        """One connection, until the phone ends it or the time is over."""
        second = ping = time.monotonic()
        while time.monotonic() < end:
            wait = max(0, self.acks[0][0] - time.monotonic()) if self.acks else 0.05
            since = time.monotonic() - start - 5
            if self.udp:
                for ready in select.select([self.udp], [], [], 0)[0]:
                    ready.setblocking(False)
                    try:
                        while True:
                            self.datagram(ready.recv(2048))
                    except BlockingIOError:
                        ready.setblocking(True)
                wait = min(wait, 0.002)
            if self.slow and since >= 0 and since % 10 < self.slow:
                time.sleep(min(wait, 0.05))
            elif self.socket in select.select([s for s in (self.socket, self.udp) if s], [], [], min(wait, 0.05))[0]:
                part = self.socket.recv(65536)
                if not part:
                    print("the phone closed the connection")
                    return
                self.data += part
                while len(self.data) >= 8:
                    kind, flags, _, length = struct.unpack(">BBHI", self.data[:8])
                    if len(self.data) < 8 + length:
                        break
                    payload, self.data = self.data[8:8 + length], self.data[8 + length:]
                    self.message(kind, flags, payload)
            now = time.monotonic()
            while self.acks and self.acks[0][0] <= now:
                self.send(3, struct.pack(">II", self.acks.popleft()[1], int(DECODER * 1000)))
            if now - ping >= 4:
                ping = now
                self.send(5)
            if now - second >= 1:
                second = now
                self.tick += 1
                self.hello_udp()
                c = self.count
                self.send(33, ("shown=%d\ncame=%d\nskipped=0\ndecoder=26\nrtt=1\nsound=%s\nsound_wait=40\n"
                               "car=parked\npicture=%s\n" % (c["pictures"], c["pictures"],
                                                            "on" if c["sound"] else "idle",
                                                            "on" if c["pictures"] else "off")
                               + self.probe_report(c)).encode())
                if self.log:
                    self.send(36, ("pretend car: second %d\npretend car: shown=%d came=%d\n"
                                   % (self.tick, c["pictures"], c["pictures"])).encode())
                print("%3d s: %d pictures (%d key, %d config), %d kbit/s, %d sound frames in %d channels, state %s"
                      % (self.tick, c["pictures"], c["key"], c["config"], c["bytes"] * 8 // 1000, c["sound"],
                         self.channels, self.state))
                if c["udp"]:
                    print("%3d s: %d messages by UDP" % (self.tick, c["udp"]))
                self.total.update(c)
                self.count.clear()
                if self.touch and self.ready[0] and self.tick % 5 == 0:
                    self.finger(0, 16000, 32000)
                    self.finger(1, 48000, 32000)
                    self.finger(2, 48000, 32000)
                    print("TOUCH across the picture")


if __name__ == "__main__":
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument("host")
    a.add_argument("port", type=int)
    a.add_argument("seconds", type=float)
    a.add_argument("folder")
    a.add_argument("--token")
    a.add_argument("--slow", type=int, default=0, metavar="MS")
    a.add_argument("--channels", type=int, default=6, choices=(2, 6, 8))
    a.add_argument("--sizes", default=SIZES)
    a.add_argument("--touch", action="store_true")
    a.add_argument("--cannot", action="store_true")
    a.add_argument("--no-probe", dest="probe", action="store_false")
    a.add_argument("--variants", type=int, default=0, metavar="N")
    a.add_argument("--gap-below", type=int, default=0, metavar="MS")
    a.add_argument("--play", metavar="FILE")
    a.add_argument("--video-delay", type=float, default=80, metavar="MS")
    a.add_argument("--audio-delay", type=float, default=120, metavar="MS")
    args = a.parse_args()
    Car(args).run(args.seconds)
