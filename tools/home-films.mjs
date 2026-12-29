// 公开播放库。浏览器和已部署的 JAR 都不接触 Git 凭据。
import { filmTools } from './film-tools.mjs'
import { execFile } from 'node:child_process'
import { promisify } from 'node:util'
import { constants, existsSync, realpathSync } from 'node:fs'
import { copyFile, lstat, mkdir, mkdtemp, readdir, rename, rm, stat, writeFile } from 'node:fs/promises'
import { basename, dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { parseArgs } from 'node:util'

const exec = promisify(execFile)
const root = dirname(dirname(fileURLToPath(import.meta.url)))
const data = resolve(root, process.env.TRAVEL_DATA_DIR || 'data')
const library = join(data, 'home-playback')
const repo = 'LiChengziaaa/Travel-Assistant-Playback.git'
const https = 'https://github.com/' + repo
const ssh = 'git@github.com:' + repo
const env = { ...process.env, GIT_TERMINAL_PROMPT:'0', GCM_INTERACTIVE:'never', GIT_HTTP_LOW_SPEED_LIMIT:'1024', GIT_HTTP_LOW_SPEED_TIME:'20' }
// Git hooks and IDEs can pass the parent repository's index to child processes.
for (const key of ['GIT_DIR', 'GIT_WORK_TREE', 'GIT_INDEX_FILE', 'GIT_COMMON_DIR']) delete env[key]
env.GIT_SSH_COMMAND ??= 'ssh -o BatchMode=yes'
async function git(cwd, ...args) {
  // 慢速网络下首次下载可能超过五分钟，停滞的连接仍由 Git 低速检测中止。
  const transfer = ['clone','fetch','push'].includes(args[0])
  const result = await exec('git', ['-c', 'credential.interactive=false', ...args],
    { cwd, env, windowsHide:true, timeout:transfer ? 1800000 : 300000 })
  return result.stdout.trim()
}

async function sync() {
  await mkdir(data, { recursive:true })
  const dir = await lstat(library).catch(e => { if (e.code !== 'ENOENT') throw e })
  if (dir && !dir.isDirectory()) throw Error('请检查 home-playback 目录')
  if (!dir || !(await readdir(library)).length) {
    console.log('[首页视频] 首次下载公开影片，请保持联网。下载完成后首页会自动加载轮盘。')
    const temp = await mkdtemp(join(data, '.films-download-'))
    try {
      await git(temp, 'clone', '--depth=1', '--branch', 'main', https, 'library')
      // 只在下载完成后向后端展示完整片单。
      await rename(join(temp, 'library'), library)
      const count = (await readdir(library)).filter(name => name.endsWith('.mp4')).length
      console.log('[首页视频] 已下载 ' + count + ' 段影片到 ' + library)
    } finally {
      await rm(temp, { recursive:true, force:true })
    }
  } else {
    if (!(await lstat(join(library, '.git')).catch(() => null))?.isDirectory())
      throw Error('保留原有的非 Git 视频目录，不自动覆盖')
    const origin = await git(library, 'config', '--get', 'remote.origin.url')
    if (![https, ssh].includes(origin.endsWith('.git') ? origin : origin + '.git') || await git(library, 'branch', '--show-current') !== 'main')
      throw Error('非团队视频库 main 分支，已跳过同步')
    if (await git(library, 'status', '--porcelain', '-uno'))
      throw Error('视频库有未提交修改，已暂停同步')
    await git(library, 'fetch', '--quiet', 'origin', 'main')
    // 不能把本地未推送的提交连同别人的视频一起上传。
    await git(library, 'merge-base', '--is-ancestor', 'HEAD', 'origin/main')
    await git(library, 'merge', '--ff-only', 'origin/main')
  }
  const logo = join(library, 'credit.png')
  const dest = join(root, 'travel-web/src/assets/discover/mediastorm/credit.png')
  if (!existsSync(dest) && (await lstat(logo).catch(() => null))?.isFile()) {
    await mkdir(dirname(dest), { recursive:true })
    await copyFile(logo, dest, constants.COPYFILE_EXCL).catch(e => { if (e.code !== 'EEXIST') throw e })
  }
}

// 开发服务器在后台检查，普通构建等待首次拉取。离线也能正常构建。
function syncError(e) {
  if (e.code === 'ENOENT' && e.path === 'git') return '未找到 Git，请检查开发终端的 PATH'
  if (!e.code) return e.message
  // 不打印 Git 原始错误，避免回显凭据或本地账号。
  return '公开播放库同步未完成，请检查 GitHub 网络连接和本地分支状态'
}
let syncing, encoding
function syncOnce() {
  return syncing ??= sync().finally(() => { syncing = undefined })
}
export function refreshFilms() {
  if (process.env.CI || process.env.TRAVEL_FILMS_SYNC === 'off') return
  return syncOnce().catch(e => {
    console.warn('[首页视频] ' + syncError(e)
      + '。继续使用本地影片或内置背景。')
  }).then(() => {
    return encoding ??= backfill().catch(() => {
      console.warn('[首页视频] 本地小尺寸播放版未完全生成，保留可用画质，下次同步时重试')
    }).finally(() => { encoding = undefined })
  })
}

class InvalidFilm extends Error {}

// 旧库缺少小尺寸播放版时，单独缓存，避免修改开发者的 Git 工作区。
const cache = join(data, 'home-renditions')
const levels = [720,1080]
const rendition = (name, height) => name.slice(0,-4) + '.' + height + '.mp4'

async function encode(input, dir, heights) {
  const {ffmpeg,ffprobe} = await filmTools()
  const {stdout} = await exec(ffprobe, ['-v','error','-select_streams','v:0',
    '-show_entries','stream=width,height','-of','json',input])
  const {width,height} = JSON.parse(stdout).streams[0]
  const results = []
  for (const h of heights) {
    if (Math.max(width,height) <= h*16/9 && Math.min(width,height) <= h) continue
    const output = rendition(basename(input),h)
    const rate = h===720 ? 3000 : 6000
    const scale = width>=height ? (h*16/9)+':'+h : h+':'+(h*16/9)
    await exec(ffmpeg, ['-nostdin','-v','error','-xerror','-n','-threads','2','-i',input,
      '-map','0:v:0','-an','-map_metadata','-1','-map_chapters','-1','-filter_threads','2',
      '-vf','scale='+scale+':force_original_aspect_ratio=decrease:force_divisible_by=2',
      '-fpsmax','30','-c:v','libx264','-threads','3','-preset','veryfast','-crf','20',
      '-maxrate',rate+'k','-bufsize',(rate*2)+'k','-pix_fmt','yuv420p','-g','60',
      '-movflags','+faststart',join(dir,output)])
    if ((await stat(join(dir,output))).size >= 100 * 1024 ** 2) throw new InvalidFilm('播放版超过 100 MiB，请缩短视频')
    results.push(output)
  }
  return results
}

async function versionOf(path) {
  const info = await lstat(path,{bigint:true})
  return info.isFile() ? info.size+'-'+info.mtimeMs : ''
}

// Do not repeatedly probe native small clips on every two-minute refresh.
const nativeSizes = new Map()
async function backfill() {
  if (!(await lstat(library).catch(()=>null))?.isDirectory()) return
  const files = (await readdir(library)).filter(name=>/^[\p{L}\p{N}][\p{L}\p{N} _-]{0,99}\.mp4$/u.test(name))
  const failed = []
  for (const name of files) {
    const input = join(library,name)
    const version = await versionOf(input)
    if (!version) continue
    const prefix = version+'-'
    const missing = levels.filter(h=>nativeSizes.get(name+':'+h)!==version &&
      !existsSync(join(library,rendition(name,h))) &&
      !existsSync(join(cache,prefix+rendition(name,h))))
    if (!missing.length) continue
    await mkdir(cache,{recursive:true})
    if (!(await lstat(cache)).isDirectory()) throw Error('请检查 home-renditions 目录')
    // If the tool itself is unavailable, don't retry the download for every clip.
    await filmTools()
    const temp = await mkdtemp(join(cache,'.encode-'))
    try {
      const outputs = await encode(input,temp,missing)
      if (await versionOf(input)!==version) continue
      for (const file of outputs) await rename(join(temp,file),join(cache,prefix+file))
      for (const h of missing) {
        if (!outputs.includes(rendition(name,h))) nativeSizes.set(name+':'+h,version)
      }
      if (outputs.length) console.log('[首页视频] 已补齐',name,outputs.length,'个播放版')
    } catch {
      failed.push(name)
    } finally {
      await rm(temp,{recursive:true,force:true})
    }
  }
  if (failed.length) throw Error('未能生成小尺寸播放版：'+failed.join('、'))
}

async function prepare(folder, file, name) {
  if (!/^[\p{L}\p{N}][\p{L}\p{N} _-]{0,99}\.mp4$/u.test(name))
    throw new InvalidFilm('请缩短或修改文件名')
  const input = resolve(file)
  const stem = name.slice(0, -4)
  const files = [name, stem + '.jpg', stem + '.thumb.jpg']
  if (files.some(path => existsSync(join(folder, path)))) throw Error('本批文件重名')
  const tools = await filmTools()
  const {stdout} = await exec(tools.ffprobe, ['-v','error','-select_streams','v:0','-show_entries',
    'stream=codec_name','-of','csv=p=0',input])
  if (!['h264','hevc'].includes(stdout.trim())) throw new InvalidFilm('请使用 H.264 或 H.265 编码')
  const codec = stdout.trim() === 'h264' ? ['-c:v','copy']
    : ['-c:v','libx264','-pix_fmt','yuv420p','-crf','19']
  const ffmpeg = (...args) => exec(tools.ffmpeg, ['-loglevel','error','-nostdin','-n',...args], {cwd:folder})
  await ffmpeg('-xerror','-i',input,'-map','0:v:0','-an',...codec,'-map_metadata','-1',
    '-map_chapters','-1','-movflags','+faststart',name)
  if ((await stat(join(folder,name))).size >= 100 * 1024 ** 2) throw new InvalidFilm('请压缩到 100 MiB 以下')
  for (const [index, width] of [[1,1920],[2,320]]) {
    await ffmpeg('-i',name,'-frames:v','1','-vf','scale=min(iw\\,' + width + '):-2','-q:v','2',files[index])
  }
  files.push(...await encode(join(folder,name),folder,levels))
  return files
}

async function upload(files, {replace, source, drop}) {
  if (!files.length) throw Error('用法：node tools/home-films.mjs upload --public 11-洱海.mp4')
  if (source !== undefined && (files.length !== 1 || !/^m-[0-9]+$/.test(source)))
    throw Error('--source 仅适用于单个视频，请填写影视飓风素材编号')
  await syncOnce()
  // 自动投稿只使用已验证的团队仓库地址，拒绝另设的推送目标。
  const origin = await git(library, 'config', '--get', 'remote.origin.url')
  const push = await git(library, 'remote', 'get-url', '--push', '--all', 'origin')
  if (push !== await git(library, 'ls-remote', '--get-url', origin))
    throw Error('视频库推送地址与同步地址不同，已停止上传')
  // 单独的临时工作区和索引，避免把本机的其他文件夹或暂存修改带入视频提交。
  const temp = await mkdtemp(join(data, '.films-upload-'))
  const stage = join(temp, 'stage')
  try {
    await git(library, 'worktree', 'add', '--detach', '--no-checkout', stage, 'origin/main')
    await git(stage, 'read-tree', 'HEAD')
    const assets = []
    const credits = await git(stage, 'ls-files', '--', 'credits.json')
      ? JSON.parse(await git(stage, 'show', 'HEAD:credits.json')) : {}
    const previous = JSON.stringify(credits)
    for (const file of files) {
      const name = drop?.name ?? basename(file)
      if (!replace && await git(stage, 'ls-files', '--', ':(icase,literal)' + name))
        throw new InvalidFilm(drop ? '已有同名视频，请改名' : '已有同名视频，确认替换时加 --replace')
      const prepared = await prepare(stage, file, name)
      if (replace) {
        for (const height of levels) {
          const old = rendition(name,height)
          if (!prepared.includes(old)) await git(stage,'rm','--cached','--ignore-unmatch','--',old)
        }
      }
      assets.push(...prepared)
      if (source) credits[name] = source
      else delete credits[name]
    }
    if (JSON.stringify(credits) !== previous) {
      await writeFile(join(stage, 'credits.json'), JSON.stringify(credits, null, 2) + '\n')
      assets.push('credits.json')
    }
    await git(stage, 'add', '--', ...assets)
    if (!(await git(stage, 'diff', '--cached', '--name-only'))) throw Error('视频没有变化')
    await git(stage, 'commit', '-m', '更新首页影片 ' + (drop?.name ?? files.map(f => basename(f)).join('、')))
    if (drop && !(await drop.unchanged())) throw Error('原片仍在变化，等待重新处理')
    await git(stage, 'push', 'origin', 'HEAD:refs/heads/main')
    console.log('已上传到公开播放库，共 ' + files.length + ' 段')
  } finally {
    if (existsSync(join(stage, '.git'))) await git(library, 'worktree', 'remove', '--force', stage)
    await rm(temp, { recursive:true, force:true })
  }
  await refreshFilms()
}

function isEntry() {
  // macOS 的 /var、/tmp 是符号链接，直接比较路径会漏掉命令行入口。
  try {
    return resolve(process.argv[1]) && realpathSync(resolve(process.argv[1])) === realpathSync(fileURLToPath(import.meta.url))
  } catch {
    return false
  }
}
if (process.argv[1] && isEntry()) {
  try {
    const {positionals:[command,...files], values} = parseArgs({
      options:{public:{type:'boolean'},replace:{type:'boolean'},source:{type:'string'}}, allowPositionals:true
    })
    if (command === 'upload') {
      if (!values.public) throw Error('播放版将公开供所有人下载，确认后加 --public')
      await upload(files, values)
    } else if (command === 'sync') {
      await sync()
      await backfill()
    } else if (command === 'renditions') await backfill()
    else throw Error('请选择 sync、renditions 或 upload')
  } catch (e) {
    console.error('[首页视频] ' + (process.argv[2] === 'sync' ? syncError(e) : e.code === 'ENOENT' ? '缺少命令或文件 ' + e.path :
      e.code ? '操作未完成，请检查 Git 权限、网络、影片格式及远端更新。' : e.message))
    process.exitCode = 1
  }
}

const inbox = join(root, '视频公开上传')
async function fingerprint(path) {
  const f = await lstat(path)
  if (f.isFile() && f.size > 0) return [f.ino, f.size, f.mtimeMs, f.ctimeMs].join('-')
}

// 只归档原片，子目录不参与扫描。重名归档保留两份。
async function archive(file, ...parts) {
  let dir = inbox
  for (const part of parts) {
    dir = join(dir, part)
    await mkdir(dir).catch(e => { if (e.code !== 'EEXIST') throw e })
    if (!(await lstat(dir)).isDirectory()) throw Error('请检查归档目录')
  }
  if (existsSync(join(dir, basename(file)))) dir = await mkdtemp(join(dir, '副本-'))
  await rename(file, join(dir, basename(file)))
}

// 定时扫描可恢复启动前的投递，也能处理 Finder 和资源管理器分多次写入的大文件。
export function filmDropScanner() {
  const pending = new Map()
  return async function scan(now = Date.now()) {
    if (!(await lstat(inbox)).isDirectory()) throw Error('请检查视频公开上传目录')
    const items = await readdir(inbox, {withFileTypes:true})
    const names = new Set(items.filter(entry => entry.isFile() && !entry.name.startsWith('.')
      && /\.(mp4|mov)$/i.test(entry.name)).map(entry => entry.name))
    for (const name of pending.keys()) if (!names.has(name)) pending.delete(name)
    for (const original of names) {
      const file = join(inbox, original)
      const id = await fingerprint(file)
      const state = pending.get(original)
      if (!id || state?.id !== id) {
        pending.set(original, {id, ready:now + 6000})
        continue
      }
      if (now < state.ready) continue
      const unchanged = async () => (await fingerprint(file)) === id
      const name = original.slice(0,-4).replace(/[^\p{L}\p{N} _-]+/gu,' ').trim() + '.mp4'
      try {
        if (!state.uploaded) {
          await upload([file], {drop:{name, unchanged}})
          state.uploaded = true
        }
        if (await unchanged()) await archive(file, '已上传')
        pending.delete(original)
      } catch (e) {
        if (e instanceof InvalidFilm && await unchanged()) {
          await archive(file, '需处理', e.message)
          console.warn('[首页视频]', original, e.message)
          pending.delete(original)
        } else {
          state.ready = Date.now() + 120000
          const reason = state.uploaded ? '上传成功，请检查本机归档目录'
            : e.code === 'ENOENT' ? '请检查 Git 和原片路径'
            : e.code ? '请检查网络、权限和视频文件' : e.message
          console.warn('[首页视频]', original, reason + '，两分钟后自动重试')
        }
      }
    }
  }
}

export function startFilmDrop(server) {
  if (process.env.CI || process.env.TRAVEL_FILMS_SYNC === 'off') return
  const scan = filmDropScanner()
  let timer, closed = false
  async function poll() {
    try { await scan() }
    catch { console.warn('[首页视频] 无法读取或整理投递文件，请检查', inbox) }
    if (!closed) timer = setTimeout(poll, 3000).unref()
  }
  server.once('close', () => { closed = true; clearTimeout(timer) })
  console.log('[首页视频] 拖入此文件夹即可自动上传到公开播放库，所有人可下载：', inbox)
  void poll()
}
