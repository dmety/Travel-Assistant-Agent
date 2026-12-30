import {test} from 'node:test'
import assert from 'node:assert/strict'
import {requestedStops, dailyLegs, numberedDays, planPosition, rememberDay} from '../src/features/planner/routeDays.js'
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

test('三站拆为两段，跨天和未定位点不连线', () => {
  const stops = numberedDays({dailySchedules:[
    {dayIndex:1,items:[{},{},{}]}, {dayIndex:2,items:[{},{}]}
  ]}).flatMap(day => day.items)
  const pairs = () => dailyLegs(stops).map(([a,b])=>[a.number,b.number])
  assert.deepEqual(pairs(), [[1,2],[2,3],[4,5]])
  stops[1] = null
  assert.deepEqual(pairs(), [[4,5]])
})

test('指定日期多站预览不覆盖已排行程', () => {
  const scheduled = [{name:'甲馆'}]
  const text = '我第一天想去甲馆、乙园、丙门'
  const preview = requestedStops(text,1,scheduled)
  assert.deepEqual(preview.map(p=>p.name), ['甲馆','乙园','丙门'])
  assert.equal(dailyLegs(preview).length,2)
  assert.deepEqual(requestedStops(text,2,scheduled),[])
  assert.deepEqual(scheduled,[{name:'甲馆'}])
})
