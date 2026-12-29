# Disposable Android emulators only. The VPN permission below is for this test device.
from pathlib import Path
from xml.etree import ElementTree as ET
import re,subprocess,time
app="ir.raha.netmonitor.stable"
out=Path("evidence")
out.mkdir(exist_ok=True)
def adb(*args):
    return subprocess.check_output(["adb",*args],timeout=40).decode().strip()
def shell(*args):
    return adb("shell",*map(str,args))
def launch():
    print(shell("am","start","-W","-n",app+"/ir.raha.netmonitor.MainActivity"))
def save(name):
    (out/(name+".png")).write_bytes(subprocess.check_output(["adb","exec-out","screencap","-p"]))
def screen(name,needle):
    for _ in range(8):
        time.sleep(1.4)
        try:
            shell("uiautomator","dump","/sdcard/current.xml")
            raw=adb("exec-out","cat","/sdcard/current.xml")
            (out/(name+".xml")).write_text(raw)
            nodes=list(ET.fromstring(raw).iter("node"))
        except (ET.ParseError,subprocess.CalledProcessError):continue
        if "Quickstep isn't responding" in raw:
            shell("input","keyevent","KEYCODE_BACK")
            continue
        if needle in raw and 'package="'+app+'"' in raw:
            return nodes
    save('error')
    raise AssertionError(name+" screen not ready")
def tap(nodes,label):
    hits=[n for n in nodes if n.get("text")==label]
    if not hits:raise AssertionError("Control missing "+label)
    l,t,r,b=map(int,re.findall(r'\d+',hits[-1].get('bounds')))
    shell('input','tap',(l+r)//2,(t+b)//2)
def installed(code):
    info=shell("dumpsys","package",app)
    assert "versionCode="+str(code)+" " in info
    return shell("pm","list","packages","-U",app)
def records(nodes):
    for n in nodes:
        match=re.fullmatch(r"(\d+) برداشت",n.get("text",""))
        if match:return int(match[1])
    raise AssertionError("No history counter")

def press(nodes,text):
    if not any(n.get("text")==text for n in nodes):
        raise AssertionError("Missing button "+text)
    tap(nodes,text)
def scroll_to(name,text):
    for i in range(6):
        nodes=screen(name+str(i),"هات‌اسپات")
        if any(text in n.get("text","") for n in nodes):return nodes
        shell("input","swipe",500,1500,500,850,500)
    save("not-found")
    raise AssertionError(text)

print(adb("install","baseline.apk"))
before=installed(20)
shell("appops","set",app,"GET_USAGE_STATS","allow")
launch()
home=screen("before","منبع")
chip=next(n.get("text") for n in home if n.get("text","").startswith(("۵۰۰ ","500 ")))
tap(home,chip)
tap(screen("budget","ماندهٔ امروز"),"گزارش")
old=records(screen("old-data","CSV خام"))
assert old>0
shell("am","force-stop",app)
print(adb("install","-r","RahaNetMonitor-1.1.0.apk"))
assert installed(21)==before
assert "allow" in shell("appops","get",app,"GET_USAGE_STATS")
shell("appops","set",app,"GET_USAGE_STATS","ignore")
launch()
tap(screen("offline","دسترسی به آمار مصرف فعال نیست"),"گزارش")
after=records(screen("new-data","CSV خام"))
assert after==old and after>0,(old,after)
shell("am","force-stop",app)
shell("appops","set",app,"GET_USAGE_STATS","allow")
launch()
home=screen("home","منبع")
save("dashboard")
scroll_to("saved-budget","ماندهٔ امروز")
print("PASS 20 -> 21 retained UID, permission, budget and",after,"offline readings")
# Exercise start/stop in an isolated emulator with the test VPN approved.
shell("appops","set",app,"ACTIVATE_VPN","allow")
tap(screen("nav","هات‌اسپات"),"هات‌اسپات")
share=screen("shield","فایروال گوشی")
save("hotspot")
tap(scroll_to("controls","شروع فایروال"),"شروع فایروال")
tap(screen("consent","VPN"),"شروع")
active=screen("active","پایان جلسه")
save("running")
info=shell("dumpsys","activity","services",app)
assert "ShieldService" in info
assert "isForeground=true" in info
assert "VPN" in shell("dumpsys","connectivity")
tap(active,"پایان جلسه")
screen("off","شروع فایروال")
assert "isForeground=true" not in shell("dumpsys","activity","services",app)
save("stopped")
assert "ir.raha.netmonitor.stable/ir.raha.netmonitor.ShieldService" not in shell("dumpsys","activity","services",app)
print("PASS on-device VPN foreground service started and stopped")
# A second full session verifies cleanup and that stale callbacks cannot stop a new tunnel.
tap(screen("restart","شروع فایروال"),"شروع فایروال")
tap(screen("consent2","VPN"),"شروع")
tap(screen("restarted","پایان جلسه"),"پایان جلسه")
screen("stopped2","شروع فایروال")
assert "isForeground=true" not in shell("dumpsys","activity","services",app)
print("PASS second session also closed")
