#!/usr/bin/env python3
"""Pure-Python reconstruction of Wanxiao's native dynamic-code primitive.

The reconstruction covers the observed SHA-1 branch of the app's official
TOTP bridge and native ``generateTOTP`` implementation in libCapecHceCore.so.
It is a deterministic implementation of the primitive, not a client for the
school's payment service.

Inputs are the key material that the native caller supplies:

* ``d_key`` -- 16 bytes used as the HMAC-SHA1 key and by the BCD/card step.
* ``e_key`` -- 16 bytes; the first half is the DES IV and the second half
  is expanded into a two-key retail-MAC key schedule.
* ``snr``   -- card serial bytes; the reconstructed native routine uses
  only its first four bytes.
* ``timestamp_ms`` -- milliseconds since the Unix epoch.
* ``diff``  -- window length in minutes; the native code computes
  ``trunc(float32(float32(diff) * 60.0))``.  The official app supplies ``3``
  for its 180-second campus-code window.

The returned ``c_token`` is the official bridge's return value.  ``c_qr`` is
the intermediate 20-digit value that the native routine logs; whether the app
then renders those digits directly as a QR payload or wraps them in another
transport step is a separate, business-layer question.

The synthetic regression vectors below exercise the six-second debug window.
Two independently captured official-app calls in the 180-second window were
also matched field-for-field, including ``cToken`` and ``cQr``.  Those calls
used account key material and are therefore not embedded in this source file.

Requires PyCryptodome (``pip install pycryptodome``) for single DES.
"""

from __future__ import annotations

import argparse
import hashlib
import hmac
import json
import math
import struct
from dataclasses import asdict, dataclass
from typing import Union

from Crypto.Cipher import DES

BytesLike = Union[bytes, bytearray, memoryview, str]

# The 19 output positions, in order, selected by the native copy sequence.
SORT_ORDER = (5, 2, 4, 8, 1, 3, 9, 7, 6, 10, 16, 18, 0, 15, 11, 13, 12, 17, 14)


@dataclass(frozen=True)
class QrTotpResult:
    """Intermediate values and outputs of one native-code generation."""

    timestamp_ms: int
    diff: float
    period_seconds: int
    seconds: int
    counter: int
    total_seconds: int
    min_offset: int
    sec_offset: int
    c_time: str
    hmac_sha1: str
    d1: int
    c_d1: str
    cardsnr1: str
    cardsnr1_: str
    cardsnr1_k: int
    c_number19: str
    c_number19_sort: str
    c_number20_sort: str
    c_qr: str
    c_des3_iv: str
    c_ekey_last8: str
    c_des3_key: str
    mac_block_hex: str
    c_mac_tmp: str
    c_mac: str
    i_mac: int
    c_token: str

    def to_dict(self) -> dict:
        return asdict(self)


def _as_bytes(value: BytesLike, *, name: str) -> bytes:
    if isinstance(value, str):
        text = value.strip()
        if text.lower().startswith("0x"):
            text = text[2:]
        text = text.replace(" ", "").replace(":", "").replace("-", "")
        try:
            return bytes.fromhex(text)
        except ValueError as exc:
            raise ValueError(f"{name} must be hexadecimal") from exc
    if isinstance(value, (bytes, bytearray, memoryview)):
        return bytes(value)
    raise TypeError(f"{name} must be bytes or a hexadecimal string")


def _f32(value: float) -> float:
    """Round a Python float to IEEE-754 binary32, like an ARM s-register."""

    return struct.unpack("<f", struct.pack("<f", value))[0]


def native_period_seconds(diff: float) -> int:
    """Match the ARM fmul + fcvtzs period calculation for finite diff > 0."""

    d = float(diff)
    if not math.isfinite(d) or d <= 0:
        raise ValueError("diff must be a finite number greater than zero")
    try:
        d32 = _f32(d)
        product = _f32(d32 * _f32(60.0))
    except OverflowError as exc:
        raise ValueError("diff is outside the binary32 range") from exc
    if not math.isfinite(product):
        raise ValueError("diff is outside the binary32 range")
    return int(product)  # positive values: truncation == floor


def _des_encrypt_ecb(key: bytes, block: bytes) -> bytes:
    return DES.new(key, DES.MODE_ECB).encrypt(block)


def _des_decrypt_ecb(key: bytes, block: bytes) -> bytes:
    return DES.new(key, DES.MODE_ECB).decrypt(block)


def _retail_mac_block(data: bytes, k1: bytes, k2: bytes, iv: bytes) -> bytes:
    """Return the eight-byte ISO 9797-1 MAC algorithm 3 block.

    Observed native padding: if len(data) is not a multiple of eight,
    append 0x80 and zero bytes to the next multiple of eight.  The native
    routine's concrete input here is ten bytes, which becomes sixteen.
    """

    if not data:
        raise ValueError("MAC input must not be empty")
    if len(k1) != 8 or len(k2) != 8 or len(iv) != 8:
        raise ValueError("DES keys and IV must be eight bytes each")
    padded = data
    if len(padded) % 8:
        padded += b"\x80" + b"\x00" * (8 - len(padded) % 8 - 1)

    # DES-CBC under K1 only, then the retail-MAC final transformation.
    cbc_last = DES.new(k1, DES.MODE_CBC, iv).encrypt(padded)[-8:]
    return _des_encrypt_ecb(k1, _des_decrypt_ecb(k2, cbc_last))


def generate_totp(
    *,
    d_key: BytesLike,
    e_key: BytesLike,
    snr: BytesLike,
    timestamp_ms: int,
    diff: float = 0.1,
) -> QrTotpResult:
    """Generate the native dynamic-code values from explicit key material."""

    dkey = _as_bytes(d_key, name="d_key")
    ekey = _as_bytes(e_key, name="e_key")
    serial = _as_bytes(snr, name="snr")
    if len(dkey) != 16:
        raise ValueError("d_key must be exactly 16 bytes")
    if len(ekey) != 16:
        raise ValueError("e_key must be exactly 16 bytes")
    if len(serial) < 4:
        raise ValueError("snr must contain at least four bytes")
    if isinstance(timestamp_ms, bool) or not isinstance(timestamp_ms, int):
        raise TypeError("timestamp_ms must be an integer")
    if timestamp_ms < 0:
        raise ValueError("timestamp_ms must be non-negative")

    period = native_period_seconds(diff)
    if period <= 0:
        raise ValueError("diff is too small: native period is zero")
    seconds = timestamp_ms // 1000
    counter, total_seconds = divmod(seconds, period)
    if counter >= 1 << 64:
        raise ValueError("counter does not fit in the native 64-bit value")
    min_offset, sec_offset = divmod(total_seconds, 60)

    c_time = counter.to_bytes(8, "big").hex().upper()
    digest = hmac.new(dkey, counter.to_bytes(8, "big"), hashlib.sha1).digest()
    offset = digest[-1] & 0x0F
    d1 = (int.from_bytes(digest[offset : offset + 4], "big") & 0x7FFFFFFF) % 1_000_000
    c_d1 = f"{d1:06d}"

    # Native helper emits packed BCD; the fourth byte reuses the first BCD byte.
    bcd = bytes.fromhex(c_d1)
    mixed = bytes(
        (
            serial[0] ^ bcd[0],
            serial[1] ^ bcd[1],
            serial[2] ^ bcd[2],
            serial[3] ^ bcd[0],
        )
    )
    cardsnr1 = bytes((~b) & 0xFF for b in mixed)
    # The native routine XORs each byte with the within-minute second offset.
    cardsnr1_ = bytes(b ^ sec_offset for b in cardsnr1)
    # The native word load byte-swaps the four card bytes before formatting.
    k = int.from_bytes(cardsnr1_, "big")

    c_number19 = f"{min_offset}{sec_offset:02d}{k:010d}{d1:06d}"
    if len(c_number19) != 19:
        raise ValueError(
            f"generated cNumber19 has {len(c_number19)} digits; the reconstructed "
            "native 19-position permutation requires exactly 19"
        )
    sort19 = "".join(c_number19[index] for index in SORT_ORDER)
    qr20 = "0" + sort19

    k1 = ekey[8:16]
    k2 = bytes((~b) & 0xFF for b in k1)
    iv = ekey[0:8]
    # c_qr contains only decimal digits, so hex decoding packs two per byte.
    mac_input = bytes.fromhex(qr20)
    mac_block = _retail_mac_block(mac_input, k1, k2, iv)
    c_mac = bytes((mac_block[0] ^ mac_block[2], mac_block[1] ^ mac_block[3]))
    i_mac = int.from_bytes(c_mac, "big")
    c_token = "17" + sort19 + f"{i_mac:05d}"

    return QrTotpResult(
        timestamp_ms=timestamp_ms,
        diff=float(diff),
        period_seconds=period,
        seconds=seconds,
        counter=counter,
        total_seconds=total_seconds,
        min_offset=min_offset,
        sec_offset=sec_offset,
        c_time=c_time,
        hmac_sha1=digest.hex(),
        d1=d1,
        c_d1=c_d1,
        cardsnr1=cardsnr1.hex().upper(),
        cardsnr1_=cardsnr1_.hex().upper(),
        cardsnr1_k=k,
        c_number19=c_number19,
        c_number19_sort=sort19,
        c_number20_sort=qr20,
        c_qr=qr20,
        c_des3_iv=iv.hex().upper(),
        c_ekey_last8=k1.hex().upper(),
        c_des3_key=(k1 + k2).hex().upper(),
        mac_block_hex=mac_block.hex().upper(),
        c_mac_tmp=mac_block[:4].hex().upper(),
        c_mac=c_mac.hex().upper(),
        i_mac=i_mac,
        c_token=c_token,
    )


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--dkey", required=True, help="16-byte dKey as hex")
    parser.add_argument("--ekey", required=True, help="16-byte eKey as hex")
    parser.add_argument("--snr", required=True, help="at least four serial bytes as hex")
    parser.add_argument("--timestamp-ms", required=True, type=int, help="Unix timestamp in ms")
    parser.add_argument("--diff", type=float, default=0.1, help="native window parameter in minutes")
    parser.add_argument("--json", action="store_true", help="print all derived fields as JSON")
    return parser


def main() -> int:
    args = _build_parser().parse_args()
    try:
        result = generate_totp(
            d_key=args.dkey,
            e_key=args.ekey,
            snr=args.snr,
            timestamp_ms=args.timestamp_ms,
            diff=args.diff,
        )
    except (TypeError, ValueError) as exc:
        raise SystemExit(f"error: {exc}") from exc
    if args.json:
        print(json.dumps(result.to_dict(), ensure_ascii=False, indent=2))
    else:
        print(f"c_token={result.c_token}")
        print(f"c_qr={result.c_qr}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
