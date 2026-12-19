// Read the material already held by the signed-in official app through its
// public HceCoreUtil cache method. This does not log in, bypass authentication,
// or read app-private files. Only key material and card serial are emitted.
(function () {
  if (!Java.available) return;
  var emittedMaterial = false;
  var emittedSnr = false;
  var busy = false;
  var lastProblem = "";

  function text(value) { return value === null ? "null" : String(value); }
  function problem(stage, error) {
    var message = stage + ": " + error;
    if (message !== lastProblem) {
      lastProblem = message;
      console.log("[WX_DIRECT_RETRY] " + message);
    }
  }

  Java.perform(function () {
    var timer = setInterval(function () {
      if (busy || (emittedMaterial && emittedSnr)) return;
      busy = true;
      try {
        var profile = null;
        Java.choose("cn.newcapec.hce.bean.UserInfoVo", {
          onMatch: function (user) {
            if (profile) return;
            try {
              var code = text(user.getCustomerCode());
              var asn = text(user.getAsn());
              if (code && code !== "null" && asn && asn !== "null") {
                profile = { code: code, asn: asn, object: user };
              }
            } catch (_) {}
          },
          onComplete: function () {}
        });
        if (!profile) {
          problem("profile", "signed-in profile not ready");
          return;
        }
        var context = Java.use("android.app.ActivityThread")
          .currentApplication().getApplicationContext();
        if (!emittedMaterial) {
          try {
            var core = Java.use("cn.newcapec.hce.util.HceCoreUtil");
            var cache = core.getNewCapecKeyCache(
              context, profile.code,
              Java.use("java.lang.Long").parseLong(profile.asn)
            );
            console.log(
              "[WX_MATERIAL] at=" + Date.now() +
              " d=" + text(cache.getD()) +
              " e=" + text(cache.getE()) +
              " t3=" + text(cache.getT3()) +
              " timeDiff=" + text(cache.getTimeDiff()) +
              " expired=" + text(cache.isKeyExpired())
            );
            emittedMaterial = true;
          } catch (materialError) {
            problem("cache", materialError);
          }
        }
        if (!emittedSnr) {
          try {
            var network = Java.use("com.newcapec.mobile.virtualcard.utils.NetHceDataUtils");
            var serial = network.getCardSnr(profile.object, context);
            console.log("[WX_SNR] at=" + Date.now() + " " + text(serial.getSCARDSNR()));
            emittedSnr = true;
          } catch (snrError) {
            problem("serial", snrError);
          }
        }
        if (emittedMaterial && emittedSnr) {
          clearInterval(timer);
          console.log("[WX_DIRECT_DONE]");
        }
      } catch (error) {
        problem("attempt", error);
      } finally {
        busy = false;
      }
    }, 500);
  });
})();
