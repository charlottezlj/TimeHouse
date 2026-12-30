#!/usr/bin/env python3
"""Emulator-only UI regression. Preserves and restores the original app preferences."""
import argparse
import base64
import json
import re
import shlex
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument('--serial', required=True)
parser.add_argument('--adb', default=str(Path.home() / 'Library/Android/sdk/platform-tools/adb'))
parser.add_argument('--output', default='build/qa-20260906')
a = parser.parse_args()
if not a.serial.startswith('emulator-'):
    raise SystemExit('This test only runs on an explicitly selected emulator.')
out = Path(a.output)
out.mkdir(parents=True, exist_ok=True)
pkg = 'com.restartday.fitness'
checks = []

def adb(*args, data=None):
    return subprocess.run([a.adb, '-s', a.serial, *args], input=data,
                          stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True, timeout=30).stdout

def prefs():
    root = ET.fromstring(adb('exec-out', 'run-as', pkg, 'cat', 'shared_prefs/fitness_state.xml'))
    return {x.get('name'): x.text if x.tag == 'string' else x.get('value') for x in root}

def draft():
    return json.loads(prefs().get('workoutDraft') or '{}')

def launch():
    adb('shell', 'am', 'start', '-W', '-n', pkg + '/.app.MainActivity')
    time.sleep(.6)

def stop():
    adb('shell', 'am', 'force-stop', pkg)

def write_state(raw):
    stop()
    adb('shell', 'run-as', pkg, 'mkdir', '-p', 'shared_prefs')
    adb('shell', 'run-as', pkg, 'sh', '-c', shlex.quote('cat > shared_prefs/fitness_state.xml'), data=raw)

def fixture(workout=None, **extras):
    root = ET.Element('map')
    ET.SubElement(root, 'boolean', name='aiEnabled', value='false')
    ET.SubElement(root, 'boolean', name='voiceEnabled', value='false')
    extras.setdefault('records', '[]')
    for key, value in extras.items():
        if isinstance(value, bool):
            ET.SubElement(root, 'boolean', name=key, value=str(value).lower())
        else:
            ET.SubElement(root, 'string', name=key).text = value
    if workout:
        ET.SubElement(root, 'string', name='workoutDraft').text = json.dumps(workout, ensure_ascii=False)
    write_state(ET.tostring(root, encoding='utf-8', xml_declaration=True))
    launch()

def ui():
    result = adb('shell', 'am', 'instrument', '-w',
                 'com.restartday.fitness.qa/.UiSnapshot').decode()
    match = re.search(r'INSTRUMENTATION_RESULT: ui=(\S+)', result)
    if not match:
        raise AssertionError('Snapshot failed: ' + result)
    return ET.fromstring(base64.b64decode(match.group(1)))

def set_field(description, value):
    encoded = base64.b64encode(value.encode('utf-8')).decode()
    result = adb('shell', 'am', 'instrument', '-w', '-e', 'setTextDesc', description,
                 '-e', 'setTextBase64', encoded, 'com.restartday.fitness.qa/.UiSnapshot')
    if b'textSet=1' not in result:
        raise AssertionError('Failed to fill ' + description)

def texts():
    return [n.get('text', '') for n in ui().iter('node')]

def tap(label):
    for attempt in range(5):
        for n in ui().iter('node'):
            if n.get('text') == label or n.get('content-desc') == label:
                x1, y1, x2, y2 = map(int, re.findall(r'-?\d+', n.get('bounds')))
                screen = re.findall(r'(\d+)x(\d+)', adb('shell', 'wm', 'size').decode())[-1]
                if 40 <= y1 < y2 <= int(screen[1]) - 20 and x2 > x1:
                    adb('shell', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2))
                    time.sleep(.2)
                    return
        size = re.findall(r'(\d+)x(\d+)', adb('shell', 'wm', 'size').decode())[-1]
        width, height = map(int, size)
        adb('shell', 'input', 'swipe', str(width//2), str(int(height*.75)),
            str(width//2), str(int(height*.3)), '280')
    raise AssertionError('Missing UI control: ' + label)

def snapshot(name):
    tree = ui()
    ET.ElementTree(tree).write(out / (name + '.xml'), encoding='utf-8')
    (out / (name + '.png')).write_bytes(adb('exec-out', 'screencap', '-p'))

def check(value, label):
    if not value:
        raise AssertionError(label)
    checks.append(label)
    print('PASS ' + label, flush=True)
    (out / 'ui-checks.json').write_text(json.dumps(checks, ensure_ascii=False, indent=2))

stop()
original = adb('exec-out', 'run-as', pkg, 'cat', 'shared_prefs/fitness_state.xml')
original_meals_tar = adb('exec-out', 'run-as', pkg, 'sh', '-c',
                         'if [ -d no_backup/meals ]; then tar -cf - no_backup/meals; fi')
(out/'original-prefs.xml').write_bytes(original)
try: ET.fromstring(original)
except ET.ParseError: original=b'<?xml version="1.0" encoding="utf-8"?><map />'

size_before = adb('shell', 'wm', 'size').decode()
density_before = adb('shell', 'wm', 'density').decode()
font_before = adb('shell', 'settings', 'get', 'system', 'font_scale').decode().strip()
try:
    fixture()
    snapshot('today-home')
    check('查看训练安排' in texts(), 'Home exposes short workout without setup')
    tap('查看训练安排')
    snapshot('workout-preview')
    base = draft()
    check(base['items'] and all(i['id'].startswith('repdb_') for i in base['items']) and not base['active'], 'Offline course generated and persisted before starting')
    check('开始这一练 →' in texts(), 'Start action visible above the exercise list')
    stop(); launch()
    tap('查看训练安排')
    check(draft()['items'] == base['items'], 'Preview survives process restart without regeneration')
    tap('开始这一练 →')
    time.sleep(3.5)
    snapshot('training-work')
    check(draft()['phase'] == 'WORK', 'Count-in enters workout')
    tap('填写实际次数与重量')
    set_field('实际次数与重量', '10 次，5 kg')
    tap('记录并完成本组')
    state = draft()
    check(state['phase'] == 'REST' and state['set'] == 1, 'Completed set enters rest with exact set count')
    adb('shell', 'input', 'keyevent', '3')
    time.sleep(.3)
    paused = draft()
    time.sleep(2)
    launch()
    snapshot('training-paused')
    restored = draft()
    check(restored['elapsed'] == paused['elapsed'] and restored['phaseStart'] == paused['phaseStart'],
          'Background time excluded from total and rest countdown')
    stop(); launch()
    check(draft()['set'] == 1 and draft()['phase'] == 'REST' and '继续训练' in texts(),
          'Killed process restores paused rest and completed set')
    tap('继续训练')
    before = draft()['phaseDuration']
    tap('+20 秒')
    check(draft()['phaseDuration'] == before + 20000, 'Rest extension persists')
    tap('更多')
    tap('结束并保存')
    tap('结束并保存')
    snapshot('training-receipt')
    records = json.loads(prefs()['records'])
    check(any('已做 1/' in t for t in texts()) and '10 次，5 kg' in records[0]['details'][0]['actual'],
          'Receipt preserves manually entered reps and load')
    tap('查看今天的记录')
    check('展开详情' in texts() and not any('组间 ' in t for t in texts()), 'History defaults to summary')
    tap('展开详情')
    check(any('已做 1/' in t for t in texts()) and any('10 次，5 kg' in t for t in texts()),
          'History agrees with partial receipt and preserves actual dose')
    check(len(records) == 1 and sum(int(x.split('|')[1]) for x in records[0]['itemStats']) == 1,
          'Early finish preserves exactly the completed set')
    check(not prefs().get('workoutDraft'), 'Finish clears active checkpoint')
    stop(); launch()
    check(len(json.loads(prefs()['records'])) == 1 and not draft(), 'Restart does not duplicate finished record')
    tap('训练')
    snapshot('today-with-footprint')
    check(any('本周动了 1 天' in x for x in texts()), 'Weekly footprint reflects actual completed work')
    tap('自己安排')
    adb('shell', 'input', 'keyevent', '4')
    time.sleep(.4)
    adb('shell', 'input', 'keyevent', '4')
    time.sleep(.4)
    check('已记录训练' in texts(), 'Android system back returns from custom setup to today')

    # Timed holds must not silently complete while the app is gone.
    hold = dict(base)
    hold['items'] = [dict(base['items'][0], kind='HOLD', hold=30, perSide=True, sets=2)]
    hold.update(active=True, index=0, set=0, phase='WORK', started=int(time.time()*1000),
                elapsed=10000, phaseStart=0, phaseDuration=60000, exerciseStart=0,
                running=True, switched=False, results=[], stats=[])
    fixture(hold)
    check(draft()['phaseDuration'] - draft()['elapsed'] == 50000, 'Timed per-side hold restores remaining seconds')
    tap('继续训练')
    time.sleep(2)
    adb('shell', 'input', 'keyevent', '223')
    for _ in range(50):
        if draft().get('paused'): break
        time.sleep(.1)
    check(draft().get('paused'), 'Screen-off transition reaches paused lifecycle state')
    sleeping = draft()
    time.sleep(2)
    adb('shell', 'input', 'keyevent', '224')
    adb('shell', 'wm', 'dismiss-keyguard')
    launch()
    print('LOCK CHECK', {k: sleeping[k] for k in ('elapsed', 'set', 'phase')},
          {k: draft()[k] for k in ('elapsed', 'set', 'phase')}, flush=True)
    check(draft()['elapsed'] == sleeping['elapsed'] and draft()['set'] == 0,
          'Screen lock freezes hold without falsely completing a set')
    check(draft()['items'][0]['perSide'] is True, 'Per-side prescription survives restore')

    # A near-finished timer must advance exactly once after explicit resume.
    hold.update(elapsed=59900)
    fixture(hold)
    tap('继续训练')
    time.sleep(.5)
    check(draft()['phase'] == 'REST' and draft()['set'] == 1, 'Timed hold completes one set exactly once')
    check(not json.loads(prefs()['records']), 'Intermediate progress is not a completed session record')

    # Waiting after a set is optional, but changing exercises always needs confirmation.
    hold.update(phase='REST', set=1, elapsed=1000, phaseStart=0, phaseDuration=1100)
    fixture(hold, waitBetweenSets=True)
    tap('继续训练')
    time.sleep(.5)
    check(draft()['phase'] == 'PREPARE' and draft()['set'] == 1, 'Wait mode keeps completed set')
    tap('开始这组')
    check(draft()['phase'] == 'COUNT_IN' and draft()['set'] == 1, 'Count-in does not reset set')
    fixture(hold)
    tap('继续训练')
    time.sleep(.4)
    check(draft()['phase'] == 'COUNT_IN', 'Default rest returns to countdown automatically')
    change = dict(hold, items=base['items'], index=1, set=0, running=False,
                  results=['✓ test'], stats=[base['items'][0]['id'] + '|3|1'])
    fixture(change)
    tap('继续训练')
    time.sleep(.5)
    check(draft()['phase'] == 'PREPARE' and draft()['index'] == 1, 'New exercise waits for manual start')

    # A paused course cannot bypass current settings by skipping a movement.
    unsafe = dict(change, index=0, results=[], stats=[], phase='WORK', running=True, phaseDuration=0)
    fixture(unsafe, equipment='')
    tap('继续训练')
    check(draft().get('paused') and '知道了' in texts(), 'Equipment checked again on resume')
    tap('知道了')
    tap('更多')
    tap('跳过这个动作')
    tap('继续下一个')
    check(draft().get('paused') and '知道了' in texts(), 'Skipping cannot bypass equipment checks')
    fixture(unsafe, shoulderPain='SEVERE')
    tap('继续训练')
    check(draft().get('paused') and '请改为轻松训练' in texts(), 'An outdated intensity cannot resume')
    fixture(unsafe)
    tap('继续训练')
    tap('更多')
    tap('跳过这个动作')
    tap('继续下一个')
    check('开始这组' in texts() and draft()['index'] == 1, 'Safe skip previews next movement')
    tap('更多')
    tap('结束并保存')
    tap('结束并保存')
    check(not draft() and not json.loads(prefs()['records']), 'No training credit for zero completed sets')

    routine = dict(version=2, id='qa', name='常练组合', rounds=1, roundRest=30,
                   circuit=False, items=base['items'])
    fixture(routinesV1=json.dumps([routine]))
    tap('训练')
    tap('我的动作组')
    tap('固定到今天')
    tap('今天')
    check('常练组合' in texts() and '查看训练安排' in texts(), 'Pinned routine requires first preview')
    tap('查看训练安排')
    tap('开始这一练 →')
    tap('更多')
    tap('结束并保存')
    tap('结束并保存')
    tap('开始训练')
    check(draft()['phase'] == 'COUNT_IN' and draft()['active'], 'Familiar routine can start in one tap')

    fixture()
    tap('今天休息')
    check(texts().index('＋ 记一餐') < texts().index('恢复今天的安排'), 'Meals first on rest days')
    tap('＋ 记一餐')
    set_field('食物名称', '鸡蛋面')
    tap('午餐')
    tap('记下这餐')
    log = json.loads(prefs()['foodLogs'])
    day = next(iter(log))
    first_meal = log[day]['entries'][0]
    check(first_meal['slot'] == '午餐' and 'kcal' not in first_meal and '未估算营养' in texts(),
          'Food notes work without a nutrition profile and do not invent calories')
    tap('修改')
    set_field('食物名称', '青菜鸡蛋面')
    tap('保存修改')
    tap('＋ 记一餐')
    tap('复制上一餐  ·  青菜鸡蛋面')
    tap('记下这餐')
    check('已记 2 笔' in texts(), 'Edited meal can be copied')
    check('AI 估算今日餐食（2 笔）' in texts(), 'Day meals share one merged AI estimate button')
    tap('删除')
    tap('删除')
    check('已记 1 笔' in texts(), 'Delete removes one meal')
    tap('下一餐吃什么  ·  菜谱库')
    check('下一餐吃什么' in texts(), 'Recipes available without nutrition targets')
    adb('shell', 'input', 'keyevent', '4')
    time.sleep(.4)
    check('已记 1 笔' in texts(), 'Back from recipes does not log a meal')
    tap('回顾')
    check('午餐 · 青菜鸡蛋面' in texts() and any('累计 0 条' in t for t in texts()),
          'Food-only day remains independent')
    check('＋ 补记以前餐食' in texts(), 'Records screen offers meal backfill entry')
    tap('＋ 补记以前餐食')
    tap('晚餐')
    set_field('食物名称', '煎鸡胸 150g')
    tap('记下这餐')
    backfilled = json.loads(prefs()['foodLogs'])
    check(len(backfilled) == 2 and any(k < day for k in backfilled),
          'Backfill stores meal under past date without overwriting today')
    past_day = min(backfilled)
    check(past_day in texts() and '晚餐 · 煎鸡胸 150g' in texts()
          and '＋ 补记这天餐食' in texts(),
          'Backfilled past day renders with its own meal and day-level backfill button')
    old_day = '2020' + day[4:]
    fixture(records=json.dumps(records), foodLogs=json.dumps({day: log[day], old_day: log[day]}))
    tap('回顾')
    timeline = texts()
    check('午餐 · 鸡蛋面' in timeline and any('已做 1/' in t for t in timeline)
          and old_day in timeline and timeline[timeline.index('饮食天数') - 1] == '1',
          'Shared timeline includes both logs, with same month/day in prior years kept separate')
    snapshot('shared-history')
    tap('训练')
    tap('动作库')
    check('器械 · 不限' in texts() and '756 项' in texts() and '新动作库' not in texts(),
          'Default library is the merged offline catalog with equipment filters')
    tap('管理')
    check('新增动作' in texts() and '旧库归档' not in texts() and '素材来源' not in texts(),
          'Library management excludes old archive and credits')
    adb('shell', 'input', 'keyevent', '4')
    time.sleep(.3)
    tap('分类 · 全部')
    tap('背')
    tap('器械 · 不限')
    tap('哑铃')
    tap('确定')
    tap('仅看视频')
    check('哑铃俯身划船' in texts() and '器械 · 哑铃' in texts() and '分类 · 背' in texts()
          and '健身球屈腿' not in texts(), 'Category, equipment and video filters intersect')
    set_field('搜索动作或器械', '无此动作')
    tap('搜索')
    check('0 项' in texts(), 'Keyword combines with filters and gives an empty state')
    tap('重置')
    check('756 项' in texts(), 'One tap clears all filters and search')
    tap('仅看视频')
    check('127 项' in texts(), 'Only video demos in the video filter')
    tap('哑铃俯身划船')
    check('练这个动作' in texts() and not any('复核' in t for t in texts()), 'Video flows directly to training')
    tap('暂停视频')
    check('播放视频' in texts(), 'Video pauses')
    tap('分步图')
    tap('暂停示范')
    check('播放示范' in texts(), 'Bundled step loop pauses')
    snapshot('illustrated-exercise')

    for width in (320, 360, 412):
        for font in ('1.0', '1.3'):
            adb('shell', 'wm', 'density', '480')
            adb('shell', 'wm', 'size', f'{width*3}x{width*6}')
            adb('shell', 'settings', 'put', 'system', 'font_scale', font)
            fixture()
            label = f'{width}dp-{font}'
            snapshot(label + '-home')
            tap('查看训练安排')
            snapshot(label + '-preview')
            check('开始这一练 →' in texts(), label + ' start action visible')
            tap('开始这一练 →')
            tap('跳过倒数')
            snapshot(label + '-session')
            tree = ui()
            bounds = {n.get('text'): list(map(int, re.findall(r'-?\d+', n.get('bounds'))))
                      for n in tree.iter('node') if n.get('text')}
            pause, done = bounds['暂停'], bounds['完成本组']
            check('本组用时' in bounds and '本组目标' in bounds and
                  min(pause[3]-pause[1], done[3]-done[1]) >= 48*3 and done[0]-pause[2] >= 8*3,
                  label + ' timer and target visible, controls at least 48dp with 8dp gap')
    print('ALL UI CHECKS PASSED', flush=True)
except Exception:
    snapshot('failure')
    print(texts()[:40], flush=True)
    raise
finally:
    size_override = re.search(r'Override size: (\d+x\d+)', size_before)
    density_override = re.search(r'Override density: (\d+)', density_before)
    adb('shell', 'wm', 'size', size_override.group(1) if size_override else 'reset')
    adb('shell', 'wm', 'density', density_override.group(1) if density_override else 'reset')
    if font_before == 'null':
        adb('shell', 'settings', 'delete', 'system', 'font_scale')
    else:
        adb('shell', 'settings', 'put', 'system', 'font_scale', font_before)
    stop()
    adb('shell', 'run-as', pkg, 'rm', '-rf', 'no_backup/meals')
    if original_meals_tar:
        adb('shell', 'run-as', pkg, 'tar', '-xf', '-', data=original_meals_tar)
    write_state(original)
    launch()
    print('Original emulator preferences restored.', flush=True)
