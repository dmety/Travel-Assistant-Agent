function authWipe() {
  try { sessionStorage.clear(); } catch (e) {}
}

export async function request(path, opts) {
    var res = await fetch(path, Object.assign({ credentials: 'same-origin' }, opts || {}));
    if (res.status === 401) {
      authWipe();
      location.replace('/?next=' + encodeURIComponent(location.pathname + location.hash));
      throw new Error('登录已过期');
    }
    /* 后端在授权之后给每个响应带 X-Auth-User。若与页面初始化时的身份不同，
       说明同一浏览器另一个窗口换了账号：清状态并显式刷新，绝不让旧界面继续以新身份发请求。 */
    var serverUser = res.headers.get('X-Auth-User') || '';
    if (window.__authUser && serverUser && serverUser !== window.__authUser) {
      var from = window.__authUser;
      window.__authUser = serverUser;
      authWipe();
      try { sessionStorage.setItem('authSwitchedFrom', from); } catch (e) {}
      location.reload();
      throw new Error('账号已切换，页面正在刷新');
    }
    if (serverUser) window.__authUser = serverUser;
    var ct = res.headers.get('content-type') || '';
    var body = null;
    if (ct.indexOf('json') >= 0) { try { body = await res.json(); } catch (e) { /* 空响应 */ } }
    else { body = await res.text(); }
    if (!res.ok) {
      var msg = (body && (body.error || body.message)) || ('请求失败（HTTP ' + res.status + '）');
      throw new Error(msg);
    }
    return body;
  }
