"""批量上传已核对的项目素材到七牛 chutao/media/，默认只预检。"""
import argparse
import base64
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
import os
from pathlib import Path
import re
import threading
import time

ROOT = Path(__file__).resolve().parents[1]
PREFIX = 'media/'
ENDPOINT = 'https://up-z2.qiniup.com'
MIME = {'.jpg': 'image/jpeg', '.png': 'image/png', '.mp4': 'video/mp4', '.json': 'application/json'}


def media():
    data = (ROOT / (os.getenv('TRAVEL_DATA_DIR') or 'data')).resolve()
    library = data / 'home-playback'
    credits = library / 'credits.json'
    if library.resolve() != library or credits.is_symlink():
        raise ValueError('请检查播放库路径')
    sources = json.loads(credits.read_text(encoding='utf-8'))
    if not all(re.fullmatch(r'\d+-[\w -]+\.mp4', name) and re.fullmatch(r'm-\d+', value)
               for name, value in sources.items()):
        raise ValueError('署名文件格式异常')
    yield credits
    yield library / 'credit.png'
    for name in sources:
        original = library / name
        yield original
        yield original.with_suffix('.jpg')
        yield original.with_suffix('.thumb.jpg')
        info = original.stat()
        version = f'{info.st_size}-{info.st_mtime_ns // 1_000_000}'
        for height in (720, 1080):
            yield data / 'home-renditions' / f'{version}-{original.stem}.{height}.mp4'
    for folder, pattern in [
        (ROOT / 'travel-web/public/mascot', r'mascot-v4-front-[a-z]+\.png'),
        (ROOT / 'travel-web/src/assets/discover', r'[a-z]+(?:\.720|\.1080)?\.(jpg|mp4)'),
        (data / 'spot-images', r'[a-f0-9]{64}\.(jpg|png|webp)'),
    ]:
        if folder.resolve() != folder:
            raise ValueError('不接受目录联接')
        for path in sorted(folder.iterdir()):
            if re.fullmatch(pattern, path.name):
                yield path


def credential():
    token = os.getenv('QINIU_UPLOAD_TOKEN')
    if not token and (ROOT / '.env').is_file():
        for line in (ROOT / '.env').read_text(encoding='utf-8-sig').splitlines():
            if line.startswith('QINIU_UPLOAD_TOKEN='):
                token = line.partition('=')[2].strip().strip("\"'")
    try:
        _, _, encoded = (token or '').split(':')
        policy = json.loads(base64.urlsafe_b64decode(encoded + '==='))
        if (policy['scope'] == 'chutao:' + PREFIX and policy['isPrefixalScope'] == 1
                and int(policy['deadline']) > time.time() and not policy.get('forceSaveKey')):
            return token
    except (ValueError, TypeError, KeyError):
        pass
    raise SystemExit('需要有效的 QINIU_UPLOAD_TOKEN，范围 chutao:media/，isPrefixalScope=1')


def etag(body):
    block = 4 * 1024 * 1024
    if len(body) <= block:
        raw = b'\x16' + hashlib.sha1(body).digest()
    else:
        hashes = b''.join(hashlib.sha1(body[i:i+block]).digest() for i in range(0, len(body), block))
        raw = b'\x96' + hashlib.sha1(hashes).digest()
    return base64.urlsafe_b64encode(raw).decode()


def publish(paths, token):
    import requests
    clients = threading.local()
    stopped = threading.Event()

    def send(path):
        if stopped.is_set():
            return False
        if not hasattr(clients, 'session'):
            clients.session = requests.Session()
        key = PREFIX + path.name
        body = path.read_bytes()
        expected = etag(body)
        for delay in (0, 1, 3):
            if stopped.wait(delay):
                return False
            try:
                response = clients.session.post(
                    ENDPOINT, data={'key': key, 'token': token},
                    files={'file': (path.name, body, MIME[path.suffix])},
                    timeout=(10, 120), allow_redirects=False)
                if response.status_code == 200:
                    result = response.json()
                    if result.get('hash') == expected and result.get('key') == key:
                        return True
                    stopped.set()
                    break
                if response.status_code in (400, 401, 403):
                    stopped.set()
                    break
                if response.status_code == 614:
                    break
            except (requests.RequestException, ValueError):
                continue
        print('未验证，保留云端原对象', key, flush=True)
        return False

    with ThreadPoolExecutor(max_workers=5) as pool:
        verified = 0
        for i, ok in enumerate(pool.map(send, paths), 1):
            verified += ok
            if i % 500 == 0 and not stopped.is_set():
                print(f'已核验 {verified}/{len(paths)}', flush=True)
    print(f'云端返回的文件名和摘要匹配 {verified}/{len(paths)}')
    return verified == len(paths)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--upload', action='store_true', help='实际上传，需 requests 和前缀上传凭证')
    args = parser.parse_args()
    paths = list(media())
    if len(paths) != len({p.name for p in paths}):
        raise SystemExit('素材存在重名，停止上传')
    total = 0
    for path in paths:
        if path.is_symlink() or not path.is_file() or not path.stat().st_size:
            raise SystemExit(f'文件异常：{path.name}')
        total += path.stat().st_size
    print(f'chutao/{PREFIX} 共 {len(paths)} 个文件，{total} 字节', flush=True)
    if args.upload:
        raise SystemExit(0 if publish(paths, credential()) else 1)
