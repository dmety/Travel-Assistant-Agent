import {test} from 'node:test'
import assert from 'node:assert/strict'
import {numberedDays, planPosition, rememberDay} from '../src/features/planner/routeDays.js'
import {moveStop, undoStop} from '../src/features/planner/scheduleOrder.js'

function itinerary() {
  return {dailySchedules:[
    {dayIndex:1,items:[{name:'黄鹤楼'},{name:'武汉长江大桥'}]},
    {dayIndex:2,items:[]},
    {dayIndex:3,items:[{name:'东湖磨山'},{name:'黄鹤楼'}]}
  ]}
}

test('全程地图连续编号，当天地图从第一站开始，不改原始行程', () => {
  const draft=itinerary()
  const all=numberedDays(draft).flatMap(d=>d.items)
  assert.deepEqual(all.map(p=>[p.day,p.number,p.stopIndex]),[[1,1,0],[1,2,1],[3,3,0],[3,4,1]])
  assert.deepEqual(numberedDays(draft,3)[0].items.map(p=>p.number),[1,2])
  assert.deepEqual(numberedDays(draft,2),[{dayIndex:2,items:[]}])
  assert.deepEqual(draft,itinerary())
})

test('地图站序跟随计划调序和撤销', () => {
  const draft=itinerary()
  const day=draft.dailySchedules[2]
  moveStop(draft,day,0,1)
  assert.equal(numberedDays(draft,3)[0].items[0].name,'黄鹤楼')
  undoStop(draft,day)
  assert.equal(numberedDays(draft,3)[0].items[0].name,'东湖磨山')
})

test('返回计划按草案记住选中日期，全程和新计划分别处理', () => {
  const draft=itinerary()
  assert.equal(planPosition(draft),1)
  rememberDay(draft,3)
  assert.equal(planPosition(draft),3)
  assert.equal(planPosition(itinerary()),1)
  draft.dailySchedules.splice(1,1)
  assert.equal(planPosition(draft),2)
  rememberDay(draft,0)
  assert.equal(planPosition(draft),0)
  assert.equal(planPosition(null),0)
})
