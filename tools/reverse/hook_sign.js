'use strict';
// 莆院助手 · 接口逆向 · 签名 / 加密参数 hook（Frida 17）
// 用法: frida -U -f <package> -l hook_sign.js --no-pause -o sign.log
// 覆盖: MessageDigest、Mac、Cipher、Base64 以及常见 sign 工具类

var TAG = '[PTU-REV]';

function hex(bytes) {
  if (!bytes) return '';
  var out = [];
  for (var i = 0; i < bytes.length; i++) {
    var b = bytes[i] & 0xff;
    out.push((b < 16 ? '0' : '') + b.toString(16));
  }
  return out.join('');
}

function show(bytes) {
  var h = hex(bytes);
  var s = '';
  try { s = Java.use('java.lang.String').$new(bytes, 'UTF-8').toString(); } catch (e) {}
  var printable = /^[\x20-\x7e\u4e00-\u9fff]*$/.test(s);
  return 'hex=' + h.slice(0, 4096) + (printable && s ? ' text=' + s.slice(0, 1024) : '');
}

function log(kind, msg) { console.log(TAG + ' [' + kind + '] ' + msg); }

function safe(fn, name) {
  try { fn(); } catch (e) { log('ERR', name + ': ' + e); }
}

Java.perform(function () {
  // MessageDigest digest()
  safe(function () {
    var MD = Java.use('java.security.MessageDigest');
    var d0 = MD.digest.overload();
    d0.implementation = function () {
      var r = d0.call(this);
      log('MD', this.getAlgorithm() + ' digest() -> ' + show(r));
      return r;
    };
    var d1 = MD.digest.overload('[B');
    d1.implementation = function (b) {
      var r = d1.call(this, b);
      log('MD', this.getAlgorithm() + ' digest(in=' + show(b) + ') -> ' + show(r));
      return r;
    };
    var u1 = MD.update.overload('[B');
    u1.implementation = function (b) {
      log('MDU', this.getAlgorithm() + ' update(' + show(b) + ')');
      return u1.call(this, b);
    };
    var u2 = MD.update.overload('[B', 'int', 'int');
    u2.implementation = function (b, o, l) {
      log('MDU', this.getAlgorithm() + ' update(' + show(b) + ',' + o + ',' + l + ')');
      return u2.call(this, b, o, l);
    };
  }, 'MessageDigest');

  // Mac (HmacSHA1 / HmacMD5 / HmacSHA256)
  safe(function () {
    var Mac = Java.use('javax.crypto.Mac');
    var df = Mac.doFinal.overload('[B');
    df.implementation = function (b) {
      var r = df.call(this, b);
      log('MAC', this.getAlgorithm() + ' in=' + show(b) + ' out=' + show(r));
      return r;
    };
    var keyInit = Mac.init.overload('java.security.Key');
    keyInit.implementation = function (k) {
      try { log('MACKEY', this.getAlgorithm() + ' key=' + show(k.getEncoded())); } catch (e) {}
      return keyInit.call(this, k);
    };
  }, 'Mac');

  // Cipher.doFinal (AES/DES/RSA)
  safe(function () {
    var Cipher = Java.use('javax.crypto.Cipher');
    Cipher.doFinal.overload('[B').implementation = function (b) {
      var r = Cipher.doFinal.overload('[B').call(this, b);
      log('CIPHER', this.getAlgorithm() + ' in=' + show(b) + ' out=' + show(r));
      return r;
    };
    Cipher.doFinal.overload('[B', 'int', 'int').implementation = function (b, o, l) {
      var r = Cipher.doFinal.overload('[B', 'int', 'int').call(this, b, o, l);
      log('CIPHER', this.getAlgorithm() + ' in=' + show(b) + ' out=' + show(r));
      return r;
    };
  }, 'Cipher');

  // Base64
  safe(function () {
    var B64 = Java.use('android.util.Base64');
    B64.encodeToString.overload('[B', 'int').implementation = function (b, f) {
      var r = B64.encodeToString.overload('[B', 'int').call(this, b, f);
      log('B64', 'encode(in=' + show(b) + ') -> ' + r);
      return r;
    };
    B64.decode.overload('java.lang.String', 'int').implementation = function (s, f) {
      var r = B64.decode.overload('java.lang.String', 'int').call(this, s, f);
      log('B64', 'decode(' + s + ') -> ' + show(r));
      return r;
    };
  }, 'Base64');

  // 常见 sign 工具类（类名/方法名带 sign、md5、sha、encrypt）
  safe(function () {
    var classes = Java.enumerateLoadedClassesSync();
    var want = classes.filter(function (c) {
      return /sign|signature|encrypt|digest|md5|sha1|checksum|appkey|token/i.test(c);
    });
    log('CLASSES', want.slice(0, 200).join('\n' + TAG + ' [CLASSES] '));
    want.slice(0, 60).forEach(function (name) {
      try {
        var C = Java.use(name);
        var ms = C.class.getDeclaredMethods();
        for (var i = 0; i < ms.length; i++) {
          var m = ms[i];
          var mn = m.getName();
          if (!/sign|encrypt|md5|sha|digest|token|key/i.test(mn)) continue;
          if (m.getParameterTypes().length > 3 || m.getParameterTypes().length === 0) continue;
          var overloads = C[mn] ? C[mn].overloads : [];
          overloads.forEach(function (ov) {
            if (ov.argumentTypes.length !== m.getParameterTypes().length) return;
            ov.implementation = function () {
              var args = Array.prototype.slice.call(arguments);
              var r = ov.apply(this, args);
              log('SIGN', name + '.' + mn + '(' + args.map(function (a) {
                try { return '' + a; } catch (e) { return '?'; }
              }).join(', ') + ') -> ' + r);
              return r;
            };
          });
        }
      } catch (e) {}
    });
  }, 'sign classes');

  log('INFO', 'sign hooks installed');
});
