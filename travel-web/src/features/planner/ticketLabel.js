export function ticketLabel(place, pending = '票价待确认') {
  if (place.ticketStatus && !/^verified$/i.test(place.ticketStatus)) return pending;
  if (place.ticketOptions?.length) {
    const adult = place.ticketOptions.find(t => t.validity === 'current' && t.adultTicket
      && !/双人|多人|亲子|家庭|套票/.test(t.name)
      && /^\d+(?:\.\d{1,2})?$/.test(t.facePrice) && Number(t.facePrice) > 0);
    return adult ? '成人票约 ¥' + Number(adult.facePrice) : pending;
  }
  const label = String(place.ticket ?? place.ticketText ?? '').trim();
  if (/^verified$/i.test(place.ticketStatus) && !/过期|有效期|尚未生效|未核验/.test(label)) {
    if (/^免费[（(][^）)]*(?:首道门票|首道入园)[^）)]*[）)]$/.test(label)) return '首道门票免费';
    if (/^免费预约入园[（(]/.test(label)) return '免费预约入园';
    const adult = label.match(/^成人票[：:]?\s*(\d+(?:\.\d{1,2})?)\s*元(?:，|；|$)/);
    if (adult && Number(adult[1]) > 0) return '成人票 ¥' + Number(adult[1]);
    if (/[；\n]/.test(label) || label.length > 18) return '详见景区公告';
  }
  if (!place.ticketStatus || !label || label.length > 18 || /过期|未核验|未返回|有效期|尚未生效|未知|[；\n]/.test(label)) return pending;
  return label;
}
