// Use the physical viewport, not the CSS width of a high-DPI display.
export function initialQuality({width, height, ratio = 1, cores, memory, saveData}) {
  const pixels = Math.max(width, height) * ratio
  if (saveData || cores <= 4 || memory <= 4 || pixels <= 1280) return 720
  if (pixels >= 3200 && (cores == null || cores >= 8)) return 2160
  return 1080
}

export function deviceQuality() {
  return initialQuality({
    width:window.innerWidth, height:window.innerHeight, ratio:window.devicePixelRatio,
    cores:navigator.hardwareConcurrency, memory:navigator.deviceMemory,
    saveData:navigator.connection?.saveData
  })
}

export function sourceFor(film, limit, blocked = new Set()) {
  // The master is also the 1080p source for clips uploaded at native 1080p.
  const levels = [2160,1080,720]
  const master = film.variants?.[720] && !film.variants[1080] ? 1080 : 2160
  const sources = {[master]:film.video, ...film.variants}
  const order = levels.filter(h=>h<=limit).concat(levels.filter(h=>h>limit).reverse())
  for (const height of order) {
    const src = sources[height]
    if (src && !blocked.has(src)) return {src, height}
  }
}

// Ignore startup/seek frames and isolated spikes. Sample by decoded frames so
// the result is comparable at 24, 25 and 30 fps.
export function dropMonitor() {
  let baseline, strikes = 0
  return quality => {
    if (!quality) return false
    if (!baseline || quality.totalVideoFrames < baseline.totalVideoFrames) {
      baseline = quality
      strikes = 0
      return false
    }
    const frames = quality.totalVideoFrames - baseline.totalVideoFrames
    if (frames < 24) return false
    const rate = (quality.droppedVideoFrames - baseline.droppedVideoFrames) / frames
    baseline = quality
    strikes = rate >= .08 ? strikes+1 : 0
    return rate >= .25 || strikes >= 2
  }
}
