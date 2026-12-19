import json, urllib.request, ssl, urllib.parse, sys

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

def req(url, headers=None):
    h = {'User-Agent': UA, 'Accept': 'application/json, text/plain, */*'}
    if headers: h.update(headers)
    r = urllib.request.Request(url, headers=h)
    try:
        with opener.open(r, timeout=25) as resp:
            return resp.status, dict(resp.headers), resp.read().decode('utf-8', 'replace')
    except urllib.error.HTTPError as e:
        return e.code, dict(e.headers), e.read().decode('utf-8', 'replace')

CID = 'bf6af588-a489-4559-a41f-74826323135a'
REDIR = 'https://mptu.ic.libtop.com/mine'
url = 'https://oss.ptu.edu.cn/api/auth/cas/login?clientId=%s&redirectUri=%s' % (CID, urllib.parse.quote(REDIR, safe=''))
st, hd, body = req(url, {'Cookie': COOKIE})
print('STEP1 cas/login(with webvpn cookie) ->', st, '| Location:', hd.get('Location'))
loc = hd.get('Location') or ''
if 'ticket=' in loc:
    ticket = loc.split('ticket=')[1]
    print('TICKET', ticket)
    st2, hd2, body2 = req('https://mptu.ic.libtop.com/auth/login/code?code=' + ticket)
    print('STEP2 login/code ->', st2, body2[:200])
