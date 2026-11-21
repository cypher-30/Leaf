"""F083 single instance, with the packaged exe (two real processes).

Opens Leaf.exe with one PDF, then runs Leaf.exe again with a second PDF. The second process must end by itself within a few
seconds, and the first window must show the second file. Uses a scratch LEAF_DATA_DIR, reads only window titles (no keys,
no screen captures) and stops only the process it started. Refuses to run while the user's own Leaf is open.
Build first: :app-desktop:createDistributable. Run: python -I tools/agent/scenarios/f083_single.py
"""
import csv, datetime, os, pathlib, subprocess, sys, tempfile, time

ROOT = pathlib.Path(__file__).resolve().parents[3]
EXE = ROOT / 'app-desktop' / 'build' / 'compose' / 'binaries' / 'main' / 'app' / 'Leaf' / 'Leaf.exe'
A = ROOT / 'testdata' / 'leaf-test-1-report.pdf'
B = ROOT / 'testdata' / 'leaf-test-2-form.pdf'


def leaf_pids():
    out = subprocess.run(['tasklist', '/FI', 'IMAGENAME eq Leaf.exe', '/FO', 'CSV', '/NH'], capture_output=True, text=True).stdout
    return [int(r[1]) for r in csv.reader(out.splitlines()) if len(r) > 1 and r[0].lower() == 'leaf.exe']


def tree(pid):
    """The launched Leaf.exe and the Leaf.exe it starts (the packaged launcher runs the app in a child process)."""
    ps = "Get-CimInstance Win32_Process -Filter \"Name='Leaf.exe'\" | ForEach-Object { \"$($_.ProcessId) $($_.ParentProcessId)\" }"
    rows = [tuple(map(int, l.split())) for l in subprocess.run(['powershell', '-NoProfile', '-Command', ps], capture_output=True, text=True).stdout.splitlines() if l.strip()]
    return [pid] + [c for c, parent in rows if parent == pid]


def title(pid):
    """The window title of the launched Leaf (read from it or its child); nothing else is read from the screen."""
    for p in tree(pid):
        ps = f'(Get-Process -Id {p} -ErrorAction SilentlyContinue).MainWindowTitle'
        t = subprocess.run(['powershell', '-NoProfile', '-Command', ps], capture_output=True, text=True).stdout.strip()
        if t: return t
    return ''


def wait_for(cond, seconds):
    end = time.time() + seconds
    while time.time() < end:
        v = cond()
        if v: return v
        time.sleep(0.25)
    return None


def record(test_id, ok, note):
    path = ROOT / 'replica' / 'test-results.csv'
    with open(path, 'a', newline='', encoding='utf-8') as f:
        csv.writer(f, quoting=csv.QUOTE_ALL).writerow([test_id, 'F083', 'pass' if ok else 'fail', note, 'tools/agent/scenarios/f083_single.py (packaged exe, two processes)', datetime.date.today().isoformat()])


def main():
    if leaf_pids():
        print('A Leaf is already running (the user\'s own session). Close it first; this check never stops it.'); return 2
    if not EXE.is_file():
        print('Build first: :app-desktop:createDistributable'); return 2
    env = dict(os.environ, LEAF_DATA_DIR=tempfile.mkdtemp(prefix='leaf-f083-'))
    first = subprocess.Popen([str(EXE), str(A)], env=env)
    results = []
    try:
        t1 = wait_for(lambda: (t := title(first.pid)) and 'leaf-test-1-report' in t and t, 30)
        results.append(('T-F083-10', bool(t1), f'first window title: {t1!r}'))
        start = time.time()
        second = subprocess.Popen([str(EXE), str(B)], env=env)
        try:
            second.wait(timeout=15); ended = time.time() - start
        except subprocess.TimeoutExpired:
            ended = None; second.kill()
        results.append(('T-F083-11', ended is not None, f'second launch ended by itself after {ended:.1f} s' if ended is not None else 'second launch kept running (killed by the check)'))
        t2 = wait_for(lambda: (t := title(first.pid)) and 'leaf-test-2-form' in t and t, 15)
        results.append(('T-F083-12', bool(t2), f'first window now shows: {t2!r}'))
        mine = set(tree(first.pid)); running = set(leaf_pids())
        results.append(('T-F083-13', running == mine, f'Leaf processes running: {sorted(running)} (expected only the first launch and its child {sorted(mine)})'))
    finally:
        # stop only what this check started: the first launch and its child
        subprocess.run(['taskkill', '/PID', str(first.pid), '/T', '/F'], capture_output=True); first.wait(10)
    for tid, ok, note in results:
        print(('PASS ' if ok else 'FAIL ') + tid + ': ' + note); record(tid, ok, note)
    return 0 if all(ok for _, ok, _ in results) else 1


if __name__ == '__main__':
    sys.exit(main())
