#!/usr/bin/env python3
"""A small KDE Connect peer (protocol 8) for checking LinkCtrl in the Android emulator, written separately from
the app's own code (Python's ssl module and the openssl tool) so the two check each other. Synthetic data
only; it binds to 127.0.0.1 on its own ports and talks to the emulator through its port redirections:

    adb emu redir add udp:28716:1716          # our announcements reach the app's UDP port 1716
    adb forward tcp:28739 tcp:1739            # (and 1740..1742) the app's payload ports, for files from the app
    python3 -I mock_peer.py --fifo /path/in   # then write commands to the FIFO

The app hears the announcement from 10.0.2.2 and connects to 10.0.2.2:28750 (this script, as 127.0.0.1:28750).
Commands: pair · accept · reject · unpair · ping [text] · text TEXT · url URL · file PATH · clip TEXT ·
battery N · notif · cancel ID · mpris · ring · sms · announce · raw TYPE JSON
"""
import argparse
import hashlib
import json
import os
import socket
import ssl
import subprocess
import sys
import tempfile
import threading
import time
import uuid

ap = argparse.ArgumentParser()
ap.add_argument("--announce", default="127.0.0.1:28716")
ap.add_argument("--tcp", type=int, default=28750)
ap.add_argument("--payload", type=int, default=28760)
ap.add_argument("--forward-offset", type=int, default=27000)
ap.add_argument("--fifo", required=True)
ap.add_argument("--name", default="Mock PC")
args = ap.parse_args()

W = tempfile.mkdtemp(prefix="linkctrl-mock-")
DEV = uuid.uuid4().hex
KEY, CRT = os.path.join(W, "key.pem"), os.path.join(W, "cert.pem")
subprocess.run(["openssl", "req", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1", "-nodes",
                "-keyout", KEY, "-out", CRT, "-days", "3650", "-subj", f"/CN={DEV}/O=KDE/OU=KDE Connect"], check=True, capture_output=True)
os.makedirs(os.path.join(W, "received"), exist_ok=True)
lock = threading.Lock()
state = {"conn": None, "peer": None, "peer_cert": None, "pair_ts": None}


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


def caps():
    inc = ["kdeconnect.ping", "kdeconnect.battery", "kdeconnect.clipboard", "kdeconnect.clipboard.connect", "kdeconnect.share.request",
           "kdeconnect.notification", "kdeconnect.notification.request", "kdeconnect.notification.action", "kdeconnect.notification.reply",
           "kdeconnect.mpris", "kdeconnect.mpris.request", "kdeconnect.findmyphone.request", "kdeconnect.runcommand.request",
           "kdeconnect.systemvolume.request", "kdeconnect.mousepad.request", "kdeconnect.presenter", "kdeconnect.telephony",
           "kdeconnect.sms.messages", "kdeconnect.connectivity_report", "kdeconnect.runcommand", "kdeconnect.systemvolume"]
    out = ["kdeconnect.ping", "kdeconnect.battery", "kdeconnect.clipboard", "kdeconnect.share.request", "kdeconnect.notification",
           "kdeconnect.notification.request", "kdeconnect.mpris", "kdeconnect.mpris.request", "kdeconnect.findmyphone.request",
           "kdeconnect.runcommand", "kdeconnect.systemvolume", "kdeconnect.sms.request_conversations", "kdeconnect.systemvolume.request"]
    return inc, out


def identity(full):
    body = {"deviceId": DEV, "deviceName": args.name, "deviceType": "desktop", "protocolVersion": 8, "tcpPort": args.tcp}
    if full:
        body["incomingCapabilities"], body["outgoingCapabilities"] = caps()
    return {"id": int(time.time() * 1000), "type": "kdeconnect.identity", "body": body}


def send(kind, body, payload=None):
    p = {"id": int(time.time() * 1000), "type": kind, "body": body}
    if payload is not None:
        p["payloadSize"] = len(payload)
        p["payloadTransferInfo"] = {"port": args.payload}
        threading.Thread(target=serve_payload, args=(payload,), daemon=True).start()
        time.sleep(0.2)
    with lock:
        c = state["conn"]
        if c is None:
            log("NOT CONNECTED")
            return
        c.sendall((json.dumps(p) + "\n").encode())
    log("SENT", kind, json.dumps(body)[:200])


def serve_payload(data):
    """We send: we're the TLS server on our payload port (the receiver connects)."""
    srv = socket.socket()
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("127.0.0.1", args.payload))
    srv.listen(1)
    srv.settimeout(30)
    try:
        s, _ = srv.accept()
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(CRT, KEY)
        t = ctx.wrap_socket(s, server_side=True)
        t.sendall(data)
        t.close()
        log("PAYLOAD SENT", len(data))
    except Exception as e:
        log("PAYLOAD FAILED", e)
    finally:
        srv.close()


def spki(der_cert):
    pem = subprocess.run(["openssl", "x509", "-inform", "DER", "-pubkey", "-noout"], input=der_cert, capture_output=True, check=True).stdout
    return subprocess.run(["openssl", "pkey", "-pubin", "-outform", "DER"], input=pem, capture_output=True, check=True).stdout


def verification_key(ts):
    mine = spki(ssl.PEM_cert_to_DER_cert(open(CRT).read()))
    theirs = spki(state["peer_cert"])
    a, b = (mine, theirs) if mine > theirs else (theirs, mine)
    return hashlib.sha256(a + b + str(ts).encode()).hexdigest()[:8].upper()


def fetch_payload(p):
    """The app sends: connect to its payload port (forwarded to the host) as the TLS client."""
    port = p["payloadTransferInfo"]["port"] + args.forward_offset
    size = p.get("payloadSize", -1)
    name = os.path.basename(p["body"].get("filename", "payload.bin"))
    try:
        s = socket.create_connection(("127.0.0.1", port), timeout=10)
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
        ctx.check_hostname = False
        ctx.verify_mode = ssl.CERT_NONE
        ctx.load_cert_chain(CRT, KEY)
        t = ctx.wrap_socket(s)
        data = b""
        while size < 0 or len(data) < size:
            chunk = t.recv(65536)
            if not chunk:
                break
            data += chunk
        t.close()
        path = os.path.join(W, "received", name)
        open(path, "wb").write(data)
        log("RECEIVED FILE", path, len(data), hashlib.sha256(data).hexdigest()[:16])
    except Exception as e:
        log("FETCH FAILED", e)


def handle(p):
    kind, body = p.get("type"), p.get("body", {})
    log("GOT", kind, json.dumps(body)[:300])
    if kind == "kdeconnect.pair":
        if body.get("pair") and "timestamp" in body:
            state["pair_ts"] = body["timestamp"]
            log("PAIR REQUEST from the app, key", verification_key(body["timestamp"]))
        elif body.get("pair"):
            log("PAIRED (the app accepted)")
        else:
            log("PAIR: no / unpaired")
    elif "payloadTransferInfo" in p:
        threading.Thread(target=fetch_payload, args=(p,), daemon=True).start()
    elif kind == "kdeconnect.mpris.request":
        if body.get("requestPlayerList"):
            send("kdeconnect.mpris", {"playerList": ["Mock Player"], "supportAlbumArtPayload": True})
        if body.get("player") == "Mock Player" and (body.get("requestNowPlaying") or "action" in body):
            send("kdeconnect.mpris", {"player": "Mock Player", "title": "Synthetic Song", "artist": "Test Artist", "album": "Test Album",
                                      "isPlaying": body.get("action") != "Pause", "pos": 42000, "length": 215000, "volume": 60,
                                      "canPlay": True, "canPause": True, "canGoNext": True, "canGoPrevious": True, "canSeek": True})
    elif kind == "kdeconnect.runcommand.request" and body.get("requestCommandList"):
        send("kdeconnect.runcommand", {"commandList": json.dumps({"c1": {"name": "Lock screen", "command": "loginctl lock-session"}, "c2": {"name": "Say hello", "command": "echo hello"}})})
    elif kind == "kdeconnect.systemvolume.request" and body.get("requestSinks"):
        send("kdeconnect.systemvolume", {"sinkList": [{"name": "speakers", "description": "Speakers", "volume": 40000, "maxVolume": 65536, "muted": False, "enabled": True},
                                                      {"name": "headphones", "description": "Headphones", "volume": 20000, "maxVolume": 65536, "muted": True, "enabled": False}]})


def reader(t):
    f = t.makefile("rb")
    while True:
        line = f.readline()
        if not line:
            break
        try:
            handle(json.loads(line))
        except Exception as e:
            log("BAD LINE", e)
    log("DISCONNECTED")
    with lock:
        state["conn"] = None


def accept_loop():
    srv = socket.socket()
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("127.0.0.1", args.tcp))
    srv.listen(4)
    while True:
        s, addr = srv.accept()
        try:
            f = s.makefile("rb")
            line = s.recv(8192)  # the app's identity line (nothing follows it before TLS)
            ident = json.loads(line.split(b"\n")[0])
            log("IDENTITY (plain)", ident["body"].get("deviceName"), ident["body"].get("deviceId"))
            ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)  # roles reversed: the opener (the app) is the TLS server
            ctx.check_hostname = False
            ctx.verify_mode = ssl.CERT_NONE
            ctx.load_cert_chain(CRT, KEY)
            t = ctx.wrap_socket(s)
            state["peer_cert"] = t.getpeercert(binary_form=True)
            cn = subprocess.run(["openssl", "x509", "-inform", "DER", "-noout", "-subject"], input=state["peer_cert"], capture_output=True).stdout.decode().strip()
            log("TLS", t.version(), t.cipher()[0], cn)
            t.sendall((json.dumps(identity(True)) + "\n").encode())
            full = json.loads(t.makefile("rb").readline())
            log("IDENTITY (TLS)", json.dumps(full["body"])[:400])
            with lock:
                state["conn"] = t
            threading.Thread(target=reader, args=(t,), daemon=True).start()
        except Exception as e:
            log("LINK FAILED", e)


def announce():
    host, port = args.announce.split(":")
    u = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    u.sendto(json.dumps(identity(False)).encode(), (host, int(port)))
    u.close()
    log("ANNOUNCED to", args.announce)


threading.Thread(target=accept_loop, daemon=True).start()
time.sleep(0.3)
log("MOCK", DEV, "work dir", W)
announce()
if not os.path.exists(args.fifo):
    os.mkfifo(args.fifo)
while True:
    with open(args.fifo) as fifo:
        for raw in fifo:
            parts = raw.strip().split(" ", 1)
            cmd, rest = parts[0], (parts[1] if len(parts) > 1 else "")
            if cmd == "pair":
                ts = int(time.time())
                state["pair_ts"] = ts
                send("kdeconnect.pair", {"pair": True, "timestamp": ts})
                log("PAIR REQUESTED, key", verification_key(ts))
            elif cmd == "accept":
                send("kdeconnect.pair", {"pair": True})
            elif cmd in ("reject", "unpair"):
                send("kdeconnect.pair", {"pair": False})
            elif cmd == "ping":
                send("kdeconnect.ping", {"message": rest} if rest else {})
            elif cmd == "text":
                send("kdeconnect.share.request", {"text": rest})
            elif cmd == "url":
                send("kdeconnect.share.request", {"url": rest})
            elif cmd == "file":
                data = open(rest, "rb").read()
                send("kdeconnect.share.request", {"filename": os.path.basename(rest), "numberOfFiles": 1, "totalPayloadSize": len(data)}, payload=data)
            elif cmd == "clip":
                send("kdeconnect.clipboard", {"content": rest})
            elif cmd == "battery":
                n = int(rest or "12")
                send("kdeconnect.battery", {"currentCharge": n, "isCharging": False, "thresholdEvent": 1 if n < 15 else 0})
            elif cmd == "notif":
                send("kdeconnect.notification", {"id": "mock-1", "appName": "Mail", "title": "New mail", "text": "The meeting moved to 3 pm",
                                                 "ticker": "New mail: The meeting moved to 3 pm", "isClearable": True, "time": str(int(time.time() * 1000)),
                                                 "actions": ["Archive"], "requestReplyId": "reply-1"})
            elif cmd == "cancel":
                send("kdeconnect.notification", {"id": rest or "mock-1", "isCancel": True})
            elif cmd == "mpris":
                send("kdeconnect.mpris", {"playerList": ["Mock Player"], "supportAlbumArtPayload": True})
            elif cmd == "ring":
                send("kdeconnect.findmyphone.request", {})
            elif cmd == "sms":
                send("kdeconnect.sms.request_conversations", {})
            elif cmd == "announce":
                announce()
            elif cmd == "raw":
                kind, body = rest.split(" ", 1)
                send(kind, json.loads(body))
