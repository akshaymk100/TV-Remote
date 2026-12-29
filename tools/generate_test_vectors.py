"""Regenerates AndroidTVKit/Tests/AndroidTVKitTests/Vectors.swift.

The expected bytes come from androidtvremote2, the library Home Assistant uses, so the Swift
code is compared with an implementation that is known to work on real TVs.

    pip install androidtvremote2 cryptography
    python tools/generate_test_vectors.py
"""

import hashlib
from base64 import b64encode
from datetime import datetime, timezone
from pathlib import Path

from androidtvremote2 import polo_pb2 as polo
from androidtvremote2 import remotemessage_pb2 as remote
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import NameOID
from google.protobuf.internal.encoder import _VarintBytes

OUTPUT = Path(__file__).parent.parent / "AndroidTVKit/Tests/AndroidTVKitTests/Vectors.swift"
vectors: dict[str, bytes] = {}


def add(name, message):
    body = message.SerializeToString()
    vectors[name] = _VarintBytes(len(body)) + body


def outer(**fields):
    return polo.OuterMessage(protocol_version=2, status=200, **fields)


encoding = polo.Options.Encoding(type=3, symbol_length=6)

# Pairing, phone to TV
add("pairingRequest", outer(pairing_request=polo.PairingRequest(service_name="atvremote", client_name="My iPhone")))
add("pairingOptions", outer(options=polo.Options(input_encodings=[encoding], preferred_role=1)))
add("pairingConfiguration", outer(configuration=polo.Configuration(encoding=encoding, client_role=1)))
add("pairingSecret", outer(secret=polo.Secret(secret=bytes(range(32)))))
# Pairing, TV to phone
add("tvPairingAck", outer(pairing_request_ack=polo.PairingRequestAck(server_name="TV")))
add("tvOptions", outer(options=polo.Options(output_encodings=[encoding], preferred_role=2)))
add("tvConfigurationAck", outer(configuration_ack=polo.ConfigurationAck()))
add("tvSecretAck", outer(secret_ack=polo.SecretAck(secret=b"\x01")))
add("tvBadSecret", polo.OuterMessage(protocol_version=2, status=402))

# Remote, TV to phone
R = remote.RemoteMessage
add("tvConfigure", R(remote_configure=remote.RemoteConfigure(
    code1=0b1001111111, device_info=remote.RemoteDeviceInfo(model="BRAVIA 4K", vendor="Sony", unknown1=1))))
add("tvConfigureNoVoice", R(remote_configure=remote.RemoteConfigure(
    code1=0b1001110111, device_info=remote.RemoteDeviceInfo(model="BRAVIA 4K", vendor="Sony", unknown1=1))))
add("tvSetActive", R(remote_set_active=remote.RemoteSetActive()))
add("tvPing", R(remote_ping_request=remote.RemotePingRequest(val1=-7, val2=3)))
add("tvOn", R(remote_start=remote.RemoteStart(started=True)))
add("tvOff", R(remote_start=remote.RemoteStart(started=False)))
add("tvVolume", R(remote_set_volume_level=remote.RemoteSetVolumeLevel(
    player_model="x", volume_max=100, volume_level=13, volume_muted=True)))
add("tvApp", R(remote_ime_key_inject=remote.RemoteImeKeyInject(
    app_info=remote.RemoteAppInfo(counter=5, app_package="com.netflix.ninja"),
    text_field_status=remote.RemoteTextFieldStatus(counter_field=9))))
add("tvError", R(remote_error=remote.RemoteError(value=True, message=R(
    remote_app_link_launch_request=remote.RemoteAppLinkLaunchRequest(app_link="nothing://")))))
add("tvVoiceBegin", R(remote_voice_begin=remote.RemoteVoiceBegin(session_id=42)))
# Remote, phone to TV
info = remote.RemoteDeviceInfo(unknown1=1, unknown2="1", package_name="atvremote", app_version="1.0.0")
add("configureReply", R(remote_configure=remote.RemoteConfigure(code1=0b1001101111, device_info=info)))
add("setActiveReply", R(remote_set_active=remote.RemoteSetActive(active=0b1001101111)))
add("pingReply", R(remote_ping_response=remote.RemotePingResponse(val1=-7)))
add("keyHome", R(remote_key_inject=remote.RemoteKeyInject(key_code="KEYCODE_HOME", direction="SHORT")))
add("keyCenterLong", R(remote_key_inject=remote.RemoteKeyInject(key_code="KEYCODE_DPAD_CENTER", direction="START_LONG")))
add("launchLink", R(remote_app_link_launch_request=remote.RemoteAppLinkLaunchRequest(app_link="https://www.youtube.com")))
text = "नमस्ते tv"
add("insertText", R(remote_ime_batch_edit=remote.RemoteImeBatchEdit(ime_counter=5, field_counter=9, edit_info=[
    remote.RemoteEditInfo(insert=1, text_field_status=remote.RemoteImeObject(start=len(text), end=len(text), value=text))])))
add("voiceBegin", R(remote_voice_begin=remote.RemoteVoiceBegin(session_id=42)))
add("voicePayload", R(remote_voice_payload=remote.RemoteVoicePayload(session_id=42, samples=b"\x01\x02" + bytes(8190))))
add("voiceEnd", R(remote_voice_end=remote.RemoteVoiceEnd(session_id=42)))

# Certificate and pairing secret
key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
server = rsa.generate_private_key(public_exponent=65537, key_size=2048)
pkcs1 = lambda k: k.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.PKCS1)
name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "TV Remote")])
certificate = (
    x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(key.public_key()).serial_number(1)
    .not_valid_before(datetime(2020, 1, 1, tzinfo=timezone.utc))
    .not_valid_after(datetime(2049, 12, 31, 23, 59, 59, tzinfo=timezone.utc))
    .add_extension(x509.BasicConstraints(ca=True, path_length=0), critical=False)
    .sign(key, hashes.SHA256())
)
vectors["clientKey"] = pkcs1(key)
vectors["serverKey"] = pkcs1(server)
vectors["certificate"] = certificate.public_bytes(serialization.Encoding.DER)
vectors["certificateBody"] = certificate.tbs_certificate_bytes
vectors["certificateSignature"] = certificate.signature


def number(value):
    return value.to_bytes((value.bit_length() + 7) // 8, "big")


hash_input = b""
for k in (key, server):
    n = k.public_key().public_numbers()
    hash_input += number(n.n) + number(n.e)
hash_input += bytes.fromhex("BEEF")
vectors["secretInput"] = hash_input
vectors["secret"] = hashlib.sha256(hash_input).digest()

lines = ["// Generated by tools/generate_test_vectors.py. Do not edit.", "import Foundation", "", "enum Vectors {"]
for vector, value in vectors.items():
    lines.append(f'    static let {vector} = Data(base64Encoded: "{b64encode(value).decode()}")!')
lines += [f'    static let code = "{vectors["secret"][0]:02X}BEEF"', "}", ""]
OUTPUT.write_text("\n".join(lines))
