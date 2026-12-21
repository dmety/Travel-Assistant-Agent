export async function consoleApi(path, method = 'GET', body, form = false) {
  const headers = body === undefined ? {} : {'Content-Type':form ? 'application/x-www-form-urlencoded' : 'application/json'};
  const response = await fetch(path,{method,credentials:'same-origin',headers,body:body === undefined ? undefined : form ? new URLSearchParams(body) : JSON.stringify(body)});
  const text = await response.text(); let data;
  try { data = text ? JSON.parse(text) : null; } catch { data = text; }
  if (!response.ok) throw new Error('HTTP ' + response.status + ' · ' + (data?.error || data?.message || text || '请求失败') + (response.headers.get('X-Version') ? ' · 当前版本 ' + response.headers.get('X-Version') : ''));
  return data;
}
export function json(value) { return JSON.stringify(value ?? null,null,2); }
