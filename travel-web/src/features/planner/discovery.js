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
  photo('黄山','黄山风景区','山水自然','清晨上山，等云海从松石间漫过山脊。',mountain,'Sea_of_clouds_viewed_from_the_top_of_Huangshan.jpg','JesseW900','by-sa/4.0'),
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
    'aos-comment.amap.com': /^\/[\w-]+\/(?:comment|headerImg)\/[^/]+\.(?:jpg|jpeg|png|webp)$/i,
    'aos-cdn-image.amap.com': /^\/sns\/ugccomment\/[^/]+\.(?:jpg|jpeg|png|webp)$/i,
    'comment-oss-online.oss-cn-wulanchabu.aliyuncs.com': /^\/[\w-]+\/headerImg\/[^/]+\.(?:jpg|jpeg|png|webp)$/i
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
      province:a.province, lat:a.lat, lon:a.lon, intro:a.description })
    if (result.length >= 12) break
  }
  return result
}
