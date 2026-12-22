#!/usr/bin/env python3
"""Fast Wi-Fi on Android emulators (GitHub Actions, .github/workflows/emu.yml). `emu.py tablet` (`emu.py tablet later`: back to the first phone after
more than ten minutes, nothing touched; `emu.py tablet both`: 1.0.3 with two phones, to compare) or `emu.py phone`, with old.apk, new.apk,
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
    s = sh('CLASSPATH=/data/local/tmp/dead.jar app_process /system/bin com.tj.fastwifi.WebPage example.com', 40)
    if 'HTTP/1.' not in s:
        print('     web page: ' + s.strip()[-400:])
    return 'HTTP/1.' in s


def look():
    print(sh('getprop ro.build.version.release; id; ip addr | grep inet; ip rule | head -30; ip route show table all | grep default; ls -la /data/vendor/wifi/hostapd '
             '/data/vendor/var/run/netns /var/run/netns; cat ' + HOSTAPD + '; ps -A -o USER,PID,NAME,ARGS | grep -i -E "hostapd|dhcp|supplicant|netmgr|ipv6proxy"; '
             'getprop | grep -i -E "hostapd|wifi"; ls /vendor/bin | tr "\\n" " "; cmd wifi 2>&1 | head -40'), flush=True)



OLD_NET = 'DIRECT-FW-FastWifi'
B = 'a4mp343cg26eqsv'  # a code of 1.1: network DIRECT-FW-FastWifi-sv
C = 'npqrstuvwxyz'  # another phone with a code of 1.0
ORIG = ''


def net(code):
    return OLD_NET + '-' + code[13:] if len(code) == 15 else OLD_NET


def go_to(code):
    """The user leaves one phone and turns Fast Wi-Fi on on another: its own network, its relay. Nothing is touched on the tablet."""
    phone_off()
    air(None, None)
    for _ in range(20):  # the tablet notices that the network has gone
        if 'state: CONNECTED' not in sh('dumpsys connectivity | grep -A3 "WIFI\\["').replace('CONNECTED/CONNECTED', 'state: CONNECTED'):
            break
        time.sleep(1)
    phone_on(code)
    air(net(code), code)


def boxes():
    return [b for t, d, c, b in ui() if c == 'android.widget.EditText']


def fill(i, s):
    b = boxes()[i]
    sh('input tap %d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
    time.sleep(0.7)
    sh('input keyevent 123')
    for _ in range(2):
        sh('input keyevent ' + ' '.join(['67'] * 12))
    sh("input text '%s'" % s)
    time.sleep(0.5)


def carried(what):
    a = relay()
    got = internet()
    time.sleep(1.2)  # PretendPhone writes its numbers twice a second
    b = relay()
    yes(got and int(b.get('up', 0)) > int(a.get('up', 0)), '%s: a web page comes through this phone (%s -> %s)' % (what, a.get('down'), b.get('down')))


def crashes():
    s = sh('logcat -d -b crash')
    mine = 'Process: ' + PKG in s or 'pid: ' in s and '>>> ' + PKG in s  # (the helpers here are of the same package, but not the app)
    print('     crash log: %d lines; processes: %s' % (s.count('\n'), sorted(set(re.findall(r'Process: (\S+?),|>>> (\S+)', s)))))
    yes(not mine, 'no crash of the app' + (':\n' + s[-6000:] if mine else ''))


def quiet(thread, secs, most):
    a = cpu(thread)
    time.sleep(secs)
    pc = (cpu(thread) - a) / (secs * 10.0)
    return pc, pc <= most


def tablet():
    global ORIG
    ORIG = sh('cat ' + HOSTAPD)
    sh('svc data disable; settings put system screen_off_timeout 1800000; settings put secure show_ime_with_hard_keyboard 0')
    # a phone's own network leads nowhere but to the phone
    sh('iptables -I OUTPUT -o wlan0 ! -d 10.0.2.0/24 -j DROP; ip6tables -I OUTPUT -o wlan0 -j DROP')
    yes(install('old.apk'), 'version %s installed' % version())
    subprocess.run(['adb', 'push', 'dead.jar', '/data/local/tmp/dead.jar'], capture_output=True)
    sh('appops set %s ACTIVATE_VPN allow' % PKG)
    open_app()
    tap('This is the tablet')
    fill(0, A)
    sh('input keyevent 111')
    go_to(A)
    sh('svc wifi disable')  # Android lets go of the emulator's own network
    time.sleep(3)
    sh('svc wifi enable')
    tap('Turn on')
    sh('cmd wifi network-suggestions-set-user-approved %s yes' % PKG)
    t = wait('On:', 150)
    if not yes(t is not None, '1.0.3 with one phone: on after %s s, Wi-Fi %s' % (t and round(t), wifi())):
        print(sh('dumpsys wifi | grep -A40 "WifiConnectivityManager - Log Begin" | tail -40; ps -A | grep hostapd; dumpsys wifi | grep -i -E "ephemeral|DIRECT" | tail -30'))
    carried('1.0.3')
    shot('old')
    if 'both' in sys.argv:
        print('--- 1.0.3 and a second phone: its code typed over the first one')
        go_to(C)
        open_app()
        fill(0, C)
        sh('input keyevent 111')
        tap('Save the code')
        t = wait('On:', 100)
        print('     1.0.3 gets to the second phone by itself: %s; Wi-Fi %s' % (t, wifi()))
        sh('svc wifi disable')
        time.sleep(4)
        sh('svc wifi enable')
        t = wait('On:', 100)
        print("     after the tablet's Wi-Fi was switched off and on: %s; Wi-Fi %s" % (t and round(t), wifi()))
        go_to(A)
        fill(0, A)
        sh('input keyevent 111')
        tap('Save the code')
        sh('svc wifi disable')
        time.sleep(4)
        sh('svc wifi enable')
        yes(wait('On:', 120) is not None, '1.0.3 is back on the first phone')
    before = suggested()

    print('--- the update')
    sh('input keyevent 3')
    yes(install('new.apk'), 'version %s installed over it' % version())
    time.sleep(25)
    carried('updated, the app not opened')
    yes(before.count('SSID') == suggested().count('SSID') and OLD_NET in suggested(), 'Android still has the same suggested network')
    open_app()
    t = wait('goes through Phone 1', 60)
    yes(t is not None, 'the paired phone is still paired: %s' % words().split('\n')[1:3])
    shot('updated')

    print('--- a second phone')
    tap('Add a phone')
    fill(0, B[:14] + 'w')
    tap('Save')
    yes('mistyped' in words(), 'a mistyped code is refused')
    shot('mistyped')
    fill(0, B)
    fill(1, 'Work')
    tap('Save')
    s = words()
    yes('Work' in s and 'Phone 1' in s, 'both phones are saved')
    yes('goes through Phone 1' in s, 'the one in use stays in use')
    shot('two')
    carried('after adding a phone')
    print(suggested()[:1500])
    for i, code in enumerate([B, A, B]):
        name = 'Work' if code == B else 'Phone 1'
        if i == 1 and 'later' in sys.argv:
            print('     eleven minutes with ' + name.replace('Phone 1', 'the other phone'))
            time.sleep(660)
        go_to(code)
        if i == 1 and 'later' not in sys.argv:  # Android 10: a network without internet of its own is left out for ten minutes
            t = wait('switch this tablet\'s Wi-Fi off and on', 30)
            yes(t is not None, 'back within ten minutes: the screen says what to do')
            shot('back-soon')
            sh('svc wifi disable')
            time.sleep(4)
            sh('svc wifi enable')
        t = wait('goes through ' + name, 150)
        if yes(t is not None, 'phone changed to %s: on after %s s, Wi-Fi %s' % (name, t and round(t), wifi())):
            carried(name)
        else:
            print(sh('dumpsys wifi | grep -i -E "Ignoring|suggestion candidate|Temporarily|DIRECT" | tail -40'))
        if i == 0:
            shot('work')
        if i == 1 and 'later' in sys.argv:
            crashes()
            return
    time.sleep(20)
    pc, ok = quiet('fast-engine', 15, 3)
    yes(ok, "the tablet's engine rests: %.1f %% of a core" % pc)

    print('--- a phone that is not saved, on the hotspot of a saved one')
    phone_on(C)
    # The tablet does not ask by itself (that would cost battery): it notices at the first connection. By address: a relay that does not know the
    # code says so to a connection, but leaves a question for a name (a datagram) unanswered, and Android may have forgotten the name by now.
    print('     ' + sh('CLASSPATH=/data/local/tmp/dead.jar timeout 8 app_process /system/bin com.tj.fastwifi.WebPage 1.1.1.1', 15).strip())
    t = wait('none of the saved ones', 90)
    yes(t is not None, 'the tablet says so')
    shot('stranger')
    phone_on(B)
    tap('\u2713 Work')
    yes(wait('goes through Work', 60) is not None, 'and goes on when the right phone is there')
    print('--- removed while in use')
    tap('Edit Work')
    shot('edit')
    tap('Remove')
    tap('Remove')
    time.sleep(3)
    s = words()
    yes('Work' not in s and 'goes through' not in s, 'the removed phone is not used any more')
    yes(B not in prefs(), 'and its code is gone')
    shot('removed')
    go_to(A)
    yes(wait('goes through Phone 1', 150) is not None, 'the other phone still works')
    tap('Turn off')
    time.sleep(2)
    yes('Off.' in words(), 'off')
    crashes()


def listening():
    s = sh('cat /proc/net/tcp /proc/net/tcp6')
    return [p for p in (8767, 8797) if re.search(r':%04X [0-9A-F]+:0000 0A' % p, s)]


def networks():
    """How often the phone's own network was made (Android's own log of it)."""
    return sh('logcat -d -s FastWifiTest:* wpa_supplicant:*').count('P2P-GROUP-STARTED')


def on_air():
    """The name of the phone's own network as Android has it now ('' = none)."""
    if '192.168.49.1' not in sh('ip addr'):
        return ''
    m = re.search(r'mGroup[: ]*network: (\S+)', sh('dumpsys wifip2p'))
    return m.group(1) if m else '?'


def quick(label, gap):
    """The same place pressed twice, gap seconds apart."""
    for t, d, c, b in ui():
        if t == label:
            xy = '%d %d' % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
            sh('input tap %s; sleep %s; input tap %s' % (xy, gap, xy))
            return
    yes(False, 'no button ' + label)


def hasty():
    """The user is quicker than Wi-Fi Direct."""
    print('--- quick presses; on the air now: ' + on_air())
    sh('input swipe 300 350 300 900 300')
    for gap in ('0.2', '0.6'):
        before = re.search(r'name="code">([^<]*)<', prefs()).group(1)
        quick('Make a new code', gap)
        time.sleep(25)
        code = re.search(r'name="code">([^<]*)<', prefs()).group(1)
        yes(code != before and on_air() == net(code), 'Make a new code twice, %s s apart: the screen shows %s, on the air is %s' % (gap, net(code), on_air()))
    tap('Turn off')
    time.sleep(8)
    yes(on_air() == '' and 'Off.' in words(), 'off: no network is left on the air (%s)' % on_air())
    quick('Turn on', '0.8')
    time.sleep(12)
    s = words()
    yes('Off.' in s and on_air() == '', 'on and off again at once: nothing is left on (%s)' % on_air())
    tap('Turn on')
    yes(wait('is up', 30) is not None and on_air() != '', 'and on again: ' + on_air())


def phone_role():
    sh('settings put system screen_off_timeout 1800000')
    for apk in ('old.apk', 'new.apk'):
        yes(install(apk), 'version %s installed' % version())
        open_app()
        if apk == 'old.apk':
            tap('This is the phone')
            tap('Turn on')
        yes(wait('Waiting for the tablet on port', 40) is not None, 'the relay is on')
        time.sleep(8)
        s = words()
        print('     ' + ' | '.join(l for l in s.split('\n') if 'etwork' in l or 'On.' in l)[:700])
        own = OLD_NET + ' is up' in s
        code = re.search(r'name="code">([^<]*)<', prefs()).group(1)
        if apk == 'old.apk':
            first = code
        else:
            yes(code == first, 'the update keeps the code')
            yes(not own or OLD_NET + ' is up' in s, "and the network's name")
        shot(apk[:3])
        subprocess.run(['adb', 'push', 'dead.jar', '/data/local/tmp/dead.jar'], capture_output=True)
        pc, _ = quiet('fast-relay', 5, 3)
        print('     idle: %.1f %% of a core' % pc)
        print('     ' + sh('CLASSPATH=/data/local/tmp/dead.jar app_process /system/bin com.tj.fastwifi.DeadLinks %s 1' % code).strip())
        pc, ok = quiet('fast-relay', 8, 3)
        if apk == 'old.apk':
            yes(not ok, '1.0.3, one tablet connection gone while the phone is connecting: %.0f %% of a core' % pc)
        else:
            yes(ok, 'now: %.1f %% of a core' % pc)
        time.sleep(8)
        if own:
            sh('logcat -c')
            tap('Make a new code')
            time.sleep(30)
            print('     the network was made %d times in 30 s after Make a new code' % networks())
            if apk == 'new.apk':
                yes(networks() == 1, 'once')
            s = words()
            print('     ' + ' | '.join(l for l in s.split('\n') if 'etwork' in l)[:500])
            code = re.search(r'name="code">([^<]*)<', prefs()).group(1)
            if apk == 'new.apk':
                yes(net(code) + ' is up' in s and len(code) == 15, 'its own name now: ' + net(code))
            else:
                first = code
            shot(apk[:3] + '-new-code')
            if apk == 'new.apk':
                hasty()
    if os.path.exists('linkmeter.apk'):
        print('--- beside LinkMeter')
        yes(install('linkmeter.apk'), 'LinkMeter installed beside it')
        sh('am start -W -n com.tj.linkmeter/.MainActivity')
        time.sleep(4)
        print('     ' + words().replace('\n', ' | ')[:400])
        shot('linkmeter')
        for label in ('This is the phone', 'Phone', 'PHONE'):
            if any(t == label for t, _, _, _ in ui()):
                tap(label)
                break
        time.sleep(2)
        print('     ' + sh('am start-foreground-service -n com.tj.linkmeter/.SenderService').strip())  # what its own screen does once it is set up
        time.sleep(8)
        shot('linkmeter-2')
        p = listening()
        yes(8797 in p, 'ports open: %s' % p)
        yes(8767 in p, "LinkMeter's relay is open too")
        open_app()
        yes('Waiting for the tablet on port 8797' in words(), 'Fast Wi-Fi goes on')
    crashes()


if __name__ == '__main__':
    os.makedirs('out', exist_ok=True)
    {'look': look, 'tablet': tablet, 'phone': phone_role}[sys.argv[1]]()
    if sys.argv[1] != 'look':
        phone_off()
        print('%d checks, %d failed' % (n, len(fails)))
        sys.exit(1 if fails else 0)
