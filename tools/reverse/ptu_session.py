import requests, urllib3, json, re, io, base64, time, sys, os
from PIL import Image
import numpy as np
from gmssl import sm2
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes
from cryptography.hazmat.primitives import padding
urllib3.disable_warnings()
UA="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
OUT=r"tools\reverse\out"
SM2_PUB="0446fd55c96538b12444b091cfeca8fcb507cecd20c2c72e08986142f65dd3a37a399faef1d4487ecb4ca6f80aebac831594933ae042cf2ede3d80026206a808fc"
def aes_ecb_b64(text,key):
    p=padding.PKCS7(128).padder(); data=p.update(text.encode())+p.finalize()
    enc=Cipher(algorithms.AES(key),modes.ECB()).encryptor(); return base64.b64encode(enc.update(data)+enc.finalize()).decode()
def sm2_enc(text):
    c=sm2.CryptSM2(public_key=SM2_PUB[2:],private_key=None,mode=1); out=c.encrypt(text.encode()); return "04"+(out.hex() if isinstance(out,bytes) else out)
def solve_captcha(s):
    for attempt in range(5):
        d=s.post("https://oss.ptu.edu.cn/api/auth/captcha/get",json={"captchaType":"blockPuzzle"},timeout=20,verify=False).json()["repData"]
        token=d["token"]; secret=d["secretKey"]
        orig=np.array(Image.open(io.BytesIO(base64.b64decode(d["originalImageBase64"]))).convert("RGB")).astype(int)
        jig=np.array(Image.open(io.BytesIO(base64.b64decode(d["jigsawImageBase64"]))).convert("RGBA")).astype(int)
        op=jig[...,3]>128; jy,jx=np.nonzero(op)
        res=[]
        for dx in range(0,orig.shape[1]-46):
            xs=dx+jx; ok=(xs<orig.shape[1]); px=orig[jy[ok],xs[ok]]
            dd=np.abs(px-np.array([113,123,143])).sum(axis=1); res.append((float((dd<45).mean()),dx))
        res.sort(reverse=True); n=round(sum(dx for sc,dx in res[:3])/3)
        pj=aes_ecb_b64(json.dumps({"x":n,"y":5},separators=(',',':')),secret.encode())
        j=s.post("https://oss.ptu.edu.cn/api/auth/captcha/check",json={"captchaType":"blockPuzzle","pointJson":pj,"token":token},timeout=20,verify=False).json()
        if j.get("repCode")=="0000":
            return aes_ecb_b64(token+"---"+json.dumps({"x":n,"y":5},separators=(',',':')),secret.encode())
    raise RuntimeError("captcha failed")
def portal_login(user="202600000000",pwd="<你的统一身份认证密码>",extra=None):
    s=requests.Session(); s.headers.update({"User-Agent":UA,"Referer":"https://oss.ptu.edu.cn/login","Origin":"https://oss.ptu.edu.cn"})
    for attempt in range(5):
        cv=solve_captcha(s)
        body={"username":sm2_enc(user),"password":sm2_enc(pwd),"captchaVO":{"captchaVerification":cv}}
        if extra: body.update(extra)
        r=s.post("https://oss.ptu.edu.cn/api/auth/login/slide/v1",json=body,timeout=20,verify=False).json()
        if r.get("code")==0: return s,r["data"]
        print("login retry",r.get("code"),r.get("msg"))
    raise RuntimeError("login failed")
if __name__=="__main__":
    s,d=portal_login(extra={"mode":"cas-rest","service":"https://webvpn.ptu.edu.cn/users/auth/cas/callback"})
    print("cas-rest ok, redirect_url:",d["redirect_url"][:80])
    v=requests.Session(); v.headers.update({"User-Agent":UA})
    r=v.get(d["redirect_url"],timeout=30,verify=False,allow_redirects=False)
    print("callback",r.status_code,r.headers.get("Location"))
    for i in range(6):
        loc=r.headers.get("Location","")
        if not loc: break
        if loc.startswith("/"): loc="https://webvpn.ptu.edu.cn"+loc
        r=v.get(loc,timeout=30,verify=False,allow_redirects=False)
        print("hop",i,r.status_code,len(r.text),r.headers.get("Location","")[:100])
    print("webvpn home len",len(r.text),"has resources:", "172-16-9-150" in r.text)
    open(os.path.join(OUT,"webvpn_cookies.json"),"w").write(json.dumps(v.cookies.get_dict()))
    open(os.path.join(OUT,"webvpn_home.html"),"w",encoding="utf-8").write(r.text)
