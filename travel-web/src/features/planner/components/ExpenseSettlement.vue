<script setup>
import { computed } from 'vue';
const props=defineProps({expenses:Array});
const result=computed(()=>{
  const currencies=new Map(); let skipped=0;
  for (const e of props.expenses || []) {
    if (!e.actual) continue;
    if (!e.paidBy || !e.sharedWith?.length || e.amount == null || !Number.isFinite(Number(e.amount))) {skipped++;continue;}
    const currency=e.currency || 'CNY', balances=currencies.get(currency) || new Map();
    currencies.set(currency,balances);
    const cents=Math.round(Number(e.amount)*100), people=[...new Set(e.sharedWith)];
    if (!people.length || cents<0) {skipped++;continue;}
    const add=(name,n)=>balances.set(name,(balances.get(name) || 0)+n);
    add(e.paidBy,cents);
    people.forEach((name,i)=>add(name,-(Math.floor(cents/people.length)+(i<cents%people.length?1:0))));
  }
  const groups=[];
  for (const [currency,balances] of currencies) {
    const debt=[...balances].filter(([,v])=>v<0).map(([name,v])=>({name,v:-v}));
    const credit=[...balances].filter(([,v])=>v>0).map(([name,v])=>({name,v}));
    const transfers=[]; let i=0,j=0;
    while (i<debt.length && j<credit.length) {
      const amount=Math.min(debt[i].v,credit[j].v);
      transfers.push({from:debt[i].name,to:credit[j].name,amount:(amount/100).toFixed(2)});
      debt[i].v-=amount;credit[j].v-=amount;
      if (!debt[i].v) i++; if (!credit[j].v) j++;
    }
    groups.push({currency,transfers});
  }
  return {groups,skipped};
});
</script>
<template>
<div class="cl-card"><h3>费用分摊与结算建议</h3>
  <p v-if="result.skipped">{{ result.skipped }} 笔实际支出缺少分摊信息，未计入结算。</p>
  <p v-if="!result.groups.length">暂无可结算的费用。</p>
  <div v-for="g in result.groups" :key="g.currency"><b>{{ g.currency }}</b>
    <p v-for="(t,i) in g.transfers" :key="i">{{ t.from }} 向 {{ t.to }} 支付 {{ t.amount }}</p>
    <p v-if="!g.transfers.length">已平衡。</p></div>
  <small>按币种分别计算，尾差按分摊成员顺序分配。转账需在线下完成。</small>
</div>
</template>
