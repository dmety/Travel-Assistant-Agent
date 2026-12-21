<script setup>
import { ref, computed } from 'vue';
import { consoleApi as api, json } from './api.js';
const active = ref('food'), busy = ref(false), output = ref(''), error = ref('');
const tools = [['food','美食推荐'],['ticket','票务'],['geo','地点与天气'],['vote','多智能体投票']];
const food = ref({city:'',meal:'',budget:'',radius:'',diet:'',lat:'',lon:'',crs:'',reviews:false,reasons:true,inspire:true,chains:false});
const ticket = ref(''), geo = ref({keywords:'',city:'',weatherCity:''}), vote = ref({intent:'PLAN_DRAFT',context:'{}',hints:'{}',judges:''});
const anchorReady = computed(() => food.value.lat !== '' && food.value.lon !== '' && !!food.value.crs);
async function run(path,method,body) {
  if (busy.value) return;
  busy.value=true; error.value=''; output.value='';
  try { const d=await api(path,method,body); output.value=typeof d === 'string' ? d : json(d); }
  catch(e) { error.value=e.message; } finally { busy.value=false; }
}
function select(k) { active.value=k; output.value=''; error.value=''; }
function example(k) {
  const examples={west:['杭州','30.2433','120.144','1000',''],wudang:['十堰','32.505002','111.094974','1000','100'],huangmei:['黄冈','30.070300','115.944063','500','15']};
  const [city,lat,lon,radius,budget]=examples[k]; Object.assign(food.value,{city,lat,lon,radius,budget,crs:'GCJ-02',diet:'无',meal:'BREAKFAST'});
}
function foodRun() {
  const f=food.value, context={city:f.city.trim(),dietaryFlags:f.diet.split(/[,，、\/]/).map(s=>s.trim()).filter(s=>s && !['无','没有','无过敏','无忌口','不限','随便','none','no'].includes(s.toLowerCase())).map(s=>s.toUpperCase()),
    showReviews:f.reviews,showReasons:f.reasons,includeInspiration:f.inspire,includeChains:f.chains};
  if (f.meal) context.mealSlot=f.meal;
  if (f.budget !== '') context.budgetCny=Number(f.budget);
  if (f.radius !== '') context.radiusMeters=Number(f.radius);
  if (anchorReady.value) context.anchor={lat:Number(f.lat),lon:Number(f.lon),coordinateSystem:f.crs};
  run('/api/agent/invoke','POST',{intent:'FOOD_RECOMMEND',context,hints:{}});
}
function voteRun() {
  try { const v=vote.value; run('/api/agent/vote','POST',{intent:v.intent,context:JSON.parse(v.context || '{}'),hints:JSON.parse(v.hints || '{}'),judges:v.judges.split(',').map(s=>s.trim()).filter(Boolean)}); }
  catch(e) { error.value='JSON 格式错误：' + e.message; }
}
</script>
<template>
<section class="card"><h1>接口联调</h1><nav class="tabs"><button v-for="[k,l] in tools" :key="k" :class="['tab',{active:active === k}]" @click="select(k)">{{ l }}</button></nav>
  <form v-if="active === 'food'" @submit.prevent="foodRun"><h2>美食推荐</h2>
    <label>城市<input v-model="food.city" required></label><label>餐次<select v-model="food.meal"><option value="">不限</option><option v-for="s in ['BREAKFAST','LUNCH','DINNER','SNACK']" :key="s">{{ s }}</option></select></label>
    <label>预算<input v-model="food.budget" type="number" min="0"></label><label>半径（米）<input v-model="food.radius" type="number" min="1"></label>
    <label>忌口<input v-model="food.diet"></label><label>纬度<input v-model="food.lat" type="number" step="any"></label>
    <label>经度<input v-model="food.lon" type="number" step="any"></label><label>坐标系<select v-model="food.crs"><option value="">请选择</option><option v-for="s in ['GCJ-02','WGS-84','BD-09']" :key="s">{{ s }}</option></select></label>
    <p v-if="!anchorReady" class="hint">填写完整坐标和坐标系以指定参考点。</p>
    <label v-for="[k,l] in [['reviews','展示评价'],['reasons','展示理由'],['inspire','包含特色菜'],['chains','包含连锁']]" :key="k"><input v-model="food[k]" type="checkbox">{{ l }}</label>
    <div><button v-for="[k,l] in [['west','西湖'],['wudang','武当山'],['huangmei','黄梅']]" :key="k" type="button" class="secondary" @click="example(k)">填入{{ l }}示例</button></div>
    <button :disabled="busy">获取美食推荐</button></form>
  <div v-if="active === 'ticket'"><form @submit.prevent="run('/api/tickets?name=' + encodeURIComponent(ticket.trim()))">
    <label>景点名称<input v-model="ticket" required></label><button :disabled="busy">查询购票信息</button></form>
    <button class="secondary" :disabled="busy" @click="run('/api/tickets/channels')">已收录官方入口</button></div>
  <div v-if="active === 'geo'"><form @submit.prevent="run('/api/location/places?keywords=' + encodeURIComponent(geo.keywords) + (geo.city ? '&city=' + encodeURIComponent(geo.city) : ''))">
    <label>关键词<input v-model="geo.keywords" required></label><label>城市（可选）<input v-model="geo.city"></label><button :disabled="busy">查地点</button></form>
    <form @submit.prevent="run('/api/location/weather?city=' + encodeURIComponent(geo.weatherCity))"><label>城市或 adcode<input v-model="geo.weatherCity" required></label><button :disabled="busy">查天气</button></form>
    <button class="secondary" :disabled="busy" @click="run('/api/location/status')">查询能力状态</button></div>
  <form v-if="active === 'vote'" @submit.prevent="voteRun"><label>Intent<input v-model="vote.intent" required></label>
    <label>Context JSON<textarea v-model="vote.context" rows="5"></textarea></label><label>Hints JSON<textarea v-model="vote.hints" rows="3"></textarea></label>
    <label>评委（逗号分隔）<input v-model="vote.judges"></label><button :disabled="busy">发起两轮投票</button></form>
  <p v-if="error" class="status err" role="alert">{{ error }}</p><p v-if="busy" role="status">请求中…</p>
  <pre v-if="output">{{ output }}</pre>
</section>
</template>

