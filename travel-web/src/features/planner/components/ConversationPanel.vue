<script setup>
import { ref, onUnmounted, watch, nextTick } from 'vue';
import { plannerUi, notify, navigate } from '../../../stores/planner.js';
import { send as sendRequest, clearPlanning } from '../actions.js'
import AgentCard from './AgentCard.vue'
import TripQuestions from './TripQuestions.vue'
const quick = ['武汉有哪些值得去的地方？','杭州两日游，想走得悠闲一点','还没想好，周末去哪儿好？']
function reset() {
  if (!plannerUi.messages.length || window.confirm('开始新对话？当前对话和未保存的草案将清空。')) clearPlanning()
}
const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
const listening = ref(false);
let recognition = null, gotText = false, gotError = false;

function send(text) {
  const value = String(text || '').trim();
  if (!value || plannerUi.busy) return;
  plannerUi.prompt = ''; sendRequest(value);
}
function toggleSpeech() {
  if (!SR) return;
  if (!recognition) {
    recognition = new SR(); recognition.lang = 'zh-CN'; recognition.interimResults = true; recognition.continuous = false;
    recognition.onstart = () => { listening.value = true; gotText = false; gotError = false; notify('正在听，说完点一下麦克风结束'); };
    recognition.onresult = e => {
      let final = '', interim = '';
      for (let i=0;i<e.results.length;i++) { const r=e.results[i]; if (r.isFinal) final += r[0].transcript; else interim += r[0].transcript; }
      plannerUi.prompt = (final || interim).trim(); gotText = !!plannerUi.prompt;
    };
    recognition.onerror = e => { gotError = true; notify(e.error === 'not-allowed' ? '麦克风权限被拒绝，请检查浏览器设置' : '语音识别失败，请直接输入'); };
    recognition.onend = () => {
      listening.value = false;
      if (gotText) { document.getElementById('prompt')?.focus(); notify('已填入输入框，可修改后回车发送'); }
      else if (!gotError) notify('没听到说话，请再试一次或直接输入');
    };
  }
  try { if (listening.value) recognition.stop(); else recognition.start(); } catch { notify('语音输入启动失败，请直接输入'); }
}
const thread=ref(null);
watch(() => [plannerUi.messages.length,plannerUi.chatOpen], async () => { await nextTick(); if (thread.value) thread.value.scrollTop=thread.value.scrollHeight; });
const disclaimerText={UNVERIFIED_TICKET:'部分景点票价未核验',OFFICIAL_NOTICE:'票价与开放时间以景区公告为准',FORECAST_NOT_REALTIME:'天气为预报，请出行当天核实',NO_REALTIME_STOCK:'余票未核验，请到官方渠道确认',GEOCODE_REFERENCE:'距离以参考点为起点',HOT_UNRANKED:'热度未核验',ROUTE_ESTIMATE:'路线距离与耗时为查询时估算',GENERAL_DISH_LIST:'菜名未逐一核验'};
function parts(text) { return String(text || '').replaceAll('下方攻略卡','工作台的旅行计划').replaceAll('下方实际安排','工作台的实际安排').split(/(\*\*[^*]+\*\*)/g); }
onUnmounted(() => { recognition?.abort(); });
</script>
<template>
<aside class="desk-chat" :class="{opened:plannerUi.chatOpen}" aria-label="AI 规划对话">
  <header class="desk-bar">
    <svg class="ico"><use href="#i-ai"/></svg><strong>游小满</strong><span>AI 旅行助手</span>
    <button :disabled="plannerUi.busy" title="新对话" aria-label="新对话" @click="reset"><svg class="ico"><use href="#i-edit"/></svg></button>
    <button class="chat-switch" @click="plannerUi.chatOpen=false" aria-label="返回工作台">×</button>
  </header>
  <div class="thread" id="thread" ref="thread" aria-live="polite">
    <div v-if="!plannerUi.messages.length" class="desk-welcome">
      <svg viewBox="0 0 300 110" aria-hidden="true" class="travel-sketch">
        <circle cx="205" cy="44" r="23" fill="var(--sun)"/>
        <g stroke="currentColor" stroke-width="1.3" fill="none" stroke-linejoin="round" stroke-linecap="round">
          <path d="m2 75 26-11 9 2 26-13 8 2 22-17 8 3 16-16 10 4 13-15 15 17 9 1 20 23 6-3 14 12 18-2 18 10 13-4 43 10" />
          <path d="m35 76 27-11 6 1 17-9 13-3 15-17 6 1 21-24-8 23-9 6-11 16-14 8m42-53 1 19 11 9 2 7 14 9 9 2 15 9" />
          <path d="m4 84 39-5 16-6 13 2 24-5 17 3 18-7 18-3 19 4 20 6 26-5 45 12 37 3M52 88h123m33 0h51M86 95h44m18 0h75m-119 7h25m43-1h19"/>
          <path d="m41 32 7 2 4 5 3-6 7-3m4-10 5 2 2 3 3-4 4-1m173 20 6 3 3 4 3-5 5-2"/>
        </g>
      </svg>
      <h2>这次，想去哪儿？</h2>
      <p>说说想去的城市，或是你喜欢的风景。还没想好也没关系，我们一起挑。</p>
      <h3>试着这样问</h3>
      <button v-for="q in quick" :key="q" :disabled="plannerUi.busy" @click="send(q)">{{ q }}<span>↗</span></button>
    </div>
    <div v-for="(m,i) in plannerUi.messages" :key="i" :class="['msg',m.role === 'assistant' ? 'ai' : m.role]">
      <div v-if="m.role === 'user'" class="bubble">{{ m.text }}</div>
      <div v-else-if="m.role === 'error'" class="notice" role="alert">{{ m.text }}</div>
      <template v-else><div class="msg-who">游小满 <span>AI 生成</span></div>
        <div class="ai-block"><div v-for="(line,j) in (m.text || '').split('\n')" :key="j">
          <template v-for="(part,k) in parts(line)" :key="k"><b v-if="part.startsWith('**')">{{ part.slice(2,-2) }}</b><span v-else>{{ part }}</span></template>
        </div><template v-for="(c,j) in m.cards || []" :key="j">
          <button v-if="c.intent==='PLAN_DRAFT' && plannerUi.draft" class="open-plan" @click="navigate('plan');plannerUi.board='draft';plannerUi.chatOpen=false">查看当前计划 →</button>
          <button v-else-if="c.type==='requirements' && i===plannerUi.messages.length-1" class="open-plan" :disabled="plannerUi.busy" @click="plannerUi.intake=c.data">补充出行条件 →</button>
          <AgentCard v-else-if="c.type!=='requirements'" :card="c"/>
        </template>
        <button v-if="i === plannerUi.messages.length-1 && m.text?.includes('回复‘确认开始规划’即可')" class="chip" :disabled="plannerUi.busy" @click="send('确认开始规划')">确认开始规划</button>
        <div v-if="m.disclaimers?.length" class="wx-tip">{{ [...new Set(m.disclaimers)].map(c=>disclaimerText[c]).filter(Boolean).join('；') }}</div></div>
      </template>
    </div>
    <div v-if="plannerUi.busy" class="msg"><div class="typing"><i></i><i></i><i></i></div></div>
  </div>
  <form class="desk-compose" @submit.prevent="send(plannerUi.prompt)">
    <textarea id="prompt" v-model="plannerUi.prompt" maxlength="300" rows="3" :disabled="plannerUi.busy"
      @keydown.enter="e=>{if(!e.isComposing && !e.shiftKey){e.preventDefault();send(plannerUi.prompt)}}"
      placeholder="说说你的旅行想法…" aria-label="给行程助手发送消息"></textarea>
    <div><button class="round" type="button" :disabled="!SR" :class="{listening}" :aria-pressed="listening" :title="SR ? '语音输入' : '当前浏览器不支持语音输入'" @click="toggleSpeech"><svg class="ico"><use href="#i-mic"/></svg></button>
      <small>{{ plannerUi.busy?'正在思考…':'Enter 发送' }}</small>
      <button class="round send" type="submit" :disabled="plannerUi.busy || !plannerUi.prompt.trim()" title="发送" aria-label="发送"><svg class="ico"><use href="#i-send"/></svg></button>
    </div>
  </form>
  <small class="chat-foot">AI 生成的行程仅供参考，确认后再保存</small>
</aside>
<TripQuestions v-if="plannerUi.intake"/>
</template>
