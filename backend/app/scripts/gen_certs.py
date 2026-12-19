"""Sinh CA nội bộ + chứng chỉ server cho Nginx (HTTPS/TLS).

Chạy một lần qua service `init` trong compose. Không ghi đè nếu đã có.
CERT_SANS: danh sách tên/IP cách nhau dấu phẩy, vd. "localhost,127.0.0.1,10.0.2.2,192.168.1.10".
"""

import datetime as dt
import ipaddress
import os
import sys
from pathlib import Path

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID

OUT = Path(os.environ.get("CERT_DIR", "/certs"))


def _write(path: Path, data: bytes, private: bool = False) -> None:
    path.write_bytes(data)
    if private:
        path.chmod(0o600)


def _key_pem(key) -> bytes:
    return key.private_bytes(
        serialization.Encoding.PEM,
        serialization.PrivateFormat.PKCS8,
        serialization.NoEncryption(),
    )


def main() -> int:
    (OUT / "server").mkdir(parents=True, exist_ok=True)
    (OUT / "private").mkdir(parents=True, exist_ok=True)
    if (OUT / "server" / "server.crt").exists() and (OUT / "ca.crt").exists():
        if not os.environ.get("PARK_EXTRA_IP"):
            print("Certificates already exist, skipping")
            return 0
        ip = ipaddress.ip_address(os.environ["PARK_EXTRA_IP"])
        if not ip.is_private:
            raise ValueError("Expected LAN address")
        cert = x509.load_pem_x509_certificate((OUT / "server/server.crt").read_bytes())
        names = list(
            cert.extensions.get_extension_for_class(x509.SubjectAlternativeName).value
        )
        if x509.IPAddress(ip) in names:
            return 0
        ca = x509.load_pem_x509_certificate((OUT / "ca.crt").read_bytes())
        key = serialization.load_pem_private_key(
            (OUT / "private/ca.key").read_bytes(), password=None
        )
        if key.public_key().public_numbers() != ca.public_key().public_numbers():
            raise ValueError("CA mismatch")
        now = dt.datetime.now(dt.timezone.utc)
        builder = (
            x509.CertificateBuilder()
            .subject_name(cert.subject)
            .issuer_name(ca.subject)
            .public_key(cert.public_key())
            .serial_number(x509.random_serial_number())
            .not_valid_before(now - dt.timedelta(minutes=5))
            .not_valid_after(now + dt.timedelta(days=180))
        )
        for ext in cert.extensions:
            value = (
                x509.SubjectAlternativeName(names + [x509.IPAddress(ip)])
                if isinstance(ext.value, x509.SubjectAlternativeName)
                else ext.value
            )
            builder = builder.add_extension(value, critical=ext.critical)
        renewed = builder.sign(key, hashes.SHA256())
        tmp = OUT / "server/server.crt.new"
        tmp.write_bytes(
            renewed.public_bytes(serialization.Encoding.PEM)
            + ca.public_bytes(serialization.Encoding.PEM)
        )
        tmp.replace(OUT / "server/server.crt")
        return 0

    sans_raw = os.environ.get("CERT_SANS", "localhost,127.0.0.1,10.0.2.2")
    sans: list[x509.GeneralName] = []
    for item in filter(None, (s.strip() for s in sans_raw.split(","))):
        try:
            sans.append(x509.IPAddress(ipaddress.ip_address(item)))
        except ValueError:
            sans.append(x509.DNSName(item))

    now = dt.datetime.now(dt.timezone.utc)
    ca_key = ec.generate_private_key(ec.SECP256R1())
    ca_name = x509.Name(
        [
            x509.NameAttribute(NameOID.ORGANIZATION_NAME, "ATBM Team8"),
            x509.NameAttribute(NameOID.COMMON_NAME, "ATBM Team8 Park Root CA"),
        ]
    )
    ca_cert = (
        x509.CertificateBuilder()
        .subject_name(ca_name)
        .issuer_name(ca_name)
        .public_key(ca_key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - dt.timedelta(minutes=5))
        .not_valid_after(now + dt.timedelta(days=3650))
        .add_extension(x509.BasicConstraints(ca=True, path_length=0), critical=True)
        .add_extension(
            x509.KeyUsage(
                digital_signature=True,
                key_cert_sign=True,
                crl_sign=True,
                content_commitment=False,
                key_encipherment=False,
                data_encipherment=False,
                key_agreement=False,
                encipher_only=False,
                decipher_only=False,
            ),
            critical=True,
        )
        .add_extension(
            x509.SubjectKeyIdentifier.from_public_key(ca_key.public_key()),
            critical=False,
        )
        .sign(ca_key, hashes.SHA256())
    )

    srv_key = ec.generate_private_key(ec.SECP256R1())
    srv_cert = (
        x509.CertificateBuilder()
        .subject_name(x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "park-api")]))
        .issuer_name(ca_name)
        .public_key(srv_key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - dt.timedelta(minutes=5))
        .not_valid_after(now + dt.timedelta(days=180))
        .add_extension(x509.SubjectAlternativeName(sans), critical=False)
        .add_extension(x509.BasicConstraints(ca=False, path_length=None), critical=True)
        .add_extension(
            x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]), critical=False
        )
        .add_extension(
            x509.AuthorityKeyIdentifier.from_issuer_public_key(ca_key.public_key()),
            critical=False,
        )
        .sign(ca_key, hashes.SHA256())
    )

    _write(OUT / "private" / "ca.key", _key_pem(ca_key), private=True)
    _write(OUT / "ca.crt", ca_cert.public_bytes(serialization.Encoding.PEM))
    _write(OUT / "server" / "server.key", _key_pem(srv_key), private=True)
    _write(
        OUT / "server" / "server.crt",
        srv_cert.public_bytes(serialization.Encoding.PEM)
        + ca_cert.public_bytes(serialization.Encoding.PEM),
    )  # full chain
    print(f"Generated CA and server certificate for: {sans_raw}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
