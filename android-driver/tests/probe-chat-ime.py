#!/usr/bin/env python3
"""Run against an emulator with the candidate debug APK and test APK installed."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET

APP = "com.movitour.driver"
LOGO = "Movitour · Transporte ejecutivo y turismo"
def adb(*args):
    return subprocess.check_output(["adb", *args], timeout=30)
def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/viper-chat-probe.xml")
    return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/viper-chat-probe.xml")).iter("node"))
def find(label):
    for _ in range(8):
        for node in nodes():
            if label in (node.get("text"), node.get("content-desc")):
                return tuple(map(int, re.findall(r"\d+", node.attrib["bounds"])))
        time.sleep(.4)
    raise AssertionError("Control oculto: " + label)
def tap(bounds):
    a, b, c, d = bounds
    adb("shell", "input", "tap", str((a + c) // 2), str((b + d) // 2))
def shot(name):
    with open(name, "wb") as f:
        f.write(adb("exec-out", "screencap", "-p"))
def keyboard_visible():
    state = adb("shell", "dumpsys", "input_method").decode(errors="replace")
    return "mInputShown=true" in state or "mIsInputViewShown=true" in state

adb("shell", "am", "force-stop", APP)
adb("shell", "am", "instrument", "-e", "chat", "yes", APP + ".test/" + APP + ".MapProbe")
tap(find("Carrera TEST-CHAT"))
find("Solo tú y Despacho")
find("Recibido, gracias.")
top = find(LOGO)[1]
composer = find("Mensaje")
bottom_before = find("Enviar mensaje")[3]
shot("chat-sin-teclado.png")
tap(composer)
adb("shell", "input", "text", "Mensaje%sde%sprueba")
assert keyboard_visible(), "El teclado virtual no se abrió en el emulador"
find("Mensaje de prueba")
assert abs(find(LOGO)[1] - top) <= 3, "El encabezado se desplazó al abrir el teclado"
find("Solo tú y Despacho")
assert find("Enviar mensaje")[3] < bottom_before, "El compositor no se elevó sobre el teclado"
shot("chat-con-teclado.png")
print("OK: logo, encabezado, borrador y Enviar visibles con teclado; no se envió ningún mensaje.")
