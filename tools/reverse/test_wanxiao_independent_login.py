"""Offline checks for the independent H5 SMS login and one-time user profile capture."""
import json
import unittest
from unittest import mock

import wanxiao_independent_login as login


class IndependentLoginTest(unittest.TestCase):
    def setUp(self):
        self.session = login.Session("synthetic-session", "123456789012345678901234")

    def test_success_decrypts_profile_for_tsm_mapping(self):
        plain = json.dumps({"user": {"token": "opaque-synthetic-token", "userName": "synthetic"}}).encode()
        encrypted = login._des3_encrypt(plain, self.session.app_key)
        with mock.patch.object(login, "_exchange", return_value=self.session), mock.patch.object(
            login, "_post_signed", return_value={"result_": True, "message_": "ok", "data": encrypted}
        ):
            result, meta = login.login_sms("13800000000", "123456", "synthetic-device")
        self.assertEqual("opaque-synthetic-token", result.token)
        self.assertEqual(self.session.session, result.session)
        self.assertEqual("synthetic", result.user["userName"])
        self.assertNotIn("decryptError", meta)
        self.assertEqual(["token", "userName"], meta["userKeys"])
        self.assertNotIn(encrypted, repr(result))

    def test_unsuccessful_login_never_returns_session_as_token(self):
        with mock.patch.object(login, "_exchange", return_value=self.session), mock.patch.object(
            login, "_post_signed", return_value={"result_": False, "message_": "验证码错误"}
        ):
            result, meta = login.login_sms("13800000000", "000000", "synthetic-device")
        self.assertEqual("", result.token)
        self.assertEqual("", result.session)
        self.assertFalse(result.user)
        self.assertEqual(False, meta["result_"])

    def test_missing_or_corrupt_profile_cannot_be_persisted_as_complete(self):
        for reply in ({"result_": True}, {"result_": True, "data": "not-base64!"}):
            with self.subTest(reply=reply), mock.patch.object(login, "_exchange", return_value=self.session), mock.patch.object(
                login, "_post_signed", return_value=reply
            ):
                result, meta = login.login_sms("13800000000", "123456", "synthetic-device")
                self.assertFalse(result.user)
                self.assertIn("decryptError", meta)

    def test_private_constants_do_not_point_to_source_tree(self):
        self.assertNotIn(login.Path(__file__).resolve().parent, login.SESSION_FILE.parents)
        self.assertEqual("independent_login_session.private.json", login.SESSION_FILE.name)


if __name__ == "__main__":
    unittest.main()
