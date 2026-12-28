import { cities } from '../../views/home/cities.js'
import mountain from '../../assets/discover/huangshan.jpg'
import lake from '../../assets/discover/hangzhou.jpg'
import town from '../../assets/discover/lijiang.jpg'
import panda from '../../assets/discover/chengdu.jpg'
import river from '../../assets/discover/guilin.jpg'
import east from '../../assets/discover/donghu.jpg'
import bridge from '../../assets/discover/bridge.jpg'
import { request } from '../../services/http.js'

function photo(city, name, tag, description, image, file, author, license) {
  return { city, name, tag, description, image, file, author, license }
}
function landmark(city, name, tag, description, position) {
  const { image, file, author, license } = cities.find(c => c.name === city)
  return { ...photo(city, name, tag, description, image, file, author, license), position }
}

// 编辑精选，排列不代表实时客流或评分。照片来源与授权随卡片展示。
export const highlights = [
  photo('黄山','黄山风景区','山水自然','清晨上山，等云海从松石间漫过山脊。',mountain,'HuangShan_(15708906936).jpg','Carlos Adampol Galindo','by-sa/2.0'),
  landmark('武汉','黄鹤楼','历史人文','登上蛇山，望长江穿过武汉三镇。','50% 6%'),
  photo('杭州','西湖','山水自然','沿苏堤慢慢走，等一场湖上的落日。',lake,'West_lake-1,_Hangzhou.jpg','Rasbin1986','by-sa/4.0'),
  photo('丽江','丽江古城','古城街巷','顺着水声，穿过木楼下的石板小巷。',town,'Lijiang_Old_Town.jpg','ChiralJon','by/2.0'),
  photo('桂林','漓江','山水自然','乘船往阳朔去，看两岸青峰一座座退到身后。',river,'1996_-261-31_Guilin_(Li_River)_(5069129776).jpg','Dan Lundberg','by-sa/2.0'),
  landmark('北京','天坛公园','历史人文','穿过古柏林，抬头看祈年殿的三重蓝瓦。','50% 35%'),
  landmark('上海','外滩','城市漫步','从外白渡桥往南走，隔江看陆家嘴亮灯。'),
  photo('成都','大熊猫繁育研究基地','山水自然','留一个清早，在竹林旁看大熊猫吃早饭。',panda,'PandaChengdu.JPG','Nitin Ticku','by-sa/3.0'),
  landmark('深圳','莲花山公园','城市漫步','爬一段缓坡，在山顶看福田的天际线。'),
  photo('武汉','东湖磨山','山水自然','沿湖骑行，走进磨山的林荫深处。',east,'Moshan_Hill_Wuhan.jpg','gugganij','by-sa/3.0'),
  photo('武汉','武汉长江大桥','城市漫步','从武昌桥头出发，散步看江面上的船来船往。',bridge,'Wuhan_Yangtze_River_Bridge.jpg','KongFu Wang','by-sa/2.0')
]
export const ideas = [
  ['杭州','湖边慢行','第一天沿北山街走到孤山，傍晚看西湖落日。第二天去龙井村喝茶，顺路散步到九溪。'],
  ['武汉','江城寻味','第一天去粮道街过早，登黄鹤楼，再坐轮渡过江。第二天逛湖北省博物馆，沿东湖散步。'],
  ['成都','竹林与茶馆','第一天看大熊猫，午后去人民公园喝盖碗茶。第二天慢逛杜甫草堂和浣花溪。']
]

export const shortCity = s => String(s || '').trim().replace(/市$/, '')
export function cityCandidate(text) {
  const place = shortCity(text.replace(/[。！!？?，,\s]+$/g,'').replace(/^(?:我)?(?:想要|想|打算|准备)?(?:去|到|逛逛|看看)/,'').replace(/(?:玩玩|旅游|旅行|游玩|玩|看看|逛逛|有哪些值得去的地方|有什么好玩的|有哪些景点)$/,''))
  return /^[\u4e00-\u9fff]{2,12}$/.test(place) ? place : ''
}
export const needsIdeas = text => /没(?:有)?(?:什么|啥)?(?:主意|想法|头绪|计划)|没想好|不知道去|随便推荐|推荐个地方|去哪[儿里]?好|给我(?:一点|点)?灵感|你来决定/.test(text)

let cityIndex
export async function isCity(place) {
  if (highlights.some(p=>p.city===place)) return true
  try {
    cityIndex ??= request('/api/attractions/provinces').then(groups =>
      new Set(groups.flatMap(g=>(g.cities || []).map(c=>shortCity(c.city)))))
    return (await cityIndex).has(place)
  } catch {
    cityIndex=undefined
    return false
  }
}

export function scenicImage(url) {
  if (typeof url !== 'string' || !URL.canParse(url)) return ''
  const src = new URL(url)
  if (!/^https?:$/.test(src.protocol) || src.username || src.password || src.port) return ''
  const paths = {
    'store.is.autonavi.com': /^\/showpic\/[a-z0-9_-]+$/i,
    'aos-comment.amap.com': /^\/(?:[\w-]+\/)?(?:comment|headerImg)\/(?:[\w.-]|%[a-f0-9]{2})+$/i,
    'aos-cdn-image.amap.com': /^\/sns\/ugccomment\/[\w.-]+$/i,
    'comment-oss-online.oss-cn-wulanchabu.aliyuncs.com': /^\/[\w-]+\/headerImg\/[\w.-]+$/i
  }
  if (!Object.hasOwn(paths,src.hostname) || !paths[src.hostname].test(src.pathname)) return ''
  src.protocol='https:'
  return src.href
}

export async function findSpots(query, byName = false) {
  const key = shortCity(query)
  const local = highlights.filter(p => p.city === key || (byName && p.name.includes(key)))
  const fetchItems = async field => (await request('/api/attractions?limit=50&' + field + '=' + encodeURIComponent(key))).items || []
  let items = await fetchItems('city')
  if (byName && !items.length) items = await fetchItems('name')
  const score = a => (parseInt(a.level) || 0) + (Number(a.rating) || 0)

  const result = [...local]
  for (const a of items.sort((a,b) => score(b) - score(a))) {
    if (!a.name || /检票口|售票处|停车场|游客中心/.test(a.name)) continue
    const city=shortCity(a.city) || key
    if (result.some(p => p.city===city && a.name.includes(p.name))) continue
    result.push({ city, name:a.name, image:scenicImage(a.image), tag:a.level || a.province || '景点', description:a.description || a.address || a.tips || '',
      id:a.id, photos:a.photos, province:a.province, lat:a.lat, lon:a.lon, intro:a.description })
    if (result.length >= 12) break
  }
  return result
}

export function namedPlace(text) {
  const name=text.trim().replace(/^(?:我)?(?:想要|想|打算|准备)?(?:去|到)/,'').replace(/[。！!？?]+$/,'').replace(/(?:旅游|旅行|游玩|玩玩|玩|怎么玩|有什么好玩的)$/,'')
  return highlights.find(p=>p.name===name || p.city+p.name===name)
}
const aliases = {
  '武汉/东湖磨山':'东湖磨山景区','杭州/西湖':'杭州西湖风景名胜区',
  '成都/大熊猫繁育研究基地':'成都大熊猫繁育研究基地','桂林/漓江':'漓江景区',
  '武汉/黄鹤楼公园':'黄鹤楼','武汉/木兰草原':'武汉木兰草原','武汉/东湖风景区':'东湖生态旅游风景区','杭州/西湖风景名胜区':'杭州西湖风景名胜区','丽江/丽江古城景区':'丽江古城',
  '丽江/丽江古城博物院-木府':'木府','丽江/狮子山万古楼景区':'万古楼',
  '上海/上海豫园':'豫园','深圳/世界之窗':'深圳世界之窗',
  '杭州/杭州西湖风景名胜区-钱王祠':'钱王祠','杭州/杭州西湖风景名胜区-三潭印月':'三潭印月',
  '杭州/杭州西湖风景名胜区-柳浪闻莺':'柳浪闻莺','杭州/杭州西湖风景名胜区-曲院风荷':'曲院风荷',
  '杭州/杭州西湖风景名胜区-断桥残雪':'断桥残雪'
}
function guideName(place) {
  return aliases[shortCity(place.city)+'/'+place.name] || place.name
}
export function guideKey(place) {
  const city = shortCity(place.city)
  return city + '/' + guideName(place)
}

// 只取本地目录，列表不必为每个景区单独拉取详情。
export async function localAlbums() {
  const rows = await request('/api/attractions/albums')
  const curated = new Map(highlights.map(p => [guideKey(p), p]))
  return rows.map(({city,name,cover,points}) => {
    const id = city+'/'+name
    const place = curated.get(id) || {city,name}
    return {id, place, points, image:place.image || localImage(cover)}
  })
}

// 列表与详情共享只读的本地结果。只缓存本次访问的近期条目，失败时允许重试。
const guides = new Map()
export async function recommendations(place) {
  const key = guideKey(place)
  if (!guides.has(key)) {
    if (guides.size >= 96) guides.delete(guides.keys().next().value)
    guides.set(key, loadGuide(shortCity(place.city), guideName(place)).catch(error => {
      guides.delete(key)
      throw error
    }))
  }
  // 详情中的单张图片可能加载失败，不能修改图库数据。
  return (await guides.get(key)).map(p => ({ ...p }))
}
// 横幅优先用横向高清实景，保留看点本身的游览顺序。
export function albumCover(items = []) {
  return items.find(p => !p.name)
    || items.find(p => p.width >= 1200 && p.width >= p.height * 1.3)
    || items.find(p => p.width >= 960 && p.width >= p.height)
    || items[0]
}
function localImage(file) {
  return /^[a-f0-9]{64}\.(jpg|png|webp)$/.test(file) ? '/api/attractions/spot-image?file='+file : ''
}
async function loadGuide(city, name) {
  const query=new URLSearchParams({city,name})
  // 只读离线索引，缺失时也不触发第三方搜索。
  const rows=await request('/api/attractions/guide?'+query)
  const items=Array.isArray(rows) ? rows.map(p=>{
    const image = localImage(p.local)
    return {...p,photos:image?[image]:[],image,thumbnail:localImage(p.previewLocal) || image}
  }).filter(p=>p.image) : []
  return items
}
