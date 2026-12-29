// 搜索提示只使用已有图鉴；普通搜索仍可查询完整景点库。
export function suggestAlbums(albums, text, limit = 5) {
  const query = text.trim().toLowerCase()
  if (!query) return []
  const matches = []
  for (const album of albums) {
    const { city, name } = album.place
    const title = name.toLowerCase()
    const point = album.points.find(item => item.toLowerCase() === query)
      || album.points.find(item => item.toLowerCase().includes(query))
    const exactPoint = point?.toLowerCase() === query
    let rank
    if (title === query) rank = 0
    else if (exactPoint) rank = 1
    else if (title.startsWith(query)) rank = 2
    else if ((city + name).toLowerCase().includes(query) || album.id.toLowerCase().includes(query)) rank = 3
    else if (point) rank = 4
    else if (city === query.replace(/市$/, '')) rank = 5
    else continue
    matches.push({ album, rank, point:rank === 1 || rank === 4 ? point : undefined })
  }
  return matches.sort((a,b) => a.rank - b.rank || b.album.points.length - a.album.points.length).slice(0,limit)
}
