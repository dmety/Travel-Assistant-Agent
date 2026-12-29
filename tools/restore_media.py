"""从团队素材 ZIP 补齐本机资源。Python 3.10+，无需第三方包。"""
import argparse
from collections import Counter
from getpass import getpass
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZipFile, BadZipFile


ROOT = Path(__file__).resolve().parents[1]
SIZE = 5395826660
SHA256 = '55bb1640ccca20418f6fccf2f2e2c6078d222b395af6764bb6c6ef739e4e2799'


def download(path):
    # 链接只经标准输入传给 curl，避免进入命令行、历史和构建日志。
    if not sys.stdin.isatty():
        raise ValueError('请在交互式终端运行，或直接传入本地 ZIP 路径')
    url = getpass('粘贴素材 ZIP 签名链接（输入隐藏）：').strip()
    if not re.fullmatch(r'https?://[^\s"\\]+', url):
        raise ValueError('需要完整的 HTTP(S) 链接')
    print('正在下载素材，完成后将校验整包…', flush=True)
    for family in ('-4', '-4', '-6', '-4'):
        result = subprocess.run(
            ['curl', '-q', family, '--fail', '--progress-bar', '--globoff',
             '--connect-timeout', '15', '--speed-limit', '1024', '--speed-time', '90',
             '--max-filesize', str(SIZE), '-C', '-', '-o', str(path), '-K', '-'],
            input=f'url = "{url}"\n'.encode())
        if result.returncode == 0 and path.stat().st_size == SIZE:
            return
        if result.returncode == 22:
            break
        print('下载中断，正在检查续传条件…', flush=True)
    raise ValueError('未下载完整素材，请检查链接有效期或使用本地 ZIP')


def digest(stream):
    h = hashlib.sha256()
    for chunk in iter(lambda: stream.read(1024 * 1024), b''):
        h.update(chunk)
    return h.digest()


def restore(path, data):
    if path.stat().st_size != SIZE:
        raise ValueError('素材包大小不符，可能下载不完整')
    print('正在校验素材包…', flush=True)
    with path.open('rb') as stream:
        if digest(stream).hex() != SHA256:
            raise ValueError('素材包校验失败，未写入任何素材')
        with ZipFile(stream) as archive:
            print('校验通过，正在补齐缺失文件…', flush=True)
            return install(archive, data)


def restore_covers(data, photos):
    """复用 kb/spot_photos.py 的景点键和 URL 摘要，只关联有明确来源的本地照片。"""
    index = data / 'spot-covers.json'
    if index.exists() or not (data / 'china_attractions.json').is_file():
        return 0
    guides = json.loads((data / 'spot-guides.json').read_text(encoding='utf-8'))['guides']
    points = json.loads((data / 'china_attractions.json').read_text(encoding='utf-8'))['attractions']
    covers = {}
    for point in points:
        key = point['city'].removesuffix('市') + '/' + point['name']
        if key in guides or key in covers:
            continue
        for raw in point.get('photos', [])[:3]:
            url = raw.replace('http:', 'https:')
            name = photos.get(hashlib.sha256(url.encode()).hexdigest())
            if name:
                covers[key] = dict(local=name, original=url, poi=point['id'])
                break
    if covers:
        with index.open('x', encoding='utf-8') as output:
            json.dump(covers, output, ensure_ascii=False, indent=2)
    return len(covers)


def install(archive, data):
    counts = Counter()
    library = data / 'home-playback'
    masters, photos = {}, {}
    checked = set()

    def copy(member, folder, name):
        if folder not in checked:
            if folder.resolve() != folder:
                raise ValueError(f'目标路径异常：{folder}')
            folder.mkdir(parents=True, exist_ok=True)
            checked.add(folder)
        target = folder / name
        if target.is_symlink() or (target.exists() and not target.is_file()):
            raise ValueError(f'目标不是普通文件：{target}')
        if target.exists():
            counts['保留'] += 1
        else:
            with archive.open(member) as source, target.open('xb') as output:
                try:
                    shutil.copyfileobj(source, output)
                except BaseException:
                    output.close()
                    target.unlink()
                    raise
            counts[folder.name] += 1
        return target

    for member in archive.namelist():
        folder, _, name = member.rpartition('/')
        if folder == 'data/spot-images' and re.fullmatch(r'[a-f0-9]{64}\.(jpg|png|webp)', name):
            photo = copy(member, data / 'spot-images', name)
            photos[photo.stem] = name
        elif folder == 'data/home-playback' and re.fullmatch(
                r'credits\.json|credit\.png|[\w -]+\.(mp4|(?:thumb\.)?jpg)', name):
            target = copy(member, library, name)
            if name.endswith('.mp4'):
                with target.open('rb') as local, archive.open(member) as original:
                    if digest(local) == digest(original):
                        info = target.stat()
                        masters[target.stem] = f'{info.st_size}-{info.st_mtime_ns // 1_000_000}'
                    else:
                        print(f'保留不同的本地原片，跳过对应转码：{name}')
            elif name == 'credit.png':
                copy(member, ROOT / 'travel-web/src/assets/discover/mediastorm', name)

    # 后端按本机原片大小和毫秒时间戳查找转码，不能沿用打包机器的缓存名。
    for member in archive.namelist():
        match = re.fullmatch(r'data/home-renditions/\d+-\d+-([\w -]+)\.(720|1080)\.mp4', member)
        if match and match[1] in masters:
            name = f'{masters[match[1]]}-{match[1]}.{match[2]}.mp4'
            copy(member, data / 'home-renditions', name)
    if photos and (data / 'spot-guides.json').is_file():
        counts['新建封面映射'] = restore_covers(data, photos)
    return counts


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('zip', nargs='?', type=Path, help='本地 ZIP，不传则交互输入签名链接')
    args = parser.parse_args()
    data = (ROOT / (os.getenv('TRAVEL_DATA_DIR') or 'data')).resolve()
    if args.zip:
        counts = restore(args.zip, data)
    else:
        parent = ROOT.parent / 'Codex临时文件'
        parent.mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(dir=parent, prefix='travel-media-') as tmp:
            path = Path(tmp) / 'media.zip'
            download(path)
            counts = restore(path, data)
    print('素材恢复完成，请重启后端。', dict(counts))


if __name__ == '__main__':
    try:
        main()
    except (OSError, ValueError, BadZipFile) as error:
        raise SystemExit(str(error))
