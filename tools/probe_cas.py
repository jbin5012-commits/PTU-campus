import json, urllib.request, ssl, urllib.parse

ctx = ssl.create_default_context(); ctx.check_hostname = False; ctx.verify_mode = ssl.CERT_NONE
UA = 'Mozilla/5.0 (Linux; Android 14; PTU) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36'

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None

opener = urllib.request.build_opener(NoRedirect, urllib.request.HTTPSHandler(context=ctx))

def req(url, headers=None, data=None):
    h = {'User-Agent': UA, 'Accept': 'application/json, text/plain, */*'}
    if headers: h.update(headers)
    r = urllib.request.Request(url, data=data, headers=h)
    try:
        with opener.open(r, timeout=25) as resp:
            return resp.status, dict(resp.headers), resp.read().decode('utf-8', 'replace')
    except urllib.error.HTTPError as e:
        return e.code, dict(e.headers), e.read().decode('utf-8', 'replace')

ACCESS = '<REDACTED_COOKIE>'  # 从本地抓包填入，勿提交真实值
CID = 'bf6af588-a489-4559-a41f-74826323135a'
REDIR = 'https://mptu.ic.libtop.com/mine'

url = 'https://oss.ptu.edu.cn/api/auth/cas/login?clientId=%s&redirectUri=%s' % (CID, urllib.parse.quote(REDIR, safe=''))
st, hd, body = req(url, {'Cookie': 'Access-Token=' + ACCESS})
print('STEP1 cas/login ->', st)
print('  Location:', hd.get('Location'))
print('  Set-Cookie:', hd.get('Set-Cookie'))
