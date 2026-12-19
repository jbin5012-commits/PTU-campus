'use strict';
// 莆院助手 · 接口逆向 · WebView / JS Bridge / Cookie 枚举（Frida 17）
// 用法: frida -U -f <package> -l hook_webview.js --no-pause -o webview.log

var TAG = '[PTU-REV]';
function log(k, m) { console.log(TAG + ' [' + k + '] ' + m); }
function brief(s, n) { s = '' + s; return s.length > n ? s.slice(0, n) + '...<+' + (s.length - n) + '>' : s; }

function safe(fn, name) {
  try { fn(); } catch (e) { log('ERR', name + ': ' + e); }
}

Java.perform(function () {
  safe(function () {
    var WV = Java.use('android.webkit.WebView');
    WV.loadUrl.overload('java.lang.String').implementation = function (u) {
      log('loadUrl', brief(u, 4000));
      return this.loadUrl(u);
    };
    WV.loadUrl.overload('java.lang.String', 'java.util.Map').implementation = function (u, h) {
      log('loadUrl+headers', brief(u, 4000) + ' ' + h);
      return this.loadUrl(u, h);
    };
    WV.postUrl.overload('java.lang.String', '[B').implementation = function (u, d) {
      log('postUrl', brief(u, 4000) + ' body=' + brief(new Java.String(d), 4000));
      return this.postUrl(u, d);
    };
    if (WV.evaluateJavascript) {
      WV.evaluateJavascript.overload('java.lang.String', 'android.webkit.ValueCallback').implementation = function (js, cb) {
        log('evaluateJavascript', brief(js, 6000));
        return this.evaluateJavascript(js, cb);
      };
    }
    if (WV.addJavascriptInterface) {
      WV.addJavascriptInterface.overload('java.lang.Object', 'java.lang.String').implementation = function (obj, name) {
        log('jsBridge', 'name=' + name + ' obj=' + obj.getClass().getName());
        return this.addJavascriptInterface(obj, name);
      };
    }
  }, 'WebView');

  safe(function () {
    var CM = Java.use('android.webkit.CookieManager');
    CM.setCookie.overload('java.lang.String', 'java.lang.String').implementation = function (url, v) {
      log('setCookie', url + ' :: ' + v);
      return CM.setCookie.overload('java.lang.String', 'java.lang.String').call(this, url, v);
    };
    CM.setCookie.overload('java.lang.String', 'java.lang.String', 'android.webkit.ValueCallback').implementation = function (url, v, cb) {
      log('setCookie', url + ' :: ' + v);
      return CM.setCookie.overload('java.lang.String', 'java.lang.String', 'android.webkit.ValueCallback').call(this, url, v, cb);
    };
  }, 'CookieManager');

  // OkHttp Cookie 罐落盘
  safe(function () {
    var CJ = Java.use('okhttp3.CookieJar');
    var classes = Java.enumerateLoadedClassesSync().filter(function (c) {
      return /CookieJar|CookieStore|PersistentCookie/i.test(c) && c.indexOf('okhttp3') < 0;
    });
    log('CookieJar impls', classes.join(','));
  }, 'CookieJar impls');

  safe(function () {
    var SS = Java.use('android.webkit.WebSettings');
    if (SS.setUserAgentString) {
      SS.setUserAgentString.implementation = function (ua) {
        log('UA', ua);
        return SS.setUserAgentString.call(this, ua);
      };
    }
  }, 'WebSettings');

  log('INFO', 'webview hooks installed');
});
