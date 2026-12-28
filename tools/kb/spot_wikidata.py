"""按已有 Wikidata 标识提取明确从属的部分及实景照片，绝不按同城或距离关联。"""
import re
import time
import requests
from spot_photos import DATA, HEADERS, POINTS, key, save, exclude

def entities(ids):
    batch=sorted(set(ids))
    for i in range(0,len(batch),25):
        try:
            res=requests.get('https://www.wikidata.org/w/api.php',headers=HEADERS,
                params=dict(action='wbgetentities',ids='|'.join(batch[i:i+25]),
                            props='claims|labels',languages='zh|zh-hans',format='json',maxlag=5),timeout=20)
            if res.status_code==429:break
            res.raise_for_status()
            yield from res.json()['entities'].values()
        except (requests.RequestException,ValueError,KeyError):continue
        finally:time.sleep(1)

def values(entity,prop):
    return [v['mainsnak']['datavalue']['value'] for v in entity.get('claims',{}).get(prop,[])
            if v.get('rank')!='deprecated' and 'datavalue' in v.get('mainsnak',{})]

def main():
    parents={p['wikidata']:key(p) for p in POINTS if re.fullmatch('Q[0-9]+',p.get('wikidata') or '')}
    children={}
    result=[]
    for entity in entities(parents):
        pid=entity['id']
        if pid not in parents:continue
        for filename in values(entity,'P18')[:1]:
            result.append([parents[pid],None,pid,filename])
        for child in values(entity,'P527'):
            if child.get('id'):children[child['id']]=pid
    for entity in entities(children):
        cid=entity['id']
        name=next((v['value'] for v in entity.get('labels',{}).values()),'')
        if not name or exclude.search(name) or not re.search('馆|殿|阁|园|堂|厅|塔|宫|池|廊|亭|楼|山|寺|峰|桥|洞|湖|广场|街|遗址|院|牌坊|墓|壁|祠|庙',name):continue
        if cid not in children:continue
        for filename in values(entity,'P18')[:1]:
            result.append([parents[children[cid]],name,cid,filename])
    print('关联记录',len(result),'子项',sum(bool(row[1]) for row in result))
    if result:save(DATA/'spot-wikidata.json',result)
if __name__=='__main__':main()
