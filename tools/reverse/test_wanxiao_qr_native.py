#!/usr/bin/env python3
"""Regression tests for the reconstructed Wanxiao QR primitive.

The fixed vectors are synthetic debug inputs sent to the app's own native
routine on 2026-12-18.  They contain no account credentials or payment
identifiers.  Official-app captures were checked separately and are not
committed because their inputs contain account key material.
"""

from __future__ import annotations

import pathlib
import subprocess
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))

from wanxiao_qr_native import generate_totp, native_period_seconds
from wanxiao_qr_live import deliver_android, main_pid, parse_material, parse_snr, select_main_pid


BASE_DKEY = bytes(range(0x10, 0x20))
BASE_EKEY = bytes(range(0x20, 0x30))
BASE_SNR = bytes(range(1, 17))
BASE_TIME = 1485143131077

# cToken, cQr, d1, cardsnr1_k, cMacTmp, cMac, iMac
ORACLE = {
    "base": ("17519202920141026521037537", "05192029201410265210", 502411, 2950229162, "3165A3C4", "92A1", 37537),
    "snr0_plus1": ("17918902789541021541015282", "09189027895410215410", 502411, 2899897514, "58B76305", "3BB2", 15282),
    "snr1_plus1": ("17519902420641029581052615", "05199024206410295810", 502411, 2950294698, "5C6F91E8", "CD87", 52615),
    "snr2_plus1": ("17519202820941020561061290", "05192028209410205610", 502411, 2950228906, "D2483D22", "EF6A", 61290),
    "snr3_plus1": ("17519202920141026531031033", "05192029201410265310", 502411, 2950229163, "A4A8DD91", "7939", 31033),
    "snr4_plus1": ("17519202920141026521037537", "05192029201410265210", 502411, 2950229162, "3165A3C4", "92A1", 37537),
    "snr15_41": ("17519202920141026521037537", "05192029201410265210", 502411, 2950229162, "3165A3C4", "92A1", 37537),
    "snr_all_zero": ("17319802353741029501035048", "03198023537410295010", 502411, 2933583790, "2108A9E0", "88E8", 35048),
    "snr_all_one": ("17519202640241028571050342", "05192026402410285710", 502411, 2950426287, "921556B3", "C4A6", 50342),
    "d0_plus1": ("17017303657609000217354478", "00173036576090002173", 230079, 3707536601, "DE640AAA", "D4CE", 54478),
    "e0_plus1": ("17519202920141026521013511", "05192029201410265210", 502411, 2950229162, "E748D38F", "34C7", 13511),
    "t_plus60000": ("17211702199584007893164683", "02117021995840078931", 810834, 2129971579, "5FB2A319", "FCAB", 64683),
    "t_plus59999": ("17211702199584007893164683", "02117021995840078931", 810834, 2129971579, "5FB2A319", "FCAB", 64683),
}


def changed(sequence: bytes, index: int, value: int) -> bytes:
    result = bytearray(sequence)
    result[index] = value
    return bytes(result)


def vectors():
    for name in ORACLE:
        dkey, ekey, snr, timestamp = BASE_DKEY, BASE_EKEY, BASE_SNR, BASE_TIME
        if name == "snr0_plus1":
            snr = changed(snr, 0, 2)
        elif name == "snr1_plus1":
            snr = changed(snr, 1, 3)
        elif name == "snr2_plus1":
            snr = changed(snr, 2, 4)
        elif name == "snr3_plus1":
            snr = changed(snr, 3, 5)
        elif name == "snr4_plus1":
            snr = changed(snr, 4, 6)
        elif name == "snr15_41":
            snr = changed(snr, 15, 65)
        elif name == "snr_all_zero":
            snr = bytes(16)
        elif name == "snr_all_one":
            snr = b"\x01" * 16
        elif name == "d0_plus1":
            dkey = changed(dkey, 0, 0x11)
        elif name == "e0_plus1":
            ekey = changed(ekey, 0, 0x21)
        elif name == "t_plus60000":
            timestamp += 60000
        elif name == "t_plus59999":
            timestamp += 59999
        yield name, dkey, ekey, snr, timestamp


class OracleTests(unittest.TestCase):
    def test_baseline_all_intermediate_values(self):
        r = generate_totp(
            d_key=BASE_DKEY,
            e_key=BASE_EKEY,
            snr=BASE_SNR,
            timestamp_ms=BASE_TIME,
            diff=0.1,
        )
        self.assertEqual(r.period_seconds, 6)
        self.assertEqual(r.seconds, 1485143131)
        self.assertEqual(r.counter, 247523855)
        self.assertEqual(r.total_seconds, 1)
        self.assertEqual(r.min_offset, 0)
        self.assertEqual(r.sec_offset, 1)
        self.assertEqual(r.c_time, "000000000EC0EA0F")
        self.assertEqual(r.hmac_sha1, "6316ae018be8a5e9387434ab942f902ed19505e1")
        self.assertEqual(r.d1, 502411)
        self.assertEqual(r.c_d1, "502411")
        self.assertEqual(r.cardsnr1, "AED9EDAB")
        self.assertEqual(r.cardsnr1_, "AFD8ECAA")
        self.assertEqual(r.cardsnr1_k, 2950229162)
        self.assertEqual(r.c_number19, "0012950229162502411")
        self.assertEqual(r.c_number19_sort, "5192029201410265210")
        self.assertEqual(r.c_number20_sort, "05192029201410265210")
        self.assertEqual(r.c_qr, "05192029201410265210")
        self.assertEqual(r.c_des3_iv, "2021222324252627")
        self.assertEqual(r.c_ekey_last8, "28292A2B2C2D2E2F")
        self.assertEqual(r.c_des3_key, "28292A2B2C2D2E2FD7D6D5D4D3D2D1D0")
        self.assertEqual(r.mac_block_hex, "3165A3C4E899DC3B")
        self.assertEqual(r.c_mac_tmp, "3165A3C4")
        self.assertEqual(r.c_mac, "92A1")
        self.assertEqual(r.i_mac, 37537)
        self.assertEqual(r.c_token, "17519202920141026521037537")

    def test_all_thirteen_native_oracle_calls(self):
        for name, dkey, ekey, snr, timestamp in vectors():
            with self.subTest(case=name):
                r = generate_totp(
                    d_key=dkey,
                    e_key=ekey,
                    snr=snr,
                    timestamp_ms=timestamp,
                    diff=0.1,
                )
                token, qr, d1, k, mac_tmp, mac, i_mac = ORACLE[name]
                self.assertEqual(
                    (r.c_token, r.c_qr, r.d1, r.cardsnr1_k, r.c_mac_tmp, r.c_mac, r.i_mac),
                    (token, qr, d1, k, mac_tmp, mac, i_mac),
                )
                self.assertEqual(len(r.c_token), 26)
                self.assertEqual(len(r.c_qr), 20)

    def test_timestamp_uses_the_same_six_second_window(self):
        base = generate_totp(
            d_key=BASE_DKEY, e_key=BASE_EKEY, snr=BASE_SNR,
            timestamp_ms=BASE_TIME, diff=0.1,
        )
        # Still inside seconds 130..135: same TOTP counter/HMAC/d1, but the
        # XOR mask in the card step still uses the within-window remainder.
        within = generate_totp(
            d_key=BASE_DKEY, e_key=BASE_EKEY, snr=BASE_SNR,
            timestamp_ms=BASE_TIME + 4922, diff=0.1,
        )
        self.assertEqual((within.counter, within.d1), (base.counter, base.d1))
        self.assertEqual(within.hmac_sha1, base.hmac_sha1)
        self.assertEqual(within.total_seconds, 5)
        self.assertNotEqual(within.cardsnr1_, base.cardsnr1_)
        self.assertNotEqual(within.c_token, base.c_token)
        self.assertEqual(
            generate_totp(
                d_key=BASE_DKEY, e_key=BASE_EKEY, snr=BASE_SNR,
                timestamp_ms=BASE_TIME + 5000, diff=0.1,
            ).counter,
            247523856,
        )

    def test_only_first_four_serial_bytes_are_used(self):
        reference = generate_totp(
            d_key=BASE_DKEY, e_key=BASE_EKEY, snr=BASE_SNR,
            timestamp_ms=BASE_TIME, diff=0.1,
        )
        modified = generate_totp(
            d_key=BASE_DKEY, e_key=BASE_EKEY,
            snr=BASE_SNR[:4] + bytes(12), timestamp_ms=BASE_TIME, diff=0.1,
        )
        self.assertEqual(modified, reference)

    def test_long_window_masks_with_second_offset_not_total_seconds(self):
        # A 180-second window can have total_seconds >= 60.  The official app
        # capture exposed this branch: the repeated XOR mask is sec_offset
        # (31 here), not total_seconds (151) or its low byte.
        r = generate_totp(
            d_key=BASE_DKEY,
            e_key=BASE_EKEY,
            snr=BASE_SNR[:4],
            timestamp_ms=BASE_TIME + 120_000,
            diff=3,
        )
        self.assertEqual(r.period_seconds, 180)
        self.assertEqual(r.total_seconds, 151)
        self.assertEqual((r.min_offset, r.sec_offset), (2, 31))
        self.assertEqual(r.cardsnr1, "6BF9C96E")
        self.assertEqual(r.cardsnr1_, "74E6D671")
        self.assertEqual(r.cardsnr1_k, 1961285233)
        self.assertEqual(r.c_number19_sort, "6198315212452039335")
        self.assertEqual(r.c_mac_tmp, "37893B81")
        self.assertEqual(r.i_mac, 3080)
        self.assertEqual(r.c_token, "17619831521245203933503080")
        self.assertEqual(r.c_qr, "06198315212452039335")


class InterfaceTests(unittest.TestCase):
    def test_hex_string_inputs(self):
        r = generate_totp(
            d_key="0x101112131415161718191A1B1C1D1E1F",
            e_key="20:21:22:23:24:25:26:27:28:29:2a:2b:2c:2d:2e:2f",
            snr="01020304",
            timestamp_ms=BASE_TIME,
            diff=0.1,
        )
        self.assertEqual(r.c_token, "17519202920141026521037537")

    def test_period_is_float32_truncated(self):
        self.assertEqual(native_period_seconds(0.1), 6)
        self.assertEqual(native_period_seconds(1.0), 60)
        self.assertEqual(native_period_seconds(1.5), 90)
        with self.assertRaises(ValueError):
            native_period_seconds(0.0)
        with self.assertRaises(ValueError):
            native_period_seconds(float("nan"))

    def test_rejects_invalid_material(self):
        common = dict(
            e_key=BASE_EKEY, snr=BASE_SNR, timestamp_ms=BASE_TIME, diff=0.1
        )
        with self.assertRaises(ValueError):
            generate_totp(d_key=b"\0" * 15, **common)
        with self.assertRaises(ValueError):
            generate_totp(d_key=BASE_DKEY, e_key=BASE_EKEY, snr=b"\1\2\3", timestamp_ms=BASE_TIME)
        with self.assertRaises(ValueError):
            generate_totp(d_key=BASE_DKEY, **{**common, "diff": 61.0})
        with self.assertRaises(TypeError):
            generate_totp(d_key=BASE_DKEY, **{**common, "timestamp_ms": "1485143131077"})


class AndroidDeliveryTests(unittest.TestCase):
    """Exercise only the in-memory broadcast handoff, never a device."""

    MATERIAL = {
        "d": "101112131415161718191A1B1C1D1E1F",
        "e": "202122232425262728292A2B2C2D2E2F",
        "timeDiff": -973.0,
        "expired": False,
    }

    def _completed(self, stdout: str, returncode: int = 0):
        return subprocess.CompletedProcess(["adb"], returncode, stdout=stdout, stderr="")

    @patch("wanxiao_qr_live.run_adb")
    def test_private_signed_broadcast_carries_all_fields(self, run_adb):
        run_adb.return_value = self._completed("Broadcast completed: result=0\n")
        self.assertTrue(deliver_android(
            "adb", "phone", "com.example.reader", self.MATERIAL, "01020304", 0.1,
        ))
        run_adb.assert_called_once()
        args, kwargs = run_adb.call_args
        self.assertEqual(args[:4], ("adb", "phone", "shell", "su"))
        command = list(args[4:])
        self.assertEqual(command[:6], [
            "0", "am", "broadcast",
            "-a", "com.ptu.campus.action.WANXIAO_MATERIAL",
            "-n",
        ])
        self.assertEqual(
            command[6], "com.example.reader/.wanxiao.qr.WanxiaoMaterialReceiver",
        )
        self.assertEqual(command[7:9], ["-f", "0x00000020"])
        extras = command[9:]
        self.assertEqual(len(extras) % 3, 0)
        delivered = dict(zip(extras[::3], extras[2::3]))
        self.assertEqual(set(delivered), {"--es"})
        pairs = dict(zip(extras[1::3], extras[2::3]))
        self.assertEqual(pairs, {
            "d": self.MATERIAL["d"],
            "e": self.MATERIAL["e"],
            "snr": "01020304",
            "diff": "0.1",
            "timeDiff": "-973",
            "expired": "false",
        })
        self.assertEqual(kwargs, {"timeout": 20})

    @patch("wanxiao_qr_live.run_adb")
    def test_missing_acknowledgement_or_process_error_is_false(self, run_adb):
        run_adb.return_value = self._completed("Permission Denial\n", 1)
        self.assertFalse(deliver_android(
            "adb", "phone", "com.example.reader", self.MATERIAL, "01020304", 3.0,
        ))
        run_adb.side_effect = subprocess.TimeoutExpired(["adb"], 20)
        self.assertFalse(deliver_android(
            "adb", "phone", "com.example.reader", self.MATERIAL, "01020304", 3.0,
        ))


class LiveBridgeTests(unittest.TestCase):
    """Check the bridge's event and process parsing without touching a device."""

    @patch("wanxiao_qr_live.run_adb")
    def test_main_pid_uses_parent_relationship_not_lowest_number(self, run_adb):
        run_adb.return_value = subprocess.CompletedProcess(
            ["adb"], 0,
            stdout=(
                "  PID  PPID NAME\n"
                "  110   120 com.newcapec.mobile.ncp\n"
                "  120   140 com.newcapec.mobile.ncp\n"
                "  130   999 com.newcapec.mobile.ncp\n"
                "  140   130 com.newcapec.mobile.ncp\n"
                " 9999     1 com.example.other\n"
            ),
            stderr="",
        )
        self.assertEqual(main_pid("adb", "phone", "com.newcapec.mobile.ncp"), 130)
        self.assertEqual(select_main_pid([]), None)
        self.assertEqual(select_main_pid([(13, 7)]), 13)

    def test_direct_material_and_snr_events_parse_without_emitting_secrets(self):
        material = parse_material(
            "[WX_MATERIAL] at=1797603826977 d=00112233445566778899AABBCCDDEEFF "
            "e=FFEEDDCCBBAA99887766554433221100 t3=3.0 timeDiff=-973 expired=false"
        )
        self.assertIsNotNone(material)
        self.assertEqual(material[0], 1797603826977)
        self.assertEqual(material[1]["t3"], 3.0)
        self.assertEqual(material[1]["timeDiff"], -973)
        self.assertFalse(material[1]["expired"])
        self.assertEqual(parse_snr("[WX_SNR] at=1797603826977 01020304"), (1797603826977, "01020304"))
        self.assertIsNone(parse_material("[WX_DIRECT_RETRY] cache: signed-in profile not ready"))
        self.assertIsNone(parse_snr("[WX_DIRECT_DONE]"))


if __name__ == "__main__":
    unittest.main()
