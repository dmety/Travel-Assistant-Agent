<script setup>
import { ref, onUnmounted, watch, nextTick } from 'vue';
import { plannerUi, notify } from '../../../stores/planner.js';
import { send as sendRequest, clearPlanning, regenerate, openSave, collapse } from '../actions.js';
import { useDraggablePanel } from '../../../composables/useDraggablePanel.js';
import AgentCard from './AgentCard.vue';
const quick = [['杭州两日','帮我规划杭州两天，预算一千，想看人文古迹'],['武当山四日','武当山四日'],['武汉三日','去武汉玩三天，预算两千，想吃美食'],['周末天气','武汉这周末天气怎么样']];
const {panel,dragging,style,down,move,up,reset}=useDraggablePanel('travel.aiPanelPos');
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
      plannerUi.query = plannerUi.prompt = (final || interim).trim(); gotText = !!plannerUi.query;
    };
    recognition.onerror = e => { gotError = true; notify(e.error === 'not-allowed' ? '麦克风权限被拒绝，请检查浏览器设置' : '语音识别失败，请直接输入'); };
    recognition.onend = () => {
      listening.value = false;
      if (gotText) { document.getElementById('queryText')?.focus(); notify('已填入搜索框，可修改后回车发送'); }
      else if (!gotError) notify('没听到说话，请再试一次或直接输入');
    };
  }
  try { if (listening.value) recognition.stop(); else recognition.start(); } catch { notify('语音输入启动失败，请直接输入'); }
}
function windowCollapse(on) { collapse(on); }
function clear() { clearPlanning(); }
const thread=ref(null);
watch(() => plannerUi.messages.length, async () => { await nextTick(); if (thread.value) thread.value.scrollTop=thread.value.scrollHeight; });
const disclaimerText={UNVERIFIED_TICKET:'部分景点票价未核验',OFFICIAL_NOTICE:'票价与开放时间以景区公告为准',FORECAST_NOT_REALTIME:'天气为预报，请出行当天核实',NO_REALTIME_STOCK:'余票未核验，请到官方渠道确认',GEOCODE_REFERENCE:'距离以参考点为起点',HOT_UNRANKED:'热度未核验',ROUTE_ESTIMATE:'路线距离与耗时为查询时估算',GENERAL_DISH_LIST:'菜名未逐一核验'};
function parts(text) { return String(text || '').split(/(\*\*[^*]+\*\*)/g); }
onUnmounted(() => { recognition?.abort(); });
</script>
<template>
<section ref="panel" :style="style()" :class="['ai-panel',{collapsed:plannerUi.collapsed,dragging}]" aria-label="AI 规划对话">
  <div class="grab" aria-hidden="true"></div>
  <div class="ai-head" id="aiHead" @pointerdown="down" @pointermove="move" @pointerup="up" @pointercancel="up" @dblclick="reset" title="拖动移动面板，双击复位">
    <span class="ai-ava"><img src="/mascot/mascot-v4-front-bust.png" alt="游小满"></span>
    <div class="ai-id"><b>游小满</b><small>AI 生成</small></div>
    <button class="panel-reset" type="button" id="panelReset" @click="reset" title="回到默认位置">复位</button>
    <span class="st">{{ plannerUi.draftStatus }}</span>
    <button class="panel-close" type="button" @click="windowCollapse(true)" aria-label="收起 AI 规划对话与地图浮层">×</button>
  </div>
  <form class="query-bar" @submit.prevent="send(plannerUi.query)">
    <span class="q-ico"><svg class="ico" style="font-size:13px"><use href="#i-search"/></svg></span>
    <input class="txt" id="queryText" v-model="plannerUi.query" :disabled="plannerUi.busy" autocomplete="off" aria-label="搜索或输入行程需求" placeholder="例如：带爸妈去武当山玩四天，预算六千">
    <button class="x" type="button" @click="clear" aria-label="清除问题">×</button>
  </form>
  <div class="thread" id="thread" ref="thread">
    <div class="msg ai" id="welcome"><div class="msg-who"><span class="ava"><img src="/mascot/mascot-v4-front-bust.png" alt="游小满"></span>游小满 <span>AI 生成</span></div>
      <div class="ai-block"><p>说个地名，我直接给你一版攻略草案，按天排好画到地图上。</p>
        <p>想加天数、预算、偏好，尽管补；不给也行，缺的标待定，不替你猜。</p>
        <p>天气、吃什么、怎么买票都能问。草案只是预览，确认前不会写进行程。</p></div>
      <div class="qa"><span class="lbl">可以直接点</span><div class="chips">
        <button v-for="[label,text] in quick" :key="label" class="chip" type="button" :disabled="plannerUi.busy" @click="send(text)">{{ label }}</button>
      </div></div>
    </div>
    <div v-for="(m,i) in plannerUi.messages" :key="i" :class="['msg',m.role === 'assistant' ? 'ai' : m.role]">
      <div v-if="m.role === 'user'" class="bubble">{{ m.text }}</div>
      <div v-else-if="m.role === 'error'" class="notice" role="alert">{{ m.text }}</div>
      <template v-else><div class="msg-who"><span class="ava"><img src="/mascot/mascot-v4-front-bust.png" alt=""></span>游小满 <span>AI 生成</span></div>
        <div class="ai-block"><div v-for="(line,j) in (m.text || '').split('\n')" :key="j">
          <template v-for="(part,k) in parts(line)" :key="k"><b v-if="part.startsWith('**')">{{ part.slice(2,-2) }}</b><span v-else>{{ part }}</span></template>
        </div><AgentCard v-for="(c,j) in m.cards || []" :key="j" :card="c"/>
        <button v-if="i === plannerUi.messages.length-1 && m.text?.includes('回复‘确认开始规划’即可')" class="chip" :disabled="plannerUi.busy" @click="send('确认开始规划')">确认开始规划</button>
        <div v-if="m.disclaimers?.length" class="wx-tip">{{ [...new Set(m.disclaimers)].map(c=>disclaimerText[c]).filter(Boolean).join('；') }}</div></div>
      </template>
    </div>
    <div v-if="plannerUi.busy" class="msg"><div class="typing"><i></i><i></i><i></i></div></div>
  </div>
  <div class="composer"><form class="input-row" @submit.prevent="send(plannerUi.prompt)">
    <input id="prompt" v-model="plannerUi.prompt" :disabled="plannerUi.busy" autocomplete="off" placeholder="说个地名，比如「武当山」…" aria-label="给行程助手发送消息">
    <button class="round" type="button" :disabled="!SR" :class="{listening}" :aria-pressed="listening" :title="SR ? '语音输入' : '当前浏览器不支持语音输入'" @click="toggleSpeech"><svg class="ico"><use href="#i-mic"/></svg></button>
    <button class="round send" type="submit" :disabled="plannerUi.busy" title="发送"><svg class="ico"><use href="#i-send"/></svg></button>
  </form>
  <div v-show="plannerUi.showActions" class="draft-actions"><button class="btn btn-outline" type="button" :disabled="plannerUi.busy" @click="regenerate">换一版</button>
    <button class="btn btn-primary" type="button" :disabled="plannerUi.busy" @click="openSave"><svg class="ico"><use href="#i-check"/></svg>确认保存到行程</button></div>
  <p class="hint">回车发送 · 确认前不会写进行程</p></div>
</section>
</template>

