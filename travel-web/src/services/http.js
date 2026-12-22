import axios from 'axios';

// 保留响应状态供登录、管理台和下载分别处理。
export const http = axios.create({
  withCredentials: true,
  validateStatus: () => true
});

function authWipe() {
  try { sessionStorage.clear(); } catch {}
}

export async function request(path, options = {}) {
  const res = await http.request({
    url: path, method: options.method || 'GET',
    headers: options.headers, data: options.body
  });
  if (res.status === 401) {
    authWipe();
    location.replace('/login?next=' + encodeURIComponent(location.pathname + location.search + location.hash));
    throw new Error('登录已过期');
  }
  const serverUser = res.headers['x-auth-user'] || '';
  if (window.__authUser && serverUser && serverUser !== window.__authUser) {
    const from = window.__authUser;
    window.__authUser = serverUser;
    authWipe();
    try { sessionStorage.setItem('authSwitchedFrom', from); } catch {}
    location.reload();
    throw new Error('账号已切换，页面正在刷新');
  }
  if (serverUser) window.__authUser = serverUser;
  if (res.status < 200 || res.status >= 300) {
    throw new Error(res.data?.error || res.data?.message || '请求失败（HTTP ' + res.status + '）');
  }
  return res.data;
}
