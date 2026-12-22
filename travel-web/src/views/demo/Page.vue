<script setup>
import { ref, computed } from 'vue';
const examples={
  '北京':[['故宫博物院','历史建筑与馆藏'],['景山公园','城市景观'],['颐和园','园林与湖景']],
  '上海':[['上海博物馆东馆','馆藏与展览'],['外滩','滨江建筑'],['豫园','传统园林']],
  '深圳':[['深圳博物馆','城市历史'],['莲花山公园','城市公园'],['深圳湾公园','滨海步道']]
};
const city=ref('北京'), day=ref(0);
const places=computed(()=>examples[city.value]);
function select(c) {city.value=c;day.value=0;}
</script>
<template>
<main>
  <header><RouterLink to="/login">返回登录</RouterLink><h1>旅行助手 · 功能体验</h1>
    <p>以下为本地演示安排，无需账号或外部模型，不写入个人行程。开放时间、门票与交通均需出行前核实。</p></header>
  <nav aria-label="演示城市"><button v-for="c in Object.keys(examples)" :key="c" :aria-pressed="city===c" @click="select(c)">{{ c }}</button></nav>
  <h2>{{ city }}两日示例</h2>
  <nav aria-label="日期"><button v-for="(label,i) in ['全部','第一天','第二天']" :key="i" :aria-pressed="day===i" @click="day=i">{{ label }}</button></nav>
  <section v-for="(p,i) in places" :key="p[0]" v-show="!day || (i<2 ? 1 : 2)===day">
    <small>第 {{ i<2 ? 1 : 2 }} 天 · 演示数据</small><h3>{{ p[0] }}</h3><p>推荐理由 · {{ p[1] }}</p><p>票价、开放时间和预约要求待核验。</p>
  </section>
  <footer><p>体验正式规划、协作和记账需要登录。</p><RouterLink to="/?next=/planner">登录进入工作台</RouterLink></footer>
</main>
</template>
<style scoped>
main{max-width:760px;margin:40px auto;padding:24px;color:var(--ink,#20241e);font-family:system-ui,sans-serif}
header,section,footer{padding:18px;border:1px solid var(--line,#ded7c9);border-radius:14px;margin:12px 0;background:var(--surface-warm,#fcfaf5)}
nav{display:flex;gap:8px;flex-wrap:wrap}button{padding:9px 16px;border:1px solid #9c9282;border-radius:20px;background:#fcfaf5;cursor:pointer}
button[aria-pressed=true]{background:#1e4a3e;color:white}a{color:#2e6b52}
</style>
