// Read-only observation hooks for the official app running on an authorized device.
// Only key material and the four-byte serial are emitted. No account identifiers,
// request history, typed input, or app data files are read by this script.
(function () {
  function observe() {
    try {
      var Network = Java.use('com.newcapec.mobile.virtualcard.utils.NetHceDataUtils');
      var getKey = Network.getNewCapecKeyCache.overload(
        'cn.newcapec.hce.bean.UserInfoVo', 'android.content.Context');
      getKey.implementation = function (user, context) {
        var result = getKey.call(this, user, context);
        try {
          // Emit explicit fields rather than serializing the whole Java bean.
          console.log(
            '[WX_MATERIAL] at=' + Date.now() +
            ' d=' + String(result.getD()) +
            ' e=' + String(result.getE()) +
            ' t3=' + String(result.getT3()) +
            ' timeDiff=' + String(result.getTimeDiff()) +
            ' expired=' + String(result.isKeyExpired())
          );
        } catch (error) {
          console.log('[WX_MATERIAL_ERROR] ' + error);
        }
        return result;
      };
      var getSnr = Network.getCardSnr.overload(
        'cn.newcapec.hce.bean.UserInfoVo', 'android.content.Context');
      getSnr.implementation = function (user, context) {
        var result = getSnr.call(this, user, context);
        console.log('[WX_SNR] at=' + Date.now() + ' ' + String(result.getSCARDSNR()));
        return result;
      };
      console.log('[WX_QR_MATERIAL_READY]');
    } catch (error) {
      console.log('[WX_QR_MATERIAL_ERROR] ' + error);
    }
  }
  if (Java.available) Java.perform(observe);
})();
