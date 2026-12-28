"""离线实景库维护：python3 tools/kb/spot_photos.py。仅读已有照片地址和维基媒体，不使用搜索密钥。"""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.parse import urlsplit
from hashlib import sha256
from io import BytesIO
import json, re, threading, requests
from PIL import Image

DATA=Path(__file__).resolve().parents[2]/'data'
CACHE=DATA/'spot-images'
CACHE.mkdir(exist_ok=True)
SOURCE=DATA/'spot-guides.json'
POINTS=json.loads((DATA/'china_attractions.json').read_text())['attractions']
HEADERS={'User-Agent':'TravelAssistantLocal/1.0 (local sightseeing knowledge base; requests)'}
HOSTS={'store.is.autonavi.com','aos-comment.amap.com','aos-cdn-image.amap.com',
       'comment-oss-online.oss-cn-wulanchabu.aliyuncs.com','upload.wikimedia.org','thumb.wikimedia.org'}

def save(path,value):
    tmp=path.with_suffix('.tmp')
    tmp.write_text(json.dumps(value,ensure_ascii=False,indent=2)+'\n')
    tmp.replace(path)

threads=threading.local()

def with_size(row, path):
    with Image.open(path) as img:
        width,height=img.size
        if img.getexif().get(274,1) in (5,6,7,8):
            width,height=height,width
    return dict(row,width=width,height=height)

def photo(row):
    if not hasattr(threads,'client'):
        threads.client=requests.Session()
    if row.get('local') and (CACHE/row['local']).is_file():return with_size(row,CACHE/row['local'])
    for raw in row.get('photos',[])[:3]:
        url=raw.replace('http:','https:')
        u=urlsplit(url)
        if u.scheme!='https' or u.netloc not in HOSTS:continue
        digest=sha256(url.encode()).hexdigest()
        for ext in ('jpg','png','webp'):
            path=CACHE/(digest+'.'+ext)
            if path.is_file():return with_size(dict(row,local=path.name,original=url),path)
        try:
            with threads.client.get(url,headers=HEADERS,timeout=(4,8),stream=True,allow_redirects=False) as res:
                if res.status_code!=200:continue
                body=bytearray()
                for chunk in res.iter_content(65536):
                    body.extend(chunk)
                    if len(body)>12000000:break
                if len(body)>12000000:continue
            with Image.open(BytesIO(body)) as img:
                ext={'JPEG':'jpg','PNG':'png','WEBP':'webp'}.get(img.format)
                if not ext or min(img.size)<140 or img.width*img.height>40000000:continue
                img.load()
            path=CACHE/(digest+'.'+ext)
            tmp=path.with_suffix('.'+str(id(row))+'.tmp')
            tmp.write_bytes(body);tmp.replace(path)
            return with_size(dict(row,local=path.name,original=url),path)
        except (OSError,ValueError,requests.RequestException,Image.DecompressionBombError):continue
    return row

def city(p):return p['city'].removesuffix('市')
def key(p):return city(p)+'/'+p['name']
exclude=re.compile('停车|厕所|客栈|餐厅|服务中心|游客中心|检票|出入口|售票|饭店|酒店|民宿|公交|卫生间|销售|管理|摄影店|咨询处|出站|售货|充电|派出所|公司|北门|南门|东门|西门|售卖|超市|办公室|入口|出口|商业营运')

def excluded_guide(data, parent, name, poi=None):
    """保留人工复核来源，但不从离线缓存或新一批候选中重新引入。"""
    if not name or re.search('服务台|咨询台|接待室|导览图|示意图', name):
        return True
    # 人工精简过的名称可能从原文件名或旧缓存再次出现，图源变更也不能重复入库。
    if any(row.get('originalName') == name for row in data.get('guides', {}).get(parent, [])):
        return True
    for row in data.get('excludedGuides', {}).get(parent, []):
        if poi and row.get('poi'):
            if poi.removeprefix('amap-') == row['poi'].removeprefix('amap-'):
                return True
        elif name == row['name']:
            return True
    return False

def collect():
    data=json.loads(SOURCE.read_text())
    groups=data['guides']
    bycity={}
    parents={}
    for p in POINTS:
        if p.get('lat') and p.get('lon'):parents.setdefault((city(p),p['name']),[]).append(p)
        bycity.setdefault(city(p),set()).add(p['name'])
        path=DATA/'spot-guide-cache'/(p['id']+'.json')
        if path.is_file() and key(p) not in groups:
            rows=[row for row in json.loads(path.read_text())
                  if not excluded_guide(data, key(p), row.get('name'), row.get('poi'))]
            if rows:groups[key(p)]=rows
    for p in POINTS:
        name=p['name']
        if not p.get('photos') or exclude.search(name):continue
        addr=p.get('address') or ''
        for parent in sorted(bycity[city(p)],key=len,reverse=True):
            if len(parent)<3 or parent==name or name in parent:continue
            explicit=name.startswith((parent+'-',parent+'·',parent+'—')) or parent+'内' in addr
            if not explicit:
                tail=name.removeprefix(parent)
                if tail==name or not re.fullmatch(r'[一-龥]{1,11}(?:亭|阁|楼|纪念碑|花园|廊|广场|山|池|观光厅|谷|峰|瀑布|观景台|雕塑|殿|石刻|塔|桥|展厅|冰川公园|温室|游船码头)',tail):continue
                if not all(p.get(f) for f in ('lat','lon')):continue
                if not any(abs(p['lat']-q['lat'])<.02 and abs(p['lon']-q['lon'])<.02 for q in parents.get((city(p),parent),[])):continue
            if re.search('附近|对面|外侧|周边',addr):continue
            child=name.removeprefix(parent).lstrip('-·— ')
            if len(child)<2 or re.search('对面|暂停开放|停业|暂停|关闭|殡仪|外侧|旅拍|旅游厕所|工程部|工商|管理局|驿站$|外场|办事处|商业营运|办公室|商铺|小卖部|管理站|公交站|执法|汽车站|收费|售货|纪念品|警务|餐饮|指挥部',child):continue
            parent_key=city(p)+'/'+parent
            if excluded_guide(data, parent_key, child, p['id']):continue
            rows=groups.setdefault(parent_key,[])
            if not any(r['name']==child or r.get('matchedName')==name or
                       (r.get('poi') and r['poi'].removeprefix('amap-')==p['id'].removeprefix('amap-'))
                       for r in rows):
                rows.append(dict(name=child,poi=p['id'],photos=p['photos'],matchedName=name,source='本地知识库 · 景区分项或地址标注'))
            break
    with ThreadPoolExecutor(6) as pool:
        futures=[(v,i,pool.submit(photo,row)) for v in groups.values() for i,row in enumerate(v)]
        for j,(v,i,f) in enumerate(futures):
            v[i]=f.result()
            if j%50==0:save(SOURCE,data);print(j,len(futures),flush=True)
    save(SOURCE,data)
    print(len(groups),sum('local' in r for rows in groups.values() for r in rows),flush=True)


def covers():
    """只为缺少内部数据的卡片保存一张原景点实景，单独建索引。"""
    out=DATA/'spot-covers.json'
    result=json.loads(out.read_text()) if out.exists() else {}
    groups=json.loads(SOURCE.read_text())['guides']
    candidates={}
    for p in POINTS:
        if key(p) in groups or key(p) in result or not p.get('photos'):continue
        candidates.setdefault(key(p),p)
    ordered=sorted(candidates.values(),key=lambda p:(city(p) not in ('武汉','丽江','杭州','桂林','深圳','北京','上海','成都','黄山'),not p.get('level'),-float(p.get('rating') or 0)))
    def fetch(p):
        row=photo({'photos':p['photos']})
        if 'local' in row:return {'local':row['local'],'original':row['original'],'poi':p['id'],'width':row['width'],'height':row['height']}
    with ThreadPoolExecutor(10) as pool:
        for i,(p,row) in enumerate(zip(ordered,pool.map(fetch,ordered))):
            if row:result[key(p)]=row
            if i%100==0:save(out,result);print(i,len(ordered),len(result),flush=True)
    save(out,result)


def restore():
    """按索引中已核对的原始地址补齐本地原图，不重新搜索或改写索引。"""
    records = json.loads(SOURCE.read_text(encoding='utf-8'))['guides']
    pending = {}
    for group in records.values():
        for row in group:
            name, url = row.get('local', ''), row.get('original', '')
            if not re.fullmatch(r'[a-f0-9]{64}[.](jpg|png|webp)', name):
                continue
            if not (CACHE / name).is_file():
                pending[name] = url

    def retrieve(entry):
        name, url = entry
        if not url or sha256(url.encode()).hexdigest() != name.split('.')[0]:
            return False
        return photo({'photos': [url]}).get('local') == name

    with ThreadPoolExecutor(3) as pool:
        restored = sum(pool.map(retrieve, pending.items()))
    print(f'补齐 {restored} 张，仍缺 {len(pending) - restored} 张。请重启后端以刷新目录。')
    return restored == len(pending)


if __name__=='__main__':
    import argparse
    args=argparse.ArgumentParser()
    mode=args.add_mutually_exclusive_group()
    mode.add_argument('--restore',action='store_true',help='只补齐索引缺少的原图，不改写索引')
    mode.add_argument('--covers',action='store_true',help='另存景区整体照片')
    options=args.parse_args()
    if options.restore:
        raise SystemExit(0 if restore() else 1)
    collect()
    if options.covers:covers()
