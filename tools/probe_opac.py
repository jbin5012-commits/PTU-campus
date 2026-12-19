import json, urllib.request, ssl, sys

ctx = ssl.create_default_context(); ctx.check_hostname = False; ctx.verify_mode = ssl.CERT_NONE

def post(url, body, headers=None):
    h = {'Content-Type': 'application/json;charset=UTF-8', 'Accept': 'application/json, text/plain, */*',
         'User-Agent': 'Mozilla/5.0 (Linux; Android 14; PTU) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36',
         'Origin': 'https://mfindptu.libsp.cn', 'Referer': 'https://mfindptu.libsp.cn/'}
    if headers: h.update(headers)
    req = urllib.request.Request(url, data=json.dumps(body).encode(), headers=h, method='POST')
    with urllib.request.urlopen(req, timeout=25, context=ctx) as r:
        return r.status, r.read().decode('utf-8', 'replace')

def get(url, headers=None):
    h = {'Accept': 'application/json, text/plain, */*', 'User-Agent': 'Mozilla/5.0 (Linux; Android 14; PTU)'}
    if headers: h.update(headers)
    req = urllib.request.Request(url, headers=h)
    with urllib.request.urlopen(req, timeout=25, context=ctx) as r:
        return r.status, r.read().decode('utf-8', 'replace')

if __name__ == '__main__':
    body = {
        "docCode": [None], "litCode": [], "searchFieldContent": "期末", "searchField": "keyWord",
        "matchMode": "2", "resourceType": [], "subject": [], "discode1": [], "publisher": [],
        "locationId": [], "collectionName": [], "author": [], "langCode": [], "countryCode": [],
        "publishBegin": None, "publishEnd": None, "coreInclude": [], "ddType": [], "verifyStatus": [],
        "group": [], "sortField": "relevance", "sortClause": "desc", "page": 1, "rows": 5,
        "onlyOnShelf": None, "campusId": [], "curLocationId": [], "eCollectionIds": [], "kindNo": [],
        "libCode": [], "neweCollectionIds": [], "searchItems": None, "newCoreInclude": [],
        "customSub": [], "customSub0": [], "indexSearch": 1
    }
    try:
        st, txt = post('https://mfindptu.libsp.cn/find/unify/search', body, {'groupCode': '201421'})
        print("STATUS", st, "len", len(txt))
        j = json.loads(txt)
        print("keys", list(j.keys()))
        d = j.get('data')
        if isinstance(d, dict):
            print("data keys", list(d.keys())[:20])
            print(json.dumps(d, ensure_ascii=False)[:1200])
    except Exception as e:
        print("ERR", type(e).__name__, e)
