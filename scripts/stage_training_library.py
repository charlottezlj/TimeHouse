"""Build-only licensed offline content. Never publish the archives or generated resources separately."""
import argparse
import csv
import hashlib
import io
import json
import re
import subprocess
from pathlib import Path
from zipfile import ZipFile

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / 'scripts/data'
CACHE = ROOT / 'build/catalog-cache'


def source(repo, revision, expected):
    CACHE.mkdir(exist_ok=True, parents=True)
    path = CACHE / (revision + '.zip')
    if not path.exists():
        temp = path.with_suffix('.tmp')
        subprocess.run(['curl', '--fail', '--location', '--retry', '3', '--max-time', '180',
                        '--output', str(temp), f'https://codeload.github.com/{repo}/zip/{revision}'], check=True)
        temp.replace(path)
    archive = ZipFile(path)
    # GitHub can recompress an archive. Check all paths and uncompressed bytes.
    digest = hashlib.sha256()
    for name in sorted(archive.namelist()):
        if not name.endswith('/'):
            digest.update(name.encode() + b'\0' + hashlib.sha256(archive.read(name)).digest())
    if digest.hexdigest() != expected:
        raise ValueError(f'Unexpected {repo} contents in {path}')
    prefix = repo.split('/')[1] + '-' + revision + '/'
    return lambda name: archive.read(prefix + name)


REGIONS = dict(upper_legs='腿', lower_legs='腿', upper_arms='手臂', lower_arms='手臂', back='背',
               shoulders='肩', core='核心', chest='胸', full_body='全身')
MUSCLES = dict(gluteus_maximus='臀大肌', quadriceps='股四头肌', pectoralis_major='胸大肌', latissimus_dorsi='背阔肌',
               anterior_deltoid='三角肌前束', rectus_abdominis='腹直肌', hamstrings='腘绳肌', triceps_brachii='肱三头肌',
               erector_spinae='竖脊肌', biceps_brachii='肱二头肌', obliques='腹斜肌', lateral_deltoid='三角肌中束',
               hip_flexors='髋屈肌', trapezius='斜方肌', rhomboids='菱形肌', gastrocnemius='腓肠肌',
               gluteus_medius='臀中肌', adductors='内收肌', transverse_abdominis='腹横肌', posterior_deltoid='三角肌后束',
               forearm_flexors='前臂屈肌', brachialis='肱肌', soleus='比目鱼肌', abductors='外展肌',
               forearm_extensors='前臂伸肌', brachioradialis='肱桡肌', infraspinatus_teres_minor='冈下肌与小圆肌',
               tibialis_anterior='胫骨前肌', quadratus_lumborum='腰方肌', serratus_anterior='前锯肌',
               supraspinatus='冈上肌', forearms='前臂肌群')
VIDEO_REGION = {k: region for region, keys in {
    '胸': 'chest', '背': 'thoracic traps upperBack middleBack lowerBack lats', '肩': 'shoulders rotatorCuff rearDelts',
    '手臂': 'forearm palmar biceps triceps', '核心': 'abs obliques', '颈': 'neck', '臀': 'glutes',
    '腿': 'calves tibialis hipFlexors itBand adductors abductors hamstrings quads plantar', '有氧': 'cardio'
}.items() for k in keys.split()}
GEAR = dict(dumbbell='哑铃', bodyweight='自重', bench='平板训练凳', roller='泡沫轴', lacrosse='筋膜球',
            cable='固定器械', machine='固定器械', ball='瑜伽球', plate='杠铃片', barbell='杠铃')


def pose_loop(frames):
    """Wrap two existing opaque VP8 frames in a WebP animation without re-encoding."""
    def chunk(tag, data):
        return tag + len(data).to_bytes(4, 'little') + data + bytes(len(data) % 2)

    size = (512 - 1).to_bytes(3, 'little') * 2
    header = chunk(b'VP8X', bytes([2, 0, 0, 0]) + size) + chunk(b'ANIM', bytes(6))
    frame_info = bytes(6) + size + (1050).to_bytes(3, 'little') + bytes([2])
    assert all(f[:4] == b'RIFF' and f[8:16] == b'WEBPVP8 ' for f in frames)
    return chunk(b'RIFF', b'WEBP' + header + b''.join(chunk(b'ANMF', frame_info + f[12:]) for f in frames))


def build(raw):
    rep = source('RepDB/exercise-dataset', '240f80216db18050f19d9cd8402ca126476d2b96',
                 '6e4b5a23e2c9a59f6e1f91d7aa19258c15718ce0d5d399851b52cefa48b19b3a')
    video = source('namnq/workout-free-videos', '723c84faac2cb6e09c3d3efda4e2b64753c3bd29',
                   'e2403f58150cfd6a7465982e40641c8c668678f803f0693c79e93172b76b63d4')
    raw.mkdir(exist_ok=True, parents=True)
    (raw / 'catalog_credits.txt').write_bytes(rep('LICENSE-DATA.md') + b'\n\nWorkout Free Videos\n' + video('LICENSE'))
    cues = json.loads((DATA / 'repdb_cues.json').read_text(encoding='utf8'))
    with (DATA / 'repdb_zh.tsv').open(encoding='utf8') as f:
        localized = {r['id']: r for r in csv.DictReader(f, delimiter='\t')}
    rows = {}
    for e in json.loads(rep('exercises.json'))['exercises']:
        slug = e['id']
        cfg = localized.pop(slug)
        cue = cues[cfg['动作要点']]
        muscles = e.get('primary_muscles', [])
        regions = [REGIONS[e['body_part']]]
        if e['category'] == 'cardio':
            regions.insert(0, '有氧')
        if any(m.startswith('gluteus') for m in muscles):
            regions.append('臀')
        poses = e['images']['flat']
        keys = ['main'] if 'main' in poses else ['start', 'peak']
        assert set(keys) == set(poses) and all(poses[k] == f'images/flat/{slug}-{k}.webp' for k in keys)
        media = 'guide_' + slug.replace('-', '_')
        frames = [rep(poses[k]) for k in keys]
        assert all(Image.open(io.BytesIO(f)).size == (512, 512) for f in frames), slug
        data = frames[0] if len(keys) == 1 else pose_loop(frames)
        (raw / (media + '.webp')).write_bytes(data)
        rows[slug] = dict(id='repdb_' + slug, media=media, poses=len(keys), name=cfg['中文名'], en=e['name_en'],
                          equipment=cfg['器械'].split('/'), requires=cfg['必备支撑'].split('/') if cfg['必备支撑'] else [],
                          regions=regions, primary=[MUSCLES[m] for m in muscles], difficulty=e['difficulty'],
                          secondary=[MUSCLES[m] for m in e.get('secondary_muscles', [])],
                          timed=cfg['计量'] == '秒', side=cfg['每侧'] == '1', auto=cfg['自动编排'] == '1',
                          original=e['instructions_en'], **cue)
    assert not localized and len(rows) == 708
    links = json.loads((DATA / 'workout_video_links.json').read_text())
    assert len(set(links.values())) == len(links) and set(links.values()) <= rows.keys()
    for e in json.loads(video('data/exercises.json')):
        slug = e['slug']
        zh = e['translations']['zh']
        clip = video(e['video']['path'])
        assert hashlib.sha256(clip).hexdigest() == e['video']['sha256']
        stem = 'clip_' + slug.replace('-', '_')
        path = raw / (stem + '.mp4')
        path.write_bytes(clip)
        if slug in links:
            row = rows[links.pop(slug)]
        else:
            # Variants without an exact illustration stay separate. Use a still from the actual clip.
            gear = [GEAR[g] for g in e['equipment']]
            if gear[0] == '平板训练凳':
                gear.insert(0, '自重')
            if 'incline-bench' in slug:
                gear[-1] = '上斜训练凳'
            if slug == 'smith-machine-deadlift':
                gear = ['史密斯机']
            if slug == 'neck-tiger-tail':
                gear = ['按摩棒']
            media = 'cover_' + slug.replace('-', '_')
            subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-ss', '1', '-i', str(path),
                            '-frames:v', '1', '-vf', 'scale=640:360', str(raw / (media + '.jpg'))], check=True)
            row = dict(id='workout_' + slug, media=media, poses=0, name=zh['name'], en=e['name'],
                       equipment=gear[:1], requires=gear[1:], regions=[VIDEO_REGION[e['primaryMuscle']]],
                       primary=[], secondary=[], difficulty=e['level'], pattern='辅助', load='MMM', auto=False,
                       timed=e['type'] in ('mobility', 'recovery') or 'rolling' in slug or 'carry' in slug,
                       side=slug in VIDEO_SIDES, original=[])
            rows[row['id']] = row
        row.update(video=stem, steps=zh['cues'])
        row['load'] = ''.join('H' if joint in e['jointStress'] else value
                              for joint, value in zip(('shoulder', 'lowBack', 'knee'), row['load']))
    assert not links
    (raw / 'training_catalog.json').write_text(json.dumps(list(rows.values()), ensure_ascii=False), encoding='utf8')
    check(lambda name: (raw / name).read_bytes())


VIDEO_SIDES = set("""cable-internal-rotation bench-supported-dumbbell-external-rotation
tall-kneeling-cable-lift tall-kneeling-cable-chop split-stance-cable-lift side-plank-with-hip-dip
low-wood-chop curtsy-lunge alternating-lateral-lunge-with-overhead-reach cable-hip-adduction cable-hip-abduction
knee-break-ankle-mobilization cradle-walk fire-hydrant-circles kneeling-posterior-hip-capsule-mobilization
cradle-walk-to-forward-lunge quadruped-extension-rotation adductor-foam-rolling foam-rolling-anterior-calf
foam-rolling-hip-flexor hip-flexor-lacrosse-ball it-band-foam-rolling palmar-fascia-lacrosse-ball
plantar-fascia-lacrosse-ball""".split())


def check(read):
    rows = json.loads(read('training_catalog.json'))
    assert len(set(r['id'] for r in rows)) == len(rows) == 756
    assert len(set(r['name'] for r in rows)) == len(rows)
    assert sum(r['poses'] == 2 for r in rows) == 523 and sum(r['poses'] == 1 for r in rows) == 185
    assert len({r['video'] for r in rows if 'video' in r}) == 127
    for r in rows:
        assert r['equipment'] and r['steps'] and r['regions'] and re.fullmatch('[LMH]{3}', r['load'])
        assert all(v and v == v.strip() for v in r['equipment'] + r['requires']), r['name']
        assert not r['auto'] or r['difficulty'] != 'advanced'
        image = Image.open(io.BytesIO(read(r['media'] + ('.webp' if r['poses'] else '.jpg'))))
        count = getattr(image, "n_frames", 1)
        assert count == max(1, r['poses']), r['name']
        for i in range(count):
            image.seek(i)
            image.load()
        if 'video' in r:
            assert read(r['video'] + '.mp4')[4:8] == b'ftyp'
    print(f"Offline training library: {len(rows)} illustrated, 127 videos, {sum(r['auto'] for r in rows)} automatic")


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument('--stage', type=Path)
    group.add_argument('--check-apk', type=Path)
    args = parser.parse_args()
    if args.stage:
        build(args.stage / 'raw')
    else:
        with ZipFile(args.check_apk) as apk:
            check(lambda name: apk.read('res/raw/' + name))
            assert not any(n.startswith('assets/motion_candidates/') for n in apk.namelist())
