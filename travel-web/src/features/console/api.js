import { http } from '../../services/http.js';

export async function consoleApi(path, method = 'GET', body, form = false) {
  const headers = body === undefined ? {} : {'Content-Type':form ? 'application/x-www-form-urlencoded' : 'application/json'};
  const response = await http.request({ url:path, method, headers, responseType:'text',
    transformResponse: [value => value],
    data:body === undefined ? undefined : form ? new URLSearchParams(body) : body });
  const text = response.data; let data;
  try { data = text ? JSON.parse(text) : null; } catch { data = text; }
  if (response.status >= 300) throw new Error('HTTP ' + response.status + ' · ' + (data?.error || data?.message || text || '请求失败') + (response.headers['x-version'] ? ' · 当前版本 ' + response.headers['x-version'] : ''));
  return data;
}
export function json(value) { return JSON.stringify(value ?? null,null,2); }
