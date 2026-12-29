import { test } from 'node:test'
import assert from 'node:assert/strict'
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, renameSync, rmSync, writeFileSync } from 'node:fs'
import { execFileSync, spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'

// 只允许访问测试用的本地 Git 库。测试不接触团队视频或真实用户配置。
test('两台开发机同步、投稿、同名保护和本地修改保护', t => {
  const root = mkdtempSync(join(tmpdir(), 'home-films-'))
  t.after(() => rmSync(root, {recursive:true, force:true}))
  const remote = join(root, 'mock.git')
  const env = {...process.env, GIT_CONFIG_GLOBAL:join(root,'gitconfig'), GIT_CONFIG_NOSYSTEM:'1',
    GIT_ALLOW_PROTOCOL:'file', TRAVEL_DATA_DIR:'data', TRAVEL_FILMS_SYNC:'', CI:''}
  const run = (cmd, ...args) => execFileSync(cmd, args, {env,cwd:root,stdio:'pipe'})
  const git = (...args) => run('git', ...args)
  git('init','--bare','-b','main',remote)
  git('config','--global','user.name','Test')
  git('config','--global','user.email','test@example.invalid')
  git('config','--global','url.' + remote.replaceAll('\\','/') + '.insteadOf',
    'https://github.com/LiChengziaaa/Travel-Assistant-Playback.git')
  git('init','-b','main','seed')
  writeFileSync(join(root,'seed','README.md'),'keep')
  git('-C','seed','add','README.md')
  git('-C','seed','commit','-m','seed')
  git('-C','seed','push',remote,'main')
  function machine(id) {
    const path = join(root,id,'tools','home-films.mjs')
    mkdirSync(join(root,id,'tools'), {recursive:true})
    for (const name of ['home-films.mjs','film-tools.mjs'])
      copyFileSync(new URL('../../tools/' + name,import.meta.url), join(root,id,'tools',name))
    return (...args) => run(process.execPath,path,...args)
  }
  const a = machine('a'), b = machine('b')
  const legacy = join(root,'a','data','home-films')
  mkdirSync(legacy,{recursive:true})
  writeFileSync(join(legacy,'private.mp4'),'private')
  git('init','-b','main','a')
  git('-C','a','remote','add','origin','git@github.com:example/project.git')
  assert.throws(() => a('upload','private.mp4'), /--public/)
  const absent = remote + '.unavailable'
  renameSync(remote,absent)
  assert.throws(() => a('sync'), /公开播放库同步未完成/)
  renameSync(absent,remote)
  assert.match(a('sync').toString(), /已下载/)
  assert.equal(readFileSync(join(legacy,'private.mp4'),'utf8'),'private')
  b('sync')
  const library = join(root,'b/data/home-playback')
  assert.equal(readFileSync(join(library,'README.md'),'utf8'),'keep')
  if (['ffmpeg','ffprobe'].every(c => spawnSync(c,['-version']).status === 0)) {
    const clip = '01-山海.mp4'
    run('ffmpeg','-f','lavfi','-i','color=s=320x180:d=0.2','-c:v','libx264',clip)
    a('upload','--public','--source','m-123',clip)
    assert.throws(() => a('upload','--public',clip), /--replace/)
    b('sync')
    for (const file of [clip,'01-山海.jpg','01-山海.thumb.jpg'])
      assert.ok(readFileSync(join(library,file)).length > 0)
    assert.equal(JSON.parse(readFileSync(join(library,'credits.json')))[clip],'m-123')
    b('upload','--public','--replace',clip)
    assert.deepEqual(JSON.parse(readFileSync(join(library,'credits.json'))),{})

    // 在隔离库内替换同名原片，验证多档生成、接收和过期版本清理。
    const large = '03-风景.mp4'
    run('ffmpeg','-f','lavfi','-i','color=s=3840x2160:d=0.2','-c:v','libx264',large)
    // 模拟首次同步到仅含原版的旧库，缓存必须独立于 Git 工作区。
    const original = join(library,large)
    copyFileSync(join(root,large),original)
    b('renditions')
    const cache = join(root,'b/data/home-renditions')
    assert.equal(readdirSync(cache).filter(n=>n.endsWith('.mp4')).length,2)
    assert.ok(!readdirSync(library).includes('03-风景.720.mp4'))
    rmSync(original)
    a('upload','--public',large)
    b('sync')
    for (const size of [720,1080]) {
      const file = join(library,'03-风景.'+size+'.mp4')
      assert.equal(run('ffprobe','-v','error','-show_entries','stream=height',
        '-of','csv=p=0',file).toString().trim(),String(size))
    }
    copyFileSync(join(root,clip),join(root,large))
    a('upload','--public','--replace',large)
    b('sync')
    assert.deepEqual(readdirSync(library).filter(n=>n.startsWith('03-') && n.endsWith('.mp4')),[large])

    const inbox = join(root,'a','视频公开上传')
    mkdirSync(inbox)
    const oldInbox = join(root,'a','视频自动上传')
    mkdirSync(oldInbox)
    copyFileSync(join(root,clip),join(oldInbox,'private.mp4'))
    const movie = '02-杭州 西湖.MOV'
    const input = join(inbox,movie)
    const url = pathToFileURL(join(root,'a','tools','home-films.mjs')).href
    // 在另一个 Node 进程中驱动真实扫描器，确保它只能访问上面的隔离仓库。
    const scan = (code) => run(process.execPath,'--input-type=module','-e',
      `import {filmDropScanner} from '${url}'; const poll=filmDropScanner(); ${code}`)
    run('ffmpeg','-f','lavfi','-i','color=s=320x180:d=0.2','-f','lavfi','-i','anullsrc',
      '-shortest','-c:a','aac','-c:v','libx264',input)
    writeFileSync(join(inbox,'凭据.txt'),'本机文件')
    copyFileSync(join(root,clip),join(inbox,'.隐藏.mp4'))
    const head = () => git('--git-dir',remote,'rev-parse','HEAD').toString()
    const first = head()
    scan(`import {utimesSync} from 'node:fs'; await poll(0);
      utimesSync(${JSON.stringify(input)},100,100); await poll(6500); await poll(9000)`)
    assert.equal(head(),first)
    // 离线时保留原片，恢复后重试。后续扫描不重复推送归档。
    const offline = remote + '.offline'
    renameSync(remote,offline)
    scan(`import {renameSync} from 'node:fs'; await poll(0); await poll(7000);
      renameSync(${JSON.stringify(offline)},${JSON.stringify(remote)});
      await poll(Date.now()+125000); await poll(Date.now()+140000)`)
    assert.notEqual(head(),first)
    assert.deepEqual(readdirSync(join(inbox,'已上传')),[movie])
    b('sync')
    const uploaded = join(library,'02-杭州 西湖.mp4')
    assert.equal(run('ffprobe','-v','error','-show_entries','stream=codec_name',
      '-of','csv=p=0',uploaded).toString().trim(),'h264')
    const changed = git('--git-dir',remote,'diff','--name-only','-z','HEAD~1','HEAD').toString()
    assert.deepEqual(changed.split('\0').filter(Boolean).sort(),
      ['02-杭州 西湖.jpg','02-杭州 西湖.mp4','02-杭州 西湖.thumb.jpg'])
    assert.deepEqual(readdirSync(oldInbox),['private.mp4'])
    assert.ok(!readdirSync(library).includes('private.mp4'))
    const second = head()
    copyFileSync(join(inbox,'已上传',movie),input)
    scan('await poll(0); await poll(7000)')
    assert.equal(head(),second)
    assert.deepEqual(readdirSync(join(inbox,'需处理','已有同名视频，请改名')),[movie])
  }
  writeFileSync(join(library,'README.md'),'pending')
  assert.throws(() => b('sync'), /未提交修改/)
  assert.equal(readFileSync(join(library,'README.md'),'utf8'),'pending')
})

test('缺少系统工具时拒绝损坏的下载，随后允许重试', t => {
  const root = mkdtempSync(join(tmpdir(), 'film-tools-'))
  t.after(() => rmSync(root, {recursive:true, force:true}))
  const env = {...process.env, TRAVEL_WEB_TOOLCHAIN:root}
  for (const key in env) if (key.toLowerCase() === 'path') delete env[key]
  env.PATH = root
  const url = new URL('../../tools/film-tools.mjs', import.meta.url).href
  execFileSync(process.execPath, ['--input-type=module','-e', `
    import { filmTools } from '${url}'
    import { gzipSync } from 'node:zlib'
    import assert from 'node:assert/strict'
    let downloads = 0
    globalThis.fetch = async () => {
      downloads++
      return new Response(gzipSync('not a binary'))
    }
    const first = filmTools()
    assert.equal(first, filmTools())
    await assert.rejects(first, /文件校验失败/)
    await assert.rejects(filmTools(), /文件校验失败/)
    assert.equal(downloads, 4)
  `], {env, cwd:root, stdio:'pipe'})
  const cached = readdirSync(root,{recursive:true, withFileTypes:true})
  assert.ok(cached.every(item => item.isDirectory() && !item.name.startsWith('.download-')))
})
