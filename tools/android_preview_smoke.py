"""UI smoke test for a fresh, disposable Android emulator with a debug APK only."""
from pathlib import Path
import hashlib
import io
import math
import re
import struct
import subprocess
import time
import wave
import xml.etree.ElementTree as ET

PACKAGE = "com.zamcan.madrassa"
OUT = Path("ui-evidence")
OUT.mkdir(exist_ok=True)


def adb(*args, data=None):
    return subprocess.run(["adb", *map(str, args)], input=data, stdout=subprocess.PIPE,
                          check=True, timeout=30).stdout


def shell(*args):
    return adb("shell", *args).decode().strip()


def screenshot(name):
    (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))


def hierarchy():
    shell("uiautomator", "dump", "/sdcard/preview.xml")
    raw = adb("exec-out", "cat", "/sdcard/preview.xml")
    (OUT / "last.xml").write_bytes(raw)
    return ET.fromstring(raw)


def find(label, wait=4):
    for _ in range(wait):
        root = hierarchy()
        for node in root.iter("node"):
            if label in (node.get("text"), node.get("content-desc")):
                return node
        time.sleep(.35)
    raise AssertionError(f"Control missing: {label}")


def tap(label):
    node = find(label)
    assert node.get("enabled") == "true", label
    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    assert right > left and bottom > top, node.attrib
    shell("input", "tap", (left+right)//2, (top+bottom)//2)
    time.sleep(.35)
    print("Tapped", label, flush=True)


def launch():
    shell("am", "start", "-W", "-n", PACKAGE + "/.SplashActivity")
    time.sleep(1)


def fixture():
    # Generate an unmistakable test tone only in the emulator's private LOCAL cache.
    # The APK, named reciter folders and user-facing content never include these bytes.
    shell("am", "force-stop", PACKAGE)
    shell("run-as", PACKAGE, "mkdir", "-p", "files/quran_audio/local", "shared_prefs")

    def put(path, data):
        adb("shell", "-T", "run-as", PACKAGE, "dd", "of="+path, data=data)

    put("shared_prefs/reader_voice.xml",
        b'<map><string name="speaker">LOCAL</string></map>')
    for i in (1, 2):
        sound = io.BytesIO()
        with wave.open(sound, "wb") as wav:
            wav.setparams((1, 2, 16000, 0, "NONE", "NONE"))
            one = b"".join(struct.pack("<h", int(500*math.sin(2*math.pi*330*i*t/16000)))
                           for t in range(16000))
            wav.writeframes(one*45)
        data = sound.getvalue()
        path = "files/quran_audio/local/00100%d.mp3" % i
        put(path, data)
        put(path+".sha256", hashlib.sha256(data).hexdigest().encode("ascii"))


def check():
    assert shell("getprop", "ro.kernel.qemu") == "1", "Emulator only"
    assert "Success" in shell("pm", "clear", PACKAGE)
    # 360 x 740 dp, then a compact 320 dp width. No school or private data.
    shell("wm", "size", "720x1480")
    shell("wm", "density", "320")
    time.sleep(1)
    launch()
    find("EduNoor")
    screenshot("01-home")
    tap("Qibla")
    time.sleep(1)
    screenshot("02-compass")
    # The dial is 268dp high. Swipe from its upper arc to the right rim.
    shell("input", "swipe", "360", "375", "555", "560", "650")
    time.sleep(.5)
    find("Jaribu dira ya simu")
    screenshot("03-manual")
    read = lambda: next(node.get("text") for node in hierarchy().iter("node")
                        if "mkono" in node.get("text", ""))
    original = read()
    shell("input", "swipe", "555", "560", "360", "375", "650")
    assert read() != original, "Manual drag did not change bearing"
    tap("Jaribu dira ya simu")
    shell("input", "keyevent", "BACK")
    tap("Jifunze")
    find("Mazoezi")
    screenshot("04-study")
    tap("Hadithi na Khutba")
    find("Zilizohifadhiwa")
    screenshot("04-hadith")
    shell("input", "keyevent", "BACK")
    tap("Sikiliza")
    tap("Sauti za Qur’ani")
    find("Cheza")
    screenshot("05-audio")
    tap("Cheza")
    find("GHAIRI")
    screenshot("06-consent")
    tap("GHAIRI")
    find("Cheza")
    fixture()
    launch()
    tap("Sauti za Qur’ani")
    tap("Cheza")
    find("Pumzisha")
    screenshot("07-local-transport")
    tap("Pumzisha")
    find("Endelea")
    tap("Inayofuata")
    find("Endelea")
    assert find("Iliyopita").get("enabled") == "true"
    tap("Iliyopita")
    assert find("Iliyopita").get("enabled") == "false"
    tap("Rudia sauti hii")
    find("Acha kurudia")
    tap("Endelea")
    find("Pumzisha")
    tap("Simamisha")
    find("Cheza")
    shell("input", "keyevent", "BACK")
    tap("Soma Qur’ani")
    tap("Sura")
    screenshot("08-index")
    shell("input", "keyevent", "BACK")
    shell("input", "keyevent", "BACK")
    shell("wm", "size", "640x1136")
    time.sleep(1)
    screenshot("09-compact")
    assert PACKAGE not in shell("logcat", "-b", "crash", "-d")
    print("Passed UI checks for navigation, compass drag, consent, offline transport and repeat.")


if __name__ == "__main__":
    try:
        check()
    finally:
        screenshot("last")
        (OUT / "crash.log").write_text(shell("logcat", "-b", "crash", "-d"))
