"""分批获取中文维基百科景区条目内的图片索引，按原始页 ID 留存来源。"""
from spot_photos import DATA, POINTS, HEADERS, key, save, city
from hashlib import sha256
import re, requests
import time
from collections import defaultdict

INDEX=DATA/'spot-wiki-index'
INDEX.mkdir(exist_ok=True)
def query(titles):
    args=dict(action='query',format='json',formatversion=2,prop='coordinates|images|pageimages|pageprops',
              ppprop='wikibase_item',piprop='name',titles='|'.join(titles),imlimit=500,redirects=1,maxlag=5)
    r=requests.get('https://zh.wikipedia.org/w/api.php',headers=HEADERS,params=args,timeout=(5,15))
    if r.status_code==429:time.sleep(max(10,int(r.headers.get('Retry-After','30'))))
    r.raise_for_status()
    return r.json()['query']

def process():
    sources=defaultdict(list)
    for p in POINTS:
        if not re.search(r'[|#<>\[\]{}]',p['name']):sources[p['name']].append(p)
    names=sorted(sources,key=lambda n:(not any(p.get('wikidata') or p.get('level') for p in sources[n]),
                not any(city(p) in ('武汉','北京','上海','丽江','杭州','深圳') for p in sources[n]),n))
    failures=0
    for i in range(0,len(names),40):
        batch=names[i:i+40]
        path=INDEX/(sha256('|'.join(batch).encode()).hexdigest()+'.json')
        if path.exists():continue
        try:
            q=query(batch)
            mapping={r['from']:r['to'] for k in ['normalized','redirects'] for r in q.get(k,[])}
            pages={p['title']:p for p in q.get('pages',[]) if 'pageid' in p}
            index={}
            for name in batch:
                page=pages.get(mapping.get(name,name))
                if not page:continue
                for p in sources[name]:
                    wd=page.get('pageprops',{}).get('wikibase_item')
                    coords=page.get('coordinates',[])
                    if not ((wd and wd==p.get('wikidata')) or
                            (coords and p.get('lat') and p.get('lon') and
                             abs(coords[0]['lat']-p['lat'])<.035 and abs(coords[0]['lon']-p['lon'])<.035)):continue
                    index[key(p)]={'page':page['pageid'],'title':page['title'],'image':page.get('pageimage'),
                                   'images':[v['title'][5:] for v in page.get('images',[]) if v['title'].lower().endswith(('.jpg','.jpeg','.webp'))]}
            save(path,dict(count=len(batch),data=index))
            failures=0
            if i%400==0:print(i,len(names),len(index),flush=True)
        except Exception as e:
            failures+=1
            print(i,type(e).__name__,getattr(getattr(e,'response',None),'status_code',None),flush=True)
            if failures>=6:break
        time.sleep(1)
if __name__=='__main__':process()
