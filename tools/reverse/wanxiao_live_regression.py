import requests, urllib3, json, base64, hashlib
from Crypto.PublicKey import RSA
from Crypto.Cipher import PKCS1_v1_5, DES3
from Crypto.Util.Padding import pad
urllib3.disable_warnings()
UA="Dalvik/2.1.0 (Linux; U; Android 11; Redmi K20 Pro Premium Edition Build/RKQ1.200826.002)"
key=RSA.generate(1024); pub=base64.b64encode(key.publickey().export_key('DER')).decode()
r=requests.post("https://app.17wanxiao.com/campus/cam_iface46/exchangeSecretkey.action",json={"key":pub},headers={"User-Agent":UA},timeout=25,verify=False)
sess=json.loads(PKCS1_v1_5.new(key).decrypt(base64.b64decode(r.text.strip()),None).decode()); appKey=sess["key"][:24]
print("exchange:", r.status_code, "session_len", len(sess["session"]), "appkey_len", len(appKey))
def call(action,data):
    upload={"session":sess["session"],"data":base64.b64encode(DES3.new(appKey.encode(),DES3.MODE_CBC,b"66666666").encrypt(pad(json.dumps(data,ensure_ascii=False).encode(),8))).decode()}
    # 注意：requests json= 默认会加空格；必须发送与签名完全相同的字符串
    body=json.dumps(upload,ensure_ascii=False,separators=(",",":")).encode("utf-8")
    return requests.post("https://app.17wanxiao.com/campus/cam_iface46/"+action,data=body,headers={"User-Agent":UA,"campusSign":hashlib.sha256(body).hexdigest(),"Content-Type":"application/json"},timeout=25,verify=False)
sms={"action":"registAndLogin","deviceId":"1133664455667788","mobile":"13800138000","requestMethod":"cam_iface46/gainMatrixCaptcha.action","type":"sms"}
r2=call("gainMatrixCaptcha.action",sms); print("sms:", r2.status_code, r2.text[:160])
d={"appCode":"M002","deviceId":"1133664455667788","netWork":"wifi","password":[base64.b64encode(DES3.new(appKey.encode(),DES3.MODE_CBC,b"66666666").encrypt(pad(b"dummy-pass-9",8))).decode()],"qudao":"guanwang","requestMethod":"cam_iface46/loginnew.action","shebeixinghao":"raphael","systemType":"android","telephoneInfo":"11","telephoneModel":"Redmi K20 Pro Premium Edition","type":"1","userName":"13800138000","wanxiaoVersion":10558101}
r3=call("loginnew.action",d); print("login:", r3.status_code, r3.text[:180])
print("h5 getUserInfo:", requests.post("https://reportedh5.17wanxiao.com/api/clock/school/getUserInfo",data={"appClassify":"DK","token":"dummy"},timeout=15,verify=False).text.replace("\n"," ")[:120])
