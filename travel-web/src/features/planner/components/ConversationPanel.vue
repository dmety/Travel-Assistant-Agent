<script setup>
import { ref, computed, onUnmounted, watch, nextTick } from 'vue';
import { plannerUi, notify, navigate } from '../../../stores/planner.js';
import { askWeather, send as sendRequest, clearPlanning, editPlan } from '../actions.js'
import ReplyText from './ReplyText.vue'
import AgentCard from './AgentCard.vue'
import QuickTripDays from './QuickTripDays.vue'
import TripQuestions from './TripQuestions.vue'
const props = defineProps({ destination: String, choosingDays:Boolean })
defineEmits(['preview','visit'])
const guide = computed(() => plannerUi.board==='guide' ? plannerUi.guide : null)
const picks = computed(() => guide.value?.items.filter(item=>item.name && item.image).slice(0,3) || [])
function openBoard(board) {
  navigate('plan')
  plannerUi.board=board
  plannerUi.chatOpen=false
}
const quickCity = computed(() => ['popular','city','search'].includes(plannerUi.board) ? props.destination : '')
const quick = computed(() => {
  const city = props.destination || plannerUi.draftCity || plannerUi.city
  return [
    ['pin', city ? city+'有哪些值得去的地方？' : '有哪些适合散步的古城？'],
    ...(props.choosingDays ? [['bowl',city+'有什么当地美食？']] : quickCity.value ? [] : [['route', (city || '杭州')+'两日游，想走得悠闲一点']]),
    ['map', '周末去哪儿好？']
  ]
})
const topics = [['bowl','美食'],['sun','天气'],['pin','景点']]
const topic = ref('')
const editing = computed(() => !!(plannerUi.intake || topic.value))
watch(() => [plannerUi.intake, plannerUi.board, plannerUi.messages.length], () => { topic.value = '' })
function askAbout(subject) {
  const city = (plannerUi.board === 'guide' ? plannerUi.guide?.place.city
    : plannerUi.board === 'city' ? plannerUi.browseCity
    : plannerUi.board === 'draft' ? plannerUi.draftCity : props.destination || plannerUi.city)
  if (city) askCity(subject, city)
  else topic.value = subject
}
function askCity(subject, city) {
  topic.value = ''
  if (subject === '天气') return askWeather(city)
  send(city + subject + '推荐')
}
function reset() {
  if ((!plannerUi.messages.length && !plannerUi.draft) || window.confirm('开始新对话？当前对话和未保存的草案将清空。')) {
    topic.value = ''
    clearPlanning()
  }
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
      if (gotText) { document.getElementById('prompt')?.focus(); notify('语音已转成文字，确认后点发送'); }
      else if (!gotError) notify('没听到说话，请再试一次或直接输入');
    };
  }
  try { if (listening.value) recognition.stop(); else recognition.start(); } catch { notify('语音输入启动失败，请直接输入'); }
}
const thread = ref(null)
watch(() => plannerUi.streamText, async text => {
  const el = thread.value
  if (!text || !el || el.scrollHeight - el.scrollTop - el.clientHeight > 80) return
  await nextTick()
  el.scrollTop = el.scrollHeight
})
watch(() => [plannerUi.messages.length, picks.value.length, plannerUi.chatOpen, plannerUi.intake, topic.value], async ([count], [previous]) => {
  const incoming = count > previous && plannerUi.messages.at(-1)?.role === 'assistant'
  const el = thread.value
  if (incoming && el && el.scrollHeight - el.scrollTop - el.clientHeight > 80) return
  await nextTick()
  if (!thread.value) return
  // 回答和卡片同时落地时，从回答开头阅读，避免滚到最后一张卡片。
  if (incoming) {
    const reply = thread.value.querySelector('.latest-reply')
    if (reply) {
      thread.value.scrollTop += reply.getBoundingClientRect().top - thread.value.getBoundingClientRect().top - 12
      return
    }
  }
  const form = thread.value.querySelector('form')
  if (form && form.offsetHeight > thread.value.clientHeight) form.scrollIntoView({block:'start'})
  else thread.value.scrollTop = thread.value.scrollHeight
})
const disclaimerText={UNVERIFIED_TICKET:'部分景点票价未核验',OFFICIAL_NOTICE:'票价与开放时间以景区公告为准',FORECAST_NOT_REALTIME:'天气为预报，请出行当天核实',NO_REALTIME_STOCK:'余票未核验，请到官方渠道确认',GEOCODE_REFERENCE:'距离以参考点为起点',HOT_UNRANKED:'热度未核验',ROUTE_ESTIMATE:'路线距离与耗时为查询时估算',GENERAL_DISH_LIST:'菜名未逐一核验'};
onUnmounted(() => { recognition?.abort(); });
</script>
<template>
<aside class="desk-chat" :class="{opened:plannerUi.chatOpen,editing}" aria-label="AI 规划对话">
  <header class="desk-bar">
    <svg class="assistant-mark" viewBox="0 0 32 32" aria-hidden="true">
      <path d="M13 3Q14 15 26 17Q14 18 13 31Q11 18 0 17Q11 15 13 3" fill="currentColor"/>
      <path d="M25 0Q26 6 31 7Q26 8 25 14Q24 8 19 7Q24 6 25 0" fill="var(--rust)"/>
    </svg>
    <strong>游小满</strong><span>AI 旅行助手</span>
    <button :disabled="plannerUi.busy" title="新对话" aria-label="新对话" @click="reset"><svg class="ico"><use href="#i-edit"/></svg></button>
    <button class="chat-switch" @click="plannerUi.chatOpen=false" aria-label="返回工作台"><svg class="ico"><use href="#i-close"/></svg></button>
  </header>
  <div class="thread" :class="{intro: !plannerUi.messages.length && !editing}" id="thread" ref="thread" aria-live="polite">
    <div v-if="!plannerUi.messages.length && !editing" class="desk-welcome">
      <svg viewBox="0 0 280 88" aria-hidden="true" class="flight">
        <path class="flight-line" d="M8 76C46 79 102 22 132 45S108 80 113 57S174 75 234 25" stroke="currentColor" stroke-dasharray="3 5" stroke-linecap="round" stroke-width="1.4" fill="none"/>
        <g fill="var(--forest)"><path d="M215 19 262 5 240 46 235 28 253 12 231 25Z"/><path d="M234 32 235 42 239 37Z"/></g>
      </svg>
      <h2 v-if="choosingDays && quickCity">{{quickCity}}，怎么玩？</h2>
      <h2 v-else-if="quickCity">在<span :key="quickCity" class="trip-city">{{quickCity}}</span>，玩几天？</h2>
      <h2 v-else-if="!guide">这次，想去哪儿？</h2>
      <h2 v-else>{{guide.place.name}}，怎么玩？</h2>
      <template v-if="!guide">
      <QuickTripDays v-if="quickCity && !choosingDays" :city="quickCity"/>
      <button v-for="[icon,q] in quick" :key="q" :disabled="plannerUi.busy" @click="send(q)">
        <svg class="ico" aria-hidden="true"><use :href="'#i-'+icon"/></svg>{{ q }}
        <svg class="ico arrow" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 19 19 5M6 5h13v13"/></svg>
      </button>
      </template>
      <p v-if="guide && !picks.length">{{guide.loading?'正在整理看点…':'可以点下方的美食或天气，看看出发前需要准备什么。'}}</p>
    </div>
    <div v-for="(m,i) in plannerUi.messages" :key="i" :class="['msg',m.role === 'assistant' ? 'ai' : m.role, {'latest-reply': i === plannerUi.messages.length-1 && m.role === 'assistant'}]">
      <div v-if="m.role === 'user'" class="bubble">{{ m.text }}</div>
      <div v-else-if="m.role === 'error'" class="notice" role="alert">{{ m.text }}</div>
      <template v-else><div class="msg-who">游小满 <span>AI 生成</span></div>
        <div class="ai-block">
        <ReplyText :text="m.text" :show-full="i === plannerUi.messages.length-1"/>
        <template v-for="(c,j) in m.cards || []" :key="j">
          <button v-if="c.type==='requirements' && i===plannerUi.messages.length-1" class="open-plan" :disabled="plannerUi.busy" @click="editPlan(c.data)">补充出行条件 →</button>
          <button v-else-if="c.type==='weather_retry' && i===plannerUi.messages.length-1" class="open-plan" :disabled="plannerUi.busy" @click="askWeather(c.data.city)">重新查询天气 ↗</button>
          <AgentCard v-else-if="c.type!=='requirements' && c.type!=='weather_retry' && !(c.intent==='PLAN_DRAFT' && plannerUi.draft)" :card="c" @visit="$emit('visit',$event)"/>
        </template>
        <button v-if="i === plannerUi.messages.length-1 && m.text?.includes('回复‘确认开始规划’即可')" class="chip" :disabled="plannerUi.busy" @click="send('确认开始规划')">确认开始规划</button>
        <div v-if="m.disclaimers?.length" class="wx-tip">{{ [...new Set(m.disclaimers)].map(c=>disclaimerText[c]).filter(Boolean).join('；') }}</div></div>
      </template>
    </div>
    <section v-if="!editing && !plannerUi.busy && picks.length" class="guide-picks">
      <small>景区内看点 · 点开看实景</small>
      <button v-for="p in picks" :key="p.name" @click="$emit('preview',p)">
        <img :src="p.thumbnail || p.image" alt="">
        <span><b>{{p.name}}</b><small>{{p.description}}</small></span>↗
      </button>
    </section>
    <div v-else-if="!editing && !plannerUi.busy && plannerUi.draft && !guide" class="draft-links">
      <button @click="openBoard(plannerUi.board==='draft'?'map':'draft')">{{plannerUi.board==='draft'?'查看路线地图':'查看行程'}} ↗</button>
      <button @click="editPlan()">修改出行条件</button>
    </div>
    <TripQuestions v-if="editing" :topic="topic" @cancel="topic=''" @ask="askCity"/>
    <div v-if="plannerUi.streamText" class="msg ai">
      <div class="msg-who">游小满 <span>AI 生成</span></div>
      <div class="ai-block"><ReplyText :text="plannerUi.streamText" show-full/></div>
    </div>
    <div v-else-if="plannerUi.busy" class="msg waiting"><span>游小满正在整理</span><div class="typing" role="status" aria-label="正在思考"><i></i><i></i><i></i></div></div>
  </div>
  <nav v-if="!editing" class="tap-tools" aria-label="快捷提问">
    <button :disabled="plannerUi.busy" @click="editPlan()"><svg class="ico" aria-hidden="true"><use href="#i-calendar"/></svg>{{plannerUi.draft?'调整行程':'规划行程'}}</button>
    <button v-for="[icon,q] in topics" :key="q" :disabled="plannerUi.busy" @click="askAbout(q)">
      <svg class="ico" aria-hidden="true"><use :href="'#i-'+icon"/></svg>{{q}}
    </button>
  </nav>
  <form v-if="!editing" class="desk-compose" @submit.prevent="send(plannerUi.prompt)">
    <textarea id="prompt" v-model="plannerUi.prompt" maxlength="300" rows="2" :disabled="plannerUi.busy"
      @keydown.enter="e=>{if(!e.isComposing && !e.shiftKey){e.preventDefault();send(plannerUi.prompt)}}"
      placeholder="想去哪儿，或想怎么走？" aria-label="给行程助手发送消息"></textarea>
    <div><button class="round" type="button" :disabled="!SR" :class="{listening}" :aria-pressed="listening" :title="SR ? '语音输入' : '当前浏览器不支持语音输入'" @click="toggleSpeech"><svg class="ico"><use href="#i-mic"/></svg></button>
      <small v-if="listening">正在听，点麦克风结束</small>
      <button class="round send" type="submit" :disabled="plannerUi.busy || !plannerUi.prompt.trim()" title="发送" aria-label="发送"><svg class="ico"><use href="#i-send"/></svg></button>
    </div>
  </form>
  <small class="chat-foot">AI 生成内容仅供参考</small>
</aside>

</template>
<style scoped>
.desk-chat{
  --inset:clamp(18px,1.6vw,28px);
  --pine-text:var(--forest);--pine-soft:var(--tint);
  --text-3:var(--sub);--text-2:var(--ink);--text:var(--ink);
  --surface:var(--sheet);--surface-2:var(--tint);
  background:var(--sheet);
}
.desk-chat .desk-bar{min-height:62px;flex:none;gap:8px;border-bottom:0;font-size:12px}
.desk-chat .desk-bar strong{letter-spacing:.04em}
.desk-chat .desk-bar .assistant-mark{width:21px;height:21px;color:var(--forest)}
.desk-bar button{width:32px;height:32px;justify-content:center;border-radius:50%}
.desk-chat .desk-bar button:hover{color:var(--forest);background:var(--tint)}
.desk-chat .thread{padding:10px var(--inset);overscroll-behavior:contain}
.thread.intro{display:flex;flex-direction:column;padding-top:0}
.intro:after{content:"";flex:0 1 8%}
.desk-welcome{flex:none;width:100%;max-width:360px;margin:auto}
.flight{display:block;width:90%;height:clamp(58px,11vh,104px);margin:auto;color:var(--sub)}
@media(prefers-reduced-motion:no-preference){
  .flight-line{animation:ink-route 1s ease-out both}
  @keyframes ink-route{from{clip-path:inset(0 100% 0 0)}to{clip-path:inset(0)}}
}
.desk-welcome h2{font:600 25px/1.5 var(--serif);text-align:center;letter-spacing:.055em;margin:4px 0 clamp(20px,4dvh,42px)}
.desk-welcome button{min-height:52px;padding:10px 3px;gap:10px;justify-content:flex-start;border-top:1px solid var(--line);line-height:1.6;font-size:14px}
.desk-welcome button:last-child{border-bottom:1px solid var(--line)}
.trip-city{color:var(--forest);margin-inline:.12em;display:inline-block}
.desk-welcome:has(.quick-length) h2{margin-bottom:18px}
.desk-welcome .quick-length{margin-bottom:22px}
@media(prefers-reduced-motion:no-preference){
  .trip-city{animation:city-in .34s var(--ease)}
  @keyframes city-in{from{opacity:.25;transform:translateY(5px)}}
}
.desk-welcome .ico{font-size:17px;color:var(--forest)}
.desk-welcome .arrow{margin-left:auto;font-size:14px;color:var(--sub)}
.desk-welcome button:hover{color:var(--forest)}
.desk-welcome button:hover .arrow{transform:translate(2px,-2px)}
.tap-tools button:hover,.round:hover{background:var(--tint);color:var(--forest)}
.desk-chat .msg{margin-bottom:18px}
.desk-chat .msg.user .bubble{background:var(--tint);border-radius:14px 14px 3px 14px}
.desk-chat .msg-who,.desk-chat .open-plan{color:var(--forest)}
.desk-chat .ai-block{font-size:14px;line-height:1.75;color:var(--ink)}
.desk-chat .wx-tip{font-size:12px;margin-top:8px;border:0;padding:0;background:none;line-height:1.6}
.tap-tools{display:flex;gap:5px;margin:8px var(--inset) 0;justify-content:space-between;flex-wrap:wrap}
.tap-tools button{display:flex;align-items:center;justify-content:center;gap:4px;font-size:12px;min-height:34px;flex:auto;border-radius:20px;color:var(--ink);white-space:nowrap}
.tap-tools button:first-child{background:var(--tint);color:var(--forest);font-weight:600;padding:0 8px}
.tap-tools button:first-child:hover{color:var(--sheet);background:var(--forest)}
.tap-tools .ico{font-size:15px}
.desk-compose{margin-top:10px;border-radius:14px;border-color:var(--line);background:var(--canvas);box-shadow:0 4px 14px #092f2408;padding:12px}
.desk-compose:focus-within{border-color:var(--forest);box-shadow:0 0 0 3px var(--tint)}
.desk-compose textarea::placeholder{color:var(--sub)}
.desk-compose .round.send{margin-left:auto;background:var(--forest);color:var(--sheet);border-radius:50%}
.desk-compose .round.send:enabled:hover{box-shadow:0 0 0 4px var(--tint)}
.desk-compose .round.send:disabled{opacity:1;color:var(--forest);background:var(--tint)}
.chat-foot{font-size:11px;line-height:1.45;padding:10px 0 max(12px,env(safe-area-inset-bottom))}
@media(max-height:720px){
  .desk-chat .desk-bar{min-height:50px}
  .desk-welcome h2{margin:4px 0 14px;font-size:22px}
  .intro:after{display:none}
  .flight{height:52px}
  .desk-welcome button{min-height:42px;padding-block:8px}
  .desk-compose textarea{height:30px}
}
@media(max-width:780px){
  .desk-chat.opened.editing{inset:auto 0 0 auto;width:min(390px,100%);height:min(75dvh,580px);border-radius:20px 20px 0 0;box-shadow:0 -8px 36px #0002}
  .tap-tools button{min-height:40px}
  .desk-chat .desk-bar button{height:38px;width:38px}
  .desk-chat .chat-switch{margin-left:0}
}
.intro:has(.guide-picks) .desk-welcome{margin-bottom:0}
.intro:has(.guide-picks) .flight{height:62px}
.intro:has(.guide-picks) h2{font-size:22px;margin-bottom:16px}
.guide-picks{flex:none;margin:0 auto 14px;width:100%;max-width:360px}
.intro .guide-picks{margin-bottom:auto}
.guide-picks small,.waiting,.desk-welcome p{color:var(--sub);font-size:12px;line-height:1.6}
.guide-picks>small{display:block;margin-bottom:8px;letter-spacing:.08em}
.guide-picks button{display:flex;width:100%;text-align:left;align-items:center;gap:12px;padding:12px 0;border-top:1px solid var(--line);color:var(--forest)}
.guide-picks img{width:60px;height:52px;object-fit:cover;border-radius:7px}
.guide-picks span{min-width:0;flex:1}
.guide-picks b{font:600 16px/1.6 var(--serif);color:var(--ink)}
.guide-picks span small{display:block;text-overflow:ellipsis;white-space:nowrap;overflow:hidden}
.guide-picks button:hover b{color:var(--forest)}
.draft-links,.waiting{display:flex;gap:8px;align-items:center;flex-wrap:wrap}
.draft-links button{font-size:12px;color:var(--forest);border:1px solid var(--line);border-radius:18px;padding:8px 12px}
.draft-links button:hover{background:var(--tint)}
.desk-compose:focus-within{border-color:var(--forest);box-shadow:0 0 0 3px var(--tint)}
@media(prefers-reduced-motion:no-preference){
 .msg,.draft-links,.guide-picks button{animation:reply-in .36s var(--ease) backwards}
 .guide-picks button:nth-of-type(2){animation-delay:55ms}
 .guide-picks button:nth-of-type(3){animation-delay:110ms}
 .desk-welcome .arrow,.guide-picks img{transition:transform .3s var(--ease)}
 .guide-picks button:hover img{transform:scale(1.04)}
 @keyframes reply-in{from{opacity:0;transform:translateY(9px)}}
}
</style>
