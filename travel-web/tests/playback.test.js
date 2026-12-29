import { test } from 'node:test'
import assert from 'node:assert/strict'
import { initialQuality, sourceFor, dropMonitor } from '../src/views/home/playback.js'

const film = {video:'original', variants:{720:'small',1080:'medium'}}
test('物理画幅和设备能力共同决定首选画质', () => {
  const desktop = {width:1920,height:1080,cores:8,memory:8}
  assert.equal(initialQuality(desktop),1080)
  assert.equal(initialQuality({...desktop,ratio:2}),2160)
  assert.equal(initialQuality({...desktop,ratio:2,cores:6}),1080)
  for (const limit of [{cores:4},{memory:4},{saveData:true}])
    assert.equal(initialQuality({...desktop,ratio:2,...limit}),720)
  assert.equal(initialQuality({width:1080,height:1920}),1080)
})

test('优先选择可用的小尺寸播放版，兼容旧库、缺档和失效影片', () => {
  assert.equal(sourceFor(film,1080).src,'medium')
  assert.equal(sourceFor(film,720).src,'small')
  assert.equal(sourceFor(film,2160).src,'original')
  assert.equal(sourceFor({video:'flat'},720).src,'flat')
  assert.equal(sourceFor({video:'native',variants:{720:'small'}},1080).src,'native')
  assert.equal(sourceFor(film,1080,new Set(['medium'])).src,'small')
  assert.equal(sourceFor(film,2160,new Set(['medium','original','small'])),undefined)
})

test('短时掉帧不误降，持续或严重掉帧才降档，重置计数后重新采样', () => {
  const monitor = dropMonitor()
  const sample = (totalVideoFrames,droppedVideoFrames) => monitor({totalVideoFrames,droppedVideoFrames})
  assert.equal(monitor(undefined),false)
  assert.equal(sample(25,7),false)
  assert.equal(sample(50,10),false)
  assert.equal(sample(75,10),false)
  assert.equal(sample(100,14),false)
  assert.equal(sample(125,17),true)
  assert.equal(sample(1,0),false)
  assert.equal(sample(15,10),false)
  assert.equal(sample(26,10),true)
})
