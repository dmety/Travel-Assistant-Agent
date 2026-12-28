import {test} from 'node:test'
import assert from 'node:assert/strict'
import {moveStop,scheduleOrder} from '../src/features/planner/scheduleOrder.js'

test('同日调序保留景点资料，撤回恢复原攻略', () => {
  const day={items:[{name:'甲'},{name:'乙'}]}
  const draft={dailySchedules:[day,{items:[]}]}
  const source=[{activities:[{title:'甲',time:'上午'},{title:'用餐'},{title:'乙',note:'入口'}]}, {activities:[]}]
  moveStop(draft,day,0,1)
  const saved=scheduleOrder(draft,source)
  assert.deepEqual(saved[0].activities.map(a=>a.title),['乙','甲'])
  assert.equal(saved[0].activities[0].note,'入口')
  assert.equal(saved[0].activities[1].time,'待定')
  assert.equal(saved[1],source[1])
  assert.throws(()=>scheduleOrder(draft,[{activities:[]},source[1]]),/不一致/)
  assert.throws(()=>scheduleOrder(draft,[]),/不一致/)
  moveStop(draft,day,1,0)
  assert.equal(scheduleOrder(draft,source),source)
  assert.equal(source[0].activities[0].time,'上午')
})
