'use strict';
// 莆院助手 · 接口逆向 · HTTP 抓包 hook（Frida 17）
// 用法: frida -U -f <package> -l hook_http.js --no-pause -o rev.log
// 覆盖: OkHttp3 请求/响应、HttpURLConnection、WebView loadUrl / postUrl

var TAG = '[PTU-REV]';

function brief(s, n) {
  s = '' + s;
  return s.length > n ? s.slice(0, n) + '...<+' + (s.length - n) + '>' : s;
}

function hex(bytes) {
  if (!bytes) return '';
  var out = [];
  for (var i = 0; i < bytes.length; i++) {
    var b = bytes[i] & 0xff;
    out.push((b < 16 ? '0' : '') + b.toString(16));
  }
  return out.join('');
}

function log(kind, msg) {
  console.log(TAG + ' [' + kind + '] ' + msg);
}

function safe(fn, name) {
  try { fn(); } catch (e) { log('ERR', name + ': ' + e); }
}

function headerStr(map) {
  try {
    if (!map) return '';
    var sb = [];
    var keys = map.keySet().toArray();
    for (var i = 0; i < keys.length; i++) {
      var k = '' + keys[i];
      sb.push(k + ': ' + map.get(k));
    }
    return sb.join(' | ');
  } catch (e) { return 'headers?' + e; }
}

function okhttpBodyToString(body) {
  try {
    if (!body) return '';
    var Buffer = Java.use('okhttp3.Buffer');
    var buf = Buffer.$new();
    body.writeTo(buf);
    return buf.readUtf8();
  } catch (e) {
    try { return '' + body.toString(); } catch (e2) { return 'body?' + e2; }
  }
}

Java.perform(function () {
  // ---------- OkHttp3 ----------
  safe(function () {
    var Builder = Java.use('okhttp3.Request$Builder');
    Builder.build.implementation = function () {
      var req = this.build();
      try {
        log('REQ', req.method() + ' ' + req.url().toString());
        log('REQH', headerStr(req.headers()));
        var b = req.body();
        if (b) {
          var s = okhttpBodyToString(b);
          if (s && s.length) log('REQB', brief(s, 8000));
        }
      } catch (e) { log('ERR', 'req ' + e); }
      return req;
    };
  }, 'okhttp Request$Builder.build');

  safe(function () {
    var RealCall = Java.use('okhttp3.RealCall');
    var m = RealCall.getResponseWithInterceptorChain;
    if (m && m.overloads && m.overloads.length) {
      m.implementation = function () {
        var resp = m.call(this);
        try {
          log('RESP', resp.code() + ' ' + resp.request().url().toString());
          log('RESPH', headerStr(resp.headers()));
          if (resp.body()) {
            var peek = resp.peekBody(1048576);
            log('RESPB', brief(peek.string(), 12000));
          }
        } catch (e) { log('ERR', 'resp ' + e); }
        return resp;
      };
    }
  }, 'okhttp RealCall.getResponseWithInterceptorChain');

  // OkHttp 4/5: okhttp3.Response 的请求在 Request 上，另一种入口 RealCall.execute/enqueue
  safe(function () {
    var RealCall = Java.use('okhttp3.RealCall');
    var ex = RealCall.execute;
    ex.implementation = function () {
      var r = ex.call(this);
      try { log('EXEC', ' ' + this.request().url().toString() + ' -> ' + r.code()); } catch (e) {}
      return r;
    };
  }, 'okhttp RealCall.execute');

  // ---------- HttpURLConnection (WebView 之外的 Java 原生请求) ----------
  safe(function () {
    var HUC = Java.use('java.net.HttpURLConnection');
    var cls = Java.enumerateLoadedClassesSync().filter(function (c) {
      return c.indexOf('HttpURLConnectionImpl') >= 0 || c.indexOf('okhttp.internal.huc') >= 0;
    });
    log('INFO', 'urlconnection impls: ' + cls.join(','));
    HUC.setRequestMethod.implementation = function (m) {
      log('HUC', 'method=' + m + ' url=' + this.getURL().toString());
      return this.setRequestMethod(m);
    };
  }, 'HttpURLConnection');

  // ---------- WebView ----------
  safe(function () {
    var WV = Java.use('android.webkit.WebView');
    WV.loadUrl.overload('java.lang.String').implementation = function (u) {
      log('WV', 'loadUrl ' + u);
      return this.loadUrl(u);
    };
    WV.loadUrl.overload('java.lang.String', 'java.util.Map').implementation = function (u, h) {
      log('WV', 'loadUrl(extra) ' + u + ' ' + h);
      return this.loadUrl(u, h);
    };
    WV.postUrl.overload('java.lang.String', '[B').implementation = function (u, d) {
      log('WV', 'postUrl ' + u + ' body=' + brief(new Java.String(d), 2000));
      return this.postUrl(u, d);
    };
  }, 'WebView');

  log('INFO', 'hooks installed');
});
