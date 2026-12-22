import wuhan from '../../assets/discover/wuhan.jpg'
import beijing from '../../assets/discover/beijing.jpg'
import shanghai from '../../assets/discover/shanghai.jpg'
import shenzhen from '../../assets/discover/shenzhen.jpg'

export const cities = [
  {
    name: '武汉', en: 'Wuhan', region: '湖北', image: wuhan, lat: 30.59, lon: 114.30,
    intro: '长江与汉江在这里交汇。清早去巷子里过早，傍晚登上蛇山，看江水从长江大桥下穿过。',
    route: ['黄鹤楼', '武汉长江大桥', '中华路码头'], food: '热干面 · 三鲜豆皮',
    file: 'Yellow_Crane_Tower,_2013_photo.jpg', author: 'Meraj Chhaya', license: 'by/2.0'
  },
  {
    name: '北京', en: 'Beijing', region: '华北', image: beijing, lat: 39.90, lon: 116.41,
    intro: '从祈年殿的蓝瓦走到前门的灰砖胡同，沿着中轴线向北，读一读古都的日常。',
    route: ['天坛公园', '前门大街', '大栅栏'], food: '北京烤鸭 · 炸酱面',
    file: 'Temple_of_Heaven,_Beijing_-_February_2024.jpg', author: 'Lloyd Tudor', license: 'by-sa/4.0'
  },
  {
    name: '上海', en: 'Shanghai', region: '华东', image: shanghai, lat: 31.23, lon: 121.47,
    intro: '黄浦江把老建筑和摩天楼分在两岸。沿外滩向北，等陆家嘴的灯一盏盏亮起来。',
    route: ['外滩', '外白渡桥', '北外滩滨江'], food: '生煎 · 葱油拌面',
    file: 'Shanghai_skyline_Pudong.jpg', author: 'Ernest Jourdier', license: 'by/4.0'
  },
  {
    name: '深圳', en: 'Shenzhen', region: '广东', image: shenzhen, lat: 22.54, lon: 114.06,
    intro: '深圳的山海离市中心很近。从莲花山俯瞰福田，沿着绿荫穿过街区，入夜再看城市灯火。',
    route: ['莲花山公园', '深圳市民中心', '福田中心区'], food: '沙井蚝 · 光明乳鸽',
    file: 'Skyline_of_Futian_District_in_2018.5.jpg', author: 'Sparktour', license: 'by-sa/4.0'
  }
]

function condition(code) {
  if (code === 0) return '晴'
  if (code <= 2) return '多云'
  if (code === 3) return '阴'
  if (code <= 48) return '雾'
  if (code <= 57) return '细雨'
  if (code <= 67) return '雨'
  if (code <= 77) return '雪'
  if (code <= 82) return '阵雨'
  return code <= 86 ? '阵雪' : '雷雨'
}

export async function forecast(city, signal) {
  const params = new URLSearchParams({
    latitude: city.lat, longitude: city.lon, timezone: 'Asia/Shanghai', forecast_days: 3,
    current: 'temperature_2m,weather_code',
    daily: 'temperature_2m_max,temperature_2m_min,weather_code,sunrise,sunset'
  })
  const response = await fetch('https://api.open-meteo.com/v1/forecast?' + params, { signal })
  if (!response.ok) throw new Error('天气请求失败')
  const { current, daily } = await response.json()
  const degree = n => Number.isFinite(n) ? Math.round(n) + '°' : '—'
  return {
    now: degree(current.temperature_2m), label: condition(current.weather_code),
    sunrise: daily.sunrise[0].slice(-5), sunset: daily.sunset[0].slice(-5),
    days: daily.time.map((date,i) => ({
      date: date.slice(5).replace('-', '/'), label: condition(daily.weather_code[i]),
      low: degree(daily.temperature_2m_min[i]), high: degree(daily.temperature_2m_max[i])
    }))
  }
}
