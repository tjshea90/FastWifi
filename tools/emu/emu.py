#!/usr/bin/env python3
"""Fast Wi-Fi on Android emulators (GitHub Actions, .github/workflows/emu.yml). `emu.py tablet` or `emu.py phone`, with old.apk, new.apk,
classes/ (PretendPhone) and dead.jar (DeadLinks as dex) in the current directory. Pictures and logs go to out/."""
import os, re, subprocess, sys, time

A = 'abcdefghjkmn'  # a code of 1.0
PKG = 'com.tj.fastwifi'
fails = []
n = 0


def sh(cmd, t=60):
    try:
        r = subprocess.run(['adb', 'shell', cmd], capture_output=True, timeout=t)
        return (r.stdout + r.stderr).decode('utf-8', 'replace').replace('\r', '')
    except subprocess.TimeoutExpired:
        return '(timeout)'


def yes(ok, what):
    global n
    n += 1
    print(('ok   ' if ok else 'FAIL ') + what, flush=True)
    if not ok:
        fails.append(what)
    return ok


def ui():
    for _ in range(4):
        sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml >/dev/null 2>&1', 40)
        x = sh('cat /sdcard/u.xml')
        if '<node' in x:
            out = []
            for m in re.finditer(r'<node [^>]*>', x):
                a = dict(re.findall(r'([\w-]+)="([^"]*)"', m.group(0)))
                b = [int(v) for v in re.findall(r'\d+', a.get('bounds', ''))]
                t = a.get('text', '') or a.get('content-desc', '')
                out.append((t.replace('&#10;', '\n').replace('&quot;', '"').replace('&amp;', '&'), a.get('content-desc', ''), a.get('class', ''), b))
            return out
        time.sleep(1)
    return []


def words():
    return '\n'.join(t for t, _, _, _ in ui() if t)


def tap(label, tries=6):
    for i in range(tries):
        for t, d, c, b in ui():
            if len(b) == 4 and (t == label or d == label):
                sh('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
                time.sleep(1.5)
                return True
        if i >= 1:
            sh('input swipe 300 700 300 350 300')
        time.sleep(1)
    shot('missing')
    print('no "%s" on the screen:\n%s' % (label, words()), flush=True)
    fails.append('no button ' + label)
    return False


def wait(text, secs, every=2):
    t0 = time.time()
    s = ''
    while time.time() - t0 < secs:
        s = words()
        if text in s:
            return time.time() - t0
        time.sleep(every)
    print('--- waited %d s for "%s"; the screen says:\n%s\n---' % (secs, text, s), flush=True)
    return None


pic = 0


def shot(name):
    global pic
    pic += 1
    os.makedirs('out', exist_ok=True)
    with open('out/%02d-%s.png' % (pic, name), 'wb') as f:
        f.write(subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True, timeout=60).stdout)


def install(apk):
    r = subprocess.run(['adb', 'install', '-r', '-g', apk], capture_output=True, timeout=180)
    s = (r.stdout + r.stderr).decode()
    print('install', apk, s.strip()[-200:], flush=True)
    return 'Success' in s


def version():
    m = re.search(r'versionName=(\S+)', sh('dumpsys package ' + PKG))
    return m.group(1) if m else '?'


def prefs():
    return sh('cat /data/data/%s/shared_prefs/fastwifi.xml' % PKG)


def open_app():
    sh('am start -W -n %s/.MainActivity' % PKG)
    time.sleep(2)


def cpu(thread):
    """Processor time (ms) of the app's threads of this name."""
    pid = sh('pidof ' + PKG).strip().split(' ')[0]
    ms = 0
    for line in sh('cat /proc/%s/task/*/stat' % pid).split('\n'):
        i, j = line.find('('), line.rfind(')')
        if i > 0 and line[i + 1:j] == thread:
            f = line[j + 1:].split()
            ms += (int(f[11]) + int(f[12])) * 10
    return ms


# ---------------------------------------------------------------------------------------------- the tablet

phone = None


def phone_on(code):
    global phone
    phone_off()
    phone = subprocess.Popen(['java', '-cp', 'classes', 'com.tj.fastwifi.PretendPhone', code, 'phone.txt'], stdout=open('out/phone.log', 'ab'),
                             stderr=subprocess.STDOUT)
    time.sleep(1.5)


def phone_off():
    global phone
    if phone:
        phone.kill()
        phone.wait()
        phone = None


def relay():
    try:
        return dict(p.split('=') for p in open('phone.txt').read().split() if '=' in p)
    except OSError:
        return {}


HOSTAPD = '/data/vendor/wifi/hostapd/hostapd.conf'


def air(ssid, pw):
    """The emulator's pretend access point becomes this network (None: gone)."""
    sh('setprop ctl.stop emu_hostapd; setprop ctl.stop vendor.emu_hostapd; pkill hostapd')
    time.sleep(1)
    if ssid is None:
        return
    c = ORIG
    c = '\n'.join(l for l in c.split('\n') if not re.match(r'(ssid|wpa|wpa_passphrase|wpa_key_mgmt|rsn_pairwise|auth_algs)=', l.strip()))
    c += '\nssid=%s\nwpa=2\nwpa_key_mgmt=WPA-PSK\nrsn_pairwise=CCMP\nwpa_passphrase=%s\n' % (ssid, pw)
    open('hostapd.conf', 'w').write(c)
    subprocess.run(['adb', 'push', 'hostapd.conf', '/data/local/tmp/h.conf'], capture_output=True)
    sh('cat /data/local/tmp/h.conf > ' + HOSTAPD)
    sh('setprop ctl.start emu_hostapd; setprop ctl.start vendor.emu_hostapd')
    time.sleep(1)


def wifi():
    m = re.search(r'mWifiInfo SSID: ([^,]*),', sh('dumpsys wifi | grep -m1 "mWifiInfo SSID"'))
    return m.group(1) if m else '?'


def suggested():
    s = sh('dumpsys wifi')
    i = s.find('Dump of WifiNetworkSuggestionsManager')
    return s[i:i + 6000] if i >= 0 else ''


def internet():
    return 'HTTP/1.' in sh("printf 'GET / HTTP/1.0\\r\\nHost: example.com\\r\\n\\r\\n' | timeout 15 nc example.com 80 | head -3", 30)


def look():
    print(sh('getprop ro.build.version.release; id; ip addr | grep inet; ip rule | head -30; ip route show table all | grep default; ls -la /data/vendor/wifi/hostapd '
             '/data/vendor/var/run/netns /var/run/netns; cat ' + HOSTAPD + '; ps -A -o USER,PID,NAME,ARGS | grep -i -E "hostapd|dhcp|supplicant|netmgr|ipv6proxy"; '
             'getprop | grep -i -E "hostapd|wifi"; ls /vendor/bin | tr "\\n" " "; cmd wifi 2>&1 | head -40'), flush=True)


if __name__ == '__main__':
    os.makedirs('out', exist_ok=True)
    what = sys.argv[1]
    if what == 'look':
        look()
