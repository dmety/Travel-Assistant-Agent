"""把中文维基百科中明确以景区和子景点命名的共享照片写入离线看点库。"""
from spot_photos import DATA, SOURCE, HEADERS, POINTS, save, photo, key, exclude, excluded_guide
from pathlib import Path
import json, requests, re
import time
import html

def child(parent, filename):
    stem=Path(filename).stem
    if not stem.startswith(parent) or len(parent)<3:return ''
    name=stem[len(parent):].strip(' -_·，、').removeprefix('的')
    name=re.sub(r'[ _-]*[0-9]+$','',name)
    if name in ('公园','广场','景区','服务台','咨询台','售票厅') or name.startswith(('与','和','及','旁','附近','外','看向')):return ''
    if exclude.search(name) or re.search('附近|周边|外侧|对面|远眺|远景|远处|眺望|仰望|隔岸|前往|旧照|改建|昔日|原址|来自|摄于|旁边|望大桥|大门|门口|景区外|前的|方向|拍摄|外的|侧面|正面|全景|远望|俯瞰|入口|出口|文物保护|公交|纪念品',name):return ''
    if re.fullmatch(r'[一-龥]{1,13}(?:殿|阁|峰|园|展厅|馆|瀑布|塔|楼|亭|台|湖|洞|谷|廊|庙|桥|池|堂|寺|斋|宫|书院|雕塑|钟楼|牌坊|牌楼|佛像|石碑|石刻|喷泉|庭院|古树|浮雕|花园|遗址|雕像|纪念碑)',name):return name
    return ''

def import_images():
    data=json.loads(SOURCE.read_text())
    groups=data['guides']
    # 单独记录条目首图，不将封面当作子景点。
    coverFile=DATA/'spot-wiki-covers.json'
    covers=json.loads(coverFile.read_text()) if coverFile.is_file() else {}
    photographed={key(p) for p in POINTS if p.get('photos')}
    candidates={}
    for path in sorted((DATA/'spot-wiki-index').glob('*.json')):
        for k,p in json.loads(path.read_text())['data'].items():
            if k.split('/',1)[1]!=p['title']:continue
            lead=(p.get('image') or '').replace('_',' ')
            if k not in photographed and k not in groups and k not in covers and lead.lower().endswith(('.jpg','.jpeg','.webp')) and not re.search(r'(?i)map|logo|portrait|flag|plan |示意图|徽标|地图|插图|标志|标识',lead):
                candidates['File:'+lead]=(k,None,p['page'])
            for f in p['images']:
                name=child(p['title'],f)
                if name and not excluded_guide(data, k, name) and not any(r['name']==name for r in groups.get(k,[])):
                    candidates.setdefault('File:'+f,(k,name,p['page']))
    wd=DATA/'spot-wikidata.json'
    if wd.exists():
        for k,name,entity,filename in json.loads(wd.read_text()):
            if name and (excluded_guide(data, k, name) or any(r['name']==name for r in groups.get(k,[]))):continue
            if not name and (k in photographed or k in covers or k in groups):continue
            if filename.lower().endswith(('.jpg','.jpeg','.webp')) and not re.search('(?i)logo|flag|map |portrait|示意图|地图|标志',filename):
                candidates.setdefault('File:'+filename.replace('_',' '),(k,name,entity))
    print('candidate files',len(candidates),flush=True)
    for i in range(0,len(candidates),25):
        batch=list(candidates)[i:i+25]
        try:
            r=requests.get('https://commons.wikimedia.org/w/api.php',headers=HEADERS,params=dict(action='query',format='json',formatversion=2,prop='imageinfo',iiprop='url|extmetadata',iiextmetadatafilter='Artist|LicenseShortName|LicenseUrl',iiurlwidth=1920,titles='|'.join(batch),maxlag=5),timeout=18)
            if r.status_code==429:break
            pages=r.json()['query']['pages']
        except (ValueError,KeyError,requests.RequestException):continue
        for p in pages:
            if not p.get('imageinfo') or p['title'] not in candidates:continue
            k,name,page=candidates[p['title']]
            if any(r['name']==name for r in groups.get(k,[])):continue
            info=p['imageinfo'][0]
            meta=info.get('extmetadata',{})
            license=meta.get('LicenseShortName',{}).get('value','')
            author=html.unescape(re.sub('<[^>]*>','',meta.get('Artist',{}).get('value',''))).strip()
            if not author or not license.startswith(('CC BY','CC0','Public domain')):continue
            entry=photo(dict(name=name,source='Wikimedia Commons',credit=author+' · '+license,sourceUrl=info['descriptionurl'],licenseUrl=meta.get('LicenseUrl',{}).get('value',''),page=page,photos=[info.get('thumburl',info['url']),info['url']]))
            if entry.get('local'):
                if name:
                    rows=groups.setdefault(k,[])
                    if all(r.get('local')!=entry['local'] for r in rows):rows.append(entry)
                else:covers[k]=entry
            time.sleep(.3)
        save(SOURCE,data)
        save(coverFile,covers)
        time.sleep(1)
    print('commons',sum('credit' in r for v in groups.values() for r in v),flush=True)
if __name__=='__main__':import_images()
