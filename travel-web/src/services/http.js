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
  checkSession(res.status, res.headers['x-auth-user']);
  if (res.status < 200 || res.status >= 300) {
    throw new Error(res.data?.error || res.data?.message || '请求失败（HTTP ' + res.status + '）');
  }
  return res.data;
}

function checkSession(status, serverUser) {
  if (status === 401) {
    authWipe();
    location.replace('/login?next=' + encodeURIComponent(location.pathname + location.search + location.hash));
    throw new Error('登录已过期');
  }
  if (window.__authUser && serverUser && serverUser !== window.__authUser) {
    const from = window.__authUser;
    window.__authUser = serverUser;
    authWipe();
    try { sessionStorage.setItem('authSwitchedFrom', from); } catch {}
    location.reload();
    throw new Error('账号已切换，页面正在刷新');
  }
  if (serverUser) window.__authUser = serverUser;
}

// POST 携带对话上下文。网络分块可能切在汉字或 SSE 事件中间。
export async function streamChat(payload, onUpdate) {
  const res = await fetch('/api/chat/stream', {
    method: 'POST', credentials: 'same-origin',
    headers: {'Content-Type':'application/json', Accept:'text/event-stream, application/json'},
    body: JSON.stringify(payload)
  });
  checkSession(res.status, res.headers.get('x-auth-user'));
  if (!res.ok || !res.headers.get('content-type')?.includes('text/event-stream')) {
    const data = await res.json().catch(() => null);
    throw new Error(data?.error || data?.message || '对话请求失败（HTTP ' + res.status + '）');
  }
  const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
  let buffer = '', text = '';
  const announced = new Set();
  try {
    while (true) {
      const chunk = await reader.read();
      if (chunk.done) throw new Error('回复中断，请重试');
      const events = (buffer + chunk.value).split(/\r?\n\r?\n/);
      buffer = events.pop();
      for (const event of events) {
        const lines = event.split(/\r?\n/);
        const type = lines.find(line => line.startsWith('event:'))?.slice(6).trim();
        const raw = lines.filter(line => line.startsWith('data:')).map(line => line.slice(5)).join('\n');
        if (!type || !raw) continue;
        const data = JSON.parse(raw);
        if (type === 'done') return data;
        if (type === 'error') throw new Error(data.message || '回复失败，请重试');
        if (type === 'progress' && !text) onUpdate(data.message);
        if (type === 'token') {
          // 同一种工具可能连续查询多个地点，只展示一次相同的查询提示。
          if (/^我先查询：[^\n]+。\n\n$/.test(data.text)) {
            if (announced.has(data.text)) continue;
            announced.add(data.text);
          }
          text += data.text;
          onUpdate(text);
        }
      }
    }
  } finally {
    await reader.cancel().catch(() => {});
  }
}
