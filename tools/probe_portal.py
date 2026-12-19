import json, urllib.request, ssl, urllib.parse

ctx = ssl.create_default_context(); ctx.check_hostname = False; ctx.verify_mode = ssl.CERT_NONE
UA = 'Mozilla/5.0 (Linux; Android 14; PTU) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36'
COOKIE = ("theme_primary_color=#1479D7; "
          "_webvpn_key=<REDACTED_COOKIE>; "
          "webvpn_username=<REDACTED_COOKIE>; "
          "Access-Token=<REDACTED_COOKIE>")

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None

opener = urllib.request.build_opener(NoRedirect, urllib.request.HTTPSHandler(context=ctx))

def req(url, headers=None, method='GET', body=None):
    h = {'User-Agent': UA, 'Accept': 'application/json, text/plain, */*'}
    if headers: h.update(headers)
    data = json.dumps(body).encode() if body is not None else None
    if data: h['Content-Type'] = 'application/json;charset=UTF-8'
    r = urllib.request.Request(url, data=data, headers=h, method=method)
    try:
        with opener.open(r, timeout=25) as resp:
            return resp.status, dict(resp.headers), resp.read().decode('utf-8', 'replace')
    except urllib.error.HTTPError as e:
        return e.code, dict(e.headers), e.read().decode('utf-8', 'replace')
    except Exception as e:
        return -1, {}, f"{type(e).__name__}: {e}"

tests = [
    ('portal app list', 'POST', 'https://oss.ptu.edu.cn/api/system/application/mobile/listAppPortalInfos', {}, {'Cookie': COOKIE, 'Authorization': 'Bearer <REDACTED_COOKIE>', 'applicationId': '0'}),
    ('portal checkPassword', 'POST', 'https://oss.ptu.edu.cn/api/auth/message/checkPassword', {"username": "<REDACTED_USERNAME>", "password": "x"}, {'Cookie': COOKIE, 'Authorization': 'Bearer <REDACTED_COOKIE>', 'applicationId': '0'}),
    ('cas login w/ frontend-id', 'GET', 'https://oss.ptu.edu.cn/api/auth/cas/login?clientId=bf6af588-a489-4559-a41f-74826323135a&redirectUri=' + urllib.parse.quote('https://mptu.ic.libtop.com/mine', safe=''), None, {'Cookie': COOKIE, 'DCP-FRONTEND-ID': 'VemxSdNRwzIoIdQF'}),
]
for name, method, url, body, headers in tests:
    st, hd, txt = req(url, headers, method, body)
    print(f"--- {name}: {st}")
    print("   loc:", hd.get('Location'))
    print("   body:", txt[:200].replace('\n', ' '))
