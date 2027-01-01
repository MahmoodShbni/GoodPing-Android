#!/usr/bin/env python3
"""Uses the trial build of GoodPing VPN or SideVPN on the one device that adb sees, as a person would.

    use_the_app.py BRAND APK NEWER_APK XRAY PICTURES

BRAND is goodping or sidevpn.

The API that the app asks runs here, and so does the server: XRAY is what "compile-xray-whisper.sh
server" builds. The device has to be an emulator, where 10.0.2.2 is this computer.
"""
import json
import os
import re
import subprocess
import sys
import threading
import time
import traceback
import xml.etree.ElementTree as ET
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

BRAND, APK, NEWER_APK, XRAY, PICTURES = sys.argv[1:6]
APP, TITLE, SUPPORT = {
    "goodping": ("com.goodping.vpn", "GoodPing VPN", "@goodpiing"),
    "sidevpn": ("com.sidevpn", "SideVPN", "@SideVPNsupp1"),
}[BRAND]
# The code of both.
CODE = "com.goodping.vpn"
ID = "01234567-89ab-cdef-0123-456789abcdef"
# Without a key: the server of the trial makes a new one at each start, unlike those with V2bX.
MASK = {"domain": "cdn.example.net"}
GIGA = 1 << 30
os.makedirs(PICTURES, exist_ok=True)


# ---------- The device ----------

def adb(*args, check=True, timeout=60):
    result = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    if check and result.returncode:
        raise RuntimeError(f"adb {args}: {result.stdout.decode()} {result.stderr.decode()}")
    return result.stdout.decode(errors="replace")


def shell(command, check=False, timeout=60):
    return adb("shell", command, check=check, timeout=timeout)


SDK = int(shell("getprop ro.build.version.sdk"))
started = time.time()


def say(text):
    print(f"[{time.time() - started:5.0f} s] {text}", flush=True)


def picture(name):
    file = f"{PICTURES}/{BRAND}-{SDK}-{name}.png"
    with open(file, "wb") as output:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=output, timeout=60)


def nodes():
    """What is on the screen: the text or the description of each element, and its middle."""
    found = dump()
    if any("isn't responding" in value and TITLE not in value for value, _, _ in found):
        for value, x, y in found:
            if value in ("Wait", "WAIT"):
                shell(f"input tap {x} {y}")
                time.sleep(1)
        found = dump()
    return found


def dump():
    for _ in range(5):
        shell("rm -f /data/local/tmp/ui.xml; uiautomator dump /data/local/tmp/ui.xml")
        text = shell("cat /data/local/tmp/ui.xml")
        if text.startswith("<?xml"):
            break
        time.sleep(0.5)
    else:
        return []
    found = []
    for node in ET.fromstring(text).iter("node"):
        x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds")))
        for value in {node.get("text"), node.get("content-desc")} - {"", None}:
            found.append((value, (x1 + x2) // 2, (y1 + y2) // 2))
    return found


def look(*texts, whole=False):
    """The first element with one of the texts."""
    for value, x, y in nodes():
        if any(value == text if whole else text in value for text in texts):
            return value, x, y
    return None


def wait(*texts, seconds=30, whole=False):
    end = time.time() + seconds
    while True:
        found = look(*texts, whole=whole)
        if found:
            return found
        if time.time() > end:
            raise AssertionError(f"not on the screen: {texts}\nbut: {[value for value, _, _ in nodes()]}")


def gone(text, seconds=20):
    end = time.time() + seconds
    while look(text):
        assert time.time() < end, f"still on the screen: {text}"


def tap(*texts, seconds=30, whole=False):
    _, x, y = wait(*texts, seconds=seconds, whole=whole)
    shell(f"input tap {x} {y}")


def scroll_to(text):
    for _ in range(6):
        if look(text):
            return
        width, height = map(int, re.findall(r"(\d+)x(\d+)", shell("wm size"))[-1])
        shell(f"input swipe {width // 2} {height * 7 // 10} {width // 2} {height * 4 // 10} 300")
        time.sleep(0.5)
    wait(text, seconds=1)


def open_app():
    shell(f"am start -W -n {APP}/{CODE}.ui.MainActivity")


def has_vpn():
    return "tun0" in shell("ip addr show tun0 2>&1") and "does not exist" not in shell("ip addr show tun0 2>&1")


def wait_vpn(on, seconds=30):
    end = time.time() + seconds
    while has_vpn() != on:
        assert time.time() < end, f"the VPN should be {'on' if on else 'off'}"
        time.sleep(0.5)


def ask_web():
    """A page for the shell of the device, which goes through the VPN like any app."""
    request = r"GET /generate_204 HTTP/1.0\r\nHost: www.gstatic.com\r\n\r\n"
    return shell(f"printf '{request}' | timeout 10 nc -w 5 www.gstatic.com 80 2>&1 | head -n 1", timeout=30).strip()


# ---------- The API ----------

class Api:
    slow = False
    blocked = False
    used = 58 * GIGA
    renewed = expire = int(time.time()) + 17 * 86400 + 3600
    installed = version = "1.0"
    required = False
    # The answer is for the other app.
    foreign = False
    asked = 0


def config(kind, name, address, port, mask=None):
    stream = {"network": "raw"}
    if mask:
        stream["finalmask"] = {"tcp": [{"type": mask, "settings": MASK}]}
    return {
        "type": kind, "remarks": name, "inbounds": [{"port": 10808}],
        "outbounds": [
            {"tag": "proxy", "protocol": "vless", "streamSettings": stream,
             "settings": {"address": address, "port": port, "id": ID, "encryption": "none"}},
            {"tag": "direct", "protocol": "freedom", "settings": {"domainStrategy": "UseIP"}},
        ],
        "routing": {"domainStrategy": "AsIs", "rules": [
            {"type": "field", "domain": ["geosite:private"], "outboundTag": "direct"},
            {"type": "field", "ip": ["geoip:ir"], "outboundTag": "direct"},
            {"type": "field", "network": "tcp,udp", "outboundTag": "proxy"}]},
    }


SERVERS = [
    config("vip", "🌐 VIP-Germany", "10.0.2.2", 20001),
    config("vip", "🇳🇱 VIP-Netherlands", "10.0.2.2", 20001),
    config("vip", "🔒 VIP-Silent", "10.0.2.2", 20002),
    config("nim", "Nim1 نیم مصرف", "10.0.2.2", 20053, "whisper"),
    config("nim", "Nim2 نیم مصرف", "127.0.0.1", 53, "echo"),
]


class Web(BaseHTTPRequestHandler):
    def do_GET(self):
        link = urlparse(self.path)
        if link.path == "/other":
            return self.answer(200, b"http://127.0.0.1:18082\n")
        if link.path == "/newer.apk":
            return self.answer(200, open(NEWER_APK, "rb").read())
        if link.path != "/app":
            return self.answer(404, b"another page")
        Api.asked += 1
        if Api.slow and self.server.server_port == 18080:
            time.sleep(8)
        asked = {key: values[0] for key, values in parse_qs(link.query).items()}
        if asked.get("app") != BRAND:
            return self.answer(400, b"no such app")
        body = {"app": BRAND, "update": {"android": {"version": Api.version, "required": Api.required, "links": {
            "x86_64": "http://127.0.0.1:18080/newer.apk"}}}}
        if Api.foreign and BRAND == "goodping":
            body["app"] = "sidevpn"
        elif Api.foreign:
            # An API from before this app.
            del body["app"]
        user = asked.get("email")
        if user is not None:
            if user != "ali4821":
                return self.answer(404, b"user not found")
            body["account"] = {"email": user, "blocked": Api.blocked, "upload": 0, "download": Api.used,
                               "total": 100 * GIGA, "expire": Api.expire}
            body["servers"] = [] if Api.blocked else SERVERS
        self.answer(200, json.dumps(body, ensure_ascii=False).encode())

    def answer(self, code, body):
        try:
            self.send_response(code)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def log_message(self, *args):
        pass


def reach():
    """The device finds the API under its own address, as if it were there."""
    for port in (18080, 18081, 18082):
        adb("reverse", f"tcp:{port}", f"tcp:{port}")


for port in (18080, 18081, 18082):
    threading.Thread(target=ThreadingHTTPServer(("127.0.0.1", port), Web).serve_forever, daemon=True).start()


# ---------- The servers ----------

def inbound(port, mask=None):
    stream = {"network": "raw"}
    if mask:
        stream["finalmask"] = {"tcp": [{"type": mask, "settings": MASK}]}
    return {"listen": "0.0.0.0", "port": port, "protocol": "vless", "streamSettings": stream,
            "settings": {"clients": [{"id": ID}], "decryption": "none"}}


ACCESS = os.path.abspath("access.log")
open(ACCESS, "w").close()
with open("server.json", "w") as file:
    json.dump({"log": {"loglevel": "warning", "access": ACCESS}, "inbounds": [inbound(20001), inbound(20053, "whisper")],
               "outbounds": [{"protocol": "freedom", "settings": {"domainStrategy": "UseIPv4"}}]}, file)
server = subprocess.Popen([XRAY, "run", "-c", "server.json"], stdout=open("server.log", "w"), stderr=subprocess.STDOUT)
time.sleep(2)
assert server.poll() is None, open("server.log").read()

# Echo talks in pings, which the network of the emulator doesn't carry: its server is on the device.
with open("echo.json", "w") as file:
    json.dump({"log": {"loglevel": "warning"}, "inbounds": [inbound(53, "echo")],
               # The DNS of the emulator, as Android has no resolv.conf.
               "dns": {"servers": ["10.0.2.3"]},
               "outbounds": [{"protocol": "freedom", "settings": {"domainStrategy": "UseIPv4"}}]}, file)


def become_root():
    for _ in range(10):
        adb("root", check=False)
        time.sleep(3)
        adb("wait-for-device")
        if shell("id -u").strip() == "0":
            return
    raise AssertionError("adb doesn't become root")


def start_echo():
    become_root()
    adb("push", XRAY, "/data/local/tmp/xray", timeout=120)
    adb("push", "echo.json", "/data/local/tmp/echo.json")
    shell("chmod 755 /data/local/tmp/xray")
    shell("cd /data/local/tmp && (nohup ./xray run -c echo.json > echo.log 2>&1 &)")
    time.sleep(2)
    assert shell("pidof xray").strip(), shell("cat /data/local/tmp/echo.log")


def seen(since=0):
    """What has gone through the server here."""
    with open(ACCESS) as log:
        return log.readlines()[since:]


# ---------- What a person does ----------

def ready(connected):
    """The home screen, with or without a connection, whatever has been before."""
    Api.slow, Api.blocked, Api.required, Api.foreign, Api.version = False, False, False, False, Api.installed
    Api.expire = Api.renewed
    shell("cmd statusbar collapse")
    open_app()
    end = time.time() + 90
    while True:
        shown = {value: (x, y) for value, x, y in nodes()}
        if "تست پینگ همه" in shown:
            break
        assert time.time() < end, shown
        for button in ("بستن", "انصراف", "بعداً آپدیت می‌کنم", "ادامه با اطلاعات قبلی"):
            if button in shown:
                shell("input tap {} {}".format(*shown[button]))
                break
        else:
            if "برگشت" in shown:
                shell("input keyevent 4")
        time.sleep(1)
    if connected and "اتصال" in shown:
        tap("VIP", whole=True)
        tap("VIP-Germany")
        tap("اتصال", whole=True)
    if not connected and "اتصال" not in shown:
        tap("قطع اتصال", "لغو اتصال", whole=True)
    wait("برای قطع بزنید" if connected else "برای اتصال بزنید", "سرور دیگری", "دوباره", seconds=60)
    wait_vpn(connected)


def check_login():
    say("the first start")
    Api.slow = True
    open_app()
    wait("با ایمیل اشتراک خود وارد شوید")
    wait(TITLE, whole=True)
    picture("01-login")
    tap("ورود", whole=True)
    wait("ایمیل را وارد کنید")

    say("a name that the API doesn't know, over the other address")
    tap("ایمیل", whole=True)
    shell("input text nobody")
    shell("input keyevent 4")
    begin = time.time()
    tap("ورود", whole=True)
    wait("این ایمیل پیدا نشد")
    say(f"answered after {time.time() - begin:.1f} s")
    picture("02-login-error")

    say("the login")
    Api.slow = False
    tap("nobody")
    shell("input keyevent 123")
    shell("input keyevent " + " ".join(["67"] * 12))
    shell("input text ali4821@goodping.com")
    shell("input keyevent 66")
    wait("VIP-Germany")
    wait("۳ سرور")
    picture("03-home")


def check_pings():
    say("the pings")
    tap("تست پینگ همه")
    wait("جواب نداد", seconds=45)
    wait("تست پینگ همه", seconds=45)
    picture("04-pings-vip")
    vip = [value for value, _, _ in nodes() if value.endswith(" ms")]
    tap("نیم مصرف", whole=True)
    wait("Nim1")
    picture("05-pings-nim")
    nim = [value for value, _, _ in nodes() if value.endswith(" ms") or value == "جواب نداد"]
    say(f"pings: VIP {vip}, half-price {nim}")
    assert len(vip) == 2, vip
    assert len(nim) == 2 and all(value.endswith(" ms") for value in nim), nim
    tap("VIP", whole=True)
    wait("VIP-Germany")


def allow():
    """Whatever Android asks before the first connection."""
    end = time.time() + 90
    while not look("برای قطع بزنید"):
        assert time.time() < end, [value for value, _, _ in nodes()]
        for value, x, y in nodes():
            if value in ("Allow", "ALLOW", "OK"):
                shell(f"input tap {x} {y}")
                time.sleep(1)
                break


def check_connection():
    say("the first connection")
    before = len(seen())
    tap("اتصال", whole=True)
    time.sleep(1)
    picture("06-question")
    allow()
    wait("برای قطع بزنید")
    picture("07-connected")
    wait_vpn(True)
    answer = ask_web()
    say(f"through the VPN: {answer}")
    assert "204" in answer, answer
    log = seen(before)
    assert any("gstatic" in line or ":80 " in line or "1.1.1.1:53" in line for line in log), log
    say("last at the server: " + log[-1].split("accepted")[-1].strip())


def check_secrets():
    say("what others could find")
    found = shell(f"grep -rl -e 10.0.2.2 -e {ID} /data/data/{APP} /data/user_de/0/{APP} 2>/dev/null")
    assert not found.strip(), found
    log = adb("logcat", "-d", timeout=120, check=False)
    mine = [line for line in log.splitlines() if ID in line or "10.0.2.2" in line and "GoodPing" in line]
    assert not mine, mine[:5]
    config = shell(f"cat /data/data/{APP}/no_backup/tunnel.yaml")
    port = re.search(r"port: (\d+)", config).group(1)
    request = r"CONNECT www.gstatic.com:443 HTTP/1.1\r\nHost: www.gstatic.com:443\r\n\r\n"
    answer = shell(f"printf '{request}' | timeout 5 nc -w 3 127.0.0.1 {port} 2>&1 | head -n 1").strip()
    say(f"the local proxy without its password: {answer}")
    assert "407" in answer, answer


def check_other_servers():
    ready(True)
    say("a server that is silent")
    tap("VIP-Silent")
    wait("این سرور جواب نمی‌دهد", seconds=45)
    wait_vpn(False)
    picture("08-silent")
    say("Whisper")
    tap("نیم مصرف", whole=True)
    tap("Nim1")
    tap("اتصال", whole=True)
    wait("برای قطع بزنید")
    wait_vpn(True)
    before = len(seen())
    answer = ask_web()
    assert "204" in answer and len(seen()) > before, answer
    say("back to the first, without disconnecting")
    tap("VIP", whole=True)
    tap("VIP-Germany")
    wait("VIP-Germany، برای قطع بزنید")
    assert "204" in ask_web()


def check_settings():
    ready(True)
    say("the settings")
    tap("تنظیمات", whole=True)
    wait("روزهای باقی‌مانده")
    wait("آخرین دریافت")
    time.sleep(1)
    picture("09-settings")
    scroll_to("نسخه‌ی v1.0")
    picture("10-settings-end")


def check_apps():
    ready(True)
    say("only one app through the VPN")
    tap("تنظیمات", whole=True)
    scroll_to("انتخاب برنامه‌ها")
    tap("انتخاب برنامه‌ها")
    wait("همه‌ی برنامه‌های گوشی")
    picture("11-apps-all")
    tap("فقط این‌ها", whole=True)
    wait("هنوز برنامه‌ای انتخاب نشده")
    wait("Calendar", seconds=30)
    tap("جستجوی برنامه")
    shell("input text setti")
    shell("input keyevent 4")
    gone("Calendar")
    tap("Settings", whole=True)
    wait("فقط برنامه‌هایی که انتخاب می‌کنید")
    time.sleep(1)
    picture("12-apps-only")
    shell("input keyevent 4")
    wait("فقط ۱ برنامه")
    shell("input keyevent 4")
    wait("برای قطع بزنید")
    wait_vpn(True)
    before = len(seen())
    answer = ask_web()
    assert "204" in answer, answer
    assert not any("gstatic" in line for line in seen(before)) and len(seen(before)) == 0, seen(before)
    say("the others go past it")

    tap("تنظیمات", whole=True)
    scroll_to("انتخاب برنامه‌ها")
    tap("انتخاب برنامه‌ها")
    tap("همه جز این‌ها", whole=True)
    shell("input keyevent 4")
    wait("به‌جز ۱ برنامه")
    shell("input keyevent 4")
    wait("برای قطع بزنید")
    before = len(seen())
    assert "204" in ask_web() and len(seen(before)) > 0
    tap("تنظیمات", whole=True)
    scroll_to("انتخاب برنامه‌ها")
    tap("انتخاب برنامه‌ها")
    tap("همه", whole=True)
    shell("input keyevent 4")
    shell("input keyevent 4")
    wait("برای قطع بزنید")


def check_outside():
    ready(True)
    say("the notification")
    shell("input keyevent 3")
    time.sleep(1)
    shell("cmd statusbar expand-notifications")
    time.sleep(4)
    picture("13-notification")
    found = look("قطع اتصال") or look(TITLE, "VIP-Germany")
    if found and "قطع" not in found[0]:
        # The arrow beside it, or a pull where there is none.
        arrows = [(x, y) for value, x, y in nodes() if value == "Expand" and abs(y - found[2]) < 120]
        if arrows:
            shell("input tap {} {}".format(*arrows[0]))
        else:
            shell(f"input swipe {found[1]} {found[2]} {found[1]} {found[2] + 400} 300")
        time.sleep(1)
    tap("قطع اتصال", "قطع اتصال".upper())
    wait_vpn(False)
    shell("cmd statusbar collapse")
    open_app()
    wait("برای اتصال بزنید", seconds=20)

    if SDK >= 29:
        say("the tile")
        tile = f"{APP}/{CODE}.tunnel.QuickTile"
        shell("input keyevent 3")
        shell(f"cmd statusbar add-tile {tile}")
        time.sleep(1)
        shell("cmd statusbar expand-settings")
        time.sleep(2)
        shell(f"cmd statusbar click-tile {tile}")
        wait_vpn(True)
        time.sleep(2)
        picture("14-tile")
        shell("cmd statusbar collapse")
        shell(f"cmd statusbar remove-tile {tile}")
    else:
        open_app()
        tap("اتصال", whole=True)
        wait_vpn(True)
    open_app()
    wait("برای قطع بزنید")


def pid(process):
    return shell(f"pidof {APP}{process}").strip()


def alarms():
    """The alarm that brings the VPN back, as Android lists those that are still to come."""
    found, owner = [], ""
    for line in map(str.strip, shell("dumpsys alarm").splitlines()):
        if "Alarm{" in line:
            owner = line
        elif line.startswith("tag=") and f"{CODE}.KEEP" in line and APP in owner:
            found.append(line)
    return found


def kill_vpn(seconds):
    before = pid(":vpn")
    shell(f"kill -9 {before}")
    begin = time.time()
    while pid(":vpn") in ("", before) or not has_vpn():
        assert time.time() < begin + seconds, f"the VPN hasn't come back, its process is {pid(':vpn')!r}, {alarms()}"
        time.sleep(0.5)
    return time.time() - begin


def print_threads():
    """What the process of the VPN is doing, from inside and from outside."""
    process = pid(":vpn")
    shell(f"rm -f /data/anr/*; kill -3 {process}")
    time.sleep(4)
    text = shell("cat /data/anr/* 2>/dev/null")
    for block in text.split("\n\n"):
        if re.search(r"goodping|libv2ray|TProxy", block) and block.startswith('"'):
            print(block[:2500])
    print(shell(f"debuggerd -b {process} 2>&1", timeout=60)[:6000])


def check_faults():
    ready(True)
    say("the process of the VPN is killed")
    say(f"back after {kill_vpn(120):.0f} s")
    wait("برای قطع بزنید", seconds=40)
    assert "204" in ask_web()

    say("the app is closed")
    shell("input keyevent 3")
    shell(f"am kill {APP}")
    time.sleep(2)
    assert has_vpn() and "204" in ask_web()
    say("the process of the VPN is killed again")
    # Android itself does it, or the alarm: that comes every minute in the trial, and up to a minute late.
    assert alarms(), "there is no alarm"
    say(f"back after {kill_vpn(240):.0f} s")
    time.sleep(3)
    assert "204" in ask_web()
    process = pid(":vpn")
    say("the alarm comes while the VPN is there")
    time.sleep(130)
    assert pid(":vpn") == process and has_vpn() and "204" in ask_web(), "the alarm disturbs the connection"

    if SDK >= 28:
        say("another network")
        shell("svc wifi disable")
        time.sleep(8)
        answer = ask_web()
        say(f"without Wi-Fi: {answer!r}")
        shell("svc wifi enable")
        time.sleep(12)
        answer = ask_web()
        say(f"with Wi-Fi again: {answer!r}")
        assert "204" in answer, answer
    open_app()
    wait("برای قطع بزنید")


def check_loading():
    ready(False)
    say("the loading screen")
    Api.slow = True
    shell("input keyevent 3")
    time.sleep(11)
    shell(f"am start -n {APP}/{CODE}.ui.MainActivity")
    wait("در حال اتصال به اطلاعات کاربری", seconds=5)
    picture("15-loading")
    Api.slow = False
    wait("VIP-Germany", seconds=30)


def check_ends():
    ready(True)
    say("a banned account")
    Api.blocked = True
    tap("تنظیمات", whole=True)
    wait("حساب شما مسدود شده است")
    wait(SUPPORT, whole=True)
    picture("16-banned")
    wait_vpn(False)
    tap("بستن", whole=True)
    gone("حساب شما مسدود شده است")
    Api.blocked = False

    say("an account whose time is over, while the app is closed")
    shell("input keyevent 4")
    tap("اتصال", whole=True)
    wait("برای قطع بزنید")
    shell("input keyevent 3")
    Api.expire = int(time.time()) - 60
    # By itself the VPN asks only every quarter of an hour. The app does it when it is opened again.
    time.sleep(11)
    open_app()
    wait("زمان اشتراک شما تمام شده", seconds=20)
    wait_vpn(False)
    picture("17-time-over")
    tap("بستن", whole=True)
    Api.expire = Api.renewed
    tap("اتصال", whole=True)
    wait("برای قطع بزنید")
    say("renewed, and connected again")


def check_update():
    ready(True)
    say("an update of the other app")
    Api.foreign, Api.version, Api.required = True, "9.9", True
    before = Api.asked
    tap("تنظیمات", whole=True)
    end = time.time() + 20
    while Api.asked == before:
        assert time.time() < end, "the app doesn't ask"
        time.sleep(0.5)
    time.sleep(3)
    wait("روزهای باقی‌مانده")
    assert has_vpn() and not look("باید برنامه را آپدیت کنید")
    shell("input keyevent 4")

    ready(False)
    say("a newer version")
    Api.version = "1.1"
    if SDK >= 26:
        shell(f"appops set {APP} REQUEST_INSTALL_PACKAGES allow")
    tap("تنظیمات", whole=True)
    wait("نسخه‌ی جدید آماده است")
    picture("18-update")
    tap("بعداً آپدیت می‌کنم")
    scroll_to("آپدیت به v1.1")
    tap("آپدیت به v1.1")
    tap("آپدیت", whole=True)
    time.sleep(3)
    picture("19-installer")
    for _ in range(4):
        found = wait("Update", "UPDATE", "INSTALL", "Install", "OPEN", "Open", "Done", seconds=60, whole=True)
        if found[0].lower() in ("open", "done"):
            break
        shell(f"input tap {found[1]} {found[2]}")
        time.sleep(3)
    end = time.time() + 60
    while "versionName=1.1" not in shell(f"dumpsys package {APP}"):
        assert time.time() < end, "the update isn't installed"
        time.sleep(1)
    say("1.1 is installed")
    Api.installed = "1.1"
    shell("input keyevent 3")
    open_app()
    wait("VIP-Germany", seconds=30)
    tap("تنظیمات", whole=True)
    scroll_to("نسخه‌ی v1.1")
    shell("input keyevent 4")

    say("a version that is required")
    Api.version, Api.required = "2.0", True
    tap("تنظیمات", whole=True)
    wait("باید برنامه را آپدیت کنید")
    assert not look("بعداً آپدیت می‌کنم")
    picture("20-update-required")
    Api.version, Api.required = "1.1", False
    shell(f"am force-stop {APP}")


def check_start_of_the_device():
    say("a start of the device")
    ready(True)
    tap("تنظیمات", whole=True)
    scroll_to("اتصال خودکار")
    tap("اتصال خودکار")
    time.sleep(1)
    adb("reboot")
    time.sleep(10)
    adb("wait-for-device", timeout=300)
    end = time.time() + 300
    while shell("getprop sys.boot_completed").strip() != "1":
        assert time.time() < end
        time.sleep(2)
    become_root()
    reach()
    shell("input keyevent 82")
    wait_vpn(True, seconds=120)
    time.sleep(5)
    assert "204" in ask_web()
    open_app()
    wait("برای قطع بزنید", seconds=60)


def check_logout():
    ready(True)
    say("the logout")
    tap("خروج از حساب")
    wait("از حساب خارج می‌شوید؟")
    picture("21-logout")
    tap("خروج از حساب", whole=True) if not look("انصراف") else shell("input tap {1} {2}".format(*max(
        (node for node in nodes() if node[0] == "خروج از حساب"), key=lambda node: node[2])))
    wait("با ایمیل اشتراک خود وارد شوید")
    wait_vpn(False)
    assert not alarms(), "the alarm goes on without a VPN"
    left = shell(f"ls /data/data/{APP}/no_backup/goodping").split()
    assert left == ["choices.json"], left


def main():
    start_echo()
    # The computer is slow for a phone, and Android complains about its own apps.
    shell("settings put global hide_error_dialogs 1")
    shell("settings put global window_animation_scale 0")
    shell("settings put secure show_ime_with_hard_keyboard 0")
    shell("svc power stayon true")
    shell("input keyevent 82")
    reach()
    adb("install", "-r", APK, timeout=180)
    adb("logcat", "-c")
    for check in (check_login, check_pings, check_connection):
        check()
    # What fails here leaves the rest to be tried as well.
    failed = []
    for check in (check_secrets, check_other_servers, check_settings, check_apps, check_outside, check_loading,
                  check_ends, check_update, check_faults, check_start_of_the_device, check_logout):
        try:
            check()
        except Exception:
            say(f"FAILED {check.__name__}")
            traceback.print_exc(limit=2)
            print_threads()
            log = adb("logcat", "-d", timeout=120, check=False).splitlines()
            print("\n".join([line[:300] for line in log if re.search(
                r" GoodPing|ActivityManager: (Start proc|Process|Scheduling).*(goodping|sidevpn)|FATAL|AndroidRuntime: .*goodping", line)][-40:]))
            picture(f"failed-{check.__name__}")
            failed.append(check.__name__)
    assert not failed, failed
    say("all of it works")


try:
    main()
except BaseException:
    picture("failed")
    print("".join(open("server.log").readlines()[-20:]))
    print(shell("tail -n 20 /data/local/tmp/echo.log"))
    log = adb("logcat", "-d", timeout=120, check=False).splitlines()
    print("\n".join([line for line in log if re.search(r"GoodPing|AndroidRuntime|goodping|DEBUG|GoLog", line)][-120:]))
    raise
finally:
    server.kill()
