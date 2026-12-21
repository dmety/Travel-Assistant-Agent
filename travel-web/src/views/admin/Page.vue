<script setup>
import { ref, computed, onMounted } from 'vue';
import { useTheme } from '../../composables/useTheme.js';
import { http } from '../../services/http.js';
const { cycle } = useTheme();
const token = ref(''), unlocked = ref(false), hint = ref(''), view = ref('admission'), data = ref({});
const usage = ref(null), audit = ref(null), report = ref(null), busy = ref(false);
const tabs = [['admission','Provider 准入'],['capability','能力状态'],['routes','意图路由'],['usage','模型用量'],['tokens','令牌管理'],['audit','审计日志']];
const providers = computed(() => data.value.providers || []);
const routes = computed(() => data.value.routes || []);
const kpis = computed(() => [['已激活','ACTIVE'],['探测中','PROBING'],['已挂起','SUSPENDED'],['其他',null]].map(([label,status]) => ({
  label, count: status ? providers.value.filter(p => p.status === status).length : providers.value.filter(p => !['ACTIVE','PROBING','SUSPENDED'].includes(p.status)).length
})));
const labels = { ACTIVE:'运行中', PROBING:'探测中', SHADOW:'影子', SUSPENDED:'已挂起', REJECTED:'已拒绝', VALIDATING:'校验中', DEPRECATED:'已弃用' };
function intents(id) { return routes.value.filter(r => r.primary === id).map(r => r.intent).join('、') || '—'; }
async function api(path, method = 'GET', key = token.value) {
  const r = await http.request({ url: path, method, headers: key ? {'X-Admin-Token':key} : {} });
  if (r.status >= 300) throw Object.assign(Error('HTTP ' + r.status), { response:r.data });
  return r.data;
}
async function unlock(key = token.value, silent = false) {
  busy.value = true; hint.value = '';
  try {
    data.value = await api('/api/agent/providers', 'GET', key);
    token.value = key; sessionStorage.setItem('adminToken', key); unlocked.value = true;
  } catch (e) { if (!silent) hint.value = '令牌无效或校验失败：' + e.message; }
  finally { busy.value = false; }
}
async function select(id) {
  view.value = id; hint.value = '';
  try {
    if (id === 'usage') usage.value = await api('/api/agent/metrics/model-usage');
    if (id === 'audit') audit.value = await api('/api/agent/audit-log');
  } catch (e) { hint.value = e.message; }
}
async function action(act, id = '') {
  if (busy.value) return;
  busy.value = true; hint.value = '';
  try {
    const base = '/api/agent/providers';
    if (act === 'report') { report.value = await api(base + '/' + encodeURIComponent(id) + '/admission'); return; }
    const result = await api(act === 'reload' ? base + '/reload' : base + '/' + encodeURIComponent(id) + '/' + act, 'POST');
    data.value = await api(base); hint.value = '操作完成 ' + (result?.status || '');
  } catch (e) { if (e.response?.report) report.value = e.response.report; else hint.value = '操作失败：' + e.message; }
  finally { busy.value = false; }
}
function logout() { sessionStorage.removeItem('adminToken'); token.value = ''; unlocked.value = false; view.value = 'admission'; data.value = {}; hint.value = ''; }
onMounted(() => { const key = sessionStorage.getItem('adminToken'); if (key) unlock(key, true); });
</script>
<template>
<div style="display:contents">
  <div v-if="!unlocked" id="gate" class="gate-wrap"><form class="gate" @submit.prevent="unlock()">
    <span class="seal"><svg viewBox="0 0 64 64" aria-hidden="true"><path d="M15 3.5 H49 A11.5 11.5 0 0 1 60.5 15 V40 L40 60.5 H15 A11.5 11.5 0 0 1 3.5 49 V15 A11.5 11.5 0 0 1 15 3.5 Z" fill="var(--surface-warm)" stroke="var(--pine)" stroke-width="3.2" stroke-linejoin="round"/><circle cx="40" cy="48" r="4.6" fill="var(--clay)"/></svg></span>
    <h2>管理后台</h2><p>请输入管理员令牌。未配置令牌时管理接口返回 403。</p>
    <input id="tokenInput" class="field" type="password" v-model="token" placeholder="Admin Token" autocomplete="off">
    <button class="btn btn-primary" id="gateBtn" :disabled="busy">验证并进入</button><div class="hint" id="gateHint">{{ hint }}</div>
  </form></div>
  <div v-else id="console" class="admin-shell">
    <div class="topbar"><span class="brand">管理后台</span><span class="sp"></span>
      <button class="btn btn-outline btn-sm" @click="cycle">切换主题</button>
      <button class="btn btn-quiet btn-sm" @click="logout">退出管理态</button></div>
    <div class="admin"><nav class="nav" id="nav">
      <a v-for="[id,label] in tabs" :key="id" @click="select(id)" :aria-current="view === id ? 'page' : undefined">{{ label }}</a>
    </nav><main class="admin-main" id="adminMain">
      <p v-if="hint" role="status">{{ hint }}</p>
      <template v-if="view === 'admission'">
        <div class="admin-top"><h2>Provider 准入</h2><span class="sp"></span><button class="btn btn-outline btn-sm" @click="action('reload')">热重载注册表</button></div>
        <div class="cards"><div v-for="k in kpis" :key="k.label" class="kpi"><div class="l">{{ k.label }}</div><div class="v">{{ k.count }}</div></div></div>
        <div class="pane"><div class="ph">接入状态机 · G0 → PROBING → SHADOW → ACTIVE / SUSPENDED</div>
          <table class="tbl"><thead><tr><th>Provider</th><th>意图</th><th>状态</th><th>启用</th><th>最近拒绝码</th><th>操作</th></tr></thead>
            <tbody><tr v-for="p in providers" :key="p.id"><td><b>{{ p.id }}</b><div class="mono">{{ p.kind }}</div></td>
              <td>{{ intents(p.id) }}</td><td><span class="st">{{ labels[p.status] || p.status }}</span></td><td>{{ p.enabled ? '启用' : '禁用' }}</td><td>{{ p.lastRejectionCode || '—' }}</td>
              <td><div class="row-acts"><button class="btn btn-quiet btn-sm" @click="action('report',p.id)">报告</button>
                <button v-if="['PROBING','VALIDATING','REJECTED','DEPRECATED'].includes(p.status)" class="btn btn-outline btn-sm" @click="action('probe',p.id)">探测</button>
                <button v-if="['PROBING','SHADOW'].includes(p.status)" class="btn btn-outline btn-sm" @click="action('shadow',p.id)">影子</button>
                <button v-if="['PROBING','SHADOW'].includes(p.status)" class="btn btn-primary btn-sm" @click="action('activate',p.id)">启用</button>
              </div></td></tr></tbody></table></div>
        <div class="notice-bar">注册表版本 {{ data.registryVersion }} · 契约版本 {{ data.contractVersion }} · {{ data.registryNote }}</div>
      </template>
      <template v-else-if="view === 'capability'"><div class="admin-top"><h2>能力状态</h2></div>
        <div class="pane"><div class="ph">能力矩阵</div><table class="tbl"><thead><tr><th>Provider</th><th>能力</th><th>状态</th><th>启用</th><th>版本</th></tr></thead>
          <tbody><tr v-for="p in providers" :key="p.id"><td>{{ p.id }}</td><td><span v-for="c in p.capabilities" :key="c" class="tag">{{ c }}</span></td>
            <td>{{ labels[p.status] || p.status }}</td><td>{{ p.enabled ? '启用' : '禁用' }}</td><td>{{ p.version }}</td></tr></tbody></table></div></template>
      <template v-else-if="view === 'routes'"><div class="admin-top"><h2>意图路由</h2></div><div class="pane"><div class="ph">意图 → 主 Provider / 兜底</div>
        <table class="tbl"><thead><tr><th>意图</th><th>主 Provider</th><th>兜底</th></tr></thead><tbody>
          <tr v-for="r in routes" :key="r.intent"><td>{{ r.intent }}</td><td>{{ r.primary || '无主' }}</td><td>{{ (r.fallback || []).join('、') || '—' }}</td></tr>
        </tbody></table></div></template>
      <template v-else-if="view === 'usage'"><div class="admin-top"><h2>模型用量</h2><button @click="select('usage')">刷新</button></div>
        <div class="usage"><div v-for="[label,value] in [['调用次数',usage?.calls],['Token 消耗',usage?.totalTokens],['平均时延',usage?.avgLatencyMs],['失败率',usage ? (100 * (usage.failureRate || 0)).toFixed(1) + '%' : '—']]" :key="label" class="u">
          <div class="l">{{ label }}</div><div class="v">{{ value ?? '—' }}</div></div></div>
        <p class="notice-bar">模型 {{ usage?.model || '—' }} · 端点 {{ usage?.endpoint || '—' }} · {{ usage?.lastError }}</p></template>
      <template v-else-if="view === 'audit'"><div class="admin-top"><h2>审计日志</h2><button @click="select('audit')">刷新</button></div>
        <div class="pane"><div class="ph">管理操作审计 · {{ audit?.total || 0 }} 条</div><table class="tbl"><thead><tr><th>时间</th><th>动作</th><th>目标</th><th>来源</th><th>结果</th><th>摘要</th></tr></thead>
          <tbody><tr v-for="(e,i) in audit?.entries || []" :key="i"><td>{{ e.time }}</td><td>{{ e.action }}</td><td>{{ e.target }}</td><td>{{ e.remoteAddr }}</td><td>{{ e.success ? '成功' : '失败' }}</td><td>{{ e.detail }}</td></tr></tbody></table></div></template>
      <template v-else-if="view === 'tokens'"><div class="admin-top"><h2>Admin 令牌</h2><button @click="logout">清除本机会话令牌</button></div>
        <div class="notice-bar">令牌保存在当前浏览器会话。后端暂未提供生成或吊销接口。</div></template>
    </main></div>
  </div>
  <div v-if="report" id="modal" class="modal" @click.self="report = null"><div class="box">
    <div class="head"><h2>准入报告</h2><span class="sp"></span><button @click="report = null">关闭</button></div>
    <div class="body"><p>状态 {{ report.status }} · 阶段 {{ report.stage }} · 阻断 {{ report.blocked ? '是' : '否' }}</p>
      <div v-for="[label,items] in [['失败项',report.failures],['警告',report.warnings],['备注',report.notes]]" :key="label" class="pane">
        <div class="ph">{{ label }}</div><ul><li v-for="(item,i) in items || []" :key="i">{{ typeof item === 'string' ? item : [item.code,item.field,item.message].filter(Boolean).join(' · ') }}</li></ul></div>
    </div></div></div>
</div>
</template>
