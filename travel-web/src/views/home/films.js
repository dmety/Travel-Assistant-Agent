import sunrise from '../../assets/discover/sunrise.mp4'
import sunrise720 from '../../assets/discover/sunrise.720.mp4'
import sunrise1080 from '../../assets/discover/sunrise.1080.mp4'
import cover from '../../assets/discover/sunrise.jpg'
// 个人授权素材不随仓库分发，未安装官方标志时保留文字署名。
const logo = Object.values(import.meta.glob('../../assets/discover/mediastorm/credit*.png', {
  eager: true, import: 'default'
}))[0]

export const fallback = {video:sunrise, variants:{720:sunrise720,1080:sunrise1080}, image:cover, name:'云海日出', credit:'Mikhail Nilov', url:'https://www.pexels.com/video/sun-peeking-through-the-mountain-top-8415207/'}
const motions = ['summit','glide','mist','canopy','tide','stars','mist','tide','summit','glide']
export function filmFromFile({file, version, poster, thumb, source, variants = {}}) {
  const stem = file.slice(0,-4)
  const asset = (ext,v=version) => '/api/attractions/home-film?' + new URLSearchParams({file:stem + ext, v})
  return {
    motion: motions[(parseInt(stem, 10) - 1) % motions.length] || 'mist',
    name: stem.replace(/^\d+-/, ''),
    video: asset('.mp4'),
    variants: Object.fromEntries([720,1080].filter(h=>variants[h])
      .map(h=>[h,asset('.'+h+'.mp4',variants[h])])),
    image: poster ? asset('.jpg') : undefined,
    thumb: thumb ? asset('.thumb.jpg') : undefined,
    ...(source ? {credit:'影视飓风', logo, url:'https://www.ysjf.com/material/' + source} : {})
  }
}


// 在同一次页面导航中复用已校验的素材，避免再请求素材列表。
let current
export function rememberFilm(film) { current = film }
export function currentFilm() { return current }
