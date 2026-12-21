<script setup>
defineProps({ analysis: { type: Object, default: () => ({}) }, warnings: { type: Number, default: 0 } });
function money(value, currency) {
  if (value == null) return '—';
  return (currency && currency !== 'CNY' ? currency + ' ' : '¥') +
    Number(value).toLocaleString('zh-CN', { maximumFractionDigits: 2 });
}
</script>
<template>
  <div class="k">总预算<b>{{ money(analysis.limit, analysis.currency) }}</b></div>
  <div class="k">已花费<b>{{ money(analysis.actualTotal, analysis.currency) }}</b></div>
  <div class="k">待确认<b :style="warnings ? { color: 'var(--warn)' } : undefined">{{ warnings }} 项</b></div>
</template>
