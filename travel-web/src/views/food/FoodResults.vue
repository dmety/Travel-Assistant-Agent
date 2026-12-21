<script setup>
defineProps({ result: Object, restaurants: { type: Array, default: () => [] }, hints: { type: Array, default: () => [] } });
function stars(r) {
  const n = Math.max(0, Math.min(5, Math.round(Number(r) || 0)));
  return '★'.repeat(n) + '☆'.repeat(5 - n);
}
</script>
<template>
  <div id="advice">
    <div v-if="result?.advice"><div class="who"><svg class="ico"><use href="#i-bowl"/></svg>旅行助手 · 美食建议</div>{{ result.advice }}</div>
    <div v-if="hints.length" class="dish-hints"><div class="dish-h-t">当地特色</div><div class="dish-h-list">
      <span v-for="(hint, i) in hints" :key="i" class="dish-h-chip">{{ hint }}</span>
    </div></div>
  </div>
  <div class="food-grid" id="restList">
    <div v-for="(fact, i) in restaurants" :key="i" class="rest">
      <div class="rh"><span class="nm">{{ fact.value.name || '未命名' }}</span><span class="sp"></span>
        <span v-if="fact.value.locality === 'LOCAL'" class="tag">本地口味</span></div>
      <div class="rb">
        <div class="row"><span class="star">{{ fact.value.rating == null ? '评分未提供' : stars(fact.value.rating) + ' ' + Number(fact.value.rating).toFixed(1) }}</span>
          · {{ fact.value.pricePerPersonCny == null ? '人均未提供' : '人均 ¥' + fact.value.pricePerPersonCny }}
          · {{ fact.value.distanceMeters == null ? '距离未提供' : '距参考点约 ' + Math.round(fact.value.distanceMeters) + ' 米' }}</div>
        <div v-if="fact.value.openHours" class="row">营业 {{ fact.value.openHours }}</div>
        <div v-if="fact.value.source || fact.value.queriedAt" class="row">{{ fact.value.source }} · {{ fact.value.queriedAt }}</div>
        <div class="tag-row"><span v-for="tag in fact.value.tags || []" :key="tag" class="tag">{{ tag }}</span>
          <span :class="fact.evidence?.verificationStatus === 'verified' ? 'st st-verified' : 'st st-pending'">{{ fact.evidence?.verificationStatus === 'verified' ? '已核验' : '待核' }}</span>
        </div>
      </div>
    </div>
  </div>
</template>
