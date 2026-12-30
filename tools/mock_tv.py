"""A pretend Android TV, for testing the app without a real one.

    pip install androidtvremote2 pyopenssl
    python tools/mock_tv.py [state directory, default /tmp/mock_tv]

It writes the pairing code to code.txt and everything it is told to do to events.txt.
Only phones that paired with it since it started can use the remote port.
"""

import hashlib
import secrets
import socket
import sys
import threading
import traceback
from pathlib import Path

from androidtvremote2 import polo_pb2 as polo
from androidtvremote2 import remotemessage_pb2 as remote
from cryptography import x509
from cryptography.hazmat.primitives import hashes
from cryptography.x509 import load_pem_x509_certificate
from OpenSSL import SSL, crypto
from androidtvremote2.certificate_generator import generate_selfsigned_cert
from google.protobuf.internal.encoder import _VarintBytes

state = Path(sys.argv[1] if len(sys.argv) > 1 else "/tmp/mock_tv")
state.mkdir(parents=True, exist_ok=True)
events_file = state / "events.txt"
events_file.write_text("")
(state / "code.txt").write_text("")

cert_pem, key_pem = generate_selfsigned_cert("atvremote/mock/mock/Mock TV/00:00:00:00:00:00")
tv_certificate = load_pem_x509_certificate(cert_pem)
paired: set[bytes] = set()
# The links that open something. Like on many real TVs, market:// links don't.
# As on a real TV, a website that no app handles is ignored, and any other unknown link is an error.
APPS = {
    "netflix://": "com.netflix.ninja",
    "https://www.youtube.com": "com.google.android.youtube.tv",
    "https://app.primevideo.com": "com.amazon.amazonvideo.livingroom",
    "https://www.hotstar.com": "in.startv.hotstar",
}
volume = {"level": 13, "muted": False}
# What is open stays open when a phone hangs up.
showing = {"app": "com.google.android.tvlauncher"}
lock = threading.Lock()


def log(event):
    with lock, events_file.open("a") as file:
        file.write(event + "\n")
    print(event, flush=True)


def fingerprint(certificate):
    return certificate.fingerprint(hashes.SHA256())


class Connection:
    def __init__(self, sock):
        self.tls = sock
        self.buffer = b""

    def send(self, message):
        body = message.SerializeToString()
        self.tls.sendall(_VarintBytes(len(body)) + body)

    def receive(self, kind):
        """The next message, or None when the phone hangs up."""
        while True:
            size = shift = 0
            for index, byte in enumerate(self.buffer):
                size |= (byte & 0x7F) << shift
                shift += 7
                if byte < 0x80:
                    end = index + 1 + size
                    if len(self.buffer) >= end:
                        body, self.buffer = self.buffer[index + 1 : end], self.buffer[end:]
                        return kind.FromString(body)
                    break
            try:
                self.buffer += self.tls.recv(65536)
            except (SSL.ZeroReturnError, SSL.SysCallError, SSL.Error):
                return None


def key_numbers(certificate):
    numbers = certificate.public_key().public_numbers()
    return b"".join(n.to_bytes((n.bit_length() + 7) // 8, "big") for n in (numbers.n, numbers.e))


def pair(connection, phone):
    def reply(status=200, **fields):
        connection.send(polo.OuterMessage(protocol_version=2, status=status, **fields))

    encoding = polo.Options.Encoding(type=3, symbol_length=6)
    secret = None
    while message := connection.receive(polo.OuterMessage):
        if message.HasField("pairing_request"):
            log(f"pairing request from {message.pairing_request.client_name}")
            reply(pairing_request_ack=polo.PairingRequestAck(server_name="Mock TV"))
        elif message.HasField("options"):
            reply(options=polo.Options(output_encodings=[encoding], preferred_role=2))
        elif message.HasField("configuration"):
            nonce = secrets.token_bytes(2)
            secret = hashlib.sha256(key_numbers(phone) + key_numbers(tv_certificate) + nonce).digest()
            (state / "code.txt").write_text((secret[:1] + nonce).hex().upper())
            reply(configuration_ack=polo.ConfigurationAck())
        elif message.HasField("secret"):
            if message.secret.secret != secret:
                log("wrong secret")
                return reply(status=402)
            paired.add(fingerprint(phone))
            log("paired")
            reply(secret_ack=polo.SecretAck(secret=secret))


def control(connection, phone):
    if fingerprint(phone) not in paired:
        log("refused unpaired phone")
        return

    def send(**fields):
        connection.send(remote.RemoteMessage(**fields))

    def send_volume():
        send(remote_set_volume_level=remote.RemoteSetVolumeLevel(
            player_model="Mock TV", volume_max=100, volume_level=volume["level"], volume_muted=volume["muted"]))

    def send_app(package):
        showing["app"] = package
        send(remote_ime_key_inject=remote.RemoteImeKeyInject(
            app_info=remote.RemoteAppInfo(counter=3, app_package=package),
            text_field_status=remote.RemoteTextFieldStatus(counter_field=4)))

    is_on = True
    device = remote.RemoteDeviceInfo(model="Mock TV", vendor="Mock", unknown1=1, unknown2="1")
    send(remote_configure=remote.RemoteConfigure(code1=0b1001111111, device_info=device))
    while message := connection.receive(remote.RemoteMessage):
        kind = message.WhichOneof("message") if message.DESCRIPTOR.oneofs else message.ListFields()[0][0].name
        if kind == "remote_configure":
            send(remote_set_active=remote.RemoteSetActive())
        elif kind == "remote_set_active":
            send(remote_start=remote.RemoteStart(started=True))
            send_volume()
            send_app(showing["app"])
            send(remote_ping_request=remote.RemotePingRequest(val1=1))
        elif kind == "remote_ping_response":
            log("pong")
        elif kind == "remote_key_inject":
            key = remote.RemoteKeyCode.Name(message.remote_key_inject.key_code)
            log(f"{key} {remote.RemoteDirection.Name(message.remote_key_inject.direction)}")
            if key == "KEYCODE_VOLUME_UP":
                volume["level"] += 1
            elif key == "KEYCODE_VOLUME_DOWN":
                volume["level"] -= 1
            elif key == "KEYCODE_VOLUME_MUTE":
                volume["muted"] = not volume["muted"]
            elif key == "KEYCODE_HOME":
                send_app("com.google.android.tvlauncher")
            elif key == "KEYCODE_POWER":
                is_on = not is_on
                send(remote_start=remote.RemoteStart(started=is_on))
            elif key == "KEYCODE_SEARCH":
                send(remote_voice_begin=remote.RemoteVoiceBegin(session_id=7))
            if "VOLUME" in key:
                send_volume()
        elif kind == "remote_app_link_launch_request":
            link = message.remote_app_link_launch_request.app_link
            log(f"launch {link}")
            if link in APPS:
                send_app(APPS[link])
            elif not link.startswith("https://"):
                send(remote_error=remote.RemoteError(value=True, message=message))
                log("hung up")
                return
        elif kind == "remote_ime_batch_edit":
            edit = message.remote_ime_batch_edit
            log(f"text {edit.ime_counter} {edit.field_counter} {edit.edit_info[0].text_field_status.value}")
        else:
            log(kind)


def serve(port, handler):
    context = SSL.Context(SSL.TLS_SERVER_METHOD)
    context.use_certificate(crypto.load_certificate(crypto.FILETYPE_PEM, cert_pem))
    context.use_privatekey(crypto.load_privatekey(crypto.FILETYPE_PEM, key_pem))
    # Like a TV, asks for the phone's certificate and accepts any, then decides by itself.
    context.set_verify(SSL.VERIFY_PEER | SSL.VERIFY_FAIL_IF_NO_PEER_CERT, lambda *_: True)
    context.set_session_cache_mode(SSL.SESS_CACHE_OFF)

    def accept(sock):
        try:
            tls = SSL.Connection(context, sock)
            tls.set_accept_state()
            tls.do_handshake()
            phone = x509.load_der_x509_certificate(crypto.dump_certificate(crypto.FILETYPE_ASN1, tls.get_peer_certificate()))
            handler(Connection(tls), phone)
            tls.shutdown()
        except (SSL.Error, SSL.SysCallError) as error:
            print(f"port {port}: {error!r}", flush=True)
        except Exception:
            traceback.print_exc()
        finally:
            sock.close()

    with socket.create_server(("127.0.0.1", port)) as server:
        while True:
            threading.Thread(target=accept, args=(server.accept()[0],), daemon=True).start()


threading.Thread(target=serve, args=(6467, pair), daemon=True).start()
print("Mock TV is ready", flush=True)
serve(6466, control)
