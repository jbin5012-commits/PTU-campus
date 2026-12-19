import json, urllib.request, ssl, sys

ctx = ssl.create_default_context(); ctx.check_hostname = False; ctx.verify_mode = ssl.CERT_NONE
UA = 'Mozilla/5.0 (Linux; Android 14; PTU) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36'

def call(url, method='GET', body=None, headers=None, timeout=25):
    h = {'User-Agent': UA, 'Accept': 'application/json, text/plain, */*'}
    if body is not None:
        h['Content-Type'] = 'application/json;charset=UTF-8'
    if headers:
        h.update(headers)
    data = json.dumps(body).encode() if body is not None else None
    r = urllib.request.Request(url, data=data, headers=h, method=method)
    try:
        with urllib.request.urlopen(r, timeout=timeout, context=ctx) as resp:
            return resp.status, resp.read().decode('utf-8', 'replace')
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode('utf-8', 'replace')
    except Exception as e:
        return -1, f"{type(e).__name__}: {e}"

# 从 HAR 抓包复制的令牌与 Cookie 一律脱敏为占位符；真实值放在仓库外的本地文件里，勿提交。
LIB_TOKEN = 'Bearer <REDACTED_TOKEN>'
HAR_TOKEN = 'Bearer <REDACTED_TOKEN>'

tests = [
    ('libtop icAll', 'GET', 'https://mptu.ic.libtop.com/api/ic/icAll?page=0&size=20&sort=sortid&icname=', None, {'Authorization': HAR_TOKEN}),
    ('libtop dict campus', 'GET', 'https://mptu.ic.libtop.com/api/dictDetail?dictName=campus&page=0&size=9999', None, {'Authorization': HAR_TOKEN}),
    ('libtop room/query', 'POST', 'https://mptu.ic.libtop.com/api/room/query', {"criteria": {"icId": "828080818a3f173c018a3f444b410157"}, "page": {"page": 0, "size": 5}}, {'Authorization': HAR_TOKEN}),
    ('libtop my reserve', 'GET', 'https://mptu.ic.libtop.com/api/my/reserve/list?page=0&size=5&sort=create_time,desc', None, {'Authorization': HAR_TOKEN}),
    ('libtop findDevice', 'GET', 'https://mptu.ic.libtop.com/api/reserve/findDevice?reserveId=1', None, {'Authorization': HAR_TOKEN}),
    ('libtop no auth icAll', 'GET', 'https://mptu.ic.libtop.com/api/ic/icAll?page=0&size=2', None, None),
    ('opac getlibs', 'GET', 'https://mfindptu.libsp.cn/oga/opaclibcode/getlibs', None, {'groupCode': '201421'}),
    ('opac location dict', 'GET', 'https://mfindptu.libsp.cn/find/location/dict', None, {'groupCode': '201421'}),
    ('opac userinfo no jwt', 'GET', 'https://mfindptu.libsp.cn/find/userInfo/getUserInfo', None, {'groupCode': '201421'}),
    ('opac popular', 'GET', 'https://mfindptu.libsp.cn/find/popularSearch/getTopTen', None, {'groupCode': '201421'}),
    ('opac getFindConfig', 'GET', 'https://mfindptu.libsp.cn/find/findConfig/getFindConfig', None, {'groupCode': '201421'}),
    ('opac pitem', 'POST', 'https://mfindptu.libsp.cn/find/unify/getPItemAndOnShelfCountAndDuxiuImageUrl', {"items": [{"recordId": 1283714, "docCode": "1"}]}, {'groupCode': '201421'}),
    ('opac book detail', 'GET', 'https://mfindptu.libsp.cn/find/book/getDuxiuImageUrl?isbn=978-7-121-41890-7&title=x&recordId=653818', None, {'groupCode': '201421'}),
]

for name, method, url, body, headers in tests:
    st, txt = call(url, method, body, headers)
    txt = txt.replace('\n', ' ')
    print(f"--- {name}: {st} len={len(txt)}")
    print("   ", txt[:260])
