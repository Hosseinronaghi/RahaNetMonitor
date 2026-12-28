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
print(adb("install","baseline.apk"))
before=installed(19)
shell("appops","set",app,"GET_USAGE_STATS","allow")
launch()
home=screen("before","منبع")
chip=next(n.get("text") for n in home if n.get("text","").startswith(("۵۰۰ ","500 ")))
tap(home,chip)
budget=screen("budget","ماندهٔ امروز")
tap(budget,"گزارش")
old=records(screen("old-data","CSV خام"))
assert old>0
shell("am","force-stop",app)
print(adb("install","-r","RahaNetMonitor-1.0.0.apk"))
assert installed(20)==before
assert 'allow' in shell("appops","get",app,"GET_USAGE_STATS")
# Check offline history before allowing any new sample.
shell("appops","set",app,"GET_USAGE_STATS","ignore")
launch()
tap(screen("offline","دسترسی به آمار مصرف فعال نیست"),"گزارش")
after=records(screen("new-data","CSV خام"))
assert after==old and after>0,(old,after)
shell("am","force-stop",app)
shell("appops","set",app,"GET_USAGE_STATS","allow")
launch()
home=screen("after","ماندهٔ امروز")
save("dashboard")
tap(home,"امنیت")
screen("security","ارسال در ساعات استراحت")
time.sleep(2)
save("security")
print("PASS signed release 19 -> 20 retained UID, usage permission, budget and",after,"offline history readings")
