'use strict';
// 莆院助手 · 接口逆向 · 类/方法枚举（Frida 17）
// 用法: frida -U -f <package> -l dump_classes.js --no-pause -o classes.log
// 改下面的 KEYWORDS 可以只看你关心的类名

var TAG = '[PTU-REV]';
var KEYWORDS = /login|sign|auth|token|http|api|net|encrypt|spider|jw|chaoxing|wanxiao|perfect|campus|user|account|pay/i;

function log(k, m) { console.log(TAG + ' [' + k + '] ' + m); }

Java.perform(function () {
  var all = Java.enumerateLoadedClassesSync();
  log('COUNT', 'loaded classes: ' + all.length);
  var hits = all.filter(function (c) { return KEYWORDS.test(c); });
  log('HITS', hits.length + ' classes');
  hits.forEach(function (name) {
    try {
      var C = Java.use(name);
      var ms = C.class.getDeclaredMethods();
      var sig = [];
      for (var i = 0; i < ms.length; i++) {
        sig.push(ms[i].toString());
      }
      log('CLS', name + ' :: ' + sig.join(' ; '));
    } catch (e) {
      log('CLS', name + ' (use failed: ' + e + ')');
    }
  });
});
