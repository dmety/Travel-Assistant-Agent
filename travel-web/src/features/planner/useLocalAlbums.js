import { shallowReactive, watch } from 'vue'
import { albumCover, recommendations } from './discovery.js'

// 浏览列表时从本地索引读取相册，切换搜索后取消旧队列。
export function useLocalAlbums(source) {
  const albums = shallowReactive(new Map())
  const key = p => p.city + '/' + p.name
  const album = p => albums.get(key(p))
  const picture = p => p.file ? p.image : albumCover(album(p))?.image
  const widePicture = p => {
    if (p.file) return p.image
    const photo = albumCover(album(p))
    return photo?.width >= 960 && photo.width >= photo.height ? photo.image : ''
  }
  const count = p => album(p)?.filter(item => item.name).length
  watch(source, async (places, _, cleanup) => {
    let stale = false
    cleanup(() => { stale = true })
    if (!places.length) return
    const visible = new Set(places.map(key))
    for (const id of albums.keys()) if (!visible.has(id)) albums.delete(id)
    const queue = places.filter(p => !album(p))
    async function worker() {
      while (queue.length && !stale) {
        const p = queue.shift()
        try {
          const rows = await recommendations(p)
          if (!stale) albums.set(key(p), rows)
        } catch { /* 打开详情时可重试 */ }
      }
    }
    await Promise.all(Array.from({ length:4 }, worker))
  }, { immediate:true })
  return { album, picture, widePicture, count }
}
