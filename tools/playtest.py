"""Runs game test phases side by side: python tools/playtest.py guns:ak47 rules bench ...
A leading + also loads copies of the mods in build/testmods. Each phase gets its own folder build/run/<phase>, screenshots included. GAMES=3 run at once; Xaero's world map hangs the test tool when leaving a world, keep it out of testmods."""
import json, os, shutil, subprocess, sys, time
from concurrent.futures import ThreadPoolExecutor
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__))); os.chdir(root)
subprocess.run('gradle dumpTest --console=plain -q', shell=True, check=True)
c = json.load(open('build/playtest.json'))
def run(phase):
    d = os.path.join(root, 'build', 'run', phase.replace('+', 'mods_', 1 if phase[0] == '+' else 0).replace(':', '_').replace(',', '+')); shots = os.path.join(d, 'screenshots')
    os.makedirs(d, exist_ok=True); shutil.rmtree(shots, ignore_errors=True)
    if phase[0] == '+': shutil.rmtree(os.path.join(d, 'mods'), ignore_errors=True); shutil.copytree(os.environ.get('TESTMODS', 'build/testmods'), os.path.join(d, 'mods'), dirs_exist_ok=True); phase = phase[1:]
    import glob
    for old in glob.glob(os.path.join(d, 'mods', 'woodfarm-*.jar')): os.remove(old) # never test yesterday's jar
    cp = c['cp']
    if os.environ.get('JAR'): # the finished jar instead of the freshly compiled classes
        cp = [p for p in cp if not (os.path.join(root, 'build').lower() in p.lower() and os.path.basename(p) in ('main', 'client'))]; print('left out', len(c['cp']) - len(cp)); os.makedirs(os.path.join(d, 'mods'), exist_ok=True); shutil.copy(os.environ['JAR'], os.path.join(d, 'mods'))
    jvm = [a.replace(c['dir'], d).replace('@build', '@' + os.path.join(root, 'build')).replace('@' + d, '@' + c['dir']) for a in c['jvm']]
    with open(os.path.join(d, 'arg.txt'), 'w', encoding='utf-8') as f: f.write('-cp\n"' + os.pathsep.join(cp).replace('\\', '\\\\') + '"\n')
    t = time.time()
    with open(os.path.join(d, 'out.log'), 'w') as log:
        game = subprocess.Popen([c['java'], '@' + os.path.join(d, 'arg.txt'), *jvm, '-Dwoodfarm.test=' + phase, c['main'], *c['args']], cwd=d, stdout=log, stderr=subprocess.STDOUT)
        try: code = game.wait(int(os.environ.get('LIMIT', 120)))
        except subprocess.TimeoutExpired: # what was it waiting for?
            with open(os.path.join(d, 'hang.txt'), 'w') as f: subprocess.run([os.path.join(os.path.dirname(c['java']), 'jstack'), str(game.pid)], stdout=f, stderr=subprocess.STDOUT)
            game.kill(); game.wait(); code = 'timeout, see hang.txt'
    text = open(os.path.join(d, 'out.log'), errors='replace').read()
    return phase, code, time.time() - t, [l[l.find('FAIL ') if 'FAIL ' in l else l.find('PASS '):] for l in text.splitlines() if 'PASS ' in l or 'FAIL ' in l], [l for l in text.splitlines() if ('Exception' in l or 'Error' in l) and 'jna' not in l and 'DEBUG' not in l][:6], d
with ThreadPoolExecutor(int(os.environ.get('GAMES', 3))) as ex:
    for phase, code, dt, checks, errs, d in ex.map(run, sys.argv[1:]):
        print(f'== {phase}: exit {code}, {dt:.0f} s, {d}'); print('\n'.join(checks + (errs if code and not any('FAIL' in c for c in checks) else [])))
