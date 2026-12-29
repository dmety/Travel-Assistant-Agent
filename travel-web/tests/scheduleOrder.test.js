import {test} from 'node:test'
import assert from 'node:assert/strict'
import {moveStop,scheduleOrder,canUndoStop,undoStop} from '../src/features/planner/scheduleOrder.js'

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

test('连续调序按天撤销，所有日期复原后恢复原始导出', () => {
  const first={items:[{name:'甲'},{name:'乙'},{name:'丙'}]}
  const second={items:[{name:'丁'},{name:'戊'}]}
  const draft={dailySchedules:[first,second]}
  const original=first.items.slice()
  moveStop(draft,first,0,2)
  moveStop(draft,first,1,0)
  moveStop(draft,second,1,0)
  undoStop(draft,first)
  assert.deepEqual(first.items.map(x=>x.name),['乙','丙','甲'])
  assert.ok(canUndoStop(first))
  undoStop(draft,first)
  assert.deepEqual(first.items,original)
  assert.equal(canUndoStop(first),false)
  assert.equal(draft.reordered,true)
  assert.equal(second.items[0].name,'戊')
  undoStop(draft,second)
  assert.equal(draft.reordered,false)
  const source=[{activities:[]},{activities:[]}]
  assert.equal(scheduleOrder(draft,source),source)
})

test('手动移回原位会清除当天旧的撤销记录', () => {
  const day={items:[{name:'甲'},{name:'乙'}]}
  const draft={dailySchedules:[day]}
  moveStop(draft,day,0,1)
  moveStop(draft,day,1,0)
  undoStop(draft,day)
  assert.equal(canUndoStop(day),false)
  assert.equal(day.items[0].name,'甲')
})
