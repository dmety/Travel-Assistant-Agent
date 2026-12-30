"""真实服务回归入口：先 mvn clean verify，再运行 python -B tools/acceptance.py。

仅使用标准库、临时数据目录和随机端口；不调用外部API，不改动用户数据。
"""
import concurrent.futures
import http.cookiejar
import json
import os
from pathlib import Path
import socket
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
JAR = ROOT / 'travel-server/target/travel-server-0.1.0-SNAPSHOT.jar'


def client():
    return urllib.request.build_opener(urllib.request.ProxyHandler({}),
        urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))


def request(opener, base, path, body=None, method=None, form=False):
    data = None if body is None else (urllib.parse.urlencode(body).encode() if form
        else json.dumps(body).encode())
    req = urllib.request.Request(base + path, data=data, method=method,
        headers={'Content-Type': 'application/x-www-form-urlencoded' if form else 'application/json'})
    try:
        response = opener.open(req, timeout=10)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        raw = response.read()
        return response.code, json.loads(raw) if raw else None


def check(condition, description):
    if not condition:
        raise AssertionError(description)
    print('PASS', description, flush=True)


def main():
    server_classpath = os.environ.get('ACCEPTANCE_SERVER_CLASSPATH')
    check(bool(server_classpath) or JAR.exists(), 'server launch input exists')
    env = dict(os.environ, AMAP_KEY='', BAIDU_AK='', DEEPSEEK_API_KEY='',
        NO_PROXY='127.0.0.1,localhost', PYTHONIOENCODING='utf-8')
    persistence = os.environ.get('ACCEPTANCE_PERSISTENCE', 'json')
    if persistence not in {'json', 'mysql'}:
        raise ValueError('ACCEPTANCE_PERSISTENCE must be json or mysql')
    if persistence == 'mysql':
        # Explicit isolated database only: never inherit the application's business database.
        for key in ('MYSQL_TEST_URL', 'MYSQL_TEST_USER', 'MYSQL_TEST_PASSWORD'):
            if not os.environ.get(key):
                raise ValueError('MySQL acceptance requires ' + key)
        env.update(SPRING_DATASOURCE_URL=os.environ['MYSQL_TEST_URL'],
                   SPRING_DATASOURCE_USERNAME=os.environ['MYSQL_TEST_USER'],
                   SPRING_DATASOURCE_PASSWORD=os.environ['MYSQL_TEST_PASSWORD'])
    with tempfile.TemporaryDirectory(prefix='travel-acceptance-') as temporary:
        data = Path(temporary) / 'data'
        env['LOG_DIR'] = str(Path(temporary) / 'logs')
        process = None
        with (Path(temporary) / 'server.log').open('w', encoding='utf-8') as log:
            def stop():
                nonlocal process
                if process is not None:
                    process.terminate()
                    try:
                        process.wait(timeout=15)
                    except subprocess.TimeoutExpired:
                        process.kill()
                        process.wait(timeout=5)
                    process = None

            def start():
                nonlocal process
                with socket.socket() as sock:
                    sock.bind(('127.0.0.1', 0))
                    port = sock.getsockname()[1]
                base = f'http://127.0.0.1:{port}'
                launch = (['java', '-cp', server_classpath, 'com.travelassistant.server.TravelServerApplication']
                          if server_classpath else ['java', '-jar', str(JAR)])
                process = subprocess.Popen(launch + [
                    f'--server.port={port}', '--server.address=127.0.0.1',
                    f'--travel.data-directory={data}', f'--travel.persistence={persistence}',
                    '--travel.mysql.import-json=false',
                    f'--travel.attraction-kb-path={ROOT / "data/attractions_index.json"}',
                    '--travel.amap.key=', '--travel.ai.api-key='], cwd=ROOT, env=env,
                    stdout=log, stderr=subprocess.STDOUT,
                    creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
                for _ in range(120):
                    if process.poll() is not None:
                        raise RuntimeError('server exited; see ' + str(log.name))
                    try:
                        if request(client(), base, '/api/health')[0] == 200:
                            return base
                    except (OSError, urllib.error.URLError):
                        pass
                    time.sleep(0.25)
                raise RuntimeError('server startup timed out')

            try:
                base = start()
                subprocess.run([sys.executable, '-B', str(ROOT / 'tools/itinerary_acceptance.py'),
                    '--base', base, '--fail-fast', '--quiet-json'], cwd=ROOT, env=env, check=True)
                owner, stranger = client(), client()
                credentials = {'username': 'acceptance_owner', 'password': 'Password123'}
                check(request(owner, base, '/api/account/register', credentials)[0] == 201, 'register')
                check(request(owner, base, '/api/account/register', credentials)[0] == 409, 'duplicate rejected')
                check(request(owner, base, '/api/login', dict(credentials, password='WrongPassword'), form=True)[0] == 401, 'wrong password rejected')
                check(request(owner, base, '/api/login', credentials, form=True)[0] == 200, 'login')

                code, order = request(owner, base, '/api/demo-orders',
                    {'attractionName': '回归测试景点', 'productCode': 'DEMO_ADMISSION', 'quantity': 2})
                check(code == 200 and order['orderStatus'] == 'PAYMENT_PENDING', 'sandbox order created')
                order_path = '/api/demo-orders/' + order['id']
                payment = {'eventId': 'acceptance-payment', 'amount': 2, 'currency': 'CNY'}
                check(request(owner, base, order_path + '/simulate-payment', dict(payment, amount=1))[0] == 400,
                      'sandbox payment rejects mismatched amount')
                code, paid = request(owner, base, order_path + '/simulate-payment', payment)
                check(code == 200 and paid['ticketStatus'] == 'DEMO_ISSUED', 'sandbox payment issues demo ticket')
                code, repeated = request(owner, base, order_path + '/simulate-payment', payment)
                check(code == 200 and repeated['ticketId'] == paid['ticketId'], 'duplicate sandbox payment is idempotent')
                code, refunded = request(owner, base, order_path + '/refund', {})
                check(code == 200 and refunded['ticketStatus'] == 'DEMO_VOIDED', 'sandbox refund voids demo ticket')
                check(request(owner, base, order_path + '/refund', {})[0] == 200, 'sandbox refund is idempotent')
                check(request(stranger, base, order_path)[0] == 401, 'anonymous cannot read orders')
                other = client()
                other_credentials = {'username': 'acceptance_order_other', 'password': 'Password123'}
                check(request(other, base, '/api/account/register', other_credentials)[0] == 201, 'register second order owner')
                check(request(other, base, '/api/login', other_credentials, form=True)[0] == 200, 'login second order owner')
                check(request(other, base, order_path)[0] == 403, 'other account cannot read order')
                check(request(other, base, '/api/demo-orders')[1] == [], 'orders isolated by owner')

                wishes = '/api/wishes'
                wish = {'city': '武汉', 'name': '黄鹤楼'}
                remove_wish = wishes + '?' + urllib.parse.urlencode(wish)
                check(request(stranger, base, wishes)[0] == 401, 'anonymous cannot read wishes')
                check(request(owner, base, wishes, wish, method='PUT')[0] == 200, 'save wish')
                check(request(owner, base, wishes, wish, method='PUT')[0] == 200, 'repeat wish')
                check(request(other, base, wishes) == (200, []), 'wishes isolated by owner')
                check(request(other, base, remove_wish, method='DELETE')[0] == 200,
                      'removing an absent wish is idempotent')
                code, parsed = request(owner, base, '/api/intent/parse', {'text': '杭州两日游，想走得悠闲一点'})
                check(code == 200 and parsed['city'] in ('杭州', '杭州市') and parsed['days'] == 2,
                      'Hangzhou shortcut resolves the city and duration')

                code, failed = request(owner, base, '/api/demo-orders',
                    {'attractionName': '回归测试景点', 'productCode': 'DEMO_ADMISSION', 'quantity': 1})
                failed_path = '/api/demo-orders/' + failed['id']
                check(request(owner, base, failed_path + '/simulate-failure', {})[1]['orderStatus'] == 'PAYMENT_FAILED',
                      'sandbox payment failure persisted')
                check(request(owner, base, failed_path + '/cancel', {})[1]['orderStatus'] == 'CANCELLED',
                      'failed order can be cancelled')
                # A-2：模型购票建议会消耗配额，匿名请求必须在安全层被拒，不能进入控制器。
                check(request(client(), base, '/api/agent/tickets/advice', {})[0] == 401,
                    'anonymous model advice is rejected with 401')

                # ---- L1 编排层与美食 Agent：匿名拦截、intent 校验、真实降级、能力可见 ----
                check(request(client(), base, '/api/agent/invoke',
                    {'intent': 'FOOD_RECOMMEND'})[0] == 401,
                    'anonymous orchestration invoke is rejected with 401')
                check(request(owner, base, '/api/agent/invoke',
                    {'intent': 'NOT_AN_INTENT'})[0] == 400,
                    'unknown intent is rejected with 400')
                source_index = json.loads((ROOT / 'data/attractions_index.json')
                    .read_text(encoding='utf-8'))
                anchor = next(x for x in source_index['attractions']
                    if x.get('coordinateSystem') and x.get('lat') and x.get('lon'))
                code, invoke = request(owner, base, '/api/agent/invoke', {
                    'intent': 'FOOD_RECOMMEND',
                    'context': {'city': anchor.get('city') or '杭州',
                                'mealSlot': 'LUNCH', 'budgetCny': 100,
                                'dietaryFlags': [], 'attractionIds': [anchor['id']]}})
                check(code == 200 and invoke['status'] in {'DEGRADED', 'REFUSED'},
                      'food invoke degrades honestly when map keys are absent')
                check(not invoke['result']['facts'],
                      'no fabricated food POIs without real map data')
                check('schemaVersion' in invoke['result'] and 'usage' in invoke['result'],
                      'orchestration result keeps the contract shape')
                check(any(a['providerId'] == 'builtin.food' for a in invoke['attempts']),
                      'builtin.food is actually invoked through the SPI registry')
                check(any('不可用' in n for n in invoke['result']['notices'])
                      or any('未编造' in n for n in invoke['result']['notices']),
                      'degradation reason is stated in notices')

                # ---- 景点卡：好评高的在前、票价原文透出、没票价不补数字 ----
                code, insp = request(owner, base, '/api/agent/invoke', {
                    'intent': 'CONTENT_INSPIRATION', 'context': {'city': '北京'}})
                picks = []
                if code == 200:
                    for fact in insp['result']['facts']:
                        value = fact.get('value') or {}
                        if value.get('category') == 'INSPIRATION':
                            picks = value.get('items') or []
                check(code == 200 and picks, 'inspiration returns real KB candidates')
                ratings = [float(x['rating']) for x in picks if x.get('rating')]
                check(ratings == sorted(ratings, reverse=True),
                      'attraction candidates are sorted by real rating, highest first')
                check(all('ticket' in x and 'ticketStatus' in x and 'rating' in x
                          for x in picks),
                      'candidates expose rating, ticket text and verification status')
                check(all(x['ticket'] is None for x in picks if not x.get('ticket')),
                      'missing ticket stays null, never filled with free or zero')
                keep_words = ('博物馆', '纪念馆', '旧址', '遗址', '美术馆',
                              '艺术馆', '观景台', '公园', '景区', '古镇')
                noise_words = ('大学', '中学', '小学', '幼儿园', '图书馆', '驾校')
                check(not any(any(w in (x.get('name') or '') for w in noise_words)
                              and not any(k in (x.get('name') or '') for k in keep_words)
                              for x in picks),
                      'high-rated non-tourism POIs are filtered out')
                # 对话页与购票页已并入工作台，渲染断言改读 planner.html
                app_page = (ROOT / 'travel-web/src/features/planner/components/AgentCard.vue').read_text(encoding='utf-8')
                check('票价未核验' in app_page and 'p.channels' in app_page
                      and '好评高的在前' in app_page,
                      'workbench renders rating order, unverified tickets and official links')
                review_hosts = ('www.amap.com', 'ditu.amap.com', 'uri.amap.com',
                                'map.baidu.com', 'api.map.baidu.com')
                review_urls = [x.get('reviewUrl') for x in picks if x.get('reviewUrl')]
                check(review_urls and all(
                          u.startswith('https://') and
                          any(u.startswith('https://' + h + '/')
                              or u.startswith('https://' + h + '?') for h in review_hosts)
                          for u in review_urls),
                      'review links are https and only on official map hosts')
                check(all(x.get('reviewViaSearch') is True for x in picks),
                      'KB candidates link to map search pages, not fabricated review pages')
                picks_json = json.dumps(picks, ensure_ascii=False)
                check('reviewText' not in picks_json and '游客说' not in picks_json
                      and '用户评论' not in picks_json,
                      'service returns no fabricated user review text')
                check('review-toggle' in app_page and 'reviewUrl' in app_page
                      and 'review-panel' in app_page
                      and '评论正文由地图平台提供' in app_page,
                      'workbench opens a review panel with official comment links')
                check('www.amap.com' in app_page and 'map.baidu.com' in app_page
                      and 'new URL(url)' in app_page,
                      'workbench validates review link hosts against an allowlist')
                code, caps = request(client(), base, '/api/agent/capabilities')
                check(code == 200 and any(p['id'] == 'builtin.food'
                                         and p['status'] == 'ACTIVE'
                                         for p in caps['providers']),
                      'builtin.food is visible and ACTIVE in capability negotiation')

                # ---- #7 两轮投票：三位评委 Bean 经注册表被 VoteOrchestrator 调用 ----
                check(request(client(), base, '/api/agent/vote',
                            {'intent': 'DECISION_ADVICE'})[0] == 401,
                      'anonymous vote is rejected with 401')
                check(request(owner, base, '/api/agent/vote', {})[0] == 400,
                      'vote without intent is rejected with 400')
                code, vote = request(owner, base, '/api/agent/vote',
                    {'intent': 'DECISION_ADVICE',
                     'context': {'city': anchor.get('city') or '北京', 'budgetCny': 300}})
                check(code == 200 and vote['status'] == 'OK',
                      'vote produces a winner with three judges')
                check(code == 200 and sorted(vote['judges']) ==
                      ['judge.food', 'judge.parking', 'judge.ticket'],
                      'three judge beans participate through the registry')
                check(code == 200 and vote['candidateSource'] == 'RULES',
                      'candidate plans use the rules fallback when the model key is absent')
                check(code == 200 and any(r['planId'] == vote['result']['winner']
                                          for r in vote['result']['ranking']),
                      'the winner is one of the ranked plans')
                check(code == 200 and any('停车视角暂无专属数据源' in n
                                          for n in vote['notices']),
                      'parking judge surfaces that it has no dedicated data source')
                check(code == 200 and all(r['code'].startswith(('E_VOTE_', 'E_SCHEMA_'))
                                          for r in vote['result']['rejections']),
                      'vote rejections carry only local vote/schema codes, never admission codes')
                vote_serialized = json.dumps(vote)
                check('endpoint' not in vote_serialized and 'authRef' not in vote_serialized
                      and 'api_key' not in vote_serialized.lower(),
                      'vote envelope is sanitized, no endpoint/authRef/credentials')

                # ---- #7b 信息流定案：子 Agent 供料 → 主 Agent 草案 → 评委投票 ----
                code2, vote2 = request(owner, base, '/api/agent/vote',
                    {'intent': 'DECISION_ADVICE',
                     'context': {
                         'city': '北京', 'days': 2,
                         'collectedCards': [
                             {'type': 'places', 'intent': None,
                              'data': [{'name': '八达岭长城'}, {'name': '首都博物馆'}]},
                             {'type': 'envelope', 'intent': 'TICKET_ADVICE',
                              'data': {'ticketGuidance': {
                                  'method': '打开官方入口自行预约或购票，本系统不代下单',
                                  'stockVerified': False,
                                  'channels': [
                                      {'name': '八达岭长城官方购票指引',
                                       'url': 'https://www.badaling.cn/website/pc/index.html',
                                       'note': '官网指引入口'}]}}}]}})
                check(code2 == 200 and vote2['status'] == 'OK',
                      'vote with collected sub-agent facts still produces a winner')
                check(code2 == 200 and vote2['collectedFactCount'] >= 5,
                      'all sub-agent facts are collected for the main agent')
                check(code2 == 200 and vote2['draft']['source'] == 'MAIN_AGENT'
                      and vote2['draft']['destination'] == '北京',
                      'main agent assembles the draft from collected facts')
                check(code2 == 200 and vote2['draft']['dailySchedules'][0]['items']
                      == ['八达岭长城', '首都博物馆'],
                      'draft schedules only real collected attractions, no invented names')
                check(code2 == 200 and vote2['draft']['ticketGuidance']['channels']
                      and vote2['draft']['ticketGuidance']['channels'][0]['url']
                      .startswith('https://'),
                      'draft exposes the official purchase link, not an order action')
                check(code2 == 200 and vote2['draft']['ticketGuidance']['stockVerified'] is False,
                      'draft states that ticket stock is not verified')
                check(code2 == 200 and len(vote2['draft']['dailySchedules']) == 1
                      and vote2['draft']['dayScope']['trimmedDays'] == 1,
                      'vote draft trims unsupported days, no empty placeholder rows')
                check(code2 == 200 and len(vote2['plans']) <= 3,
                      'vote shows at most three candidate plans')

                # ---- #5 基础业务闭环：草案 -> 补问 -> 检查 -> 确认保存 -> 重启重读 ----
                draft_req = {'destination': '杭州', 'departDate': '2026-11-21',
                    'returnDate': '2026-11-22', 'days': 2, 'travelers': 2,
                    'budget': 1000, 'currency': 'CNY', 'preferences': []}
                before = len(request(owner, base, '/api/itineraries')[1])
                code, draft = request(owner, base, '/api/agent/plan', draft_req)
                check(code == 200 and bool(draft['dailySchedules']), 'plan returns a daily draft')
                check(not draft['questions'], 'complete request has no follow-up questions')
                check(all('attractionId' in item and 'source' in item
                          for day in draft['dailySchedules'] for item in day['items']),
                      'draft items carry attraction id and source')
                check(len(request(owner, base, '/api/itineraries')[1]) == before,
                      'generating a draft does not create an itinerary')
                code, missing = request(owner, base, '/api/agent/plan', {'destination': '杭州'})
                fields = {q['field'] for q in missing['questions']}
                check(code == 200 and {'departDate', 'returnDate', 'days', 'travelers', 'budget'} <= fields,
                      'missing fields produce structured follow-up questions')
                code, inverted = request(owner, base, '/api/agent/plan',
                    dict(draft_req, departDate='2026-11-25', returnDate='2026-11-21'))
                check(any(c['code'] == 'RETURN_BEFORE_DEPART' for c in inverted['checks']),
                      'inverted dates are reported in draft checks')
                # 编排层收敛：十堰知识库只有 4 个景点，10 天请求不再刷八行「暂无候选」
                code, long_draft = request(owner, base, '/api/agent/plan',
                    dict(draft_req, destination='十堰', days=10, returnDate='2026-11-30'))
                check(code == 200 and len(long_draft['dailySchedules']) == 2
                      and all(day['items'] for day in long_draft['dailySchedules']),
                      '10-day request renders only the 2 days with real candidates')
                check(code == 200 and any(c['code'] == 'DRAFT_DAYS_TRIMMED'
                                          for c in long_draft['checks']),
                      'trimmed days are explained once, not repeated per empty day')
                check(draft['budgetEstimate']['verdict'] in
                      {'NO_BUDGET', 'EXCEEDS_LIMIT', 'CANNOT_DETERMINE', 'WITHIN_KNOWN_SCOPE'},
                      'draft carries a budget verdict with an explicit verdict code')
                code, payload = request(owner, base, '/api/agent/plan/materialize',
                    {'title': '闭环验收-杭州二日游', 'request': draft_req, 'attractionIds': []})
                check(code == 200 and bool(payload['dailySchedules']),
                      'confirm produces a read-only itinerary payload')
                check(len(request(owner, base, '/api/itineraries')[1]) == before,
                      'materializing a payload still does not create an itinerary')
                code, closure = request(owner, base, '/api/itineraries',
                    {'title': payload['title'], 'plan': payload['plan']})
                check(code == 201, 'confirmed draft creates an itinerary')
                closure_path = '/api/itineraries/' + closure['id']
                code, closure = request(owner, base,
                    closure_path + '/daily?version=' + str(closure['version']),
                    payload['dailySchedules'], method='PUT')
                check(code == 200, 'daily schedules saved using the created version')
                closure_note = payload['dailySchedules'][0]['activities'][0]['note']
                has_traceable_visit = any(
                    'attractionId=' in activity.get('note', '')
                    for day in closure.get('dailySchedules', [])
                    for activity in day.get('activities', [])
                )
                check(has_traceable_visit,
                      'saved attraction activity keeps a traceable attraction id')

                def register_racer(password):
                    return request(client(), base, '/api/account/register',
                        {'username': 'same_concurrent', 'password': password})[0]
                with concurrent.futures.ThreadPoolExecutor(2) as executor:
                    codes = list(executor.map(register_racer, ['Password111', 'Password222']))
                check(sorted(codes) == [201, 409], 'concurrent duplicate: one success, one conflict')
                code, trip = request(owner, base, '/api/itineraries', {'title': 'restart-check'})
                check(code == 201, 'create restart fixture')
                path = '/api/itineraries/' + trip['id']
                check(request(stranger, base, path)[0] == 401, 'anonymous cannot read itinerary')
                code, trip = request(owner, base, path + '/activities?version=1',
                    {'date': '2026-11-21', 'title': '八达岭长城'})
                check(code == 200, 'create activity for ticket registration')
                activity_id = trip['dailySchedules'][0]['activities'][0]['id']
                ticket_path = path + '/activities/' + activity_id + '/ticket-record'
                code, trip = request(owner, base, ticket_path + '?version=2',
                    {'attractionId': 'amap-B000A45467', 'product': '成人门票',
                     'visitDate': '2026-11-21', 'travelers': 2, 'paidTotal': 70}, method='PUT')
                check(code == 200 and trip['dailySchedules'][0]['activities'][0]['ticketRecord']['source']
                    == 'USER_REPORTED', 'ticket registration is explicitly user reported')

                source = json.loads((ROOT / 'data/attractions_index.json').read_text(encoding='utf-8'))
                code, result = request(stranger, base, '/api/attractions?city=' + urllib.parse.quote('杭州'))
                check(code == 200 and result['items'], 'real Hangzhou query')
                item = next(x for x in source['attractions'] if x['id'] == 'osm-node-1218840067')
                code, detail = request(stranger, base, '/api/attractions/' + item['id'])
                check(code == 200 and detail['ticket'] == item['ticket'], 'updated ticket reaches Java detail API')
                check(detail.get('coordinateSystem') == item.get('coordinateSystem'),
                      'coordinateSystem reaches Java detail API for food anchors')
                check(request(owner, base, '/api/logout', {}, method='POST')[0] == 200, 'logout')
                check(request(owner, base, path)[0] == 401, 'logged-out session rejected')
                if persistence == 'json':
                    accounts = json.loads((data / 'accounts.json').read_text(encoding='utf-8'))
                    check(all(x['passwordHash'].startswith('$2') for x in accounts), 'passwords stored as BCrypt')
                else:
                    check(not (data / 'accounts.json').exists(), 'MySQL mode does not create account JSON')
                stop()
                base = start()
                owner = client()
                check(request(owner, base, '/api/login', credentials, form=True)[0] == 200, 'account survives actual process restart')
                code, saved_wishes = request(owner, base, wishes)
                check(code == 200 and len(saved_wishes) == 1
                      and all(saved_wishes[0][key] == value for key, value in wish.items()),
                      'one private wish survives duplicate writes and restart')
                check(request(owner, base, remove_wish, method='DELETE')[0] == 200, 'remove wish')
                check(request(owner, base, order_path)[1]['ticketStatus'] == 'DEMO_VOIDED', 'sandbox refund survives process restart')
                check(request(owner, base, path)[1]['title'] == 'restart-check', 'itinerary survives actual process restart')
                restored = request(owner, base, path)[1]
                record = restored['dailySchedules'][0]['activities'][0]['ticketRecord']
                check(record['source'] == 'USER_REPORTED' and record['paidTotal'] == 70,
                    'ticket registration survives actual process restart without creating expenses')
                check(not restored['expenses'], 'registration does not duplicate expenses')
                restored_closure = request(owner, base, closure_path)[1]
                check(restored_closure['title'] == '闭环验收-杭州二日游',
                      'confirmed draft survives actual process restart')
                check(restored_closure['plan']['departDate'] == '2026-11-21',
                      'draft dates survive actual process restart')
                check(restored_closure['dailySchedules'][0]['activities'][0]['note'] == closure_note,
                      'daily draft content survives restart unchanged')

                check(request(owner, base, path, method='DELETE')[0] == 200, 'delete persisted itinerary')
                stop()
                base = start()
                owner = client()
                request(owner, base, '/api/login', credentials, form=True)
                check(request(owner, base, path)[0] == 404, 'deleted itinerary stays absent after restart')
                check(request(owner, base, wishes) == (200, []), 'removed wish stays absent after restart')
            except Exception:
                log.flush()
                print('SERVER LOG (tail):', flush=True)
                print(Path(log.name).read_text(encoding='utf-8', errors='replace')[-6000:], flush=True)
                raise
            finally:
                stop()
    print('ALL REAL-SERVICE ACCEPTANCE CHECKS PASSED')


if __name__ == '__main__':
    main()
